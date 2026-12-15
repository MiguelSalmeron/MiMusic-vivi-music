package com.music.vivi.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.music.vivi.BuildConfig
import com.music.vivi.LocalPlayerAwareWindowInsets
import com.music.vivi.R
import com.music.vivi.constants.EnableNotificationsKey
import com.music.vivi.mimusic.update.BetaRelease
import com.music.vivi.mimusic.update.BetaUpdateChecker
import com.music.vivi.mimusic.update.BetaUpdateInstaller
import com.music.vivi.ui.component.IconButton
import com.music.vivi.ui.component.Material3SettingsGroup
import com.music.vivi.ui.component.Material3SettingsItem
import com.music.vivi.ui.utils.backToMain
import com.music.vivi.utils.rememberPreference
import com.music.vivi.vivimusic.component.UpdateInfoDialog
import com.music.vivi.vivimusic.updater.clearDownloadedApks
import com.music.vivi.vivimusic.updater.getDownloadedApkCount
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apkCount by remember { mutableStateOf(getDownloadedApkCount(context)) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var pendingRelease by remember { mutableStateOf<BetaRelease?>(null) }
    var installing by remember { mutableStateOf(false) }

    var hasSystemPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            },
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasSystemPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
                } else {
                    true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val (notificationsEnabled, _) = rememberPreference(EnableNotificationsKey, defaultValue = true)
    val isNotificationsActive = hasSystemPermission && notificationsEnabled

    val shaShort = BuildConfig.GIT_SHA.take(7)
    val dateFmt = remember {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())
    }

    fun runManualCheck() {
        if (checking) return
        checking = true
        statusText = context.getString(R.string.mimusic_update_checking)
        pendingRelease = null
        scope.launch {
            val result = BetaUpdateChecker.check(context, automatic = false, notify = false)
            checking = false
            result.fold(
                onSuccess = { checked ->
                    val r = checked?.release
                    if (r == null) {
                        statusText = context.getString(R.string.mimusic_update_error)
                        return@fold
                    }
                    if (checked.available) {
                        pendingRelease = r
                        val whenText = if (r.publishedAtMs > 0) {
                            dateFmt.format(Instant.ofEpochMilli(r.publishedAtMs))
                        } else {
                            r.publishedAtIso
                        }
                        statusText = context.getString(
                            R.string.mimusic_update_found,
                            r.commitSha.take(7),
                            whenText,
                        )
                    } else {
                        pendingRelease = null
                        statusText = context.getString(R.string.mimusic_update_uptodate)
                    }
                },
                onFailure = {
                    statusText = context.getString(R.string.mimusic_update_error)
                },
            )
        }
    }

    fun runInstall(release: BetaRelease) {
        val asset = release.apk ?: run {
            Toast.makeText(context, R.string.mimusic_update_error, Toast.LENGTH_SHORT).show()
            return
        }
        if (!BetaUpdateInstaller.canInstallPackages(context)) {
            Toast.makeText(context, R.string.mimusic_allow_unknown_apps, Toast.LENGTH_LONG).show()
            BetaUpdateInstaller.openUnknownSourcesSettings(context)
            return
        }
        installing = true
        statusText = context.getString(R.string.mimusic_update_downloading)
        scope.launch {
            val outcome = BetaUpdateInstaller.downloadAndInstall(context, asset)
            installing = false
            outcome.fold(
                onSuccess = { /* installer UI takes over */ },
                onFailure = { e ->
                    val msg = if (e.message?.contains("digest", ignoreCase = true) == true) {
                        context.getString(R.string.mimusic_update_digest_mismatch)
                    } else {
                        context.getString(R.string.mimusic_update_error)
                    }
                    statusText = msg
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                },
            )
        }
    }

    if (showInfoDialog) {
        UpdateInfoDialog(onDismiss = { showInfoDialog = false })
    }

    Column(
        Modifier
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Material3SettingsGroup(
            title = stringResource(R.string.app_updates_title),
            items = buildList {
                add(
                    Material3SettingsItem(
                        icon = painterResource(R.drawable.network_update),
                        title = { Text(stringResource(R.string.mimusic_check_for_update)) },
                        description = {
                            Text(
                                statusText
                                    ?: stringResource(
                                        R.string.mimusic_check_for_update_desc,
                                        BuildConfig.VERSION_NAME,
                                        shaShort,
                                    ),
                            )
                        },
                        onClick = { if (!checking && !installing) runManualCheck() },
                        isExpressive = true,
                        descriptionBelow = true,
                    ),
                )
                val release = pendingRelease
                if (release != null) {
                    add(
                        Material3SettingsItem(
                            icon = painterResource(R.drawable.update),
                            title = { Text(stringResource(R.string.mimusic_download_install)) },
                            description = {
                                Text(
                                    stringResource(
                                        R.string.mimusic_update_found,
                                        release.commitSha.take(7),
                                        if (release.publishedAtMs > 0) {
                                            dateFmt.format(Instant.ofEpochMilli(release.publishedAtMs))
                                        } else {
                                            release.publishedAtIso
                                        },
                                    ),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = { if (!installing) runInstall(release) },
                            isExpressive = true,
                            descriptionBelow = true,
                        ),
                    )
                }
                add(
                    Material3SettingsItem(
                        icon = painterResource(R.drawable.info),
                        title = { Text(stringResource(R.string.app_version)) },
                        description = {
                            Text("${BuildConfig.VERSION_NAME} · $shaShort")
                        },
                        isExpressive = true,
                    ),
                )
                add(
                    Material3SettingsItem(
                        icon = painterResource(R.drawable.stockpot_flavour),
                        title = { Text(stringResource(R.string.flavour)) },
                        description = {
                            val variant = if (BuildConfig.CAST_AVAILABLE) "GMS" else "FOSS"
                            Text(variant)
                        },
                        isExpressive = true,
                    ),
                )
                add(
                    Material3SettingsItem(
                        icon = painterResource(R.drawable.notification),
                        title = { Text(stringResource(R.string.notification_settings)) },
                        description = {
                            val status = if (isNotificationsActive) {
                                stringResource(R.string.enabled)
                            } else {
                                stringResource(R.string.disabled)
                            }
                            Text(status)
                        },
                        onClick = {
                            navController.navigate("settings/update/notification_permission")
                        },
                        isExpressive = true,
                    ),
                )
                add(
                    Material3SettingsItem(
                        icon = painterResource(R.drawable.delete),
                        title = { Text(stringResource(R.string.clear_downloaded_updates)) },
                        description = if (apkCount > 0) {
                            {
                                Text(
                                    text = pluralStringResource(R.plurals.n_apk_found, apkCount, apkCount),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        } else {
                            null
                        },
                        trailingContent = {
                            IconButton(
                                onClick = { showInfoDialog = true },
                                onLongClick = {},
                            ) {
                                Icon(
                                    painterResource(R.drawable.info),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        onClick = {
                            if (apkCount > 0) {
                                if (clearDownloadedApks(context)) {
                                    apkCount = 0
                                    Toast.makeText(context, "Deleted successfully", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Failed to delete some files", Toast.LENGTH_SHORT).show()
                                    apkCount = getDownloadedApkCount(context)
                                }
                            }
                        },
                        isExpressive = true,
                        descriptionBelow = true,
                    ),
                )
            },
        )

        Spacer(modifier = Modifier.height(16.dp))

        Material3SettingsGroup(
            title = stringResource(R.string.changelog),
            items = listOf(
                Material3SettingsItem(
                    icon = painterResource(R.drawable.history),
                    title = { Text(stringResource(R.string.changelog)) },
                    description = { Text(stringResource(R.string.view_version_history)) },
                    onClick = { navController.navigate("settings/changelog") },
                    isExpressive = true,
                    descriptionBelow = true,
                ),
                Material3SettingsItem(
                    icon = painterResource(R.drawable.commit),
                    title = { Text(stringResource(R.string.commits)) },
                    description = { Text(stringResource(R.string.view_commit_history)) },
                    onClick = { navController.navigate("settings/commits") },
                    isExpressive = true,
                    descriptionBelow = true,
                ),
            ),
        )

        Spacer(modifier = Modifier.height(16.dp))
    }

    TopAppBar(
        title = { Text(stringResource(R.string.update_settings_title)) },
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
        },
        scrollBehavior = scrollBehavior,
    )
}
