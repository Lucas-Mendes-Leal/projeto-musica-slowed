package com.slowcore.nativo.ui.backdrop

import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 25 · O roteiro do Desenhista, sempre igual para a mesma capa: os contornos e as hachuras das partes escuras, depois as
 * pinceladas das grandes para as pequenas, seguindo as linhas da imagem. Cada camada é dividida em 25 pedaços da folha
 * ([bins]), e dentro do pedaço vem sempre o traço mais perto do anterior. Kotlin puro.
 */
internal class SketchPlan(pixels: IntArray, seed: Int) {
    enum class Kind { Line, Hatch, Paint }

    /** [points] = x, y, x, y… na folha de [PAGE] por [PAGE]. */
    class Stroke(val kind: Kind, val points: FloatArray, val width: Float, val color: Int = 0, val layer: Int = 0) {
        /** O número do traço, para os sorteios que são sempre os mesmos. */
        var id = 0
            internal set
        val lastX: Float get() = points[points.size - 2]
        val lastY: Float get() = points[points.size - 1]
    }

    val strokes: List<Stroke>

    /** Os traços de cada camada, pedaço por pedaço da folha (linha por linha). */
    val bins: List<List<List<Stroke>>>
    private val sizes: IntArray

    private val random = Random(seed)
    private val soft: FloatArray
    private val softer: FloatArray
    private val gx = FloatArray(SIDE * SIDE)
    private val gy = FloatArray(SIDE * SIDE)
    private val edge = FloatArray(SIDE * SIDE)
    private val used = BooleanArray(SIDE * SIDE)

    init {
        require(pixels.size == SIDE * SIDE)
        val luma = FloatArray(pixels.size) { val c = pixels[it]; ((c shr 16 and 0xFF) * 0.3f + (c shr 8 and 0xFF) * 0.59f + (c and 0xFF) * 0.11f) / 255 }
        soft = blur(luma, 1)
        softer = blur(luma, 3)
        slopes(soft, gx, gy)
        for (i in edge.indices) edge[i] = hypot(gx[i], gy[i])
        strokes = outlines() + hatches() + paints(pixels)
        strokes.forEachIndexed { i, s -> s.id = i }
        bins = List(LAYERS) { layer ->
            val cells = List(CELLS * CELLS) { ArrayList<Stroke>() }
            for (s in strokes) if (s.layer == layer) {
                val m = s.points.size / 4 * 2
                cells[(s.points[m + 1] / CELL).toInt().coerceIn(0, CELLS - 1) * CELLS + (s.points[m] / CELL).toInt().coerceIn(0, CELLS - 1)] += s
            }
            cells.mapIndexed { i, it -> Kind.entries.flatMap { kind -> walk(it.filter { s -> s.kind == kind }, (i % CELLS + 0.5f) * CELL, (i / CELLS + 0.3f) * CELL) } }
        }
        sizes = IntArray(LAYERS) { bins[it].sumOf { cell -> cell.size } }
    }

    /** Quantos traços estão prontos com [work] do trabalho feito (0 a 1). */
    fun upTo(work: Float): Int {
        var before = 0
        for (i in 0 until LAYERS) {
            if (work < SHARES[i + 1]) return before + (sizes[i] * ((work - SHARES[i]) / (SHARES[i + 1] - SHARES[i])).coerceAtLeast(0f)).toInt()
            before += sizes[i]
        }
        return before
    }

    /** Sempre o traço mais perto da mão. */
    private fun walk(list: List<Stroke>, x: Float, y: Float): List<Stroke> {
        val left = list.toMutableList()
        val out = ArrayList<Stroke>(list.size)
        var hx = x
        var hy = y
        while (left.isNotEmpty()) {
            var best = 0
            var least = Float.MAX_VALUE
            for (i in left.indices) {
                val p = left[i].points
                val far = (p[0] - hx) * (p[0] - hx) + (p[1] - hy) * (p[1] - hy)
                if (far < least) {
                    least = far
                    best = i
                }
            }
            val s = left.removeAt(best)
            out += s
            hx = s.lastX
            hy = s.lastY
        }
        return out
    }

    private fun blur(from: FloatArray, reach: Int): FloatArray {
        val half = FloatArray(from.size)
        val out = FloatArray(from.size)
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            var sum = 0f
            for (k in -reach..reach) sum += from[y * SIDE + (x + k).coerceIn(0, SIDE - 1)]
            half[y * SIDE + x] = sum / (2 * reach + 1)
        }
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            var sum = 0f
            for (k in -reach..reach) sum += half[(y + k).coerceIn(0, SIDE - 1) * SIDE + x]
            out[y * SIDE + x] = sum / (2 * reach + 1)
        }
        return out
    }

    private fun slopes(a: FloatArray, outX: FloatArray, outY: FloatArray) {
        for (y in 1 until SIDE - 1) for (x in 1 until SIDE - 1) {
            val k = y * SIDE + x
            outX[k] = a[k + 1 - SIDE] + 2 * a[k + 1] + a[k + 1 + SIDE] - a[k - 1 - SIDE] - 2 * a[k - 1] - a[k - 1 + SIDE]
            outY[k] = a[k + SIDE - 1] + 2 * a[k + SIDE] + a[k + SIDE + 1] - a[k - SIDE - 1] - 2 * a[k - SIDE] - a[k - SIDE + 1]
        }
    }

    /** Anda ao longo das linhas da imagem a partir de um ponto. [least] = para quando a borda fica fraca. */
    private fun follow(x: Float, y: Float, steps: Int, sx: FloatArray, sy: FloatArray, least: Float, way: Int): List<Float> {
        val points = ArrayList<Float>(steps * 2)
        var a = x
        var b = y
        var px = 0f
        var py = 0f
        for (s in 0 until steps) {
            if (a < 1 || b < 1 || a >= SIDE - 1 || b >= SIDE - 1) break
            val k = b.toInt() * SIDE + a.toInt()
            if (least > 0 && (edge[k] < least || (s > 1 && used[k]))) break
            points += a * ZOOM
            points += b * ZOOM
            var tx = -sy[k]
            var ty = sx[k]
            val m = hypot(tx, ty).let { if (it == 0f) 1f else it }
            tx /= m
            ty /= m
            if (if (s > 0) tx * px + ty * py < 0 else way < 0) {
                tx = -tx
                ty = -ty
            }
            a += tx * 1.3f
            b += ty * 1.3f
            px = tx
            py = ty
        }
        return points
    }

    private fun outlines(): List<Stroke> {
        val cut = max(0.05f, edge.sortedArrayDescending()[(edge.size * 0.17f).toInt()])
        val found = ArrayList<Stroke>()
        for (k in edge.indices.filter { edge[it] > cut }.sortedByDescending { edge[it] }) {
            if (used[k]) continue
            val x = (k % SIDE).toFloat()
            val y = (k / SIDE).toFloat()
            val back = follow(x, y, 46, gx, gy, cut * 0.55f, -1).chunked(2).asReversed().flatten()
            val points = (back + follow(x, y, 46, gx, gy, cut * 0.55f, 1).drop(2)).toFloatArray()
            if (points.size < 10) continue
            for (i in points.indices step 2) for (v in -1..1) for (u in -1..1) {
                val j = ((points[i + 1] / ZOOM).toInt() + v) * SIDE + (points[i] / ZOOM).toInt() + u
                if (j in used.indices) used[j] = true
            }
            found += Stroke(Kind.Line, points, (edge[k] * 1.5f).coerceIn(0.5f, 1.35f))
            if (found.size == MAX_LINES) break
        }
        return found
    }

    private fun hatches(): List<Stroke> = buildList {
        val dark = softer.sortedArray()[(softer.size * 0.42f).toInt()]
        var y = 0f
        while (y < SIDE * 2) {
            var run = ArrayList<Float>()
            fun close() {
                if (run.size > 2) {
                    val k = ((run[1] / ZOOM).toInt() * SIDE + (run[0] / ZOOM).toInt()).coerceIn(0, softer.size - 1)
                    add(Stroke(Kind.Hatch, run.toFloatArray(), 0.5f + (dark - softer[k]).coerceAtLeast(0f) * 1.2f))
                }
                run = ArrayList()
            }
            for (x in 0..SIDE step 2) {
                val yy = y - x * 0.72f
                val shaded = yy >= 0 && yy < SIDE && x < SIDE && softer[yy.toInt() * SIDE + x].let { it < dark && it < 0.62f }
                if (shaded) {
                    run += (x + random.nextFloat() - 0.5f).coerceAtLeast(0f) * ZOOM
                    run += (yy + random.nextFloat() - 0.5f).coerceAtLeast(0f) * ZOOM
                }
                if (!shaded || run.size / 2 > 11 + random.nextFloat() * 8) close()
            }
            close()
            y += 2.6f
        }
    }

    private class Brush(val size: Float, val gap: Float, val length: Int, val least: Float)

    private fun paints(pixels: IntArray): List<Stroke> = buildList {
        val sx = FloatArray(SIDE * SIDE)
        val sy = FloatArray(SIDE * SIDE)
        slopes(softer, sx, sy)
        listOf(Brush(21f, 7.6f, 8, 0f), Brush(10f, 5f, 7, 0f), Brush(4.6f, 2.7f, 6, 0.055f)).forEachIndexed { i, brush ->
            var y = brush.gap / 2
            while (y < SIDE) {
                var x = brush.gap / 2
                while (x < SIDE) {
                    val a = (x + (random.nextFloat() - 0.5f) * brush.gap).coerceIn(1f, SIDE - 2f)
                    val b = (y + (random.nextFloat() - 0.5f) * brush.gap).coerceIn(1f, SIDE - 2f)
                    x += brush.gap
                    // o pincel fino só passa onde há detalhe
                    if (brush.least > 0 && edge[b.toInt() * SIDE + a.toInt()] < brush.least && random.nextFloat() > 0.16f) continue
                    var points = follow(a, b, ceil(brush.length * (1 + random.nextFloat() * 0.7f)).toInt(), sx, sy, 0f, if (random.nextBoolean()) 1 else -1).toFloatArray()
                    if (points.size < 4) points = floatArrayOf(a * ZOOM, b * ZOOM, a * ZOOM + 3, b * ZOOM + 1)
                    add(Stroke(Kind.Paint, points, brush.size * (0.8f + random.nextFloat() * 0.4f), color(pixels, a, b, (brush.size / 9).roundToInt()), layer = i + 1))
                }
                y += brush.gap
            }
        }
    }

    private fun color(pixels: IntArray, x: Float, y: Float, reach: Int): Int {
        var r = 0f
        var g = 0f
        var b = 0f
        var n = 0
        for (v in -reach..reach) for (u in -reach..reach) {
            val c = pixels[(y.toInt() + v).coerceIn(0, SIDE - 1) * SIDE + (x.toInt() + u).coerceIn(0, SIDE - 1)]
            r += c shr 16 and 0xFF
            g += c shr 8 and 0xFF
            b += c and 0xFF
            n++
        }
        fun shift() = (random.nextFloat() - 0.5f) * 12
        return rgb(r / n + shift(), g / n + shift(), b / n + shift())
    }

    companion object {
        /** O lado da cópia da capa que ele olha e o da folha em que desenha. */
        const val SIDE = 136
        const val PAGE = 544
        const val ZOOM = PAGE.toFloat() / SIDE
        private const val MAX_LINES = 900

        /** Desenho, pinceladas grandes, médias e finas; e até onde do trabalho vai cada uma. */
        const val LAYERS = 4
        private val SHARES = floatArrayOf(0f, 0.34f, 0.52f, 0.72f, 0.985f)

        /** Pedaços da folha por lado. */
        const val CELLS = 5
        const val CELL = PAGE.toFloat() / CELLS
    }
}
