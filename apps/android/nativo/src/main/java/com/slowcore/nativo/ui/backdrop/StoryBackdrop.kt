package com.slowcore.nativo.ui.backdrop

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * N7.4: a base dos visuais com história (Mundo da Música, Mergulho e Desenhista). Tudo é desenhado numa folha de [WIDTH]
 * unidades de largura em que a onda da música começa em [GROUND], a mesma medida dos protótipos; aqui a folha encaixa na
 * tela, com a altura da onda de verdade. O que se repete na tela é um carimbo ([Stamp]) pronto, que a placa de vídeo só
 * pinta: formas novas a cada quadro pesam muito no moto g05.
 */
internal abstract class StoryBackdrop(art: CoverArt, protected val story: SongStory, protected val live: SceneLive) : Backdrop(art) {
    /** Pontos da tela por unidade, a largura e as pontas de cima e de baixo da tela em unidades. */
    protected var unit = 1f
        private set
    protected var wide = WIDTH
        private set
    protected var top = 0f
        private set
    protected var bottom = 0f
        private set
    protected var clock = 0f
        private set

    /** O tempo deste passo, parado com a música. */
    protected var passed = 0f
        private set
    /** A velocidade do efeito. */
    protected var rate = 1f
        private set
    protected val at: Float get() = if (still) stillAt else live.toldShown
    protected val mood: Mood get() = live.mood

    /** A miniatura do painel: um momento bonito, sem os lugares da tela. */
    var still = false
    protected abstract val stillAt: Float

    /** Ainda há o que desenhar com a música parada. */
    open val busy: Boolean get() = false

    protected val accent = art.palette.accent
    protected val second = art.palette.second

    final override fun move(seconds: Float, rate: Float) {
        passed = if (live.playing || still) seconds else 0f
        clock += passed
        this.rate = rate
        advance(seconds)
    }

    protected open fun advance(seconds: Float) = Unit

    protected fun spot(rect: Rect?): RectF? = rect?.takeUnless { still }?.let { RectF(it.left / unit, it.top / unit + top, it.right / unit, it.bottom / unit + top) }

    final override fun DrawScope.paint(t: Float) {
        val portrait = size.height > size.width
        unit = if (portrait || still) size.width / WIDTH else size.height / WIDTH
        wide = size.width / unit
        val high = size.height / unit
        top = GROUND - ground(high, portrait)
        bottom = top + high
        val canvas = drawContext.canvas.nativeCanvas
        val saved = canvas.save()
        canvas.scale(unit, unit)
        canvas.translate(0f, -top)
        canvas.scene()
        canvas.restoreToCount(saved)
    }

    /** Onde a onda começa, em unidades a partir do topo da tela. */
    protected open fun ground(high: Float, portrait: Boolean): Float =
        live.spots.wave?.takeUnless { still }?.let { it.top / unit } ?: (high * if (still) 0.96f else if (portrait) 0.6f else 0.86f)

    protected abstract fun Canvas.scene()

    /** Escurece em cima, atrás do relógio e dos botões, e embaixo, atrás dos controles. */
    protected fun Canvas.edges(color: Int, from: Float, to: Float) {
        if (!still) {
            fill.light = shadeTop.of(top, top + 95, fade(color, 0.58f), fade(color, 0f))
            drawRect(0f, top, wide, top + 95, fill)
        }
        fill.light = shadeBottom.of(from, to, fade(BG, 0f), BG)
        drawRect(0f, from, wide, bottom + 1, fill)
        fill.shader = null
    }

    private val shadeTop = Fade()
    private val shadeBottom = Fade()
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    protected val path = Path()

    protected inline fun Canvas.shape(color: Int, build: Path.() -> Unit) {
        path.rewind()
        path.build()
        fill.color = color
        drawPath(path, fill)
    }

    protected inline fun Canvas.trace(color: Int, width: Float, build: Path.() -> Unit) {
        path.rewind()
        path.build()
        line.color = color
        line.strokeWidth = width
        drawPath(path, line)
    }

    protected fun Canvas.dot(x: Float, y: Float, radius: Float, color: Int) {
        fill.color = color
        drawCircle(x, y, radius, fill)
    }

    companion object {
        const val WIDTH = 360f
        const val GROUND = 404f
        const val BG = 0xFF0E1016.toInt()
    }
}

/**
 * Antes do Android 10 a placa de vídeo não pinta malhas de triângulos ([Canvas.drawVertices]): a cena sai numa folha à
 * parte, menos fina, que depois vai inteira para a tela.
 */
internal class PlainSheet {
    private var sheet: Bitmap? = null
    private val place = RectF()
    private val smoothPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun draw(canvas: Canvas, still: Boolean, wide: Float, top: Float, bottom: Float, scene: (Canvas) -> Unit) {
        if (still || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return scene(canvas)
        val width = (wide * SCALE).roundToInt()
        val height = ((bottom - top) * SCALE).roundToInt()
        val sheet = sheet?.takeIf { it.width == width && it.height == height } ?: createBitmap(width, height).also { sheet = it }
        sheet.eraseColor(Color.TRANSPARENT)
        val on = Canvas(sheet)
        on.scale(SCALE, SCALE)
        on.translate(0f, -top)
        scene(on)
        place.set(0f, top, wide, bottom)
        canvas.drawBitmap(sheet, null, place, smoothPaint)
    }

    private companion object {
        /** Pontos da folha por unidade. */
        const val SCALE = 1.25f
    }
}

/** Um degradê de cima para baixo que só é refeito quando muda. */
internal class Fade {
    private var key = IntArray(0)
    private var from = 0f
    private var to = 0f
    private lateinit var shader: LinearGradient

    fun of(from: Float, to: Float, vararg colors: Int, stops: FloatArray? = null): Shader {
        if (from != this.from || to != this.to || !colors.contentEquals(key)) {
            this.from = from
            this.to = to
            key = colors
            shader = LinearGradient(0f, from, 0f, to, colors, stops, Shader.TileMode.CLAMP)
        }
        return shader
    }
}

/** O degradê sem a transparência que sobrou da cor anterior. */
internal var Paint.light: Shader?
    get() = shader
    set(value) {
        color = WHITE
        shader = value
    }

/** Uma forma pronta, de uma cor só, escolhida na hora de pintar. [box] é o lugar dela em unidades. */
internal class Stamp(private val mask: Bitmap, private val box: RectF) {
    fun draw(canvas: Canvas, paint: Paint) = canvas.drawBitmap(mask, null, box, paint)

    fun draw(canvas: Canvas, x: Float, y: Float, scaleX: Float, scaleY: Float, paint: Paint) {
        if (scaleX < 0) {
            // um lugar com a esquerda depois da direita não desenha nada: espelha a folha inteira
            canvas.withSave {
                translate(x, y)
                scale(scaleX, scaleY)
                draw(this, paint)
            }
            return
        }
        place.set(x + box.left * scaleX, y + box.top * scaleY, x + box.right * scaleX, y + box.bottom * scaleY)
        canvas.drawBitmap(mask, null, place, paint)
    }

    companion object {
        private val place = RectF()

        inline fun of(box: RectF, density: Float, draw: Canvas.(Paint) -> Unit): Stamp {
            val mask = createBitmap((box.width() * density).roundToInt().coerceAtLeast(1), (box.height() * density).roundToInt().coerceAtLeast(1), Bitmap.Config.ALPHA_8)
            Canvas(mask).apply {
                scale(mask.width / box.width(), mask.height / box.height())
                translate(-box.left, -box.top)
                draw(Paint(Paint.ANTI_ALIAS_FLAG))
            }
            return Stamp(mask, box)
        }

        /** Uma imagem quadrada feita de uma conta: a opacidade em cada ponto, de -1 a 1 para os lados e para baixo. */
        fun of(side: Int, box: RectF, alpha: (Float, Float) -> Float): Stamp {
            val mask = createBitmap(side, side, Bitmap.Config.ALPHA_8)
            val bytes = ByteArray(mask.rowBytes * side)
            for (y in 0 until side) for (x in 0 until side) {
                bytes[y * mask.rowBytes + x] = (alpha((x + 0.5f) / side * 2 - 1, (y + 0.5f) / side * 2 - 1).coerceIn(0f, 1f) * 255).roundToInt().toByte()
            }
            mask.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
            return Stamp(mask, box)
        }
    }
}

/** As luzes redondas, todas do mesmo carimbo. */
internal object Glow {
    private val stamp = Stamp.of(128, RectF(-1f, -1f, 1f, 1f)) { x, y ->
        val r = hypot(x, y)
        if (r < 0.4f) lerp(1f, 0.35f, r / 0.4f) else lerp(0.35f, 0f, ((r - 0.4f) / 0.6f).coerceAtMost(1f))
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val screen = PorterDuffXfermode(PorterDuff.Mode.SCREEN)

    fun Canvas.glow(x: Float, y: Float, radius: Float, color: Int, alpha: Float, flat: Float = 1f, light: Boolean = false) {
        if (alpha <= 0.004f || radius <= 0) return
        paint.color = fade(color, alpha)
        paint.xfermode = if (light) screen else null
        stamp.draw(this, x, y, radius, radius * flat, paint)
    }
}

/** Uma cor com a opacidade trocada (0 a 1). */
internal fun fade(color: Int, alpha: Float): Int = (color and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24)

internal fun blend(a: Int, b: Int, t: Float): Int = rgb(
    lerp((a shr 16 and 0xFF).toFloat(), (b shr 16 and 0xFF).toFloat(), t),
    lerp((a shr 8 and 0xFF).toFloat(), (b shr 8 and 0xFF).toFloat(), t),
    lerp((a and 0xFF).toFloat(), (b and 0xFF).toFloat(), t),
)

internal fun dim(color: Int, by: Float): Int = rgb((color shr 16 and 0xFF) * by, (color shr 8 and 0xFF) * by, (color and 0xFF) * by)

internal fun rgb(r: Float, g: Float, b: Float): Int =
    (0xFF shl 24) or (r.coerceIn(0f, 255f).toInt() shl 16) or (g.coerceIn(0f, 255f).toInt() shl 8) or b.coerceIn(0f, 255f).toInt()

internal const val WHITE = -1

/**
 * Um desenho comprido (o relevo da música inteira), feito em pedaços de [long] unidades só quando chegam na tela. [box] é o
 * lugar de cada pedaço a partir do começo dele, com uma sobra que encosta no vizinho.
 */
internal class Strip(val long: Float, private val density: Float, private val box: RectF, private val draw: Canvas.(from: Float, Paint) -> Unit) {
    private val pieces = LruCache<Int, Stamp>(8)

    private fun piece(index: Int): Stamp = pieces[index] ?: Stamp.of(box, density) { draw(index * long, it) }.also { pieces.put(index, it) }

    /** Os pedaços à vista de [from] até [to]; [each] recebe cada um e o lugar dele. */
    inline fun each(from: Float, to: Float, each: (Stamp, Float) -> Unit) {
        for (i in floor(from / long).toInt()..floor(to / long).toInt()) each(at(i), i * long - from)
    }

    fun at(index: Int): Stamp = piece(index)
}
