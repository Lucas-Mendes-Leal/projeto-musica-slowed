package com.slowcore.nativo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.lyrics.LyricsFormat
import com.slowcore.nativo.lyrics.LyricsLibrary
import com.slowcore.nativo.lyrics.LyricsSong
import com.slowcore.nativo.lyrics.TrackLyrics
import com.slowcore.studio.playlist.LyricsText
import com.slowcore.studio.playlist.StoredLyrics

/**
 * A letra (N5.4a), como em `LyricsPanel.tsx`: a linha que está tocando fica no centro; rolar com o dedo para de
 * acompanhar, e tocar numa linha leva a música até ela. [active] = -1 antes da primeira linha.
 */
@Composable
internal fun LyricsSheet(
    lyrics: TrackLyrics?,
    library: LyricsLibrary,
    song: LyricsSong?,
    active: Int,
    onSeekToLine: (LyricsText.Line) -> Unit,
    onChange: (StoredLyrics) -> Unit,
    onDelete: () -> Unit,
    onOpenFile: () -> Unit,
    onDismiss: () -> Unit,
) {
    val record = lyrics?.record
    val synced = record != null && lyrics.text.synced
    var follow by rememberSaveable(lyrics?.key) { mutableStateOf(true) }
    var options by rememberSaveable(lyrics?.key) { mutableStateOf(false) }
    // a letra que está sendo trocada, pela hora em que foi guardada: chegou outra, acabou a troca
    var replacingAt by rememberSaveable(lyrics?.key) { mutableStateOf<Long?>(null) }
    val replacing = record != null && replacingAt == record.savedAtMs
    val plain = record?.plainLyrics?.takeIf { !synced && it.isNotBlank() }
    // o que ficou pela metade volta a aparecer, e a música seguinte não tira a pessoa do texto
    var writing by rememberSaveable { mutableStateOf(library.draft != null && library.draft?.song?.key == song?.key) }
    val draft = library.draft?.takeIf { writing }
    // com o celular deitado as opções tomam o lugar das linhas e rolam
    val short = LocalConfiguration.current.screenHeightDp < 480
    if (draft != null) {
        val buttons: @Composable RowScope.() -> Unit = {
            SmallButton("Cancelar", spoken = "Cancelar o texto") { library.stopWriting() }
            SmallButton("Salvar", on = true, enabled = draft.text.isNotBlank(), icon = R.drawable.ic_check, spoken = "Salvar a letra") { library.saveDraft() }
        }
        Sheet(if (short) null else "Escrever a letra", onDismiss, buttons) { LyricsEditor(draft, library::write, if (short) buttons else null) }
        return
    }
    val write = {
        if (song != null) library.startWriting(song)
        writing = true
    }
    Sheet("Letra", onDismiss, actions = {
        if (replacing) SmallButton("Voltar à letra") { replacingAt = null }
        if (record != null && !replacing) SmallButton("Opções", on = options) { options = !options }
        if (synced && !replacing) SmallButton("Acompanhar", on = follow, icon = R.drawable.ic_follow) { follow = true }
    }) {
        if (!typingOnShortScreen()) Hint(listOfNotNull(song?.title, record?.source?.let(LyricsFormat::source)).joinToString(" · "))
        if (song != null && lyrics != null && (record == null || replacing)) {
            LyricsFinder(library, song, plain, Modifier.weight(1f, fill = false), onOpenFile, write)
            return@Sheet
        }
        if (record != null && options) {
            Column(if (short) Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()) else Modifier) {
                OptionsPanel(record, synced, onChange, onDelete, onWrite = write, onReplace = {
                    options = false
                    replacingAt = record.savedAtMs
                    if (song != null && library.search.candidates.isEmpty() && !library.search.running) library.find(song.searchTitle, song.searchArtist)
                })
            }
        }
        when {
            record == null || (options && short) -> Unit
            synced -> SyncedLines(lyrics.text.lines, active, follow, onDrag = { follow = false }, onSeekToLine)
            else -> Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (song?.inLibrary == true) PcLyricsPanel(library.pc, song, plain)
                SelectionContainer {
                    Text(lyrics.text.plainText, color = StudioColors.Text, fontSize = 17.sp, lineHeight = 27.sp, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SyncedLines(lines: List<LyricsText.Line>, active: Int, follow: Boolean, onDrag: () -> Unit, onSeek: (LyricsText.Line) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (active - 4).coerceAtLeast(0))
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) onDrag() }
    LaunchedEffect(lines, active, follow) { if (follow) list.center(active) }
    LazyColumn(
        Modifier
            .fillMaxWidth()
            .weight(1f, fill = false),
        state = list,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        itemsIndexed(lines) { i, line -> LyricsLine(line.text, i == active) { onSeek(line) } }
    }
}

/** Leva a linha para o meio; nas pontas da letra, até onde dá. */
internal suspend fun LazyListState.center(index: Int) {
    if (index < 0) return animateScrollToItem(0)
    fun distance(): Float? {
        val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
        return item.offset + item.size / 2f - (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    }
    if (distance() == null) scrollToItem(index, -(layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2)
    distance()?.let { animateScrollBy(it) }
}

@Composable
private fun LyricsLine(text: String, active: Boolean, onClick: () -> Unit) = Text(
    LyricsFormat.line(text),
    color = if (active) Color.White else StudioColors.Muted,
    fontSize = 18.sp,
    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
    modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .background(if (active) StudioColors.Violet.copy(alpha = 0.25f) else Color.Transparent)
        .clickable(onClickLabel = "tocar daqui", role = Role.Button, onClick = onClick)
        .semantics { if (active) stateDescription = "tocando agora" }
        .heightIn(min = 48.dp)
        .padding(horizontal = 12.dp, vertical = 11.dp),
)

/** Os ajustes da letra guardada: ficam escondidos para sobrar lugar para as linhas. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionsPanel(record: StoredLyrics, synced: Boolean, onChange: (StoredLyrics) -> Unit, onDelete: () -> Unit, onWrite: () -> Unit, onReplace: () -> Unit) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    Panel {
        if (synced) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Adiantar 0,5 s", spoken = "Adiantar a letra meio segundo") { onChange(record.shifted(StoredLyrics.OFFSET_STEP_SECONDS)) }
                SmallButton("Atrasar 0,5 s", spoken = "Atrasar a letra meio segundo") { onChange(record.shifted(-StoredLyrics.OFFSET_STEP_SECONDS)) }
                LyricsFormat.offset(record.offsetSeconds)?.let { offset ->
                    SmallButton("Zerar", spoken = "Zerar o ajuste de tempo: $offset") { onChange(record.copy(offsetSeconds = 0.0)) }
                }
            }
            Hint(LyricsFormat.offset(record.offsetSeconds)?.let { "A letra aparece $it." } ?: "Se a letra não bate com a voz, adiante ou atrase.")
            if (record.durationSeconds > 0) {
                SwitchRow("Ajustar à duração", "Para músicas que já são lentas ou aceleradas", record.useDurationRatio) { onChange(record.copy(useDurationRatio = it)) }
            }
        }
        if (deleting) {
            Text("Apagar a letra desta música?", color = StudioColors.Text, fontSize = 15.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Apagar", on = true, color = Danger, icon = R.drawable.ic_delete, spoken = "Apagar a letra", onClick = onDelete)
                SmallButton("Cancelar", spoken = "Não apagar a letra") { deleting = false }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Não é esta letra", icon = R.drawable.ic_search, onClick = onReplace)
                SmallButton("Editar", icon = R.drawable.ic_edit, spoken = "Editar a letra", onClick = onWrite)
                SmallButton("Apagar letra", icon = R.drawable.ic_delete) { deleting = true }
            }
        }
    }
}

/**
 * A linha que está tocando e a próxima, em cima da barra do Player (`LyricsNowLine.tsx`). A altura é sempre a de três
 * linhas: se mudasse a cada verso, os botões de baixo fugiriam do dedo. Tocar abre o modo palco (N7.2b). [compact] = celular deitado, só a de agora.
 */
@Composable
internal fun LyricsNowLine(lines: List<LyricsText.Line>, active: Int, compact: Boolean, onOpen: () -> Unit) {
    val now = LyricsFormat.line(lines.getOrNull(active)?.text.orEmpty())
    val height = with(LocalDensity.current) { if (compact) 24.sp.toDp() + 20.dp else (NOW_HEIGHT * 2 + NEXT_HEIGHT).sp.toDp() + 24.dp }
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 16.dp, bottomEnd = 16.dp))
            .background(Brush.horizontalGradient(listOf(StudioColors.Violet.copy(alpha = 0.22f), Color.Transparent)))
            .clickable(role = Role.Button, onClick = onOpen)
            .clearAndSetSemantics {
                contentDescription = "Letra em tela cheia. Agora: $now"
                role = Role.Button
                onClick { onOpen(); true }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(
            Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(StudioColors.VioletLight),
        )
        AnimatedContent(
            active,
            transitionSpec = { (fadeIn() + slideInVertically { it / 4 }) togetherWith fadeOut() },
            contentAlignment = Alignment.CenterStart,
            label = "linha da letra",
            modifier = Modifier
                .weight(1f)
                .height(height),
        ) { i ->
            Column(
                Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    LyricsFormat.line(lines.getOrNull(i)?.text.orEmpty()),
                    color = Color.White,
                    fontSize = if (compact) 16.sp else 18.sp,
                    lineHeight = NOW_HEIGHT.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val next = lines.getOrNull(i + 1)
                if (!compact && next != null) {
                    Text(LyricsFormat.line(next.text), color = StudioColors.Muted, fontSize = 14.sp, lineHeight = NEXT_HEIGHT.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private const val NOW_HEIGHT = 24
private const val NEXT_HEIGHT = 20
