package com.slowcore.nativo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.core.audio.TrackWaveform
import com.slowcore.nativo.playback.PlayerFormat
import com.slowcore.nativo.playback.PlayerTime
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.playback.WaveformTouch
import com.slowcore.nativo.ui.backdrop.PlayerScene
import com.slowcore.nativo.ui.backdrop.SongStory
import com.slowcore.nativo.ui.backdrop.WaveHills
import com.slowcore.nativo.ui.backdrop.spot
import kotlin.math.abs

/**
 * N5.1c: a posição na música, com a onda do app antigo (`WaveformView.tsx`) e os tempos embaixo. Com o celular
 * deitado ([compact]), os tempos ficam dos lados e o resto sai, por falta de altura.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Waveform(state: PlayerUiState, time: () -> PlayerTime, compact: Boolean, scene: PlayerScene?, onSeek: (Long) -> Unit) {
    // enquanto o dedo arrasta, a onda e o tempo acompanham o dedo; a música só pula ao soltar
    var dragged by remember { mutableStateOf<Float?>(null) }
    // nas cenas (N7.4) a onda vira os morros por onde a bolinha do tempo anda, e a cena segue o dedo
    val hills = scene?.story
    val live = scene?.live
    val duration = state.durationMs.coerceAtLeast(1)
    // lida só por quem desenha: a posição anda 4 vezes por segundo, e o texto muda uma (N7.6)
    val progress = { dragged ?: time().of(duration) }
    val shown = remember(duration) { derivedStateOf { PlayerFormat.time((progress().toDouble() * duration).toLong()) } }
    val total = PlayerFormat.time(state.durationMs)
    val bars = remember(state.wave) { TrackWaveform.decode(state.wave) ?: NOT_MEASURED }
    val region = state.loop.section?.takeIf { state.durationMs > 0 }?.let {
        Region(
            (it.start * 1000 / duration).toFloat().coerceIn(0f, 1f),
            (it.end * 1000 / duration).toFloat().coerceIn(0f, 1f),
            state.loop.sectionActive,
        )
    }
    val bar: @Composable (Modifier, Dp) -> Unit = { modifier, height ->
        Box(
            modifier
                .height(height)
                .systemGestureExclusion() // arrastar a partir da borda não volta a tela
                .seekGesture(state.durationMs, onDrag = { dragged = it; if (hills != null) live?.drag(it) }, onSeek = { onSeek((it.toDouble() * duration).toLong()) })
                .semantics {
                    contentDescription = "Posição da música"
                    stateDescription = "${shown.value} de $total"
                    progressBarRangeInfo = ProgressBarRangeInfo(progress(), 0f..1f)
                    setProgress { to ->
                        onSeek((to.coerceIn(0f, 1f).toDouble() * duration).toLong())
                        true
                    }
                },
        ) { if (hills != null) Hills(hills, progress, region, scene) else Bars(bars, remember(bars, duration) { derivedStateOf { WaveformTouch.played(progress(), bars.size) } }, region) }
    }

    if (compact) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Elapsed(shown, "", LocalSoftText.current)
            bar(Modifier.weight(1f), 48.dp)
            Text(total, color = LocalSoftText.current, fontSize = 13.sp)
        }
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (hills != null) 2.dp else 8.dp)) {
        bar(Modifier.fillMaxWidth(), if (hills != null) 48.dp else 80.dp)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Elapsed(shown, " / $total", StudioColors.Text)
            state.loop.section?.let {
                val text = "Trecho: ${PlayerFormat.time((it.start * 1000).toLong())} – ${PlayerFormat.time((it.end * 1000).toLong())}"
                Text(
                    text + if (state.loop.sectionActive) " (repetindo)" else " (desligado)",
                    color = if (state.loop.sectionActive) StudioColors.Amber else LocalSoftText.current,
                    fontSize = 13.sp,
                )
            }
            Text(
                buildAnnotatedString {
                    append("Com o efeito: ")
                    withStyle(SpanStyle(color = StudioColors.VioletLight, fontWeight = FontWeight.Bold)) {
                        append(PlayerFormat.time(state.effectDurationMs))
                    }
                },
                color = LocalSoftText.current,
                fontSize = 13.sp,
            )
        }
    }
}

/** O tempo que já tocou, separado para só ele ser refeito a cada segundo. */
@Composable
private fun Elapsed(shown: State<String>, after: String, color: Color) = Text(shown.value + after, color = color, fontSize = 13.sp)

/** O trecho marcado, em partes da música (0 a 1). */
private data class Region(val start: Float, val end: Float, val active: Boolean)

/** O desenho, separado do toque e dos tempos: só redesenha quando uma barrinha muda de cor, não a cada atualização da posição. */
@Composable
private fun Bars(bars: IntArray, played: State<Int>, region: Region?) {
    val shape = RoundedCornerShape(12.dp)
    Canvas(
        Modifier
            .fillMaxSize()
            .background(StudioColors.Bg, shape)
            .border(1.dp, StudioColors.Border, shape),
    ) {
        val left = WaveformTouch.PADDING.dp.toPx()
        val inner = size.width - left * 2
        if (inner <= 0) return@Canvas
        if (region != null && region.end > region.start) {
            val top = 4.dp.toPx()
            val from = left + region.start * inner
            val to = left + region.end * inner
            val color = if (region.active) StudioColors.Amber else StudioColors.Muted
            drawRoundRect(color.copy(alpha = if (region.active) 0.15f else 0.1f), Offset(from, top), Size(to - from, size.height - top * 2), CornerRadius(6.dp.toPx()))
            val dash = if (region.active) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
            for (x in listOf(from, to)) drawLine(color, Offset(x, top), Offset(x, size.height - top), 2.dp.toPx(), pathEffect = dash)
        }
        val bottom = size.height - 10.dp.toPx()
        val full = bottom - 10.dp.toPx()
        val slot = inner / bars.size
        val width = slot - minOf(2.dp.toPx(), slot * 0.4f)
        for (i in bars.indices) {
            val h = full * WaveformTouch.height(bars[i])
            drawRoundRect(
                if (i < played.value) StudioColors.VioletLight else BarColor,
                Offset(left + i * slot + (slot - width) / 2, bottom - h),
                Size(width, h),
                CornerRadius(width / 2),
            )
        }
    }
}

/** N7.4: a onda em forma de morros, sem moldura, com a bolinha do tempo em cima. A bolinha é maior com o Morador, que a empurra. */
@Composable
private fun Hills(story: SongStory, progress: () -> Float, region: Region?, scene: PlayerScene) {
    val ball = if (scene.pet != null) 7f else 4.5f
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height((WaveHills.HIGH * 1.1f).dp)
                .spot(scene.live) { wave = it }
                .drawWithCache {
                    val shape = Path()
                    shape.moveTo(0f, size.height * 0.95f)
                    for (i in 0..160) shape.lineTo(size.width * i / 160, size.height * WaveHills.height(story, i / 160f))
                    shape.lineTo(size.width, size.height * 0.95f)
                    shape.close()
                    onDrawBehind {
                        val done = progress()
                        val x = size.width * done
                        drawPath(shape, Color.White.copy(alpha = 0.28f))
                        clipRect(right = x) { drawPath(shape, StudioColors.VioletLight) }
                        if (region != null && region.end > region.start) {
                            val color = if (region.active) StudioColors.Amber else StudioColors.Muted
                            clipRect(left = size.width * region.start, right = size.width * region.end) { drawPath(shape, color.copy(alpha = 0.35f)) }
                            for (at in listOf(region.start, region.end)) drawLine(color, Offset(size.width * at, 0f), Offset(size.width * at, size.height * 0.95f), 2.dp.toPx())
                        }
                        val r = ball.dp.toPx()
                        drawCircle(Color.White, r, Offset(x.coerceIn(r, size.width - r), size.height * WaveHills.height(story, done) - r + 2.dp.toPx()))
                    }
                },
        )
    }
}

/**
 * Tocar ou arrastar para os lados muda a posição ao soltar. Se o dedo vai para cima ou para baixo primeiro, é a
 * tela rolando: desiste sem mexer na música. Trocar de música no meio do gesto também desiste.
 */
@Composable
private fun Modifier.seekGesture(durationMs: Long, onDrag: (Float?) -> Unit, onSeek: (Float) -> Unit): Modifier {
    val drag by rememberUpdatedState(onDrag)
    val seek by rememberUpdatedState(onSeek)
    return pointerInput(durationMs) {
        if (durationMs <= 0) return@pointerInput
        fun ratio(x: Float) = WaveformTouch.ratio(x.toDp().value, size.width.toDp().value)
        awaitEachGesture {
            val down = awaitFirstDown()
            var sideways = false
            try {
                drag(ratio(down.position.x))
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val moved = change.position - down.position
                    if (change.isConsumed) break
                    if (!sideways) {
                        if (abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) >= abs(moved.x)) break
                        sideways = abs(moved.x) > viewConfiguration.touchSlop
                    }
                    if (sideways) change.consume() // daqui em diante a tela não rola
                    if (!change.pressed) {
                        change.consume()
                        seek(ratio(change.position.x))
                        break
                    }
                    drag(ratio(change.position.x))
                }
            } finally {
                drag(null)
            }
        }
    }
}

/** Antes da medida: barrinhas baixas e iguais, como no app antigo. */
private val NOT_MEASURED = IntArray(TrackWaveform.BARS) { 150 }

/** O cinza das barrinhas que ainda não tocaram (`bg-gray-700`). */
private val BarColor = Color(0xFF374151)
