package com.slowcore.nativo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.slowcore.nativo.export.ExportStatus
import com.slowcore.nativo.export.Exports
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState

/** O texto do botão: "Exportar" ou o andamento. */
internal fun exportLabel(status: ExportStatus?): String = when (status) {
    is ExportStatus.Running -> if (status.analyzing) "Exportando…" else "Exportando ${status.percent}%"
    else -> "Exportar"
}

/** N4.10c: exportar a música atual com o efeito escolhido, com andamento, cancelar e o resultado. */
@Composable
internal fun ExportDialog(state: PlayerUiState, connection: PlayerConnection, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val status = Exports.status
    // o aviso com o andamento precisa de permissão (Android 13+); sem ela, exporta do mesmo jeito
    val askThenExport = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { connection.export() }
    val export = {
        val needsToAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsToAsk) askThenExport.launch(Manifest.permission.POST_NOTIFICATIONS) else connection.export()
    }
    val close = {
        Exports.clear()
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = StudioColors.Card,
        title = { Text("Exportar para WAV", color = StudioColors.Text) },
        text = {
            Column {
                Text(status?.title ?: state.title, color = StudioColors.Text, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                when (status) {
                    null -> {
                        Text("Efeito: ${state.speedLabel}", color = StudioColors.Text, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(state.exportEstimate, color = StudioColors.Muted, fontSize = 14.sp)
                    }
                    is ExportStatus.Running -> {
                        val bar = Modifier.fillMaxWidth()
                        if (status.analyzing) {
                            Text("Analisando a música…", color = StudioColors.Muted, fontSize = 14.sp)
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
                        } else {
                            Text("Gerando o arquivo: ${status.percent}%", color = StudioColors.Muted, fontSize = 14.sp)
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator({ status.percent / 100f }, bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Pode fechar esta janela ou sair do app: continua sozinho.", color = StudioColors.Muted, fontSize = 13.sp)
                    }
                    is ExportStatus.Done -> Text("Salvo em ${status.folder}:\n${status.fileName}", color = StudioColors.Muted, fontSize = 14.sp)
                    is ExportStatus.Failed -> Text(status.message, color = StudioColors.Muted, fontSize = 14.sp)
                }
            }
        },
        confirmButton = {
            if (status == null) {
                TextButton(onClick = export) { Text("Exportar", color = StudioColors.VioletLight) }
            } else {
                TextButton(onClick = close) { Text("Fechar", color = StudioColors.VioletLight) }
            }
        },
        dismissButton = {
            when (status) {
                null -> TextButton(onClick = close) { Text("Agora não", color = StudioColors.Muted) }
                is ExportStatus.Running -> TextButton(onClick = { Exports.cancel(context) }) { Text("Cancelar", color = StudioColors.Muted) }
                else -> Unit
            }
        },
    )
}
