/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.datastore.preferences.core.edit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.allowHardware
import coil3.request.crossfade
import com.music.innertube.InnerTubeNetworkConfig
import com.music.innertube.YouTube
import com.music.jiosaavn.SaavnNetworkConfig
import com.music.kugou.KuGou
import com.music.lastfm.LastFM
import com.music.lastfm.LastFMNetworkConfig
import com.music.shazamkit.ShazamNetworkConfig
import com.music.spotify.SpotifyNetworkConfig
import com.music.vivi.artistvideo.ArtistVideoNetworkConfig
import com.music.vivi.artwork.ArtworkFileStore
import com.music.vivi.artwork.ArtworkRepository
import com.music.vivi.artwork.ArtworkWorkScheduler
import com.music.vivi.artwork.OfflineArtworkStringMapper
import com.music.vivi.artwork.OfflineArtworkUriMapper
import com.music.vivi.canvas.CanvasNetworkConfig
import com.music.vivi.constants.*
import com.music.vivi.di.ApplicationScope
import com.music.vivi.extensions.toEnum
import com.music.vivi.extensions.toInetSocketAddress
import com.music.vivi.lyrics.LyricsNetworkConfig
import com.music.vivi.repositories.PlaylistMembershipRepository
import com.music.vivi.ui.player.CanvasArtworkPlaybackCache
import com.music.vivi.ui.screens.wrapped.RecapNotifications
import com.music.vivi.utils.CrashHandler
import com.music.vivi.utils.SharedNetwork
import com.music.vivi.utils.ViviPrefCache
import com.music.vivi.utils.cipher.CipherDeobfuscator
import com.music.vivi.utils.dataStore
import com.music.vivi.utils.normalizeDataSyncId
import com.music.vivi.utils.reportException
import com.music.vivi.vivimusic.release.NewReleaseCheckWorker
import com.my.kizzy.KizzyNetworkConfig
import com.music.innertube.models.IpVersion
import com.music.innertube.models.YouTubeLocale
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import timber.log.Timber
import java.net.Authenticator
import java.net.PasswordAuthentication
import java.net.Proxy
import java.util.Locale
import javax.inject.Inject

@HiltAndroidApp
@OptIn(DelicateCoilApi::class)
class App : Application(), SingletonImageLoader.Factory {
    override fun attachBaseContext(base: Context) {
        if (android.os.Build.VERSION.SDK_INT < 28 || Application.getProcessName() == base.packageName) {
            com.music.vivi.utils.RestoreCoordinator.recoverBeforeOpen(base)
        }
        super.attachBaseContext(base)
    }


    @Volatile
    private var maxImageCacheSize: Int = 512

    @Volatile
    private var imageLoaderCreated: Boolean = false

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var artworkFileStore: ArtworkFileStore

    @Inject
    lateinit var artworkRepository: ArtworkRepository

    @Inject
    lateinit var playlistMembershipRepository: PlaylistMembershipRepository

    override fun onCreate() {
        super.onCreate()
        context = this
        if (android.os.Build.VERSION.SDK_INT < 28 || Application.getProcessName() == packageName) {
            applicationScope.launch(Dispatchers.IO) {
                com.music.vivi.mimusic.MimusicListenSyncWorker.initialize(this@App)
            }
        }

        // Wire single shared OkHttpClient across modules before initializeSettings() creates clients
        val sharedHttp = SharedNetwork.baseClient
        InnerTubeNetworkConfig.okHttpClient = sharedHttp
        CanvasNetworkConfig.okHttpClient = sharedHttp
        ArtistVideoNetworkConfig.okHttpClient = sharedHttp
        LyricsNetworkConfig.okHttpClient = sharedHttp
        SaavnNetworkConfig.okHttpClient = sharedHttp
        ShazamNetworkConfig.okHttpClient = sharedHttp
        KizzyNetworkConfig.okHttpClient = sharedHttp
        LastFMNetworkConfig.okHttpClient = sharedHttp
        SpotifyNetworkConfig.okHttpClient = sharedHttp

        // Start preferences cache immediately
        ViviPrefCache.start(this)
        artworkRepository.startEligibilityObserver(applicationScope)

        // Install crash handler first
        CrashHandler.install(this)

        // Initialize cipher deobfuscator for WEB_REMIX streaming
        CipherDeobfuscator.initialize(this)

        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[MaxImageCacheSizeKey] ?: 512 }
                .distinctUntilChanged()
                .collect { size ->
                    if (maxImageCacheSize != size) {
                        maxImageCacheSize = size
                        if (imageLoaderCreated) {
                            SingletonImageLoader.reset()
                        }
                    }
                }
        }

        // تهيئة إعدادات التطبيق عند الإقلاع
        applicationScope.launch {
            initializeSettings()
            observeSettingsChanges()
        }

        applicationScope.launch {
            dataStore.data
                .map {
                    Pair(
                        it[OfflineArtworkEnabledKey] ?: true,
                        it[OfflineArtworkWifiOnlyKey] ?: true,
                    )
                }
                .distinctUntilChanged()
                .collect { (enabled, wifiOnly) ->
                    if (enabled) ArtworkWorkScheduler.enable(this@App, wifiOnly)
                    else ArtworkWorkScheduler.disable(this@App)
                }
        }
    }

    private suspend fun initializeSettings() {
        val settings = dataStore.data.first()
        if (settings[PlaylistTrackingStartDateKey] == null) {
            dataStore.edit {
                // Same wall-clock-as-UTC convention used by event timestamps and period ranges.
                it[PlaylistTrackingStartDateKey] = java.time.LocalDateTime.now()
                    .toInstant(java.time.ZoneOffset.UTC)
                    .toEpochMilli()
            }
        }
        val locale = Locale.getDefault()
        val languageTag = locale.language

        YouTube.locale = YouTubeLocale(
            gl = settings[ContentCountryKey]?.takeIf { it != SYSTEM_DEFAULT }
                ?: locale.country.takeIf { it in CountryCodeToName }
                ?: "US",
            hl = settings[ContentLanguageKey]?.takeIf { it != SYSTEM_DEFAULT }
                ?: locale.language.takeIf { it in LanguageCodeToName }
                ?: languageTag.takeIf { it in LanguageCodeToName }
                ?: "en"
        )

        if (languageTag == "zh-TW") {
            KuGou.useTraditionalChinese = true
        }

        // Initialize LastFM with API keys from BuildConfig (GitHub Secrets)
        LastFM.initialize(
            apiKey = BuildConfig.LASTFM_API_KEY.takeIf { it.isNotEmpty() } ?: "",
            secret = BuildConfig.LASTFM_SECRET.takeIf { it.isNotEmpty() } ?: ""
        )

        if (settings[ProxyEnabledKey] == true) {
            val username = settings[ProxyUsernameKey].orEmpty()
            val password = settings[ProxyPasswordKey].orEmpty()
            val type = settings[ProxyTypeKey].toEnum(defaultValue = Proxy.Type.HTTP)

            if (username.isNotEmpty() || password.isNotEmpty()) {
                if (type == Proxy.Type.HTTP) {
                    YouTube.proxyAuth = Credentials.basic(username, password)
                } else {
                    Authenticator.setDefault(object : Authenticator() {
                        override fun getPasswordAuthentication(): PasswordAuthentication =
                            PasswordAuthentication(username, password.toCharArray())
                    })
                }
            }
            try {
                settings[ProxyUrlKey]?.let {
                    YouTube.proxy = Proxy(type, it.toInetSocketAddress())
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@App, getString(R.string.failed_to_parse_proxy), Toast.LENGTH_SHORT).show()
                }
                reportException(e)
            }
        }

        YouTube.useLoginForBrowse = settings[UseLoginForBrowse] ?: true
        YouTube.ipVersion = settings[IpVersionKey]?.toEnum(defaultValue = IpVersion.IPV4) ?: IpVersion.IPV4

        // Weekly recap channel, opt-in and silent until the user enables it.
        RecapNotifications.ensureChannel(this@App)
    }

    private fun observeSettingsChanges() {
        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[VisitorDataKey] }
                .distinctUntilChanged()
                .collect { visitorData ->
                    YouTube.visitorData = visitorData?.takeIf { it != "null" }
                        ?: YouTube.visitorData().getOrNull()?.also { newVisitorData ->
                            dataStore.edit { settings ->
                                settings[VisitorDataKey] = newVisitorData
                            }
                        }
                }
        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[DataSyncIdKey] }
                .distinctUntilChanged()
                .collect { dataSyncId ->
                    YouTube.dataSyncId = normalizeDataSyncId(dataSyncId)
                }
        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[InnerTubeCookieKey] }
                .distinctUntilChanged()
                .collect { cookie ->
                    try {
                        YouTube.cookie = cookie
                        playlistMembershipRepository.onAccountChanged(cookie)
                    } catch (e: Exception) {
                        Timber.e(e, "Could not parse cookie. Clearing existing cookie.")
                        forgetAccount(this@App)
                    }
                }
        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[LastFMSessionKey] }
                .distinctUntilChanged()
                .collect { session ->
                    try {
                        LastFM.sessionKey = session
                    } catch (e: Exception) {
                        Timber.e("Error while loading last.fm session key. %s", e.message)
                    }
                }
        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { Triple(it[ContentCountryKey], it[ContentLanguageKey], it[AppLanguageKey]) }
                .distinctUntilChanged()
                .collect { (contentCountry, contentLanguage, appLanguage) ->
                    val systemLocale = Locale.getDefault()
                    val effectiveAppLocale = appLanguage
                        ?.takeUnless { it == SYSTEM_DEFAULT }
                        ?.let { Locale.forLanguageTag(it) }
                        ?: systemLocale

                    YouTube.locale = YouTubeLocale(
                        gl = contentCountry?.takeIf { it != SYSTEM_DEFAULT }
                            ?: effectiveAppLocale.country.takeIf { it in CountryCodeToName }
                            ?: systemLocale.country.takeIf { it in CountryCodeToName }
                            ?: "US",
                        hl = contentLanguage?.takeIf { it != SYSTEM_DEFAULT }
                            ?: effectiveAppLocale.toLanguageTag().takeIf { it in LanguageCodeToName }
                            ?: effectiveAppLocale.language.takeIf { it in LanguageCodeToName }
                            ?: "en"
                    )
                }
        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[IpVersionKey] }
                .distinctUntilChanged()
                .collect { ipVersion ->
                    YouTube.ipVersion = ipVersion?.toEnum(defaultValue = IpVersion.IPV4) ?: IpVersion.IPV4
                }
        }

        // One-time migration: clear stale "seen releases" baseline from the buggy first run
        // so the worker re-snapshots all artists correctly on next launch.
        val migrationPrefs = getSharedPreferences("app_migrations", Context.MODE_PRIVATE)
        val NEW_RELEASE_MIGRATION_V1 = "new_release_seen_reset_v1"
        if (!migrationPrefs.getBoolean(NEW_RELEASE_MIGRATION_V1, false)) {
            NewReleaseCheckWorker.clearSeenReleases(this)
            migrationPrefs.edit().putBoolean(NEW_RELEASE_MIGRATION_V1, true).apply()
        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map {
                    val bookmarkedEnabled = it[NewReleaseNotificationsKey] ?: true
                    val tasteBasedEnabled = it[TasteBasedReleaseNotificationsKey] ?: false
                    bookmarkedEnabled || tasteBasedEnabled
                }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (enabled) {
                        NewReleaseCheckWorker.schedule(this@App)
                    } else {
                        NewReleaseCheckWorker.cancel(this@App)
                    }
                }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val cacheSize = ViviPrefCache.get(MaxImageCacheSizeKey) ?: maxImageCacheSize
        maxImageCacheSize = cacheSize
        imageLoaderCreated = true

        val activityManager = getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)
        val memoryCachePercent = when {
            activityManager?.isLowRamDevice == true || memInfo.totalMem in 1L..4_500_000_000L -> 0.10
            memInfo.totalMem in 1L..6_500_000_000L -> 0.12
            else -> 0.15
        }

        return ImageLoader.Builder(this).apply {
            crossfade(true)
            allowHardware(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            components {
                add(OkHttpNetworkFetcherFactory(callFactory = { SharedNetwork.baseClient }))
                add(OfflineArtworkStringMapper(artworkFileStore))
                add(OfflineArtworkUriMapper(artworkFileStore))
            }
            // Memory cache bounded according to device RAM to reduce LMK pressure
            memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, memoryCachePercent)
                    .build()
            }
            if (cacheSize == 0) {
                diskCachePolicy(CachePolicy.DISABLED)
            } else {
                diskCache(
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("coil"))
                        .maxSizeBytes(cacheSize * 1024 * 1024L)
                        .build()
                )
            }
        }.build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val underPressure =
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        if (underPressure && imageLoaderCreated) {
            runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
        }
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
        ) {
            CanvasArtworkPlaybackCache.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (imageLoaderCreated) {
            runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
        }
        CanvasArtworkPlaybackCache.clear()
    }

    companion object {
        lateinit var context: Context
            private set

        suspend fun forgetAccount(context: Context) {
            Timber.d("forgetAccount: Starting logout process")

            // Clear DataStore preferences
            Timber.d("forgetAccount: Clearing DataStore preferences")
            context.dataStore.edit { settings ->
                settings.remove(InnerTubeCookieKey)
                settings.remove(VisitorDataKey)
                settings.remove(DataSyncIdKey)
                settings.remove(AccountNameKey)
                settings.remove(AccountEmailKey)
                settings.remove(AccountChannelHandleKey)
            }
            Timber.d("forgetAccount: DataStore preferences cleared")

            // Immediately clear YouTube object's auth state
            Timber.d("forgetAccount: Clearing YouTube object auth state")
            Timber.d("forgetAccount: Before - cookie=${YouTube.cookie?.take(50)}, visitorData=${YouTube.visitorData?.take(20)}, dataSyncId=${YouTube.dataSyncId?.take(20)}")
            YouTube.cookie = null
            YouTube.visitorData = null
            YouTube.dataSyncId = null
            Timber.d("forgetAccount: After - cookie=${YouTube.cookie}, visitorData=${YouTube.visitorData}, dataSyncId=${YouTube.dataSyncId}")

            // Clear WebView cookies to prevent auto-relogin
            Timber.d("forgetAccount: Clearing WebView CookieManager")
            withContext(Dispatchers.Main) {
                android.webkit.CookieManager.getInstance().apply {
                    removeAllCookies { removed ->
                        Timber.d("forgetAccount: CookieManager.removeAllCookies callback: removed=$removed")
                    }
                    flush()
                }
            }
            Timber.d("forgetAccount: Logout process complete")
        }
    }
}
