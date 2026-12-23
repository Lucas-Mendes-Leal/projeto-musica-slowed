package com.slowcore.nativo.ui.backdrop.performer

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * N7.5: a tinta. Tudo o que se move na cena vira triângulos com a cor em cada ponta, juntos numa lista que a placa de vídeo
 * pinta de uma vez ([flush]). Formas comuns (`Path`), novas a cada quadro, pesam demais num celular de entrada. A borda
 * macia é uma faixa fina que some até o transparente.
 */
internal open class InkMesh {
    protected var points = FloatArray(1 shl 14)
    protected var colors = IntArray(1 shl 13)
    protected var order = ShortArray(3 shl 13)
    protected var used = 0
        private set
    protected var corners = 0
        private set
    private val plain by lazy { Paint().apply { color = WHITE } }
    private val light by lazy {
        Paint().apply {
            color = WHITE
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        }
    }

    lateinit var canvas: Canvas

    /** Metade da borda macia agora: menor quando o desenho está ampliado. */
    var soft = SOFT
        protected set

    /** Com [bright], as cores se somam ao que está embaixo, como luz. */
    open fun flush(bright: Boolean = false) {
        if (corners > 0) canvas.drawVertices(Canvas.VertexMode.TRIANGLES, used * 2, points, 0, null, 0, colors, 0, order, 0, corners, if (bright) light else plain)
        used = 0
        corners = 0
    }

    protected open fun point(x: Float, y: Float, color: Int): Int {
        if (used == colors.size) {
            points = points.copyOf(points.size * 2)
            colors = colors.copyOf(colors.size * 2)
        }
        points[used * 2] = x
        points[used * 2 + 1] = y
        colors[used] = color
        return used++
    }

    protected fun triangle(a: Int, b: Int, c: Int) {
        if (corners + 3 > order.size) order = order.copyOf(order.size * 2)
        order[corners++] = a.toShort()
        order[corners++] = b.toShort()
        order[corners++] = c.toShort()
    }

    protected fun quad(a: Int, b: Int, c: Int, d: Int) {
        triangle(a, b, c)
        triangle(b, d, c)
    }

    /** Cabem 65 mil pontos numa lista; perto disso, pinta o que já tem. */
    fun room() {
        if (used > 50_000) flush()
    }

    // ---- uma tira, linha por linha ----

    private var before = -1

    fun begin() {
        room()
        before = -1
    }

    /** Mais uma linha da tira, da esquerda para a direita. A borda vai de [inside] para dentro até [outside] para fora. */
    fun row(lx: Float, ly: Float, rx: Float, ry: Float, left: Int, right: Int, outside: Float = soft, inside: Float = soft) {
        val dx = lx - rx
        val dy = ly - ry
        val wide = hypot(dx, dy)
        val nx = if (wide > 1e-4f) dx / wide else 0f
        val ny = if (wide > 1e-4f) dy / wide else 0f
        val deep = min(inside, wide / 2)
        // mais fina do que a borda: fica mais clara em vez de mais grossa
        val strong = if (inside > 0 && wide < inside * 2) wide / (inside * 2) else 1f
        val a = if (strong < 1) faint(left, strong) else left
        val b = if (strong < 1) faint(right, strong) else right
        val i = point(lx + nx * outside, ly + ny * outside, left and 0xFFFFFF)
        point(lx - nx * deep, ly - ny * deep, a)
        point(rx + nx * deep, ry + ny * deep, b)
        point(rx - nx * outside, ry - ny * outside, right and 0xFFFFFF)
        if (before >= 0) for (k in 0..2) quad(before + k, before + k + 1, i + k, i + k + 1)
        before = i
    }

    // ---- formas prontas ----

    /** Um contorno fechado e macio que passa pelos [n] pontos, visto inteiro do meio dele. A cor vem de [ink] pela altura. */
    fun blob(xs: FloatArray, ys: FloatArray, n: Int, ink: Ink, split: Int = 3) {
        room()
        var cx = 0f
        var cy = 0f
        for (i in 0 until n) {
            cx += xs[i]
            cy += ys[i]
        }
        cx /= n
        cy /= n
        val middle = point(cx, cy, ink.at(cy))
        val first = used
        for (i in 0 until n) {
            val a = (i + n - 1) % n
            val c = (i + 1) % n
            val d = (i + 2) % n
            for (k in 0 until split) {
                val t = k / split.toFloat()
                rim(spline(xs[a], xs[i], xs[c], xs[d], t), spline(ys[a], ys[i], ys[c], ys[d], t), cx, cy, ink)
            }
        }
        close(middle, first)
    }

    private fun rim(x: Float, y: Float, cx: Float, cy: Float, ink: Ink) {
        val dx = x - cx
        val dy = y - cy
        val far = max(0.01f, hypot(dx, dy))
        val inner = min(soft, far) / far
        val color = ink.at(y)
        point(x - dx * inner, y - dy * inner, color)
        point(x + dx / far * soft, y + dy / far * soft, color and 0xFFFFFF)
    }

    private fun close(middle: Int, first: Int) {
        val n = (used - first) / 2
        for (i in 0 until n) {
            val a = first + i * 2
            val b = first + (i + 1) % n * 2
            triangle(middle, a, b)
            quad(a, a + 1, b, b + 1)
        }
    }

    private val one = Ink()

    fun ellipse(x: Float, y: Float, rx: Float, ry: Float, color: Int, turn: Float = 0f) {
        if (rx > 0 && color ushr 24 != 0) ellipse(x, y, rx, ry, one.flat(color), turn)
    }

    fun ellipse(x: Float, y: Float, rx: Float, ry: Float, ink: Ink, turn: Float = 0f) {
        room()
        val n = if (rx > 40) 40 else if (rx > 12) 24 else if (rx > 4) 14 else 9
        val c = cos(turn)
        val s = sin(turn)
        val middle = point(x, y, ink.at(y))
        val first = used
        for (i in 0 until n) {
            val a = i * TAU / n
            val u = cos(a) * rx
            val v = sin(a) * ry
            rim(x + u * c - v * s, y + u * s + v * c, x, y, ink)
        }
        close(middle, first)
    }

    fun dot(x: Float, y: Float, radius: Float, color: Int) = ellipse(x, y, radius, radius, color)

    /** Um aro. [from] e [long] em voltas desenham só um pedaço. */
    fun ring(x: Float, y: Float, rx: Float, ry: Float, width: Float, color: Int) {
        if (color ushr 24 == 0 || width <= 0) return
        begin()
        val n = if (rx > 40) 44 else if (rx > 8) 22 else 12
        val half = width / 2
        for (i in 0..n) {
            val a = i * TAU / n
            val c = cos(a)
            val s = sin(a)
            row(x + c * (rx + half), y + s * (ry + half), x + c * max(0f, rx - half), y + s * max(0f, ry - half), color, color)
        }
    }

    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, from: Int, to: Int = from) {
        val dx = x1 - x0
        val dy = y1 - y0
        val far = hypot(dx, dy)
        if (far < 1e-3f) return
        val nx = -dy / far * width / 2
        val ny = dx / far * width / 2
        begin()
        row(x0 + nx, y0 + ny, x0 - nx, y0 - ny, from, from)
        row(x1 + nx, y1 + ny, x1 - nx, y1 - ny, to, to)
    }

    /** Uma luz redonda, forte no meio. */
    fun glow(x: Float, y: Float, radius: Float, color: Int, alpha: Float, flat: Float = 1f) {
        if (alpha <= 0.003f || radius <= 0) return
        halo(x, y, floatArrayOf4(0f, 0.4f, 1f), intArrayOf3(fade(color, alpha), fade(color, alpha * 0.35f), fade(color, 0f)), radius, flat, 3)
    }

    /** Anéis de cor do meio para fora: [stops] em partes de [radius]. */
    fun halo(x: Float, y: Float, stops: FloatArray, tones: IntArray, radius: Float, flat: Float, n: Int) {
        room()
        val sides = if (radius > 60) 36 else 20
        val middle = point(x, y, tones[0])
        val first = used
        for (r in 0 until n) if (stops[r] > 0) for (i in 0 until sides) {
            val a = i * TAU / sides
            point(x + cos(a) * radius * stops[r], y + sin(a) * radius * stops[r] * flat, tones[r])
        }
        val rings = (used - first) / sides
        for (i in 0 until sides) {
            val j = (i + 1) % sides
            triangle(middle, first + i, first + j)
            for (r in 1 until rings) quad(first + (r - 1) * sides + i, first + r * sides + i, first + (r - 1) * sides + j, first + r * sides + j)
        }
    }

    /** Escurece em volta: nada até [inner], toda a cor de [outer] em diante. */
    fun vignette(x: Float, y: Float, inner: Float, outer: Float, color: Int) {
        room()
        val none = color and 0xFFFFFF
        val first = used
        for (i in 0 until 36) {
            val c = cos(i * TAU / 36)
            val s = sin(i * TAU / 36)
            point(x + c * inner, y + s * inner, none)
            point(x + c * outer, y + s * outer, color)
            point(x + c * 1600, y + s * 1600, color)
        }
        for (i in 0 until 36) for (r in 0..1) quad(first + i * 3 + r, first + i * 3 + r + 1, first + (i + 1) % 36 * 3 + r, first + (i + 1) % 36 * 3 + r + 1)
    }

    private val threeStops = FloatArray(3)
    private val threeTones = IntArray(3)
    private fun floatArrayOf4(a: Float, b: Float, c: Float) = threeStops.also {
        it[0] = a
        it[1] = b
        it[2] = c
    }
    private fun intArrayOf3(a: Int, b: Int, c: Int) = threeTones.also {
        it[0] = a
        it[1] = b
        it[2] = c
    }

    /** Quatro pontas, cada uma com a sua cor, sem borda macia: em cima à esquerda, à direita, embaixo à esquerda, à direita. */
    fun patch(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, a: Int, b: Int, c: Int, d: Int) {
        room()
        val i = point(x0, y0, a)
        point(x1, y1, b)
        point(x2, y2, c)
        point(x3, y3, d)
        quad(i, i + 1, i + 2, i + 3)
    }

    fun box(left: Float, top: Float, right: Float, bottom: Float, above: Int, below: Int = above) = patch(left, top, right, top, left, bottom, right, bottom, above, above, below, below)

    /** Um leque que sai de um ponto e some na ponta: raios e canhões de luz. */
    fun beam(x: Float, y: Float, x1: Float, y1: Float, x2: Float, y2: Float, color: Int) {
        room()
        triangle(point(x, y, color), point(x1, y1, color and 0xFFFFFF), point(x2, y2, color and 0xFFFFFF))
    }

    // ---- a pincelada ----

    /** O caminho da próxima pincelada. */
    val px = FloatArray(MOST)
    val py = FloatArray(MOST)
    var length = 0

    fun path() {
        length = 0
    }

    fun to(x: Float, y: Float) {
        if (length == MOST) return
        px[length] = x
        py[length++] = y
    }

    private val lx = FloatArray(MOST)
    private val ly = FloatArray(MOST)
    private val rx = FloatArray(MOST)
    private val ry = FloatArray(MOST)

    /**
     * Uma pincelada por [px] e [py]: [width] diz a largura em cada parte (0 a 1), [torn] rasga a borda e [dry] deixa falhas
     * da cor [gap].
     */
    inline fun stroke(color: Int, torn: Float = 0f, seed: Float = 0f, dry: Float = 0f, gap: Int = 0, width: (Float) -> Float) {
        if (length < 2) return
        begin()
        for (i in 0 until length) edge(i, width(i / (length - 1f)), color, torn, seed)
        if (dry > 0.02f) gaps(seed, dry, gap)
    }

    fun edge(i: Int, width: Float, color: Int, torn: Float, seed: Float) {
        val a = max(0, i - 1)
        val b = min(length - 1, i + 1)
        val dx = px[b] - px[a]
        val dy = py[b] - py[a]
        val far = hypot(dx, dy).let { if (it == 0f) 1f else it }
        val half = width / 2
        val l = if (torn > 0) half * (1 + torn * noise(seed + i * 1.3f)) else half
        val r = if (torn > 0) half * (1 + torn * noise(seed + 300 + i * 1.3f)) else half
        lx[i] = px[i] - dy / far * l
        ly[i] = py[i] + dx / far * l
        rx[i] = px[i] + dy / far * r
        ry[i] = py[i] - dx / far * r
        row(lx[i], ly[i], rx[i], ry[i], color, color)
    }

    fun gaps(seed: Float, dry: Float, gap: Int) {
        for (k in 0..2) {
            val off = 0.5f + (k - 1) * 0.27f + noise(seed + k * 9) * 0.1f
            val from = floor(length * (0.34f + 0.2f * noise(seed + k * 7 + 3))).toInt()
            val to = floor(length * (0.94f - 0.12f * k)).toInt()
            if (to - from < 2) continue
            var on = false
            var x0 = 0f
            var y0 = 0f
            for (i in max(0, from) until to) {
                val x = lx[i] + (rx[i] - lx[i]) * off
                val y = ly[i] + (ry[i] - ly[i]) * off
                val now = noise(seed + k * 31 + i * 0.7f) < dry * 1.7f - 0.9f
                if (now && on) line(x0, y0, x, y, 0.6f + dry * 0.9f, gap)
                on = now
                x0 = x
                y0 = y
            }
        }
    }

    /** Uma mancha com pingos em volta. */
    fun splat(x: Float, y: Float, radius: Float, color: Int, seed: Float, drops: Int, toward: Float = 0f, spread: Float = TAU) {
        val n = 18
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) {
            val a = i * TAU / n
            val k = radius * (0.72f + 0.5f * abs(noise(seed + i * 2.1f)))
            xs[i] = x + cos(a) * k
            ys[i] = y + sin(a) * k
        }
        blob(xs, ys, n, one.flat(color), split = 1)
        for (i in 0 until drops) {
            val a = toward + noise(seed + i * 3.7f) * spread / 2 * 1.3f
            val far = radius * (1.1f + 3.4f * abs(noise(seed + 50 + i * 2.9f)))
            val r = radius * (0.05f + 0.24f * abs(noise(seed + 90 + i * 1.7f)))
            ellipse(x + cos(a) * far, y + sin(a) * far, r * (1.2f + 1.6f * abs(noise(seed + i))), r, color, a)
        }
    }

    companion object {
        /** Metade da borda macia, em unidades da folha: a borda toda tem perto de um ponto da tela. */
        const val SOFT = 0.3f
        const val MOST = 96
        const val TAU = (2 * PI).toFloat()

        private val NOISE = Dice(77).let { d -> FloatArray(1024) { (d.next() * 2 - 1).toFloat() } }

        /** Um sobe e desce suave de -1 a 1, sempre o mesmo. */
        fun noise(x: Float): Float {
            val i = floor(x).toInt()
            val f = x - i
            return lerp(NOISE[i and 1023], NOISE[(i + 1) and 1023], f * f * (3 - 2 * f))
        }

        private fun faint(color: Int, by: Float): Int = (color and 0xFFFFFF) or (((color ushr 24) * by).toInt() shl 24)

        fun spline(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
            val t2 = t * t
            val t3 = t2 * t
            return 0.5f * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (3 * b - a - 3 * c + d) * t3)
        }

        /** Fina nas pontas e larga em [at]. */
        fun taper(u: Float, start: Float, middle: Float, end: Float, at: Float = 0.4f): Float =
            if (u < at) lerp(start, middle, smooth(0f, at, u)) else lerp(middle, end, smooth(at, 1f, u))
    }
}

/** A cor de uma forma: uma só, ou um degradê de cima para baixo. */
internal class Ink {
    private val tones = IntArray(STEPS + 1)
    private var top = 0f
    private var high = 1f
    private var single = true

    fun flat(color: Int): Ink {
        single = true
        tones[0] = color
        return this
    }

    /** Quatro cores: a segunda e a terceira nas alturas [second] e [third] (0 a 1). */
    fun ramp(top: Float, bottom: Float, a: Int, b: Int, c: Int, d: Int, second: Float, third: Float) {
        single = false
        this.top = top
        high = max(1f, bottom - top)
        for (i in 0..STEPS) {
            val u = i / STEPS.toFloat()
            tones[i] = when {
                u < second -> tone(a, b, u / second)
                u < third -> tone(b, c, (u - second) / (third - second))
                else -> tone(c, d, (u - third) / max(0.001f, 1 - third))
            }
        }
    }

    fun at(y: Float): Int = if (single) tones[0] else tones[((y - top) / high * STEPS).toInt().coerceIn(0, STEPS)]

    private companion object {
        const val STEPS = 48
    }
}

/** A mistura de duas cores sem transparência. */
internal fun tone(a: Int, b: Int, t: Float): Int {
    val k = (t.coerceIn(0f, 1f) * 256).toInt()
    val r = (a shr 16 and 0xFF) + (((b shr 16 and 0xFF) - (a shr 16 and 0xFF)) * k shr 8)
    val g = (a shr 8 and 0xFF) + (((b shr 8 and 0xFF) - (a shr 8 and 0xFF)) * k shr 8)
    val u = (a and 0xFF) + (((b and 0xFF) - (a and 0xFF)) * k shr 8)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or u
}
