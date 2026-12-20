package com.slowcore.nativo.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.export.ExportStatus
import com.slowcore.nativo.export.Exports
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState

/** N5.3d: a terceira parte do Estúdio: comparar e volume, exportar a música e os presets em arquivo. */
@Composable
internal fun ExportTab(state: PlayerUiState, connection: PlayerConnection, library: MusicLibrary) =
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ComparePanel(state, connection)
        ExportPanel(state, connection)
        PresetFilePanel(state, connection, library)
    }

@Composable
private fun PanelTitle(text: String) =
    Text(text, color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })

@Composable
private fun ComparePanel(state: PlayerUiState, connection: PlayerConnection) = Panel {
    PanelTitle("Comparar e volume")
    SmallButton(
        if (state.comparing) "Ouvindo: original" else "Ouvindo: com efeito",
        on = state.comparing,
        color = StudioColors.Amber,
        icon = R.drawable.ic_compare,
        enabled = state.canCompare,
        spoken = if (state.comparing) "Ouvindo a música original. Voltar ao efeito" else "Ouvindo com efeito. Ouvir a música original",
    ) { connection.setComparing(!state.comparing) }
    Hint(
        when {
            state.comparing -> "Sem o efeito e sem o “Mesmo volume”. Escolher um efeito também volta."
            state.canCompare -> "Toque para ouvir a música original, do mesmo ponto."
            !state.hasQueue -> "Toque uma música para comparar."
            else -> "Escolha um efeito para comparar com o original."
        },
    )
    SwitchRow("Mesmo volume", state.sameVolumeStatus, state.sameVolume) { connection.setSameVolume(it) }
}

/** N4.10c: exportar a música atual com o efeito escolhido, com andamento, cancelar e o resultado. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportPanel(state: PlayerUiState, connection: PlayerConnection) = Panel {
    val context = LocalContext.current
    val status = Exports.status
    val export = rememberAskNotifications {
        Exports.clear()
        connection.export()
    }
    PanelTitle("Exportar a música")
    if (status is ExportStatus.Running) {
        SongName(status.title)
        val bar = Modifier.fillMaxWidth()
        if (status.analyzing) {
            Hint("Analisando a música…")
            LinearProgressIndicator(bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
        } else {
            Hint("Gerando o arquivo: ${status.percent}%")
            LinearProgressIndicator({ status.percent / 100f }, bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
        }
        Hint("Pode sair desta tela ou do app: continua sozinho.")
        SmallButton("Cancelar", spoken = "Cancelar a exportação") { Exports.cancel(context) }
        return@Panel
    }
    if (status is ExportStatus.Done) Result("“${status.title}” salva em ${status.folder}: ${status.fileName}", ok = true)
    if (status is ExportStatus.Failed) Result("“${status.title}”: ${status.message}", ok = false)
    if (state.hasQueue) {
        SongName(state.title)
        Hint("Efeito: ${state.speedLabel}. ${state.exportEstimate}")
    } else {
        Hint("Toque uma música para exportar com o efeito.")
    }
    SmallButton("Exportar em WAV", on = state.hasQueue, icon = R.drawable.ic_export, enabled = state.hasQueue, spoken = "Exportar esta música com o efeito, em WAV", onClick = export)
}

@Composable
private fun SongName(title: String) = Text(title, color = StudioColors.Text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)

@Composable
private fun Result(text: String, ok: Boolean) =
    Text(text, color = if (ok) StudioColors.Cyan else StudioColors.Amber, fontSize = 14.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })

/** Os presets salvos num arquivo, o mesmo da extensão e do app antigo (`PresetJsonTools.tsx`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetFilePanel(state: PlayerUiState, connection: PlayerConnection, library: MusicLibrary) = Panel {
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val show = { text: String, ok: Boolean -> result = text to ok }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            library.openPresetFile(uri) { text, ok ->
                show(text, ok)
                // o que está tocando veio diferente no arquivo: toca a versão nova, com a mesma mistura
                val now = connection.state.effect
                library.presets.firstOrNull { it.id == now.saved?.id && it != now.saved }
                    ?.let { connection.setEffect(now.withSaved(it, keepAmbiences = true)) }
            }
        }
    }
    PanelTitle("Seus presets em arquivo")
    // o aviso entra no lugar da explicação: embaixo dos botões ele ficava escondido atrás do tocador
    val notice = result
    when {
        notice != null -> Result(notice.first, notice.second)
        library.presets.isEmpty() -> Hint("Você ainda não salvou nenhum preset. Dá para abrir um arquivo da extensão do navegador.")
        else -> Hint("Para guardar uma cópia ou levar para a extensão do navegador, e o contrário.")
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Salvar arquivo", icon = R.drawable.ic_download, enabled = library.presets.isNotEmpty(), spoken = "Salvar seus presets num arquivo") { library.savePresetFile(show) }
        SmallButton("Abrir arquivo", icon = R.drawable.ic_folder, spoken = "Abrir um arquivo de presets") { picker.launch(JSON_TYPES) }
    }
}

/** Nem todo app de arquivos reconhece o JSON: alguns dizem "texto" ou "dados". */
private val JSON_TYPES = arrayOf("application/json", "text/*", "application/octet-stream")
