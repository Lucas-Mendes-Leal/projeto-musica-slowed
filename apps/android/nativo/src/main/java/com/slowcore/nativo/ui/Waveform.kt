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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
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
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.playback.WaveformTouch
import kotlin.math.abs

/**
 * N5.1c: a posição na música, com a onda do app antigo (`WaveformView.tsx`) e os tempos embaixo. Com o celular
 * deitado ([compact]), os tempos ficam dos lados e o resto sai, por falta de altura.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Waveform(state: PlayerUiState, compact: Boolean, onSeek: (Long) -> Unit) {
    // enquanto o dedo arrasta, a onda e o tempo acompanham o dedo; a música só pula ao soltar
    var dragged by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val progress = dragged ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = PlayerFormat.time((progress.toDouble() * duration).toLong())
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
                .seekGesture(state.durationMs, onDrag = { dragged = it }, onSeek = { onSeek((it.toDouble() * duration).toLong()) })
                .semantics {
                    contentDescription = "Posição da música"
                    stateDescription = "$shown de $total"
                    progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                    setProgress { to ->
                        onSeek((to.coerceIn(0f, 1f).toDouble() * duration).toLong())
                        true
                    }
                },
        ) { Bars(bars, WaveformTouch.played(progress, bars.size), region) }
    }

    if (compact) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(shown, color = LocalSoftText.current, fontSize = 13.sp)
            bar(Modifier.weight(1f), 48.dp)
            Text(total, color = LocalSoftText.current, fontSize = 13.sp)
        }
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        bar(Modifier.fillMaxWidth(), 80.dp)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("$shown / $total", color = StudioColors.Text, fontSize = 13.sp)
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

/** O trecho marcado, em partes da música (0 a 1). */
private data class Region(val start: Float, val end: Float, val active: Boolean)

/** O desenho, separado do toque e dos tempos: só redesenha quando uma barrinha muda de cor, não a cada atualização da posição. */
@Composable
private fun Bars(bars: IntArray, played: Int, region: Region?) {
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
                if (i < played) StudioColors.VioletLight else BarColor,
                Offset(left + i * slot + (slot - width) / 2, bottom - h),
                Size(width, h),
                CornerRadius(width / 2),
            )
        }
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
