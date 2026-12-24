package com.slowcore.nativo.ui.backdrop.mural

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.CoverArt
import com.slowcore.nativo.ui.backdrop.Glow.glow
import com.slowcore.nativo.ui.backdrop.SketchPlan
import com.slowcore.nativo.ui.backdrop.SketchPlan.Kind
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.blend
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.light
import com.slowcore.nativo.ui.backdrop.rgb
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Com o que ele pinta: um material por velocidade. */
internal enum class Material {
    Oil, Watercolor, Charcoal, Stars, Copper, Marker, Spray;

    companion object {
        fun of(pace: Pace): Material = when (pace) {
            Pace.Normal -> Oil
            Pace.Slowed -> Watercolor
            Pace.Super -> Charcoal
            Pace.Ultra -> Stars
            Pace.Day -> Copper
            Pace.Sped -> Marker
            Pace.Night -> Spray
        }
    }
}

/** N7.8: por onde o artista anda na folha: o pedaço mais perto que ainda tem trabalho; inclinando, o daquele lado. Kotlin puro. */
internal class Route(private val plan: SketchPlan) {
    var done = 0
        private set
    var layer = 0
        private set
    var cell = -1
        private set
    private val left = IntArray(SketchPlan.CELLS * SketchPlan.CELLS)

    /** O pedaço de onde saiu o último traço acabou nesta camada. */
    val cellDone: Boolean get() = cell >= 0 && left[cell] == 0

    init {
        restart()
    }

    fun restart() {
        done = 0
        cell = -1
        load(0)
    }

    private fun load(layer: Int) {
        this.layer = layer
        if (layer < SketchPlan.LAYERS) for (i in left.indices) left[i] = plan.bins[layer][i].size
    }

    /** [lean] de -1 (esquerda) a 1. */
    fun next(lean: Float): SketchPlan.Stroke? {
        if (cell < 0 || left[cell] == 0 || lean != 0f && done % 60 == 0) choose(lean)
        if (layer >= SketchPlan.LAYERS) return null
        val all = plan.bins[layer][cell]
        done++
        return all[all.size - left[cell]--]
    }

    private fun choose(lean: Float) {
        while (left.all { it == 0 }) {
            load(layer + 1)
            if (layer >= SketchPlan.LAYERS) return
        }
        val from = if (cell < 0) 7 else cell
        val x = from % SketchPlan.CELLS
        val y = from / SketchPlan.CELLS
        var least = Float.MAX_VALUE
        for (i in left.indices) {
            if (left[i] == 0) continue
            val cx = i % SketchPlan.CELLS
            val cy = i / SketchPlan.CELLS
            val far = hypot((cx - x).toFloat(), (cy - y) * 1.15f) + chance(i + layer * 40) * 0.5f + cy * 0.12f - lean * cx * 2.2f
            if (far < least) {
                least = far
                cell = i
            }
        }
    }
}

/** A folha e o que já foi pintado nela. Cada traço é feito uma vez só; a tela apenas mostra a folha. */
internal class SketchBoard(val plan: SketchPlan, private val accent: Int, private val second: Int) {
    private class Drip(var x: Float, var y: Float, val end: Float, val color: Int, val width: Float) {
        var long = 0f
    }

    /** Um traço ainda molhado, quente ou aceso. */
    class Wet {
        var stroke: SketchPlan.Stroke? = null
        var age = 0f
    }

    var page: Bitmap = createBitmap(SketchPlan.PAGE, SketchPlan.PAGE)
        private set

    /** A folha de antes, que some aos poucos quando o material muda. */
    var before: Bitmap? = null
        private set
    var veil = 0f
        private set
    private var canvas = Canvas(page)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint()
    private val path = Path()
    private val drips = ArrayList<Drip>()
    private val route = Route(plan)
    val wet = Array(16) { Wet() }
    private var wetAt = 0
    var material = Material.Oil
        private set
    val done: Int get() = route.done

    /** O traço de agora. */
    var now: SketchPlan.Stroke? = null
        private set

    init {
        blank()
    }

    val busy: Boolean get() = drips.isNotEmpty() || veil > 0

    fun use(material: Material) {
        if (material == this.material) return
        this.material = material
        leave()
        blank()
    }

    /** A folha de agora vira a de antes; a nova é pintada em outra. */
    private fun leave() {
        if (done == 0) return
        val old = before ?: createBitmap(SketchPlan.PAGE, SketchPlan.PAGE)
        before = page
        page = old
        canvas = Canvas(page)
        veil = 1f
    }

    private fun blank() {
        route.restart()
        drips.clear()
        now = null
        for (w in wet) w.stroke = null
        page.eraseColor(0)
        val side = SketchPlan.PAGE.toFloat()
        val r = Random(9)
        when (material) {
            Material.Spray -> return // direto no muro
            Material.Stars -> {
                fill.light = RadialGradient(side / 2, side / 2, side * 0.56f, 0x9E08061A.toInt(), 0x0008061A, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, side, side, fill)
                fill.shader = null
                return
            }
            Material.Copper -> {
                fill.light = LinearGradient(0f, 0f, side, side, intArrayOf(hex(0x7A4526), hex(0xB06E42), hex(0xC98A58), hex(0xA05F36), hex(0x5E311C)), floatArrayOf(0f, 0.35f, 0.5f, 0.65f, 1f), Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, side, side, fill)
                fill.shader = null
                repeat(900) {
                    fill.color = fade(if (r.nextBoolean()) 0x1E0C04 else 0xFFD6AA, r.nextFloat() * 0.07f)
                    val x = r.nextFloat() * side - 60
                    val y = r.nextFloat() * side
                    canvas.drawRect(x, y, x + 60 + r.nextFloat() * 200, y + 1, fill)
                }
                return
            }
            Material.Oil -> canvas.drawColor(hex(0xF3EDE0))
            Material.Watercolor -> canvas.drawColor(hex(0xD3D6DE))
            Material.Charcoal -> canvas.drawColor(hex(0x131217))
            Material.Marker -> canvas.drawColor(hex(0xFBFBF8))
        }
        repeat(2600) {
            fill.color = if (material == Material.Charcoal) fade(WHITE, r.nextFloat() * 0.035f) else fade(if (r.nextBoolean()) hex(0x786446) else WHITE, r.nextFloat() * 0.09f)
            val x = r.nextFloat() * side
            val y = r.nextFloat() * side
            canvas.drawRect(x, y, x + 1 + r.nextFloat() * 2.4f, y + 1 + r.nextFloat() * 1.6f, fill)
        }
    }

    /** Pinta até [target] traços, no máximo por [budgetNanos]: quem abre no meio da música vê a folha correr até o ponto. */
    fun advance(target: Int, budgetNanos: Long, lean: Float = 0f) {
        if (target < done - 4) { // voltou no tempo
            leave()
            blank()
        }
        val start = System.nanoTime()
        val fresh = target - done < 30
        while (done < target) {
            val s = route.next(if (fresh) lean else 0f) ?: return
            stroke(s)
            now = s
            if (fresh) wet[wetAt++ % wet.size].let {
                it.stroke = s
                it.age = 0f
            }
            // a canetinha e o spray reforçam o contorno de cada pedaço pronto
            if (route.layer == SketchPlan.LAYERS - 1 && route.cellDone && (material == Material.Marker || material == Material.Spray)) {
                for (again in plan.bins[0][route.cell]) if (again.kind == Kind.Line) stroke(again, if (material == Material.Spray) 0.55f else 1f)
            }
            if (System.nanoTime() - start > budgetNanos) return
        }
    }

    /** A tinta escorre para baixo de verdade: com o celular inclinado, ela entorta. */
    fun step(seconds: Float, passed: Float, tilt: Float, rain: Float, waiting: Boolean) {
        for (w in wet) w.age += passed
        if (!waiting && veil > 0) veil = if (veil < 0.02f) 0f else veil * exp(-seconds * 3)
        for (d in drips) {
            var go = min(d.end - d.long, passed * 24 * (1 + rain * 1.4f))
            pen.color = d.color
            pen.strokeWidth = d.width * 1.6f * (1 - 0.4f * d.long / d.end)
            while (go > 0) {
                val part = min(go, 3f)
                val x = d.x + tilt * part * 0.8f + sin(d.long * 0.09f) * 0.12f
                canvas.drawLine(d.x, d.y, x, d.y + part, pen)
                d.x = x
                d.y += part
                d.long += part
                go -= part
            }
        }
        drips.removeAll { it.long >= it.end - 0.01f || it.y > SketchPlan.PAGE }
    }

    private fun drip(x: Float, y: Float, end: Float, color: Int, width: Float) {
        if (drips.size < 40) drips += Drip(x, y, end, color, width)
    }

    /** Uma sacudida derruba tinta em volta de [x], [y]. */
    fun spill(x: Float, y: Float, color: Int) = repeat(9) {
        drip(x + (Random.nextFloat() - 0.5f) * 120, (y + (Random.nextFloat() - 0.5f) * 40).coerceAtLeast(2f), 40 + Random.nextFloat() * 90, fade(color, 0.8f), 2 + Random.nextFloat() * 2)
    }

    // ---- os sete materiais ----

    private fun shape(p: FloatArray) {
        path.rewind()
        path.moveTo(p[0], p[1])
        for (i in 2 until p.size - 2 step 2) path.quadTo(p[i], p[i + 1], (p[i] + p[i + 2]) / 2, (p[i + 1] + p[i + 3]) / 2)
        path.lineTo(p[p.size - 2], p[p.size - 1])
    }

    private fun line(color: Int, width: Float, dx: Float = 0f, dy: Float = 0f) {
        pen.color = color
        pen.strokeWidth = width
        if (dx == 0f && dy == 0f) return canvas.drawPath(path, pen)
        canvas.withSave {
            translate(dx, dy)
            drawPath(path, pen)
        }
    }

    private fun stroke(s: SketchPlan.Stroke, strength: Float = 1f) {
        shape(s.points)
        if (s.kind == Kind.Paint) paint(s) else draw(s, s.kind == Kind.Hatch, strength)
    }

    private fun draw(s: SketchPlan.Stroke, hatch: Boolean, strength: Float) {
        val p = s.points
        val w = s.width
        when (material) {
            Material.Oil -> {
                line(fade(GRAPHITE, if (hatch) 0.34f else 0.78f), (if (hatch) 1.1f else 1.7f) * w + 0.35f)
                if (!hatch) line(fade(GRAPHITE, 0.22f), 0.9f, 1.3f, -0.9f)
            }
            Material.Watercolor -> line(fade(hex(0x3A3E60), if (hatch) 0.12f else 0.5f), if (hatch) 1f else 1.2f * w + 0.3f)
            Material.Charcoal -> {
                pen.pathEffect = GRAIN[s.id % GRAIN.size]
                line(fade(CHALK, if (hatch) 0.13f else 0.62f), if (hatch) 2.2f else 2.1f * w)
                pen.pathEffect = null
                if (!hatch) line(fade(CHALK, 0.14f), 4.5f * w, 1.5f, 1.2f)
            }
            Material.Stars -> if (hatch) {
                fill.color = fade(blend(second, WHITE, 0.4f), 0.5f)
                for (i in p.indices step 2) if ((p[i] * 7 + p[i + 1] * 3).toInt() % 4 == 0) canvas.drawRect(p[i], p[i + 1], p[i] + 1.3f, p[i + 1] + 1.3f, fill)
            } else {
                line(fade(blend(accent, WHITE, 0.55f), 0.3f), 1f)
                for (i in p.indices step 2) if (i % 12 == 0 || i == p.size - 2) {
                    val r = chance(s.id * 31 + i / 2).let { it * it * it * 2.6f + 0.7f } * w
                    dot(p[i], p[i + 1], r, fade(blend(hex(0xFFF0DC), hex(0xBED2FF), chance(s.id + i / 2)), 0.92f))
                }
            }
            Material.Copper -> {
                line(fade(hex(0xFFDCB0), if (hatch) 0.2f else 0.5f), (if (hatch) 1f else 1.6f) * w, 1.3f, 1.5f)
                line(fade(hex(0x220C06), if (hatch) 0.42f else 0.86f), (if (hatch) 1.2f else 2.1f) * w + 0.3f)
            }
            Material.Marker -> line(if (hatch) 0x4D181622 else hex(0x17151F), if (hatch) 1.4f else 3 * w + 0.6f)
            Material.Spray -> if (hatch) line(fade(second, 0.16f), 4f) else {
                line(fade(accent, 0.22f * strength), 3.4f * w + 9)
                line(fade(blend(accent, WHITE, 0.35f), 0.9f * strength), 3.4f * w + 0.8f)
            }
        }
    }

    private fun dot(x: Float, y: Float, radius: Float, color: Int) {
        fill.color = color
        fill.isAntiAlias = true
        canvas.drawCircle(x, y, radius, fill)
        fill.isAntiAlias = false
    }

    private fun paint(s: SketchPlan.Stroke) {
        val w = s.width * SketchPlan.ZOOM / 4 * 1.32f
        val p = s.points
        val m = p.size / 4 * 2
        val i = s.id
        val big = s.layer < SketchPlan.LAYERS - 1
        when (material) {
            Material.Oil -> {
                line(fade(s.color, 0.93f), w)
                line(fade(blend(s.color, WHITE, 0.24f), 0.34f), w * 0.22f, -w * 0.18f, -w * 0.22f)
                line(fade(dim(s.color, 0.68f), 0.3f), w * 0.22f, w * 0.24f, w * 0.22f)
            }
            Material.Watercolor -> {
                val color = vivid(blend(blend(s.color, WHITE, 0.1f), NIGHT, 0.13f), 1.15f)
                multiply(true)
                line(fade(blend(color, WHITE, 0.18f), 0.34f), w * 1.75f)
                line(fade(color, 0.36f), w * 1.05f)
                multiply(false)
                line(fade(blend(blend(s.color, WHITE, 0.05f), NIGHT, 0.1f), 0.42f), w * 0.95f)
                if (i % 43 == 0 && big) drip(p[0], p[1], 26f + i % 7 * 17, fade(dim(color, 0.8f), 0.36f), 1.6f + i % 3)
            }
            Material.Charcoal -> {
                val v = luma(s.color)
                val tone = blend(dim(hex(0xE8E2DC), v * 0.95f + 0.03f), vivid(s.color, 1.1f), (spread(s.color) * 1.5f - 0.25f).coerceIn(0f, 1f) * 0.62f)
                pen.pathEffect = GRAIN_WIDE[i % GRAIN_WIDE.size]
                line(fade(tone, 0.5f), w * 0.9f)
                line(fade(blend(tone, WHITE, 0.1f), 0.4f), w * 0.3f, w * 0.2f, -w * 0.14f)
                line(fade(dim(tone, 0.6f), 0.4f), w * 0.26f, -w * 0.24f, w * 0.2f)
                pen.pathEffect = null
            }
            Material.Stars -> {
                val v = luma(s.color)
                pen.xfermode = PLUS
                line(fade(vivid(s.color, 1.4f), (0.055f + 0.07f * v) * WIDE_LIGHT[s.layer]), w * 1.7f)
                line(fade(vivid(s.color, 1.3f), (0.065f + 0.13f * v) * CORE_LIGHT[s.layer]), w * 0.8f)
                pen.xfermode = null
                if (chance(i) < v * 0.3f) dot(p[m], p[m + 1], 0.6f + chance(i + 3) * 1.3f, fade(WHITE, 0.85f))
            }
            Material.Copper -> {
                val v = luma(s.color)
                val cool = (((s.color and 0xFF) + (s.color shr 8 and 0xFF) * 0.5f - (s.color shr 16 and 0xFF) * 1.3f) / 110).coerceIn(0f, 1f)
                val tone = blend(blend(ramp(v * 1.05f, COPPER), s.color, 0.24f), hex(0x409686), cool * 0.5f * (0.4f + v))
                line(fade(tone, 0.9f), w)
                line(fade(blend(tone, hex(0xFFE2BE), 0.5f), 0.35f), w * 0.16f, -w * 0.2f, -w * 0.24f)
                line(fade(dim(tone, 0.5f), 0.4f), w * 0.18f, w * 0.24f, w * 0.24f)
            }
            Material.Marker -> {
                val color = vivid(s.color, 1.35f).let { c -> rgb(flat(c shr 16 and 0xFF), flat(c shr 8 and 0xFF), flat(c and 0xFF)) }
                pen.strokeCap = Paint.Cap.BUTT
                line(fade(color, 0.86f), w * 0.98f)
                pen.strokeCap = Paint.Cap.ROUND
            }
            Material.Spray -> {
                val color = blend(vivid(s.color, 1.6f), accent, (luma(s.color) * 1.3f - 0.75f).coerceIn(0f, 1f) * 0.55f)
                canvas.glow(p[0], p[1], w * 1.05f, color, 0.85f)
                canvas.glow(p[m], p[m + 1], w * 1.05f, color, 0.85f)
                canvas.glow(p[p.size - 2], p[p.size - 1], w * 1.05f, color, 0.85f)
                fill.color = fade(color, 0.55f)
                for (k in 0 until 3) {
                    val a = i * 7.3f + k * 2.1f
                    val far = w * (0.8f + (i * 13 + k * 29) % 10 / 9f)
                    val x = p[m] + cos(a) * far
                    val y = p[m + 1] + sin(a) * far
                    canvas.drawRect(x, y, x + 1.6f, y + 1.6f, fill)
                }
                if (i % 61 == 0 && big) drip(p[m], p[m + 1], 34f + i % 5 * 26, fade(color, 0.8f), 2.4f)
            }
        }
    }

    private fun flat(v: Int) = (v / 24f).roundToInt() * 24f

    private fun multiply(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 29) pen.blendMode = if (on) BlendMode.MULTIPLY else null else pen.xfermode = if (on) DARKEN else null
    }

    companion object {
        private val GRAPHITE = hex(0x34323A)
        val CHALK = hex(0xE2DCD6)
        private val NIGHT = hex(0x466096)
        private val COPPER = intArrayOf(hex(0x1A0C0A), hex(0x5C2A16), hex(0xBA6838), hex(0xFAC892))
        private val DARKEN = PorterDuffXfermode(PorterDuff.Mode.DARKEN)
        private val PLUS = PorterDuffXfermode(PorterDuff.Mode.ADD)
        private val WIDE_LIGHT = floatArrayOf(0f, 1f, 0.8f, 0.6f)
        private val CORE_LIGHT = floatArrayOf(0f, 1f, 0.9f, 0.9f)

        /** Os grãos do carvão: traços com falhas. */
        private val GRAIN = Array(5) { DashPathEffect(floatArrayOf(5f + it, 0.8f + it % 3 * 0.5f), 0f) }
        private val GRAIN_WIDE = Array(4) { DashPathEffect(floatArrayOf(9f + it * 2, 1.2f), 0f) }

        fun luma(c: Int): Float = ((c shr 16 and 0xFF) * 0.3f + (c shr 8 and 0xFF) * 0.59f + (c and 0xFF) * 0.11f) / 255

        /** O quanto a cor é viva. */
        private fun spread(c: Int): Float {
            val r = c shr 16 and 0xFF
            val g = c shr 8 and 0xFF
            val b = c and 0xFF
            return (max(r, max(g, b)) - min(r, min(g, b))) / 255f
        }

        fun ramp(v: Float, tones: IntArray): Int {
            val x = v.coerceIn(0f, 1f) * (tones.size - 1)
            val i = min(tones.size - 2, x.toInt())
            return blend(tones[i], tones[i + 1], abs(x - i))
        }

        fun vivid(c: Int, by: Float): Int {
            val m = ((c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)) / 3f
            return rgb(m + ((c shr 16 and 0xFF) - m) * by, m + ((c shr 8 and 0xFF) - m) * by, m + ((c and 0xFF) - m) * by)
        }

        private val plans = LruCache<CoverArt, SketchPlan>(3)

        /** A última folha, para voltar ao Player sem repintar tudo. Só na linha da tela. */
        private var last: Pair<CoverArt, SketchBoard>? = null

        /** Pesado: fora da linha da tela. */
        fun prepare(art: CoverArt, seed: Int): SketchPlan = plans[art] ?: SketchPlan(CoverArt.pixels(art.sharp, SketchPlan.SIDE), seed).also { plans.put(art, it) }

        fun of(art: CoverArt): SketchBoard? {
            last?.let { (before, board) -> if (before === art) return board }
            val plan = plans[art] ?: return null
            return SketchBoard(plan, art.palette.accent, art.palette.second).also { last = art to it }
        }
    }
}
