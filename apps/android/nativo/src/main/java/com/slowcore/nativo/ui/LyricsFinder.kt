package com.slowcore.nativo.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.lyrics.LyricsDraft
import com.slowcore.nativo.lyrics.LyricsFormat
import com.slowcore.nativo.lyrics.LyricsLibrary
import com.slowcore.nativo.lyrics.LyricsSettings
import com.slowcore.nativo.lyrics.LyricsSong
import com.slowcore.studio.playlist.LyricsCandidate
import com.slowcore.studio.playlist.LyricsImport
import com.slowcore.studio.playlist.LyricsOnlineFetcher

/**
 * Procurar a letra na internet (N5.4b): o nome e o artista já vêm limpos, e a pessoa escolhe entre as achadas. Ou abrir um
 * arquivo e escrever (N5.4c), ir ao Letras ou pedir ao PC (N5.4d). [plain] = a letra sem tempo que a música já tem.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricsFinder(library: LyricsLibrary, song: LyricsSong, plain: String?, modifier: Modifier, onOpenFile: () -> Unit, onWrite: () -> Unit) {
    var title by rememberSaveable(song.key) { mutableStateOf(song.searchTitle) }
    var artist by rememberSaveable(song.key) { mutableStateOf(song.searchArtist) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val search = library.search
    val start = {
        if (title.isNotBlank() && !search.running) {
            focus.clearFocus()
            library.find(title.trim(), artist.trim())
        }
    }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(title, "Nome da música", Modifier.fillMaxWidth(), KeyboardType.Text, onDone = start) { title = it }
        Field(artist, "Artista (opcional)", Modifier.fillMaxWidth(), KeyboardType.Text, onDone = start) { artist = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Buscar", on = true, icon = R.drawable.ic_search, enabled = title.isNotBlank() && !search.running, onClick = start)
            SmallButton("Ajustes da busca", on = settings) { settings = !settings }
            SmallButton("Abrir arquivo", icon = R.drawable.ic_folder, spoken = "Abrir um arquivo de letra ou legenda", onClick = onOpenFile)
            SmallButton("Colar ou escrever", icon = R.drawable.ic_edit, spoken = "Colar ou escrever a letra", onClick = onWrite)
        }
        if (settings) SettingsPanel(library.settings, library::change)
        if (search.running || search.message != null) {
            Row(
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (search.running) CircularProgressIndicator(Modifier.size(20.dp), color = StudioColors.VioletLight, strokeWidth = 2.dp)
                Text(search.message ?: LyricsFormat.searching(song.fromYouTube), color = StudioColors.Text, fontSize = 15.sp)
            }
        }
        search.candidates.forEach { candidate ->
            CandidateRow(candidate) { library.choose(candidate) }
        }
        Hint(LyricsFormat.privacy(song.fromYouTube))
        Panel {
            Hint("Não achou? O Letras.mus.br tem muitas músicas brasileiras.")
            SmallButton("Procurar no Letras", icon = R.drawable.ic_search) { library.openLetras(song, title.ifBlank { song.searchTitle }, artist) }
        }
        if (song.inLibrary) PcLyricsPanel(library.pc, song, plain)
    }
}

/**
 * O texto da letra, para colar ou corrigir (N5.4c). Uma letra com tempo aparece com os tempos, que podem ser mudados.
 * [beside] = os botões, com o celular deitado: em cima do campo, com o teclado aberto, não sobrava altura para o texto.
 */
@Composable
internal fun ColumnScope.LyricsEditor(draft: LyricsDraft, onChange: (String) -> Unit, beside: (@Composable RowScope.() -> Unit)?) {
    var tooBig by remember { mutableStateOf(false) }
    if (tooBig) Hint(LyricsFormat.TEXT_TOO_BIG) else if (beside == null) Hint(draft.song.title)
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = draft.text,
            onValueChange = {
                tooBig = it.length > LyricsImport.MAX_TEXT_CHARS
                if (!tooBig) onChange(it)
            },
            isError = tooBig,
            placeholder = { Text("Cole ou escreva a letra aqui. Para ela acompanhar a música, ponha o tempo antes de cada linha: [00:12.50] Verso", fontSize = 15.sp) },
            colors = fieldColors(),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics { contentDescription = "Texto da letra" },
        )
        if (beside != null) beside()
    }
}

@Composable
private fun CandidateRow(candidate: LyricsCandidate, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, StudioColors.Border, shape)
            .clickable(onClickLabel = "usar esta letra", role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(candidate.title, color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(LyricsFormat.candidate(candidate), color = StudioColors.Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(LyricsFormat.kind(candidate), color = StudioColors.VioletLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPanel(settings: LyricsSettings, onChange: (LyricsSettings) -> Unit) {
    var address by rememberSaveable(settings.address) { mutableStateOf(settings.address) }
    val typed = address.trim().trimEnd('/')
    val valid = LyricsOnlineFetcher.sanitizeBaseUrl(typed) == typed
    val save = { if (valid) onChange(settings.copy(address = typed)) }
    Panel {
        SwitchRow("Buscar ao baixar", "Procurar a letra de cada música baixada", settings.onDownload) { onChange(settings.copy(onDownload = it)) }
        Field(address, "Endereço do serviço de letras", Modifier.fillMaxWidth(), KeyboardType.Uri, error = !valid, onDone = save) { address = it }
        if (!valid) Hint("O endereço precisa começar com https://")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Salvar endereço", enabled = valid && typed != settings.address, onClick = save)
            if (settings.address != LyricsOnlineFetcher.DEFAULT_BASE_URL) {
                SmallButton("Voltar ao padrão") { onChange(settings.copy(address = LyricsOnlineFetcher.DEFAULT_BASE_URL)) }
            }
        }
    }
}
