/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.settings.integrations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton as M3IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.music.vivi.LocalPlayerAwareWindowInsets
import com.music.vivi.R
import com.music.vivi.constants.CloudRecapsKey
import com.music.vivi.constants.DEFAULT_MIMUSIC_PRESENCE_BANNER
import com.music.vivi.constants.MimusicPresenceBannerKey
import com.music.vivi.mimusic.MimusicCloud
import com.music.vivi.mimusic.MimusicListenBackfill
import com.music.vivi.mimusic.MimusicSync
import com.music.vivi.ui.component.IconButton
import com.music.vivi.ui.component.SwitchPreference
import com.music.vivi.ui.utils.backToMain
import com.music.vivi.utils.rememberPreference
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MimusicSyncSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val cloud = remember { MimusicSync.cloud(context) }

    var supabaseUrl by remember { mutableStateOf(cloud.config()?.supabaseUrl.orEmpty()) }
    var anonKey by remember { mutableStateOf(cloud.config()?.anonKey.orEmpty()) }
    var googleClientId by remember { mutableStateOf(cloud.config()?.googleClientId.orEmpty()) }
    var idTokenInput by remember { mutableStateOf("") }
    var showAnon by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var signedIn by remember { mutableStateOf(cloud.signedIn()) }
    var userLabel by remember {
        mutableStateOf(cloud.tokens()?.userId.orEmpty())
    }
    val (showPresence, onShowPresenceChange) =
        rememberPreference(MimusicPresenceBannerKey, DEFAULT_MIMUSIC_PRESENCE_BANNER)
    val (cloudRecaps, onCloudRecapsChange) = rememberPreference(CloudRecapsKey, false)
    val backfill by MimusicListenBackfill.progress.collectAsState()

    fun refreshSessionState() {
        signedIn = cloud.signedIn()
        userLabel = cloud.tokens()?.userId.orEmpty()
    }

    Column(
        Modifier
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.mimusic_sync_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text(
            text = if (signedIn) {
                stringResource(R.string.mimusic_sync_connected, userLabel.ifEmpty { "…" })
            } else {
                stringResource(R.string.mimusic_sync_signed_out)
            },
            style = MaterialTheme.typography.titleSmall,
        )

        SwitchPreference(
            title = { Text(stringResource(R.string.mimusic_presence_banner)) },
            description = stringResource(R.string.mimusic_presence_banner_desc),
            checked = showPresence,
            onCheckedChange = onShowPresenceChange,
        )

        OutlinedTextField(
            value = supabaseUrl,
            onValueChange = { supabaseUrl = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.mimusic_sync_url)) },
            placeholder = { Text("https://xxxx.supabase.co") },
        )
        OutlinedTextField(
            value = anonKey,
            onValueChange = { anonKey = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.mimusic_sync_anon)) },
            visualTransformation = if (showAnon) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                M3IconButton(onClick = { showAnon = !showAnon }) {
                    Icon(
                        painterResource(if (showAnon) R.drawable.lock_open else R.drawable.lock),
                        contentDescription = null,
                    )
                }
            },
        )
        OutlinedTextField(
            value = googleClientId,
            onValueChange = { googleClientId = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.mimusic_sync_google_client)) },
            placeholder = { Text(stringResource(R.string.mimusic_sync_google_client_hint)) },
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    cloud.saveConfig(supabaseUrl, anonKey, googleClientId)
                    message = context.getString(R.string.mimusic_sync_saved)
                    refreshSessionState()
                },
                enabled = !busy && supabaseUrl.isNotBlank() && anonKey.isNotBlank(),
            ) {
                Text(stringResource(R.string.mimusic_sync_save))
            }
            OutlinedButton(
                onClick = {
                    val url = MimusicCloud.googleIdTokenAuthUrl(
                        supabaseUrl = supabaseUrl.trim().trimEnd('/'),
                        googleClientId = googleClientId.trim(),
                    )
                    if (url == null) {
                        message = context.getString(R.string.mimusic_sync_need_config_for_login)
                    } else {
                        runCatching { uriHandler.openUri(url) }
                            .onFailure { message = it.message }
                    }
                },
                enabled = !busy,
            ) {
                Text(stringResource(R.string.mimusic_sync_open_google))
            }
        }

        if (!signedIn) {
            OutlinedTextField(
                value = idTokenInput,
                onValueChange = { idTokenInput = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                label = { Text(stringResource(R.string.mimusic_sync_id_token)) },
                placeholder = { Text(stringResource(R.string.mimusic_sync_id_token_hint)) },
            )
            Button(
                onClick = {
                    if (busy) return@Button
                    busy = true
                    message = null
                    scope.launch {
                        cloud.saveConfig(supabaseUrl, anonKey, googleClientId)
                        val token = MimusicCloud.extractIdToken(idTokenInput)
                        val result = cloud.completeGoogleIdToken(token)
                        busy = false
                        result.fold(
                            onSuccess = {
                                idTokenInput = ""
                                refreshSessionState()
                                MimusicSync.onSignedIn(context)
                                message = context.getString(R.string.mimusic_sync_sign_in_ok)
                            },
                            onFailure = { e ->
                                message = e.message ?: e.toString()
                            },
                        )
                    }
                },
                enabled = !busy && idTokenInput.isNotBlank() && supabaseUrl.isNotBlank() && anonKey.isNotBlank(),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                }
                Text(stringResource(R.string.mimusic_sync_sign_in))
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        MimusicSync.signOut(context)
                        refreshSessionState()
                        message = context.getString(R.string.mimusic_sync_signed_out)
                    },
                ) {
                    Text(stringResource(R.string.mimusic_sync_sign_out))
                }
                OutlinedButton(
                    onClick = {
                        MimusicSync.flush(context)
                        message = context.getString(R.string.mimusic_sync_flush_started)
                    },
                ) {
                    Text(stringResource(R.string.mimusic_sync_flush))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = stringResource(R.string.mimusic_cloud_recaps),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = stringResource(R.string.mimusic_cloud_recaps_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = cloudRecaps,
                onCheckedChange = { enabled ->
                    onCloudRecapsChange(enabled)
                    MimusicSync.invalidateRecapCaches()
                },
            )
        }

        if (signedIn) {
            OutlinedButton(
                onClick = {
                    if (backfill.running) {
                        MimusicListenBackfill.stop()
                    } else {
                        MimusicListenBackfill.start(context)
                    }
                },
                enabled = cloudRecaps,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (backfill.running) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                }
                Text(
                    if (backfill.running) {
                        stringResource(R.string.mimusic_backfill_progress, backfill.uploadedInRun)
                    } else {
                        stringResource(R.string.mimusic_backfill_history)
                    },
                )
            }
            when {
                backfill.done -> Text(
                    text = stringResource(R.string.mimusic_backfill_done),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                backfill.message != null && !backfill.running -> Text(
                    text = backfill.message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        message?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(48.dp))
    }

    TopAppBar(
        title = { Text(stringResource(R.string.mimusic_sync)) },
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
