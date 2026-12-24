package com.slowcore.nativo.ui.backdrop.world

import android.graphics.Canvas
import android.graphics.Paint
import com.slowcore.nativo.ui.backdrop.StoryBackdrop.Companion.BG
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.performer.InkMesh
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * N7.6: o pincel do Mundo da Música: a malha de tinta do Intérprete ([InkMesh]) com lugar, tamanho e giro ([at]), desenhos
 * cheios de qualquer contorno ([fill]), o filtro de cor da cena inteira ([grade]) e o espelho d'água ([mirrored]).
 */
internal class Brush : InkMesh() {
    // ---- lugar, tamanho e giro ----

    private var xx = 1f
    private var xy = 0f
    private var yx = 0f
    private var yy = 1f
    private var ox = 0f
    private var oy = 0f
    private var size = 1f
    private var alpha = 1f
    private val saved = FloatArray(8 * 12)
    private var depth = 0
    var grade: Grade? = null

    override fun point(x: Float, y: Float, color: Int): Int {
        var c = grade?.of(color) ?: color
        if (alpha < 1) c = (c and 0xFFFFFF) or (((c ushr 24) * alpha).toInt() shl 24)
        return super.point(x * xx + y * yx + ox, x * xy + y * yy + oy, c)
    }

    fun push() {
        val i = depth++ * 8
        saved[i] = xx
        saved[i + 1] = xy
        saved[i + 2] = yx
        saved[i + 3] = yy
        saved[i + 4] = ox
        saved[i + 5] = oy
        saved[i + 6] = size
        saved[i + 7] = alpha
    }

    fun pop() {
        val i = --depth * 8
        xx = saved[i]
        xy = saved[i + 1]
        yx = saved[i + 2]
        yy = saved[i + 3]
        ox = saved[i + 4]
        oy = saved[i + 5]
        size = saved[i + 6]
        alpha = saved[i + 7]
        soft = SOFT / size
    }

    fun move(x: Float, y: Float, scale: Float, turn: Float) {
        ox += x * xx + y * yx
        oy += x * xy + y * yy
        val c = cos(turn) * scale
        val s = sin(turn) * scale
        val ax = xx * c + yx * s
        val ay = xy * c + yy * s
        yx = yx * c - xx * s
        yy = yy * c - xy * s
        xx = ax
        xy = ay
        size *= scale
        soft = SOFT / size.coerceAtLeast(0.05f)
    }

    fun thin(by: Float) {
        alpha *= by.coerceIn(0f, 1f)
    }

    inline fun at(x: Float, y: Float, scale: Float = 1f, turn: Float = 0f, draw: () -> Unit) {
        push()
        move(x, y, scale, turn)
        draw()
        pop()
    }

    /** Estica cada eixo por conta própria; negativo espelha. */
    fun stretch(sx: Float, sy: Float) {
        xx *= sx
        xy *= sx
        yx *= sy
        yy *= sy
        size *= max(abs(sx), abs(sy))
        soft = SOFT / size.coerceAtLeast(0.05f)
    }

    inline fun at(x: Float, y: Float, sx: Float, sy: Float, turn: Float, draw: () -> Unit) {
        push()
        move(x, y, 1f, turn)
        stretch(sx, sy)
        draw()
        pop()
    }

    /** Tudo em [draw] com a opacidade [by]. */
    inline fun ghost(by: Float, draw: () -> Unit) {
        push()
        thin(by)
        draw()
        pop()
    }

    /** As cores de [draw] se somam ao que está embaixo. */
    inline fun light(draw: () -> Unit) {
        flush()
        draw()
        flush(bright = true)
    }

    // ---- o contorno: [path], [to] e estas curvas ----

    fun go(x: Float, y: Float) {
        path()
        to(x, y)
    }

    private fun parts(far: Float) = ceil(sqrt(far * size) * 0.9f).toInt().coerceIn(3, 14)

    /** Até [x], [y], puxado pelo ponto [cx], [cy]. */
    fun curve(cx: Float, cy: Float, x: Float, y: Float) {
        val x0 = px[length - 1]
        val y0 = py[length - 1]
        val n = parts(hypot(cx - x0, cy - y0) + hypot(x - cx, y - cy))
        for (i in 1..n) {
            val t = i / n.toFloat()
            val s = 1 - t
            to(s * s * x0 + 2 * s * t * cx + t * t * x, s * s * y0 + 2 * s * t * cy + t * t * y)
        }
    }

    fun bend(ax: Float, ay: Float, bx: Float, by: Float, x: Float, y: Float) {
        val x0 = px[length - 1]
        val y0 = py[length - 1]
        val n = parts(hypot(ax - x0, ay - y0) + hypot(bx - ax, by - ay) + hypot(x - bx, y - by))
        for (i in 1..n) {
            val t = i / n.toFloat()
            val s = 1 - t
            val a = s * s * s
            val b = 3 * s * s * t
            val c = 3 * s * t * t
            val d = t * t * t
            to(a * x0 + b * ax + c * bx + d * x, a * y0 + b * ay + c * by + d * y)
        }
    }

    fun arc(x: Float, y: Float, rx: Float, ry: Float, from: Float, until: Float) {
        val n = ceil(abs(until - from) / TAU * (10 + 3.2f * sqrt(max(rx, ry) * size))).toInt().coerceIn(3, 60)
        for (i in 0..n) {
            val a = from + (until - from) * i / n
            to(x + cos(a) * rx, y + sin(a) * ry)
        }
    }

    /** Um cartão de cantos redondos. */
    fun card(left: Float, top: Float, right: Float, bottom: Float, r: Float, color: Int, alpha: Float = 1f) {
        path()
        val q = TAU / 4
        arc(right - r, top + r, r, r, -q, 0f)
        arc(right - r, bottom - r, r, r, 0f, q)
        arc(left + r, bottom - r, r, r, q, 2 * q)
        arc(left + r, top + r, r, r, 2 * q, 3 * q)
        fill(color, alpha)
    }

    /** O contorno em linha. */
    fun wire(color: Int, alpha: Float, width: Float) {
        if (alpha > 0.004f) stroke(fade(color, alpha)) { width }
    }

    /** O contorno cheio, de uma cor. */
    fun fill(color: Int, alpha: Float = 1f) {
        if (alpha > 0.004f) paint(fade(color, alpha), null)
    }

    fun fill(shade: Shade) = paint(0, shade)

    private val near = IntArray(MOST)

    private fun paint(color: Int, shade: Shade?) {
        var n = length
        while (n > 2 && abs(px[n - 1] - px[0]) + abs(py[n - 1] - py[0]) < 1e-3f) n--
        if (n < 3) return
        room()
        var area = 0f
        var cx = 0f
        var cy = 0f
        for (i in 0 until n) {
            val j = if (i + 1 == n) 0 else i + 1
            area += px[i] * py[j] - px[j] * py[i]
            cx += px[i]
            cy += py[i]
        }
        cx /= n
        cy /= n
        val way = if (area < 0) -1f else 1f
        val first = used
        for (i in 0 until n) point(px[i], py[i], shade?.at(py[i]) ?: color)
        // a borda macia, para fora
        val edge = used
        for (i in 0 until n) {
            val a = if (i == 0) n - 1 else i - 1
            val b = if (i + 1 == n) 0 else i + 1
            val dx = px[b] - px[a]
            val dy = py[b] - py[a]
            val far = hypot(dx, dy).coerceAtLeast(1e-3f)
            point(px[i] + dy / far * soft * 2 * way, py[i] - dx / far * soft * 2 * way, (shade?.at(py[i]) ?: color) and 0xFFFFFF)
        }
        for (i in 0 until n) {
            val j = if (i + 1 == n) 0 else i + 1
            quad(first + i, edge + i, first + j, edge + j)
        }
        var star = true
        for (i in 0 until n) {
            val j = if (i + 1 == n) 0 else i + 1
            if (((px[i] - cx) * (py[j] - cy) - (px[j] - cx) * (py[i] - cy)) * way < -1e-4f) {
                star = false
                break
            }
        }
        if (star) {
            val middle = point(cx, cy, shade?.at(cy) ?: color)
            for (i in 0 until n) triangle(middle, first + i, first + if (i + 1 == n) 0 else i + 1)
        } else clip(n, first, way)
    }

    /** Um contorno que não se vê inteiro do meio: corta uma ponta de cada vez. */
    private fun clip(size: Int, first: Int, way: Float) {
        var n = size
        for (i in 0 until n) near[i] = i
        var i = 0
        var tries = 0
        while (n > 3 && tries < n) {
            val a = near[(i + n - 1) % n]
            val b = near[i % n]
            val c = near[(i + 1) % n]
            if (ear(a, b, c, n, way)) {
                triangle(first + a, first + b, first + c)
                val at = i % n
                for (k in at until n - 1) near[k] = near[k + 1]
                n--
                tries = 0
            } else {
                i++
                tries++
            }
            i %= n
        }
        if (n == 3) triangle(first + near[0], first + near[1], first + near[2])
    }

    private fun cross(a: Int, b: Int, c: Int) = (px[b] - px[a]) * (py[c] - py[a]) - (py[b] - py[a]) * (px[c] - px[a])

    private fun ear(a: Int, b: Int, c: Int, n: Int, way: Float): Boolean {
        if (cross(a, b, c) * way < 0) return false
        for (k in 0 until n) {
            val p = near[k]
            if (p == a || p == b || p == c) continue
            if (cross(a, b, p) * way > 0 && cross(b, c, p) * way > 0 && cross(c, a, p) * way > 0) return false
        }
        return true
    }

    // ---- formas ----

    fun dot(x: Float, y: Float, radius: Float, color: Int, alpha: Float) {
        if (alpha > 0.004f) ellipse(x, y, radius, radius, fade(color, alpha))
    }

    fun oval(x: Float, y: Float, rx: Float, ry: Float, color: Int, alpha: Float = 1f, turn: Float = 0f) {
        if (alpha > 0.004f) ellipse(x, y, rx, ry, fade(color, alpha), turn)
    }

    /** Uma linha de pontas redondas, para braços e pernas. */
    fun limb(width: Float, color: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        line(x0, y0, x1, y1, width, color)
        ellipse(x0, y0, width / 2, width / 2, color)
        ellipse(x1, y1, width / 2, width / 2, color)
    }

    fun limb(width: Float, color: Int, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float) {
        limb(width, color, x0, y0, x1, y1)
        line(x1, y1, x2, y2, width, color)
        ellipse(x2, y2, width / 2, width / 2, color)
    }

    /** Um ponto de luz bem pequeno: só o meio e quatro pontas que somem. */
    fun spark(x: Float, y: Float, radius: Float, color: Int, alpha: Float) {
        if (alpha <= 0.01f) return
        room()
        val none = color and 0xFFFFFF
        val r = radius * 1.9f
        val i = point(x, y, fade(color, alpha))
        point(x - r, y, none)
        point(x, y - r, none)
        point(x + r, y, none)
        point(x, y + r, none)
        for (k in 1..4) triangle(i, i + k, i + if (k == 4) 1 else k + 1)
    }

    /** Um retângulo de borda macia. */
    fun bar(left: Float, top: Float, right: Float, bottom: Float, color: Int, alpha: Float = 1f) {
        if (alpha > 0.004f) line((left + right) / 2, top, (left + right) / 2, bottom, right - left, fade(color, alpha))
    }

    private val stops = floatArrayOf(0.22f, 0.52f, 1f)

    /** Uma luz redonda; as pequenas têm menos lados. */
    fun lamp(x: Float, y: Float, radius: Float, color: Int, alpha: Float, flat: Float = 1f) {
        if (alpha <= 0.006f || radius <= 0) return
        room()
        val sides = (radius * size).let { if (it < 9) 7 else if (it < 26) 10 else if (it < 70) 16 else 24 }
        val middle = point(x, y, fade(color, alpha))
        val first = used
        for (r in 0..2) {
            val tone = fade(color, alpha * GLOW[r])
            for (i in 0 until sides) {
                val a = i * TAU / sides
                point(x + cos(a) * radius * stops[r], y + sin(a) * radius * stops[r] * flat, tone)
            }
        }
        for (i in 0 until sides) {
            val j = if (i + 1 == sides) 0 else i + 1
            triangle(middle, first + i, first + j)
            for (r in 1..2) quad(first + (r - 1) * sides + i, first + r * sides + i, first + (r - 1) * sides + j, first + r * sides + j)
        }
    }

    private var rows = 0
    private var last = -1

    /** Uma cortina, coluna por coluna: cheia de [begin] até o fundo, com as cores de [shade] e a borda de cima macia. */
    fun drape() {
        room()
        last = -1
    }

    fun drape(x: Float, y: Float, shade: Shade, bottom: Float) {
        val tone = shade.at(y)
        val i = point(x, y - soft * 2, tone and 0xFFFFFF)
        point(x, y, tone)
        rows = 2
        for (k in 1 until shade.count) {
            point(x, max(y, min(bottom, shade.place(k))), shade.at(max(y, shade.place(k))))
            rows++
        }
        point(x, max(y, bottom), shade.at(bottom))
        rows++
        if (last >= 0) for (k in 0 until rows - 1) quad(last + k, last + k + 1, i + k, i + k + 1)
        last = i
    }

    /** Uma dobra de luz de pé: some em cima e embaixo e brilha em [middle]. */
    fun pleat(x: Float, top: Float, middle: Float, bottom: Float, color: Int) {
        val i = point(x, top, color and 0xFFFFFF)
        point(x, middle, color)
        point(x, bottom, color and 0xFFFFFF)
        if (last >= 0) for (k in 0..1) quad(last + k, last + k + 1, i + k, i + k + 1)
        last = i
    }

    /** Uma lista com a cor de cada ponta, deitada: some para os dois lados. */
    fun streak(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int) {
        val mx = (x0 + x1) / 2
        val my = (y0 + y1) / 2
        line(x0, y0, mx, my, width, color and 0xFFFFFF, color)
        line(mx, my, x1, y1, width, color, color and 0xFFFFFF)
    }

    /** Um facho de luz do ponto zero para a direita: forte no meio, some para os lados e na ponta. [spread] = meia largura por unidade. */
    fun fan(long: Float, spread: Float, color: Int, alpha: Float) {
        if (alpha <= 0.004f) return
        val none = color and 0xFFFFFF
        val from = 3f
        for (i in 0 until RAYS) {
            val a = i * 2f / RAYS - 1
            val c = (i + 1) * 2f / RAYS - 1
            val strong = fade(color, alpha * (1 - a * a) * (1 - a * a))
            val next = fade(color, alpha * (1 - c * c) * (1 - c * c))
            val half = long * 0.45f
            val u = fade(strong, (strong ushr 24) / 255f * 0.42f)
            val v = fade(next, (next ushr 24) / 255f * 0.42f)
            patch(from, from * a * spread, from, from * c * spread, half, half * a * spread, half, half * c * spread, strong, next, u, v)
            patch(half, half * a * spread, half, half * c * spread, long, long * a * spread, long, long * c * spread, u, v, none, none)
        }
    }

    /** Uma folha de quadradinhos, com uma cor em cada canto: o escuro do Mergulho. */
    fun sheet(x: Float, y: Float, cell: Float, across: Int, rows: Int, colors: IntArray) {
        room()
        val first = used
        for (j in 0..rows) for (i in 0..across) point(x + i * cell, y + j * cell, colors[j * (across + 1) + i])
        for (j in 0 until rows) for (i in 0 until across) {
            val a = first + j * (across + 1) + i
            // onde não há escuro, nada a pintar
            if ((colors[a - first] or colors[a - first + 1] or colors[a - first + across + 1] or colors[a - first + across + 2]) ushr 24 != 0) quad(a, a + 1, a + across + 1, a + across + 2)
        }
    }

    // ---- letreiros: o texto entra depois da tinta que já foi pintada ----

    private class Sign(val text: String, val x: Float, val y: Float, val size: Float, val color: Int)

    private val signs = ArrayList<Sign>()

    fun sign(text: String, x: Float, y: Float, high: Float, color: Int, by: Float) {
        val a = by * alpha
        if (a > 0.02f) signs += Sign(text, x * xx + y * yx + ox, x * xy + y * yy + oy, high * size, fade(grade?.of(color) ?: color, a))
    }

    fun signs(paint: Paint) {
        if (signs.isEmpty()) return
        flush()
        for (s in signs) {
            paint.textSize = s.size
            paint.color = s.color
            canvas.drawText(s.text, s.x, s.y, paint)
        }
        signs.clear()
    }

    // ---- o espelho d'água ----

    /** O que é pintado agora também vai para o reflexo. */
    var mirrored = false
    private var waves = FloatArray(0)
    private var wet = FloatArray(1 shl 14)
    private var wetColors = IntArray(1 shl 13)
    private var wetOrder = ShortArray(3 shl 13)
    private var wetUsed = 0
    private var wetCorners = 0
    private var wetBehind = 0
    private var faded = 1f
    val squash = SQUASH
    private val plainPaint by lazy { Paint().apply { color = WHITE } }

    /** [ripple] diz quanto a água empurra para o lado cada altura do reflexo (0 = na beirada). */
    fun startMirror(strength: Float, ripple: (Float) -> Float) {
        faded = strength
        flush()
        if (waves.isEmpty()) waves = FloatArray(WAVES)
        for (i in 0 until WAVES) waves[i] = ripple(i * WAVE_STEP)
        wetUsed = 0
        wetCorners = 0
        wetBehind = 0
        mirrored = true
    }

    /** A capa entra aqui: o que veio antes fica atrás dela. */
    fun markMirror() {
        flush()
        wetBehind = wetCorners
    }

    override fun flush(bright: Boolean) {
        if (mirrored && corners > 0) reflect()
        super.flush(bright)
    }

    private fun reflect() {
        if (wetUsed + used > 60_000) return
        if (wet.size < (wetUsed + used) * 2) {
            wet = wet.copyOf((wetUsed + used) * 3)
            wetColors = wetColors.copyOf((wetUsed + used) * 3 / 2)
        }
        if (wetOrder.size < wetCorners + corners) wetOrder = wetOrder.copyOf((wetCorners + corners) * 3 / 2)
        for (i in 0 until used) {
            val deep = (World.WATER - points[i * 2 + 1]) / SQUASH
            val wave = (deep / WAVE_STEP).coerceIn(0f, WAVES - 1f)
            wet[(wetUsed + i) * 2] = points[i * 2] + waves[wave.toInt()]
            wet[(wetUsed + i) * 2 + 1] = World.WATER + deep
        }
        colors.copyInto(wetColors, wetUsed, 0, used)
        if (faded < 0.99f) for (i in wetUsed until wetUsed + used) wetColors[i] = (wetColors[i] and 0xFFFFFF) or (((wetColors[i] ushr 24) * faded).toInt() shl 24)
        for (i in 0 until corners) wetOrder[wetCorners + i] = (order[i] + wetUsed).toShort()
        wetUsed += used
        wetCorners += corners
    }

    fun waveAt(deep: Float): Float = waves[(deep / WAVE_STEP).toInt().coerceIn(0, WAVES - 1)]

    /** Pinta o reflexo na [canvas], já recortada na água; [cover] pinta a capa entre o céu e a terra. */
    fun drawMirror(on: Canvas, cover: () -> Unit) {
        if (wetBehind > 0) on.drawVertices(Canvas.VertexMode.TRIANGLES, wetUsed * 2, wet, 0, null, 0, wetColors, 0, wetOrder, 0, wetBehind, plainPaint)
        cover()
        if (wetCorners > wetBehind) on.drawVertices(Canvas.VertexMode.TRIANGLES, wetUsed * 2, wet, 0, null, 0, wetColors, 0, wetOrder, wetBehind, wetCorners - wetBehind, plainPaint)
    }

    companion object {
        /** O reflexo é mais baixo que o que ele reflete. */
        const val SQUASH = 1.95f
        private const val WAVES = 120
        private const val RAYS = 12
        private const val WAVE_STEP = 1.6f
        private val GLOW = floatArrayOf(0.56f, 0.18f, 0f)
    }
}

/** Um degradê de cima para baixo, com até quatro cores. */
internal class Shade {
    private val places = FloatArray(4)
    private val tones = IntArray(4)
    var count = 0
        private set

    fun of(y0: Float, a: Int, y1: Float, b: Int): Shade {
        count = 0
        return add(y0, a).add(y1, b)
    }

    fun add(y: Float, color: Int): Shade {
        places[count] = y
        tones[count++] = color
        return this
    }

    fun place(i: Int) = places[i]

    fun at(y: Float): Int {
        if (y <= places[0]) return tones[0]
        for (i in 1 until count) if (y <= places[i]) return mix(tones[i - 1], tones[i], (y - places[i - 1]) / (places[i] - places[i - 1]))
        return tones[count - 1]
    }
}

/** A mistura de duas cores, com a transparência. */
internal fun mix(a: Int, b: Int, t: Float): Int {
    val k = (t.coerceIn(0f, 1f) * 256).toInt()
    if (k == 0) return a
    if (k == 256) return b
    val s = 256 - k
    return (((a ushr 24) * s + (b ushr 24) * k shr 8) shl 24) or
        (((a shr 16 and 0xFF) * s + (b shr 16 and 0xFF) * k shr 8) shl 16) or
        (((a shr 8 and 0xFF) * s + (b shr 8 and 0xFF) * k shr 8) shl 8) or
        ((a and 0xFF) * s + (b and 0xFF) * k shr 8)
}

/** O filtro de cor da cena inteira: o morno do Lo-Fi, o vermelho do Phonk e a foto velha do Rádio, sem pintar por cima. */
internal class Grade {
    private companion object {
        const val PAGE = BG and 0xFFFFFF
    }

    private val red = IntArray(256)
    private val green = IntArray(256)
    private val blue = IntArray(256)
    private var warm = -1f
    private var hot = -1f
    private var old = -1f
    private var before = 0
    private var after = 0

    /** Sem nada ligado, devolve null: nenhuma cor precisa passar por aqui. */
    fun set(warm: Float, hot: Float, old: Float): Grade? {
        if (warm + hot + old < 0.01f) return null
        if (warm != this.warm || hot != this.hot || old != this.old) {
            this.warm = warm
            this.hot = hot
            this.old = old
            table(red, 1f, 0.9f)
            table(green, 0.69f, 0.08f)
            table(blue, 0.38f, 0.35f)
            before = 0
            after = change(0)
        }
        return this
    }

    private fun table(out: IntArray, warmest: Float, hottest: Float) {
        for (i in 0..255) {
            var d = i / 255f
            d += (softLight(d, warmest) - d) * 0.3f * warm
            d += (softLight(d, hottest) - d) * 0.3f * hot
            out[i] = (d * 255).toInt().coerceIn(0, 255)
        }
    }

    private fun softLight(d: Float, s: Float) = if (s < 0.5f) d - (1 - 2 * s) * d * (1 - d) else d + (2 * s - 1) * ((if (d > 0.25f) sqrt(d) else ((16 * d - 12) * d + 4) * d) - d)

    fun of(color: Int): Int {
        if (color and 0xFFFFFF == PAGE) return color // o fundo da tela continua igual ao resto do app
        if (color != before) {
            before = color
            after = change(color)
        }
        return after
    }

    private fun change(color: Int): Int {
        var r = red[color shr 16 and 0xFF]
        var g = green[color shr 8 and 0xFF]
        var b = blue[color and 0xFF]
        if (old > 0.004f) {
            val gray = 0.3f * r + 0.59f * g + 0.11f * b
            val by = (gray / 90).coerceAtMost(1f)
            r += ((gray + 24 * by - r) * old).toInt()
            g += ((gray - 4 * by - g) * old).toInt()
            b += ((gray - 40 * by - b) * old).toInt()
        }
        return (color and 0xFF000000.toInt()) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }
}

internal const val TAU = InkMesh.TAU
internal const val PI = TAU / 2

/** Um número sempre igual para [i], de 0 a 1. */
internal fun chance(i: Int): Float {
    var s = (i + 1) * -0x61C8864F
    s = (s xor (s ushr 15)) * -0x7A143595
    s = (s xor (s ushr 13)) * -0x3D4D51CB
    return ((s xor (s ushr 16)) ushr 8) / 16777216f
}

/** Uma cor escrita sem a transparência. */
internal fun hex(value: Int): Int = value or (0xFF shl 24)
