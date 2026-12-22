package com.slowcore.nativo.ui.backdrop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.slowcore.nativo.ui.StudioColors
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * N7.2a: um fundo do Player. O desenho é todo da placa de vídeo; o que pesa (desfoque, texturas) é feito uma vez, em
 * [start], quando o tamanho da tela é conhecido. [step] anda com o tempo e [draw] desenha o momento atual.
 */
internal abstract class Backdrop(protected val art: CoverArt) {
    protected var size = Size.Zero
        private set

    /** Pontos da tela por dp. */
    protected var dp = 1f
        private set

    open val animated: Boolean get() = true

    protected open fun start() = Unit

    protected open fun move(seconds: Float, rate: Float) = Unit

    protected abstract fun DrawScope.paint(t: Float)

    /** O que o fundo põe em cima da capa e em volta dela. */
    open fun DrawScope.paintOnCover(t: Float) = Unit

    open fun DrawScope.paintAroundCover(round: Boolean) = Unit

    /** A inclinação da capa, em graus. */
    open val coverTilt: Offset get() = Offset.Zero

    fun step(seconds: Float, rate: Float) {
        if (size != Size.Zero) move(seconds, rate)
    }

    fun DrawScope.draw(t: Float) {
        if (this@Backdrop.size != size) {
            this@Backdrop.size = size
            dp = density
            start()
        }
        paint(t)
    }

    /** Embaixo ficam os botões: o fundo some aos poucos. */
    protected fun shade(from: Float, strength: Float = 0.9f): Brush =
        Brush.verticalGradient(from to StudioColors.Bg.copy(alpha = 0f), 0.92f to StudioColors.Bg.copy(alpha = strength))

    companion object {
        fun of(background: PlayerBackground, art: CoverArt, tilt: Tilt): Backdrop? = when (background) {
            PlayerBackground.Classic, PlayerBackground.Auto -> null
            PlayerBackground.Colors -> ColorsBackdrop(art)
            PlayerBackground.Cover -> CoverBackdrop(art)
            PlayerBackground.Depth -> DepthBackdrop(art, tilt)
            PlayerBackground.Rain -> RainBackdrop(art)
            PlayerBackground.Retro -> RetroBackdrop(art)
            PlayerBackground.Stars -> StarsBackdrop(art)
            PlayerBackground.Dots -> DotsBackdrop(art)
            PlayerBackground.Smoke -> SmokeBackdrop(art)
        }
    }
}

/** Uma luz redonda em volta do ponto zero. */
internal fun glow(color: Color, alpha: Float, radius: Float): Brush =
    Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), center = Offset.Zero, radius = radius)

/** A imagem quadrada cobrindo a tela, com o meio dela em [center]. */
internal fun DrawScope.drawSquare(image: ImageBitmap, side: Float, center: Offset) = drawImage(
    image,
    srcOffset = IntOffset.Zero,
    srcSize = IntSize(image.width, image.height),
    dstOffset = IntOffset((center.x - side / 2).roundToInt(), (center.y - side / 2).roundToInt()),
    dstSize = IntSize(side.roundToInt(), side.roundToInt()),
    filterQuality = FilterQuality.Low,
)

/** 1 · Cores da capa: as luzes do app antigo (`drawPaletteBackdrop`). */
internal class ColorsBackdrop(art: CoverArt) : Backdrop(art) {
    /** O centro e o quanto anda, em partes da largura e da altura; os períodos são em segundos. */
    private class Light(
        val x: Float, val y: Float, val radius: Float, val alpha: Float,
        val moveX: Float, val moveY: Float, val periodX: Float, val periodY: Float, val bright: Boolean = false,
    )

    private val lights = listOf(
        Light(0.30f, 0.18f, 0.62f, 0.42f, 0.18f, 0.07f, 7f, 9f),
        Light(0.74f, 0.36f, 0.50f, 0.22f, 0.15f, 0.07f, 8f, 10f, bright = true),
        Light(0.55f, 0.05f, 0.45f, 0.25f, 0.22f, 0.04f, 13f, 11f),
    )
    private lateinit var top: Brush
    private lateinit var glows: List<Brush>
    private lateinit var fade: Brush

    override fun start() {
        val side = size.width
        top = glow(Color(art.palette.base), 0.95f, side * 0.95f)
        glows = lights.map { glow(Color(if (it.bright) art.palette.light else art.palette.accent), it.alpha, side * it.radius) }
        fade = shade(0.42f, 1f)
    }

    override fun DrawScope.paint(t: Float) {
        val side = size.width
        translate(size.width * 0.5f, size.height * 0.12f) { drawCircle(top, side * 0.95f, Offset.Zero) }
        lights.forEachIndexed { i, it ->
            translate(size.width * (it.x + it.moveX * sin(t / it.periodX)), size.height * (it.y + it.moveY * cos(t / it.periodY))) {
                drawCircle(glows[i], side * it.radius, Offset.Zero, blendMode = BlendMode.Plus)
            }
        }
        drawRect(fade)
    }
}

/** 2 · Capa viva: a capa desfocada chegando perto e se afastando. */
internal class CoverBackdrop(art: CoverArt) : Backdrop(art) {
    private lateinit var fade: Brush

    override fun start() {
        fade = shade(0.35f)
    }

    override fun DrawScope.paint(t: Float) {
        val zoom = 1.18f + 0.14f * sin(t / 5f)
        val side = maxOf(size.width, size.height) * zoom
        // o desvio nunca passa da sobra do zoom, para a borda da imagem não aparecer
        val room = minOf((side - size.width) / 2, (side - size.height) / 2)
        drawSquare(art.blurred, side, center + Offset(room * 0.9f * sin(t / 8f), room * 0.9f * cos(t / 11f)))
        drawRect(fade)
    }
}
