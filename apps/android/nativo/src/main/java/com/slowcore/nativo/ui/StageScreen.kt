package com.slowcore.nativo.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.slowcore.nativo.R
import com.slowcore.nativo.lyrics.LyricsFormat
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerFormat
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.studio.playlist.LyricsText
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * 7 · Modo palco (N7.2b): a letra grande na tela toda, sobre o fundo escolhido. Abre ao tocar na linha da letra do
 * Player. Tocar num verso leva a música até ele; rolar com o dedo para de acompanhar por [FOLLOW_AGAIN_MS]. Continua
 * aberto na próxima música, mesmo sem letra. [lines] vazia = a música não tem letra com tempo; null = ainda abrindo.
 */
@Composable
internal fun StageScreen(
    state: PlayerUiState,
    connection: PlayerConnection,
    lines: List<LyricsText.Line>?,
    active: Int,
    onSeekToLine: (LyricsText.Line) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    WithoutStatusBar()
    val view = LocalView.current
    // quem lê a letra não toca na tela: ela só apaga sozinha com a música pausada
    DisposableEffect(view, state.isPlaying) {
        view.keepScreenOn = state.isPlaying
        onDispose { view.keepScreenOn = false }
    }
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.displayCutout),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp)) {
            // em pé, os versos não passam por baixo do X nem do "PLAY" da fita
            Box(Modifier.weight(1f).padding(top = if (LocalConfiguration.current.screenHeightDp < 480) 0.dp else 56.dp)) {
                if (lines.isNullOrEmpty()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(state.title, color = Color.White, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        if (lines != null) Text("Esta música não tem letra com tempo.", color = LocalSoftText.current, fontSize = 15.sp, textAlign = TextAlign.Center)
                    }
                } else {
                    key(lines) { StageLines(lines, active, onSeekToLine) }
                }
            }
            StageBar(state, connection)
        }
        IconButton(
            onClick = onClose,
            colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(48.dp),
        ) { Icon(painterResource(R.drawable.ic_close), "Fechar o modo palco") }
    }
}

@Composable
private fun StageLines(lines: List<LyricsText.Line>, active: Int, onSeek: (LyricsText.Line) -> Unit) = BoxWithConstraints {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = active.coerceAtLeast(0))
    var follow by remember { mutableStateOf(true) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) {
        if (dragged) {
            follow = false
        } else if (!follow) {
            delay(FOLLOW_AGAIN_MS)
            follow = true
        }
    }
    LaunchedEffect(active, follow, maxHeight) { if (follow) list.center(active) }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        // a primeira e a última linha também chegam ao meio
        contentPadding = PaddingValues(vertical = maxHeight / 2),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(lines) { i, line -> StageLine(line.text, away = abs(i - active), onClick = { onSeek(line) }) }
    }
}

/** [away]: quantas linhas até a que está tocando; as de longe ficam mais apagadas. */
@Composable
private fun StageLine(text: String, away: Int, onClick: () -> Unit) {
    val now = away == 0
    val color by animateColorAsState(Color.White.copy(alpha = if (now) 1f else if (away == 1) 0.62f else 0.4f), tween(350), label = "cor do verso")
    val grow by animateFloatAsState(if (now) 1f else 0.9f, tween(350), label = "tamanho do verso")
    Text(
        LyricsFormat.line(text),
        color = color,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClickLabel = "tocar daqui", role = Role.Button, onClick = onClick)
            .semantics { if (now) stateDescription = "tocando agora" }
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .graphicsLayer {
                scaleX = grow
                scaleY = grow
                transformOrigin = TransformOrigin(0f, 0.5f)
            },
    )
}

@Composable
private fun StageBar(state: PlayerUiState, connection: PlayerConnection) = Row(
    Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Thumbnail(state.coverUri?.toUri()?.path, 44.dp)
    Column(Modifier.weight(1f)) {
        Text(state.title.ifEmpty { "Carregando…" }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val shown by remember { derivedStateOf { PlayerFormat.time(connection.time.ms) } }
        Text("$shown / ${PlayerFormat.time(state.durationMs)}", color = LocalSoftText.current, fontSize = 13.sp, maxLines = 1)
    }
    IconButton(
        onClick = { connection.togglePlay() },
        colors = IconButtonDefaults.iconButtonColors(containerColor = StudioColors.Violet, contentColor = Color.White),
        modifier = Modifier.size(52.dp),
    ) { Icon(painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play), if (state.isPlaying) "Pausar" else "Tocar", Modifier.size(28.dp)) }
    IconButton(
        onClick = { connection.next() },
        enabled = state.hasNext,
        colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.3f)),
        modifier = Modifier
            .size(48.dp)
            .background(Color.Black.copy(alpha = 0.25f), CircleShape),
    ) { Icon(painterResource(R.drawable.ic_skip_next), "Próxima") }
}

/** Esconde o relógio e a bateria; puxar do topo mostra por um instante. A barra de voltar do Android continua. */
@Composable
private fun WithoutStatusBar() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.statusBars())
        onDispose { bars.show(WindowInsetsCompat.Type.statusBars()) }
    }
}

private const val FOLLOW_AGAIN_MS = 4000L
