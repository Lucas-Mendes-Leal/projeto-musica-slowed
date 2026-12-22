package com.slowcore.nativo.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.export.MusicFolder
import com.slowcore.nativo.export.ShareFile
import com.slowcore.nativo.lyrics.LyricsLibrary
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.storage.BackupPreview
import com.slowcore.studio.storage.BackupRestoreMode
import com.slowcore.studio.storage.LocalBackupArchive
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * N5.5d: o backup do app antigo (`BackupPanel.tsx`), no mesmo arquivo `.json` e com o mesmo código (`LocalBackupArchive`):
 * playlists, presets, letras, rádios e histórico, sem as músicas. Um backup de um app abre no outro.
 */
private object BackupDraft {
    /** O arquivo aberto, até juntar, substituir ou cancelar. Fora da tela, para sobreviver a girar o celular. */
    var raw: String? = null
    var preview by mutableStateOf<BackupPreview?>(null)

    fun clear() {
        raw = null
        preview = null
    }
}

private sealed interface BackupNote {
    val text: String

    data class Ok(override val text: String) : BackupNote
    data class Error(override val text: String) : BackupNote
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupSection() = Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by rememberSaveable { mutableStateOf(false) }
    val noteText = rememberSaveable { mutableStateOf<String?>(null) }
    val noteError = rememberSaveable { mutableStateOf(false) }
    val note = BackupNoteState(noteText, noteError)
    var replacing by rememberSaveable { mutableStateOf(false) }
    val preview = BackupDraft.preview

    fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work {
            note.set(null)
            val (raw, checked) = withContext(Dispatchers.IO) { readBackup(context, uri) }
            BackupDraft.raw = raw.takeIf { checked.ok }
            BackupDraft.preview = checked.takeIf { it.ok }
            if (!checked.ok) note.set(BackupNote.Error(checked.error ?: "Arquivo de backup inválido."))
        }
    }

    OldAppCard()
    Hint("Guarda playlists, presets, letras, rádios e o histórico num arquivo .json leve, para levar para outro celular ou para o app antigo. As músicas, senhas e cookies não vão.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Salvar em Downloads", on = true, icon = R.drawable.ic_download, enabled = !busy) {
            work {
                note.set(null)
                val name = PersonalPlaylistManager.buildBackupFileName()
                val saved = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = PersonalPlaylistManager.exportBackupJson(context, null)
                        MusicFolder.saveToDownloads(context, name.removeSuffix(".json"), "json") { out -> out.write(json.toByteArray()); true }
                        json.toByteArray().size
                    }.getOrNull()
                }
                note.set(
                    if (saved != null) BackupNote.Ok("Backup salvo em Downloads: $name (${sizeText(saved)}).")
                    else BackupNote.Error("Não foi possível salvar o backup em Downloads."),
                )
            }
        }
        SmallButton("Compartilhar", icon = R.drawable.ic_share, enabled = !busy) {
            work {
                note.set(null)
                val send = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = PersonalPlaylistManager.exportBackupJson(context, null)
                        ShareFile.prepare(context, PersonalPlaylistManager.buildBackupFileName(), "application/json", "Compartilhar backup do SlowCore") {
                            it.write(json.toByteArray())
                            true
                        }
                    }.getOrNull()
                }
                if (send != null) context.startActivity(send) else note.set(BackupNote.Error("Não foi possível abrir o compartilhamento do backup."))
            }
        }
        SmallButton(if (busy) "Lendo…" else "Abrir um backup", icon = R.drawable.ic_folder, enabled = !busy) {
            runCatching { pick.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                .onFailure { note.set(BackupNote.Error("Não foi possível abrir o seletor de arquivos do aparelho.")) }
        }
    }
    note.value?.let { shown ->
        Text(
            shown.text,
            color = if (shown is BackupNote.Error) Danger else StudioColors.Emerald,
            fontSize = 14.sp,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    if (preview != null) {
        PreviewCard(
            preview,
            busy = busy,
            onMerge = { work { note.set(restore(context, BackupRestoreMode.MERGE)) } },
            onReplace = { replacing = true },
            onCancel = { BackupDraft.clear() },
        )
    }
    if (replacing && preview != null) {
        Sheet("Substituir tudo?", onDismiss = { replacing = false }) {
            Text(
                "Playlists, presets, letras, rádios e histórico daqui saem e ficam os do backup. As músicas baixadas continuam no celular. Não dá para desfazer.",
                color = StudioColors.Text,
                fontSize = 14.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Substituir", on = true, color = Danger, icon = R.drawable.ic_delete) {
                    replacing = false
                    work { note.set(restore(context, BackupRestoreMode.REPLACE)) }
                }
                SmallButton("Cancelar") { replacing = false }
            }
        }
    }
}

/** O aviso embaixo dos botões, guardado em dois valores simples para sobreviver a girar o celular. */
private class BackupNoteState(private val text: androidx.compose.runtime.MutableState<String?>, private val error: androidx.compose.runtime.MutableState<Boolean>) {
    val value: BackupNote? get() = text.value?.let { if (error.value) BackupNote.Error(it) else BackupNote.Ok(it) }

    fun set(next: BackupNote?) {
        text.value = next?.text
        error.value = next is BackupNote.Error
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewCard(preview: BackupPreview, busy: Boolean, onMerge: () -> Unit, onReplace: () -> Unit, onCancel: () -> Unit) = Panel {
    Text("O que tem no backup", color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
    Hint(
        listOfNotNull(
            preview.exportedAtMs.takeIf { it > 0 }?.let { "Feito em " + SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", Locale.forLanguageTag("pt-BR")).format(Date(it)) },
            preview.appVersion.takeIf { it.isNotBlank() }?.let { "versão $it" },
        ).joinToString(" · "),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Count("Playlists", preview.playlistsCount.toString())
        Count("Presets salvos", preview.customPresetsCount.toString())
        Count("Letras guardadas", preview.lyricsCount.toString())
        Count("Rádios guardadas", preview.savedRadiosCount.toString())
        Count("Histórico / mês", "${preview.playHistoryCount} / ${preview.monthlyBucketsCount}")
        Count("Músicas que já estão aqui", "${preview.matchedLocalTracksCount} de ${preview.catalogTracksCount}")
    }
    Hint("As playlists e o histórico só levam as músicas que já estão neste celular. As músicas baixadas continuam intactas nos dois modos.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Juntar com o que tenho", on = true, color = StudioColors.Emerald, icon = R.drawable.ic_check, enabled = !busy, onClick = onMerge)
        SmallButton("Substituir tudo", color = Danger, enabled = !busy, onClick = onReplace)
        SmallButton("Cancelar", enabled = !busy, onClick = onCancel)
    }
}

@Composable
private fun Count(label: String, value: String) = Column(Modifier.widthIn(min = 132.dp).semantics(mergeDescendants = true) {}) {
    Text(label, color = StudioColors.Muted, fontSize = 12.sp)
    Text(value, color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
}

/** Lê no máximo 8 MB (o teto do app antigo) e confere se é mesmo um backup do SlowCore. */
private fun readBackup(context: Context, uri: Uri): Pair<String, BackupPreview> {
    val limit = LocalBackupArchive.MAX_BACKUP_BYTES
    val bytes = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > limit) return "" to BackupPreview(ok = false, error = "O arquivo passa de 8 MB: não parece um backup do SlowCore.")
            }
            out.toByteArray()
        }
    }.getOrNull() ?: return "" to BackupPreview(ok = false, error = "Não foi possível ler o arquivo escolhido.")
    val raw = String(bytes, Charsets.UTF_8)
    return raw to PersonalPlaylistManager.inspectBackupJson(context, raw)
}

private suspend fun restore(context: Context, mode: BackupRestoreMode): BackupNote {
    val raw = BackupDraft.raw ?: return BackupNote.Error("Abra o backup de novo.")
    val result = withContext(Dispatchers.IO) { PersonalPlaylistManager.restoreBackupJson(context, raw, mode) }
    if (!result.ok) return BackupNote.Error(result.error ?: "Não foi possível restaurar o backup.")
    BackupDraft.clear()
    LyricsLibrary.get(context).reloadSettings()
    Toast.makeText(context, "Backup restaurado.", Toast.LENGTH_SHORT).show()
    val what = plural(result.playlistsRestored, "playlist", "playlists") + " e " + plural(result.customPresetsRestored, "preset", "presets")
    return BackupNote.Ok(if (mode == BackupRestoreMode.REPLACE) "Tudo substituído pelo backup ($what)." else "Backup juntado com o que você tinha ($what).")
}

private fun plural(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

private fun sizeText(bytes: Int) = if (bytes < 1024) "$bytes B" else String.format(Locale.forLanguageTag("pt-BR"), "%.1f KB", bytes / 1024.0)
