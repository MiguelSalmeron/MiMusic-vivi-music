/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.annotation.ExperimentalCoilApi
import coil3.imageLoader
import com.music.vivi.LocalPlayerAwareWindowInsets
import com.music.vivi.LocalPlayerConnection
import com.music.vivi.R
import com.music.vivi.constants.MaxImageCacheSizeKey
import com.music.vivi.constants.MaxSongCacheSizeKey
import com.music.vivi.constants.OfflineArtworkEnabledKey
import com.music.vivi.constants.OfflineArtworkMaxSizeKey
import com.music.vivi.constants.OfflineArtworkWifiOnlyKey
import com.music.vivi.artwork.ArtworkRepositories
import com.music.vivi.artwork.ArtworkWorkScheduler
import com.music.vivi.db.daos.ArtworkStorageStats
import com.music.vivi.extensions.tryOrNull
import com.music.vivi.playback.SongRepairScheduler
import com.music.vivi.ui.component.ActionPromptDialog
import com.music.vivi.ui.component.IconButton
import com.music.vivi.ui.component.Material3SettingsGroup
import com.music.vivi.ui.component.Material3SettingsItem
import com.music.vivi.ui.utils.backToMain
import com.music.vivi.ui.utils.formatFileSize
import com.music.vivi.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalCoilApi::class, ExperimentalMaterial3Api::class)
@Composable
fun StorageSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val imageDiskCache = context.imageLoader.diskCache
    val playerCache = LocalPlayerConnection.current?.service?.playerCache
    val downloadCache = LocalPlayerConnection.current?.service?.downloadCache
    val artworkRepository = remember(context) { ArtworkRepositories.get(context) }

    val coroutineScope = rememberCoroutineScope()
    val songCacheString = stringResource(R.string.song_cache).lowercase()
    val imageCacheString = stringResource(R.string.image_cache).lowercase()
    val (maxImageCacheSize, onMaxImageCacheSizeChange) = rememberPreference(
        key = MaxImageCacheSizeKey,
        defaultValue = 512
    )
    val (maxSongCacheSize, onMaxSongCacheSizeChange) = rememberPreference(
        key = MaxSongCacheSizeKey,
        defaultValue = 1024
    )
    val (offlineArtworkEnabled, onOfflineArtworkEnabledChange) = rememberPreference(
        key = OfflineArtworkEnabledKey,
        defaultValue = true,
    )
    val (offlineArtworkWifiOnly, onOfflineArtworkWifiOnlyChange) = rememberPreference(
        key = OfflineArtworkWifiOnlyKey,
        defaultValue = true,
    )
    val (offlineArtworkMaxSize, onOfflineArtworkMaxSizeChange) = rememberPreference(
        key = OfflineArtworkMaxSizeKey,
        defaultValue = 256,
    )
    val artworkStats by artworkRepository.observeStorageStats().collectAsStateWithLifecycle(
        initialValue = ArtworkStorageStats(0, 0, 0, 0),
    )

    var clearDownloads by remember { mutableStateOf(false) }
    var clearCacheDialog by remember { mutableStateOf(false) }
    var clearImageCacheDialog by remember { mutableStateOf(false) }
    var clearOfflineArtworkDialog by remember { mutableStateOf(false) }

    // State for the confirmation dialog
    var showCacheWarningDialog by remember { mutableStateOf(false) }
    var cacheType by remember { mutableStateOf("") }
    var cacheUsage by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var onConfirmAction by remember { mutableStateOf<() -> Unit>({}) }


    var imageCacheSize by remember {
        androidx.compose.runtime.mutableLongStateOf(imageDiskCache?.size ?: 0)
    }
    var playerCacheSize by remember {
        androidx.compose.runtime.mutableLongStateOf(tryOrNull { playerCache?.cacheSpace } ?: 0)
    }
    var downloadCacheSize by remember {
        mutableLongStateOf(tryOrNull { downloadCache?.cacheSpace } ?: 0)
    }
    val imageCacheProgress by animateFloatAsState(
        targetValue = (imageCacheSize.toFloat() / (maxImageCacheSize * 1024 * 1024L)).coerceIn(
            0f,
            1f
        ),
        label = "imageCacheProgress",
    )
    val playerCacheProgress by animateFloatAsState(
        targetValue = (playerCacheSize.toFloat() / (maxSongCacheSize * 1024 * 1024L)).coerceIn(
            0f,
            1f
        ),
        label = "playerCacheProgress",
    )

    LaunchedEffect(maxImageCacheSize) {
        if (maxImageCacheSize == 0) {
            coroutineScope.launch(Dispatchers.IO) {
                imageDiskCache?.clear()
            }
        }
    }
    LaunchedEffect(maxSongCacheSize) {
        if (maxSongCacheSize == 0) {
            coroutineScope.launch(Dispatchers.IO) {
                playerCache?.keys?.forEach { key ->
                    playerCache.removeResource(key)
                }
            }
        }
    }

    fun refreshSizes() {
        coroutineScope.launch {
            val sizes = withContext(Dispatchers.IO) {
                Triple(
                    imageDiskCache?.size ?: 0,
                    tryOrNull { playerCache?.cacheSpace } ?: 0,
                    tryOrNull { downloadCache?.cacheSpace } ?: 0,
                )
            }
            imageCacheSize = sizes.first
            playerCacheSize = sizes.second
            downloadCacheSize = sizes.third
        }
    }

    LaunchedEffect(imageDiskCache, playerCache, downloadCache) { refreshSizes() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshSizes()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (clearDownloads) {
        ActionPromptDialog(
            title = stringResource(R.string.clear_all_downloads),
            onDismiss = { clearDownloads = false },
            onConfirm = {
                coroutineScope.launch(Dispatchers.IO) {
                    downloadCache?.keys?.forEach { key ->
                        downloadCache.removeResource(key)
                    }
                    SongRepairScheduler.cancelAllRepairs(context)
                    withContext(Dispatchers.Main) { refreshSizes() }
                }
                clearDownloads = false
            },
            onCancel = { clearDownloads = false },
            content = {
                Text(text = stringResource(R.string.clear_downloads_dialog))
            }
        )
    }
    if (clearCacheDialog) {
        ActionPromptDialog(
            title = stringResource(R.string.clear_song_cache),
            onDismiss = { clearCacheDialog = false },
            onConfirm = {
                coroutineScope.launch(Dispatchers.IO) {
                    playerCache?.keys?.forEach { key ->
                        playerCache.removeResource(key)
                    }
                    withContext(Dispatchers.Main) { refreshSizes() }
                }
                clearCacheDialog = false
            },
            onCancel = { clearCacheDialog = false },
            content = {
                Text(text = stringResource(R.string.clear_song_cache_dialog))
            }
        )
    }
    if (clearImageCacheDialog) {
        ActionPromptDialog(
            title = stringResource(R.string.clear_image_cache),
            onDismiss = { clearImageCacheDialog = false },
            onConfirm = {
                coroutineScope.launch(Dispatchers.IO) {
                    imageDiskCache?.clear()
                    withContext(Dispatchers.Main) { refreshSizes() }
                }
                clearImageCacheDialog = false
            },
            onCancel = { clearImageCacheDialog = false },
            content = {
                Text(text = stringResource(R.string.clear_image_cache_dialog))
            }
        )
    }
    if (clearOfflineArtworkDialog) {
        ActionPromptDialog(
            title = stringResource(R.string.clear_offline_artwork),
            onDismiss = { clearOfflineArtworkDialog = false },
            onConfirm = {
                coroutineScope.launch {
                    onOfflineArtworkEnabledChange(false)
                    ArtworkWorkScheduler.disable(context)
                    artworkRepository.clearRemoteArtwork()
                }
                clearOfflineArtworkDialog = false
            },
            onCancel = { clearOfflineArtworkDialog = false },
            content = { Text(stringResource(R.string.clear_offline_artwork_dialog)) },
        )
    }

    // Confirmation Dialog
    if (showCacheWarningDialog) {
        AlertDialog(
            onDismissRequest = { showCacheWarningDialog = false },
            title = { Text(stringResource(R.string.cache_size_warning_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.cache_size_warning_message,
                        formatFileSize(cacheUsage),
                        cacheType
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onConfirmAction()
                        showCacheWarningDialog = false
                    }
                ) {
                    Text(
                        stringResource(R.string.cache_size_warning_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showCacheWarningDialog = false }) {
                    Text(stringResource(id = android.R.string.cancel))
                }
            }
        )
    }

    Column(
        Modifier
            .windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Spacer(
            Modifier.windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current.only(
                    WindowInsetsSides.Top
                )
            )
        )
        Material3SettingsGroup(
            title = stringResource(R.string.storage),
            items = listOf(
                Material3SettingsItem(
                    icon = painterResource(R.drawable.storage),
                    title = { Text(stringResource(R.string.downloaded_songs)) },
                    description = {
                        Text(text = formatFileSize(downloadCacheSize))
                    },
                    isExpressive = true
                ),
                Material3SettingsItem(
                    icon = painterResource(R.drawable.clear_all),
                    title = { Text(stringResource(R.string.clear_all_downloads)) },
                    onClick = {
                        clearDownloads = true
                    },
                    isExpressive = true
                )
            )
        )

        Material3SettingsGroup(
            title = stringResource(R.string.song_cache),
            items = listOf(
                Material3SettingsItem(
                    icon = painterResource(R.drawable.cached),
                    title = { Text(stringResource(R.string.max_song_cache_size)) },
                    description = {
                        val songCacheValues =
                            remember { listOf(0, 128, 256, 512, 1024, 2048, 4096, 8192, -1) }
                        Column {
                            Text(
                                text = when (maxSongCacheSize) {
                                    0 -> stringResource(R.string.disable)
                                    -1 -> stringResource(R.string.unlimited)
                                    else -> formatFileSize(maxSongCacheSize * 1024 * 1024L)
                                }
                            )
                            Slider(
                                value = songCacheValues.indexOf(maxSongCacheSize).toFloat(),
                                onValueChange = {
                                    val newValue = songCacheValues[it.roundToInt()]
                                    val newLimitInBytes = if (newValue == -1) {
                                        Long.MAX_VALUE
                                    } else {
                                        newValue * 1024 * 1024L
                                    }

                                    if (newLimitInBytes < playerCacheSize) {
                                        cacheUsage = playerCacheSize
                                        cacheType = songCacheString
                                        onConfirmAction = { onMaxSongCacheSizeChange(newValue) }
                                        showCacheWarningDialog = true
                                    } else {
                                        onMaxSongCacheSizeChange(newValue)
                                    }
                                },
                                steps = songCacheValues.size - 2,
                                valueRange = 0f..(songCacheValues.size - 1).toFloat()
                            )
                            LinearProgressIndicator(
                                progress = { playerCacheProgress },
                                modifier = Modifier.fillMaxWidth(),
                                strokeCap = StrokeCap.Round
                            )
                            Spacer(modifier = Modifier.padding(2.dp))
                            Text(
                                text = if (maxSongCacheSize == -1) {
                                    formatFileSize(playerCacheSize)
                                } else {
                                    "${formatFileSize(playerCacheSize)} / ${
                                        formatFileSize(
                                            maxSongCacheSize * 1024 * 1024L
                                        )
                                    }"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                             )
                        }
                    },
                    isExpressive = true,
                    descriptionBelow = true
                ),
                Material3SettingsItem(
                    icon = painterResource(R.drawable.clear_all),
                    title = { Text(stringResource(R.string.clear_song_cache)) },
                    onClick = {
                        clearCacheDialog = true
                    },
                    isExpressive = true
                )
            )
        )

        Material3SettingsGroup(
            title = stringResource(R.string.offline_artwork),
            items = listOf(
                Material3SettingsItem(
                    icon = painterResource(R.drawable.image),
                    title = { Text(stringResource(R.string.offline_artwork_automatic)) },
                    description = { Text(stringResource(R.string.offline_artwork_automatic_description)) },
                    trailingContent = {
                        Switch(
                            checked = offlineArtworkEnabled,
                            onCheckedChange = { enabled ->
                                onOfflineArtworkEnabledChange(enabled)
                                if (enabled) ArtworkWorkScheduler.enable(context)
                                else ArtworkWorkScheduler.disable(context)
                            },
                        )
                    },
                    onClick = {
                        val enabled = !offlineArtworkEnabled
                        onOfflineArtworkEnabledChange(enabled)
                        if (enabled) ArtworkWorkScheduler.enable(context)
                        else ArtworkWorkScheduler.disable(context)
                    },
                    isExpressive = true,
                ),
                Material3SettingsItem(
                    icon = painterResource(R.drawable.wifi_proxy),
                    title = { Text(stringResource(R.string.offline_artwork_wifi_only)) },
                    trailingContent = {
                        Switch(
                            checked = offlineArtworkWifiOnly,
                            onCheckedChange = { wifiOnly ->
                                onOfflineArtworkWifiOnlyChange(wifiOnly)
                                ArtworkWorkScheduler.reschedule(context, wifiOnly)
                            },
                            enabled = offlineArtworkEnabled,
                        )
                    },
                    enabled = offlineArtworkEnabled,
                    onClick = {
                        val wifiOnly = !offlineArtworkWifiOnly
                        onOfflineArtworkWifiOnlyChange(wifiOnly)
                        ArtworkWorkScheduler.reschedule(context, wifiOnly)
                    },
                    isExpressive = true,
                ),
                Material3SettingsItem(
                    icon = painterResource(R.drawable.storage),
                    title = { Text(stringResource(R.string.offline_artwork_limit)) },
                    description = {
                        val values = remember { listOf(64, 128, 256, 512, 1024) }
                        Column {
                            Text(formatFileSize(offlineArtworkMaxSize * 1024 * 1024L))
                            Slider(
                                value = values.indexOf(offlineArtworkMaxSize).coerceAtLeast(0).toFloat(),
                                onValueChange = {
                                    val newValue = values[it.roundToInt()]
                                    val oldValue = offlineArtworkMaxSize
                                    onOfflineArtworkMaxSizeChange(newValue)
                                    coroutineScope.launch {
                                        artworkRepository.enforceQuota(newValue)
                                        if (newValue > oldValue) {
                                            artworkRepository.requeueEvicted()
                                            ArtworkWorkScheduler.enqueueDownload(context)
                                        }
                                    }
                                },
                                steps = values.size - 2,
                                valueRange = 0f..(values.size - 1).toFloat(),
                            )
                            LinearProgressIndicator(
                                progress = {
                                    (artworkStats.remoteBytes.toFloat() /
                                        (offlineArtworkMaxSize * 1024 * 1024L)).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                strokeCap = StrokeCap.Round,
                            )
                            Text(
                                "${formatFileSize(artworkStats.remoteBytes)} / ${formatFileSize(offlineArtworkMaxSize * 1024 * 1024L)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (artworkStats.userBytes > 0) {
                                Text(
                                    stringResource(
                                        R.string.offline_artwork_custom_usage,
                                        formatFileSize(artworkStats.userBytes),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    },
                    isExpressive = true,
                    descriptionBelow = true,
                ),
                Material3SettingsItem(
                    icon = painterResource(R.drawable.download),
                    title = { Text(stringResource(R.string.offline_artwork_download_now)) },
                    description = {
                        Text(
                            stringResource(
                                R.string.offline_artwork_status,
                                artworkStats.readyCount,
                                artworkStats.pendingCount,
                            ),
                        )
                    },
                    enabled = offlineArtworkEnabled,
                    onClick = {
                        coroutineScope.launch {
                            artworkRepository.requeueEvicted()
                            ArtworkWorkScheduler.enable(context)
                            ArtworkWorkScheduler.enqueueDownload(context)
                        }
                    },
                    isExpressive = true,
                ),
                Material3SettingsItem(
                    icon = painterResource(R.drawable.clear_all),
                    title = { Text(stringResource(R.string.clear_offline_artwork)) },
                    onClick = { clearOfflineArtworkDialog = true },
                    isExpressive = true,
                ),
            ),
        )

        Material3SettingsGroup(
            title = stringResource(R.string.image_cache),
            items = listOf(
                Material3SettingsItem(
                    icon = painterResource(R.drawable.manage_search),
                    title = { Text(stringResource(R.string.max_image_cache_size)) },
                    description = {
                        val imageCacheValues =
                            remember { listOf(0, 128, 256, 512, 1024, 2048, 4096, 8192) }
                        Column {
                            Text(
                                text = when (maxImageCacheSize) {
                                    0 -> stringResource(R.string.disable)
                                    else -> formatFileSize(maxImageCacheSize * 1024 * 1024L)
                                }
                            )
                            Slider(
                                value = imageCacheValues.indexOf(maxImageCacheSize).toFloat(),
                                onValueChange = {
                                    val newValue = imageCacheValues[it.roundToInt()]
                                    val newLimitInBytes = newValue * 1024 * 1024L

                                    if (newLimitInBytes < imageCacheSize) {
                                        cacheUsage = imageCacheSize
                                        cacheType = imageCacheString
                                        onConfirmAction = { onMaxImageCacheSizeChange(newValue) }
                                        showCacheWarningDialog = true
                                    } else {
                                        onMaxImageCacheSizeChange(newValue)
                                    }
                                },
                                steps = imageCacheValues.size - 2,
                                valueRange = 0f..(imageCacheValues.size - 1).toFloat()
                            )
                            LinearProgressIndicator(
                                progress = { imageCacheProgress },
                                modifier = Modifier.fillMaxWidth(),
                                strokeCap = StrokeCap.Round
                            )
                            Spacer(modifier = Modifier.padding(2.dp))
                            Text(
                                text = "${formatFileSize(imageCacheSize)} / ${
                                    formatFileSize(
                                        maxImageCacheSize * 1024 * 1024L
                                    )
                                }",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    },
                    isExpressive = true,
                    descriptionBelow = true
                ),
                Material3SettingsItem(
                    icon = painterResource(R.drawable.clear_all),
                    title = { Text(stringResource(R.string.clear_image_cache)) },
                    onClick = {
                        clearImageCacheDialog = true
                    },
                    isExpressive = true
                )
            )
        )
        Spacer(Modifier.padding(bottom = 30.dp))
    }

    TopAppBar(
        title = { Text(stringResource(R.string.storage)) },
        navigationIcon = {
            IconButton(
                onClick = navController::navigateUp,
                onLongClick = navController::backToMain,
            ) {
                Icon(
                    painterResource(R.drawable.arrow_back),
                    contentDescription = null,
                )
            }
        }
    )
}
