package com.slowcore.nativo.ui.backdrop

import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.ui.StudioColors
import kotlin.math.roundToInt

/** N7.2a: o visual escolhido para a música atual. O fundo e a capa desenham com o mesmo relógio. */
@Stable
class PlayerScene internal constructor(
    internal val look: PlayerLook,
    internal val backdrop: Backdrop?,
    internal val tape: Tape?,
    internal val vinyl: Vinyl?,
    internal val time: FloatState,
    internal val playing: Boolean,
) {
    /** Atrás do texto há imagem, e não só o fundo escuro. */
    val busy: Boolean get() = look.background != PlayerBackground.Classic
}

/** [moving] = a música toca e nada cobre a tela. */
@Composable
fun rememberPlayerScene(state: PlayerUiState, moving: Boolean): PlayerScene {
    val visual = PlayerVisual.get(LocalContext.current)
    val rate = state.rate ?: state.effect.engine.rate
    val look = PlayerLook.of(visual.background, visual.vhs, state.ambienceIds, rate)
    val density = LocalDensity.current
    val tape = remember(look.vhs, density) { if (look.vhs) Tape(density) else null }
    val art = rememberCoverArt(state.coverUri, needed = look.background != PlayerBackground.Classic)
    val tilt = rememberTilt(active = moving && look.background == PlayerBackground.Depth)
    val backdrop = remember(look.background, art) { art?.let { Backdrop.of(look.background, it, tilt) } }
    val vinyl = remember(visual.vinyl) { if (visual.vinyl) Vinyl() else null }
    val time = rememberBackdropTime(moving && (backdrop?.animated == true || tape != null || vinyl != null)) {
        backdrop?.step(it, rate.toFloat())
        vinyl?.step(it, rate.toFloat())
    }
    return remember(look, backdrop, tape, vinyl, time, state.isPlaying) { PlayerScene(look, backdrop, tape, vinyl, time, state.isPlaying) }
}

/** O fundo, atrás do Player inteiro. */
@Composable
fun PlayerBackdrop(scene: PlayerScene, modifier: Modifier = Modifier) {
    Box(modifier.clipToBounds()) {
        val backdrop = scene.backdrop
        if (scene.look.background == PlayerBackground.Classic) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(Brush.verticalGradient(0f to StudioColors.Violet.copy(alpha = 0.2f), 0.5f to StudioColors.Violet.copy(alpha = 0f))) },
            )
        } else if (backdrop != null) {
            // na troca de música ou de fundo, o novo aparece aos poucos
            key(backdrop) {
                val shown = remember { Animatable(0f) }
                LaunchedEffect(Unit) { shown.animateTo(1f, tween(500)) }
                Spacer(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = shown.value }
                        .drawBehind {
                            val t = scene.time.floatValue
                            translate(left = if (scene.tape == null) 0f else Tape.shake(t) * density) { with(backdrop) { draw(t) } }
                        },
                )
            }
        }
        val tape = scene.tape
        if (tape != null) {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            Spacer(Modifier.fillMaxSize().drawBehind { with(tape) { draw(scene.time.floatValue, top.toPx(), scene.playing) } })
        }
    }
}

/** O movimento da capa e o que brilha em volta dela. */
fun Modifier.sceneCover(scene: PlayerScene): Modifier {
    val backdrop = scene.backdrop ?: return this
    return when (scene.look.background) {
        PlayerBackground.Depth -> graphicsLayer {
            scene.time.floatValue // redesenha a cada passo
            rotationY = backdrop.coverTilt.x
            rotationX = backdrop.coverTilt.y
            cameraDistance = 12f
        }
        // solta a capa do fundo, que é a mesma imagem
        PlayerBackground.Cover -> if (scene.vinyl != null) this else shadow(18.dp, RoundedCornerShape(24.dp), ambientColor = Color.Black, spotColor = Color.Black)
        PlayerBackground.Retro -> drawBehind { with(backdrop) { paintAroundCover(round = scene.vinyl != null) } }
        else -> this
    }
}

/** O que fica em cima da capa: gotas, reflexos e as linhas da fita. */
@Composable
fun SceneOnCover(scene: PlayerScene, modifier: Modifier = Modifier) {
    if (scene.backdrop == null && scene.tape == null) return
    Spacer(
        modifier.drawBehind {
            val t = scene.time.floatValue
            scene.backdrop?.run { paintOnCover(t) }
            scene.tape?.run { drawLines() }
        },
    )
}

/** 17 · Fita VHS: linhas de TV, a faixa que desce, "PLAY" no canto e uma tremida rara. Soma com qualquer fundo. */
internal class Tape(density: Density) {
    private val lines = with(density) {
        val high = (3 * this.density).roundToInt().coerceAtLeast(2)
        val image = createBitmap(1, high)
        for (y in 0 until high) image.setPixel(0, y, if (y < high / 2) 0x47000000 else 0)
        ShaderBrush(BitmapShader(image, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }

    fun DrawScope.drawLines() = drawRect(lines)

    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 15 * density.density
        letterSpacing = 0.08f
    }

    /** "PLAY" ou "PAUSE", com as cores fora do lugar, na altura do botão da Bolha. */
    private fun DrawScope.drawSign(top: Float, playing: Boolean) = drawIntoCanvas {
        val x = 20 * density
        val y = top + 33 * density
        for ((shift, color) in SIGN) {
            letters.color = color
            it.nativeCanvas.drawText(if (playing) "PLAY" else "PAUSE", x + (20 + shift) * density, y, letters)
            val left = x + shift * density
            val high = 11 * density
            if (playing) {
                val arrow = Path().apply {
                    moveTo(left, y - high)
                    lineTo(left + high, y - high / 2)
                    lineTo(left, y)
                    close()
                }
                drawPath(arrow, Color(color))
            } else {
                for (i in 0..1) drawRect(Color(color), Offset(left + i * 6 * density, y - high), Size(3.5f * density, high))
            }
        }
    }

    fun DrawScope.draw(t: Float, top: Float, playing: Boolean) {
        drawLines()
        drawSign(top, playing)
        val band = size.height * 0.14f
        translate(top = t % BAND_S / BAND_S * (size.height + band) - band) {
            drawRect(
                Brush.verticalGradient(0f to Color.White.copy(alpha = 0f), 0.4f to Color.White.copy(alpha = 0.07f), 0.5f to Color.White.copy(alpha = 0.13f), 1f to Color.White.copy(alpha = 0f), startY = 0f, endY = band),
                size = Size(size.width, band),
            )
        }
    }

    companion object {
        const val BAND_S = 6f

        private val SIGN = listOf(1.2f to 0x99FF00FF.toInt(), -1.2f to 0x9900FFFF.toInt(), 0f to 0xE6FFFFFF.toInt())

        /** O quanto a imagem sai do lugar, em dp: duas tremidas rápidas a cada 7 segundos. */
        fun shake(t: Float): Float = when (t % 7f) {
            in 5.00f..5.07f -> 3f
            in 5.07f..5.14f -> -2f
            in 5.60f..5.66f -> 2f
            else -> 0f
        }
    }
}
