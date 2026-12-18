package com.music.vivi.ui.screens.settings

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.music.vivi.LocalPlayerConnection
import com.music.vivi.mimusic.MimusicSync
import com.music.vivi.viewmodels.BackupRestoreViewModel

@Composable
fun RestorePreflight(vm: BackupRestoreViewModel) {
    val request by vm.requestedRestore.collectAsState()
    val target = request ?: return
    val context = LocalContext.current
    val connection = LocalPlayerConnection.current
    val uid = MimusicSync.cloud(context).accountId()
    val inventory by remember(uid) { vm.database.listenInventory(uid) }.collectAsState(initial = null)
    val stats = inventory ?: return
    AlertDialog(
        onDismissRequest = { vm.requestedRestore.value = null },
        title = { Text("Reemplazar historial y reiniciar") },
        text = { Text("En riesgo · ${stats.atRisk} escuchas sin confirmar (${"%.2f".format(stats.riskMs / 60000.0)} min), incluidas ${stats.unowned} sin asignar. Pendientes de esta cuenta · ${stats.pending}. Para migrar historial sin asignar, cancelá y abrí MIMUSIC Sync.") },
        confirmButton = {
            TextButton(onClick = {
                vm.confirmRestore(context, target, stats.atRisk, stats.riskMs) { connection?.service?.player?.stop() }
            }) { Text("Reemplazar de todos modos") }
        },
        dismissButton = {
            TextButton(onClick = {
                if (stats.pending > 0) MimusicSync.flush(context) else vm.requestedRestore.value = null
            }) { Text(if (stats.pending > 0) "Sincronizar primero" else "Cancelar") }
        },
    )
}
