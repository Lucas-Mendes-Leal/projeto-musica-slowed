package com.slowcore.nativo.ui.backdrop

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.Glow.glow
import com.slowcore.nativo.ui.backdrop.SketchPlan.Kind
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Com o que a mão desenha: muda com o efeito. */
internal enum class Material {
    Paint, Watercolor, Marker, Spray;

    companion object {
        fun of(kind: Mood.Kind): Material = when (kind) {
            Mood.Kind.Slowed -> Watercolor
            Mood.Kind.Sped -> Marker
            Mood.Kind.Nightcore -> Spray
            Mood.Kind.Normal -> Paint
        }
    }
}

/** A folha e o que já foi desenhado nela. Cada traço é feito uma vez só; a tela apenas mostra a folha. */
internal class SketchBoard(val plan: SketchPlan, private val accent: Int, private val second: Int) {
    private class Drip(val x: Float, val y: Float, val end: Float, val color: Int, val width: Float) {
        var at = 0f
    }

    val page: Bitmap = createBitmap(SketchPlan.PAGE, SketchPlan.PAGE)
    private val canvas = Canvas(page)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint()
    private val path = Path()
    private val drips = ArrayList<Drip>()
    var material = Material.Paint
        private set
    var done = 0
        private set

    init {
        blank()
    }

    val dripping: Boolean get() = drips.isNotEmpty()

    fun use(material: Material) {
        if (material == this.material) return
        this.material = material
        blank()
    }

    private fun blank() {
        done = 0
        drips.clear()
        page.eraseColor(0)
        if (material == Material.Spray) return // direto no muro
        canvas.drawColor(if (material == Material.Watercolor) 0xFFF6F1E6.toInt() else if (material == Material.Marker) 0xFFFBFBF8.toInt() else 0xFFF3EDE0.toInt())
        val r = Random(9)
        repeat(2600) {
            fill.color = fade(if (r.nextBoolean()) 0xFF786446.toInt() else WHITE, r.nextFloat() * 0.09f)
            val x = r.nextFloat() * SketchPlan.PAGE
            val y = r.nextFloat() * SketchPlan.PAGE
            canvas.drawRect(x, y, x + 1 + r.nextFloat() * 2.4f, y + 1 + r.nextFloat() * 1.6f, fill)
        }
    }

    /** Desenha até [target] traços, no máximo por [budgetNanos]: quem abre no meio da música vê a mão correr até o ponto. */
    fun advance(target: Int, budgetNanos: Long) {
        if (target < done - 4) blank() // voltou no tempo
        val start = System.nanoTime()
        while (done < target) {
            stroke(plan.strokes[done], done)
            done++
            if (done == plan.strokes.size - 1) outlinesAgain()
            if (done % 4 == 0 && System.nanoTime() - start > budgetNanos) return
        }
    }

    fun drip(seconds: Float) {
        for (d in drips) {
            val to = min(d.end, d.at + seconds * if (material == Material.Spray) 34 else 20)
            pen.color = d.color
            pen.strokeWidth = d.width * 1.6f
            canvas.drawLine(d.x, d.y + d.at, d.x + sin(to * 0.09f) * 1.2f, d.y + to, pen)
            d.at = to
        }
        drips.removeAll { it.at >= it.end }
    }

    /** No fim, a canetinha e o spray reforçam o contorno. */
    private fun outlinesAgain() {
        if (material == Material.Marker) for (i in 0 until plan.lines) stroke(plan.strokes[i], i)
        if (material == Material.Spray) for (i in 0 until plan.lines step 2) stroke(plan.strokes[i], i, 0.5f)
    }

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

    private fun stroke(s: SketchPlan.Stroke, i: Int, strength: Float = 1f) {
        shape(s.points)
        val hatch = s.kind == Kind.Hatch
        if (s.kind != Kind.Paint) return when (material) {
            Material.Paint -> {
                line(fade(GRAPHITE, if (hatch) 0.34f else 0.78f), (if (hatch) 1.1f else 1.7f) * s.width + 0.35f)
                if (!hatch) line(fade(GRAPHITE, 0.22f), 0.9f, 1.3f, -0.9f) else Unit
            }
            Material.Watercolor -> line(fade(0xFF46405C.toInt(), if (hatch) 0.13f else 0.5f), if (hatch) 1f else 1.2f * s.width + 0.3f)
            Material.Marker -> line(if (hatch) 0x4D181622 else 0xFF17151F.toInt(), if (hatch) 1.4f else 3 * s.width + 0.6f)
            Material.Spray -> if (hatch) line(fade(second, 0.16f), 4f) else {
                line(fade(accent, 0.22f * strength), 3.4f * s.width + 9)
                line(fade(blend(accent, WHITE, 0.35f), 0.9f * strength), 3.4f * s.width + 0.8f)
            }
        }
        val w = s.width * SketchPlan.ZOOM / 4 * 1.32f
        val p = s.points
        when (material) {
            Material.Paint -> {
                line(fade(s.color, 0.93f), w)
                line(fade(blend(s.color, WHITE, 0.24f), 0.34f), w * 0.22f, -w * 0.18f, -w * 0.22f)
                line(fade(dim(s.color, 0.68f), 0.3f), w * 0.22f, w * 0.24f, w * 0.22f)
            }
            Material.Watercolor -> {
                val color = vivid(blend(s.color, WHITE, 0.12f), 1.25f)
                multiply(true)
                line(fade(blend(color, WHITE, 0.18f), 0.34f), w * 1.75f)
                line(fade(color, 0.34f), w * 1.05f)
                multiply(false)
                line(fade(blend(s.color, WHITE, 0.06f), 0.42f), w * 0.95f)
                if (i % 57 == 0 && s.width > 6) drips += Drip(p[0], p[1], 26f + i % 7 * 13, fade(dim(color, 0.85f), 0.34f), 1.6f + i % 3)
            }
            Material.Marker -> {
                val color = vivid(s.color, 1.28f).let { c -> rgb(step(c shr 16 and 0xFF), step(c shr 8 and 0xFF), step(c and 0xFF)) }
                pen.strokeCap = Paint.Cap.BUTT
                line(fade(color, 0.86f), w * 0.98f)
                pen.strokeCap = Paint.Cap.ROUND
            }
            Material.Spray -> {
                val color = vivid(s.color, 1.45f)
                val m = p.size / 4 * 2
                for (k in intArrayOf(0, m, p.size - 2)) canvas.glow(p[k], p[k + 1], w * 1.05f, color, 0.85f)
                fill.color = fade(color, 0.55f)
                for (k in 0 until 3) {
                    val a = i * 7.3f + k * 2.1f
                    val far = w * (0.8f + (i * 13 + k * 29) % 10 / 9f)
                    val x = p[m] + cos(a) * far
                    val y = p[m + 1] + sin(a) * far
                    canvas.drawRect(x, y, x + 1.6f, y + 1.6f, fill)
                }
                if (i % 83 == 0 && s.width > 6) drips += Drip(p[m], p[m + 1], 34f + i % 5 * 20, fade(color, 0.8f), 2.4f)
            }
        }
    }

    private fun step(v: Int) = (v / 24f).roundToInt() * 24f

    private fun multiply(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 29) pen.blendMode = if (on) BlendMode.MULTIPLY else null else pen.xfermode = if (on) DARKEN else null
    }

    companion object {
        private const val GRAPHITE = 0xFF34323A.toInt()
        private val DARKEN = PorterDuffXfermode(PorterDuff.Mode.DARKEN)

        fun vivid(c: Int, by: Float): Int {
            val m = ((c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)) / 3f
            return rgb(m + ((c shr 16 and 0xFF) - m) * by, m + ((c shr 8 and 0xFF) - m) * by, m + ((c and 0xFF) - m) * by)
        }

        private val plans = LruCache<CoverArt, SketchPlan>(3)

        /** A última folha, para voltar ao Player sem redesenhar tudo. Só na linha da tela. */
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

/** 25 · O Desenhista: uma mão desenha a capa enquanto a música toca. Parte calma rende pouco; parte forte enche a folha. */
internal class SketchBackdrop(art: CoverArt, story: SongStory, live: SceneLive) : StoryBackdrop(art, story, live) {
    private var board: SketchBoard? = null
    private var handX = SketchPlan.PAGE / 2f
    private var handY = SketchPlan.PAGE / 2f
    private var lean = 0f
    private var seen = 0f
    private var drawing = false
    private var ended = 0f
    private var table: Bitmap? = null
    private var wall: Bitmap? = null
    private lateinit var shadow: Stamp
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val sheet = RectF()
    private val whole = Rect(0, 0, SketchPlan.PAGE, SketchPlan.PAGE)
    private val cover = Rect(0, 0, art.sharp.width, art.sharp.height)
    private val signature = "SlowCore, " + SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).format(Date())
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // letra de mão: a Motorola troca a família "cursive" pela letra dela, mas o arquivo do Android continua lá
        val pen = runCatching { File("/system/fonts/DancingScript-Regular.ttf").takeIf { it.canRead() }?.let(Typeface::createFromFile) }.getOrNull()
        typeface = pen ?: Typeface.create("cursive", Typeface.NORMAL)
        if (pen == null) textSkewX = -0.18f
        isFakeBoldText = true
        textAlign = Paint.Align.RIGHT
        textSize = SIGN
    }
    private val metal = LinearGradient(-5f, 0f, 5f, 0f, intArrayOf(0xFF9AA2B0.toInt(), 0xFFF0F3F8.toInt(), 0xFF8A92A0.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
    private val yellow = LinearGradient(-5f, 0f, 5f, 0f, intArrayOf(0xFFC98A1C.toInt(), 0xFFFFD05E.toInt(), 0xFFD89A2C.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
    private val handle = LinearGradient(-5f, 0f, 5f, 0f, intArrayOf(0xFF5C2F1C.toInt(), 0xFFA8643C.toInt(), 0xFF5A2D1A.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
    private val canBody = LinearGradient(0f, 0f, 22f, 0f, intArrayOf(0xFFDFE4EE.toInt(), WHITE, 0xFF8D95A5.toInt()), null, Shader.TileMode.CLAMP)
    private var behind = false

    override val stillAt = 0.86f
    override val busy: Boolean get() = behind || board?.dripping == true || (live.told >= 1 && ended < 1.2f)

    /** O trabalho feito segue a música, e não o dedo na onda: voltar apagaria a folha. */
    private val target: Int get() = board?.plan?.upTo(story.done(if (still) stillAt else live.told)) ?: 0

    override fun start() {
        shadow = Stamp.of(96, RectF(-0.62f, -0.62f, 0.62f, 0.62f)) { x, y ->
            val out = max(abs(x), abs(y)) * 0.62f - 0.5f
            0.6f * (1 - smooth(-0.02f, 0.11f, out))
        }
    }

    private fun ready(): SketchBoard? {
        val board = board ?: (if (still) SketchBoard(SketchBoard.prepare(art, story.seed), accent, second) else SketchBoard.of(art))?.also { board = it } ?: return null
        board.use(Material.of(if (still) Mood.Kind.Normal else mood.kind))
        // sem animação (miniatura ou "Remover animações"), a folha já aparece no ponto
        if (still || !ValueAnimator.areAnimatorsEnabled()) board.advance(target, Long.MAX_VALUE)
        return board
    }

    override fun advance(seconds: Float) {
        val board = ready() ?: return
        val before = board.done
        board.advance(target, STROKES_NANOS)
        board.drip(seconds)
        behind = target - board.done > 3
        drawing = board.done > before
        val now = board.plan.strokes[(board.done - 1).coerceIn(0, board.plan.strokes.size - 1)]
        val k = 1 - exp(-seconds * (10 + story.force(live.told) * 12))
        val jig = if (drawing) 1 else 0
        handX = lerp(handX, now.lastX + sin(clock * 31) * 5 * jig, k)
        handY = lerp(handY, now.lastY + cos(clock * 27) * 4 * jig, k)
        lean = lerp(lean, (handX / SketchPlan.PAGE - 0.5f) * 0.9f + sin(clock * 9) * 0.1f * jig, k)
        seen = lerp(seen, if (live.told > 0.985f || live.told <= 0) 0f else 1f, 1 - exp(-seconds * 6))
        ended = if (live.told >= 0.999f) ended + seconds else 0f
    }

    override fun Canvas.scene() {
        val board = ready()
        val material = board?.material ?: Material.Paint
        val spot = spot(live.spots.cover)
        if (spot != null) sheet.set(spot) else {
            val side = if (still) (bottom - top) * 0.8f else min(272f, (bottom - top) * 0.6f)
            val y = if (still) top + (bottom - top) * 0.08f else top + 60
            sheet.set(wide / 2 - side / 2, y, wide / 2 + side / 2, y + side)
        }
        place(material)
        // antes da folha: deitado, ela desce até embaixo da onda
        edges(0xFF08090E.toInt(), 380f, 470f)
        val s = sheet.width()
        if (material != Material.Spray) {
            image.color = 0xFF000000.toInt()
            shadow.draw(this, sheet.centerX(), sheet.centerY() + 7, s, s, image)
            image.color = WHITE
            tools(material)
            fill.color = 0xFFF3EDE0.toInt()
            drawRect(sheet.left - 5, sheet.top - 5, sheet.right + 5, sheet.bottom + 5, fill)
        }
        if (board == null) return
        drawBitmap(board.page, whole, sheet, image)
        val end = smooth(0.985f, 1f, at)
        if (end > 0) {
            image.alpha = (255 * end * if (material == Material.Paint) 0.5f else if (material == Material.Watercolor) 0.34f else 0.2f).toInt()
            drawBitmap(art.sharp, cover, sheet, image)
            image.alpha = 255
        }
        if (material != Material.Spray) for (side in 0..1) withSave {
            translate(if (side == 0) sheet.left - 6 else sheet.right + 6, sheet.top - 2)
            rotate(if (side == 0) -40f else 40f)
            fill.color = 0x99EEE2BC.toInt()
            drawRect(-17f, -6f, 17f, 6f, fill)
        }
        if (end > 0.15f) sign(end)
        if (!still) hand(material, board.plan.strokes[(board.done - 1).coerceIn(0, board.plan.strokes.size - 1)])
    }

    private fun Canvas.sign(end: Float) {
        withClip(sheet.left, sheet.top, sheet.left + sheet.width() * (0.52f + 0.48f * smooth(0.15f, 0.9f, end)), sheet.bottom) {
            val x = sheet.right - 10
            val y = sheet.bottom - 13
            letters.textSize = SIGN
            letters.textSize = SIGN * min(1f, sheet.width() * 0.8f / letters.measureText(signature))
            letters.color = 0x8C000000.toInt()
            for ((dx, dy) in AROUND) drawText(signature, x + dx, y + dy, letters)
            letters.color = WHITE
            drawText(signature, x, y, letters)
        }
        if (ended > 0 && ended < 1.1f) {
            // um brilho passa pela obra pronta
            val f = ended / 1.1f
            val x = sheet.left + (f * 1.7f - 0.3f) * sheet.width()
            withClip(sheet) {
                rotate(20f, x, sheet.centerY())
                glow(x, sheet.centerY(), sheet.width() * 0.2f, WHITE, 0.7f * (1 - f), flat = 5f)
            }
        }
    }

    /** A mesa de madeira ou, com o spray, um muro de tijolos. */
    private fun Canvas.place(material: Material) {
        val to = RectF(0f, top, wide, max(480f, bottom + 1))
        if (material == Material.Spray) {
            drawBitmap(wall ?: bricks().also { wall = it }, null, to, image)
            glow(wide / 2, 210f, 250f, accent, 0.3f)
            glow(wide - 30, 40f, 180f, second, 0.26f)
        } else {
            drawBitmap(table ?: wood().also { table = it }, null, to, image)
            glow(90f, 50f, 330f, 0xFFFFD696.toInt(), 0.34f)
            glow(wide - 60, 330f, 220f, accent, 0.16f)
        }
    }

    private fun bricks() = createBitmap(TABLE_W, TABLE_H, Bitmap.Config.RGB_565).also { image ->
        val c = Canvas(image)
        val r = Random(3)
        val paint = Paint()
        c.drawColor(0xFF15141B.toInt())
        for (row in 0..TABLE_H / 17) {
            var x = -(row % 2) * 19f
            while (x < TABLE_W) {
                val y = row * 17f
                val v = 30 + r.nextFloat() * 17
                paint.color = rgb(v + 9, v, v + 7)
                c.drawRect(x + 1, y + 1, x + 37, y + 16, paint)
                paint.color = 0x09FFFFFF
                c.drawRect(x + 1, y + 1, x + 37, y + 3, paint)
                repeat(7) {
                    paint.color = fade(0, r.nextFloat() * 0.26f)
                    val px = x + r.nextFloat() * 34
                    val py = y + r.nextFloat() * 13
                    c.drawRect(px, py, px + 2, py + 2, paint)
                }
                x += 38
            }
        }
    }

    private fun wood() = createBitmap(TABLE_W, TABLE_H, Bitmap.Config.RGB_565).also { image ->
        val c = Canvas(image)
        val r = Random(6)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF2B1D17.toInt())
        var y = 0f
        while (y < TABLE_H) {
            paint.color = fade(if (r.nextBoolean()) 0xFF0C0604.toInt() else 0xFF784E34.toInt(), 0.05f + r.nextFloat() * 0.13f)
            c.drawRect(0f, y, TABLE_W.toFloat(), y + 1 + r.nextFloat() * 1.6f, paint)
            y += 1.6f
        }
        paint.color = 0x73000000
        for (gap in 1..5) c.drawRect(0f, gap * 128f - 10, TABLE_W.toFloat(), gap * 128f - 8.4f, paint)
    }

    /** O material esperando do lado da folha. */
    private fun Canvas.tools(material: Material) {
        val colors = intArrayOf(accent, second, 0xFFF5F0E1.toInt(), 0xFF403C48.toInt())
        val x0 = sheet.left - 25
        if (x0 < 14) return // não cabe do lado da folha
        for (i in 0 until 4) if (material == Material.Watercolor) {
            val y = sheet.top + 46 + i * 36
            dot(x0 + 1, y + 2, 12f, 0x59000000)
            dot(x0, y, 12f, 0xFFEFE9DD.toInt())
            dot(x0, y, 8.4f, colors[i % 3])
            fill.color = 0x66FFFFFF
            drawOval(x0 - 6, y - 5.6f, x0, y - 2.4f, fill)
        } else withSave {
            translate(x0 - 13 + i * 5.4f, sheet.top + 88 + i * 9)
            rotate(-3.4f + i * 1.7f)
            fill.color = 0x59000000
            drawRect(2f, 2f, 8f, 94f, fill)
            fill.color = colors[i]
            if (material == Material.Marker) {
                drawRect(0f, 0f, 8f, 80f, fill)
                fill.color = dim(colors[i], 0.7f)
                drawRect(0f, -16f, 8f, 2f, fill)
            } else {
                drawRect(0f, 0f, 5.6f, 80f, fill)
                shape(0xFFE9CFA4.toInt()) { moveTo(0f, 0f); lineTo(5.6f, 0f); lineTo(2.8f, -11f) }
                shape(dim(colors[i], 0.6f)) { moveTo(1.7f, -6.6f); lineTo(3.9f, -6.6f); lineTo(2.8f, -11f) }
            }
        }
    }

    private fun Canvas.gradient(shader: Shader, draw: Canvas.() -> Unit) {
        fill.color = WHITE
        fill.light = shader
        draw()
        fill.shader = null
    }

    private fun Canvas.hand(material: Material, now: SketchPlan.Stroke) {
        if (seen < 0.02f) return
        val color = if (now.kind == Kind.Paint) now.color else accent
        val scale = sheet.width() / 272
        val x = sheet.left + handX / SketchPlan.PAGE * sheet.width()
        val y = sheet.top + handY / SketchPlan.PAGE * sheet.height()
        // só some ou aparece aos poucos no começo e no fim
        val saved = if (seen < 0.97f) saveLayerAlpha(0f, top, wide, bottom, (seen * 255).toInt()) else save()
        translate(x, y)
        scale(scale, scale)
        if (material == Material.Spray) {
            glow(0f, 0f, 17f, color, 0.7f)
            rotate(lean * 0.4f * DEG)
            translate(20f, -6f)
            fill.color = 0x4D000000
            drawRoundRect(3f, 3f, 25f, 57f, 5f, 5f, fill)
            gradient(canBody) { drawRoundRect(0f, 0f, 22f, 52f, 5f, 5f, fill) }
            fill.color = color
            drawRect(0f, 14f, 22f, 38f, fill)
            drawRect(6f, -11f, 15f, -4f, fill)
            fill.color = 0xFFC4CAD6.toInt()
            drawRoundRect(4f, -5f, 18f, 1f, 2f, 2f, fill)
            fill.color = 0xFF111111.toInt()
            drawRect(5f, -9f, 7f, -6.6f, fill)
        } else {
            rotate((0.62f + lean * 0.35f) * DEG)
            shape(0x3D000000) { moveTo(3f, 2f); lineTo(13f, -12f); lineTo(18f, -112f); lineTo(26f, -111f) }
            when {
                material == Material.Marker -> {
                    val ink = if (now.kind == Kind.Paint) color else 0xFF1E1C26.toInt()
                    shape(ink) { moveTo(-1.6f, 0f); lineTo(1.6f, 0f); lineTo(3f, -8f); lineTo(-3f, -8f) }
                    shape(0xFFEEF0F4.toInt()) { moveTo(-3f, -8f); lineTo(3f, -8f); lineTo(7f, -20f); lineTo(-7f, -20f) }
                    fill.color = ink
                    drawRoundRect(-7f, -96f, 7f, -19f, 3f, 3f, fill)
                    fill.color = 0x4DFFFFFF
                    drawRect(-4f, -94f, -1.4f, -22f, fill)
                }
                now.kind != Kind.Paint -> {
                    shape(0xFF3A3842.toInt()) { moveTo(0f, 0f); lineTo(-1.9f, -6f); lineTo(1.9f, -6f) }
                    shape(0xFFE9CFA4.toInt()) { moveTo(-1.9f, -6f); lineTo(1.9f, -6f); lineTo(5f, -17f); lineTo(-5f, -17f) }
                    gradient(yellow) { drawRect(-5f, -104f, 5f, -17f, fill) }
                    fill.color = 0xFFB9C0CC.toInt()
                    drawRect(-5f, -110f, 5f, -103f, fill)
                    fill.color = 0xFFE88A94.toInt()
                    drawRoundRect(-5f, -120f, 5f, -109f, 3f, 3f, fill)
                }
                else -> {
                    shape(color) { moveTo(0f, 1f); quadTo(-7f, -8f, -4.4f, -19f); lineTo(4.4f, -19f); quadTo(7f, -8f, 0f, 1f) }
                    fill.color = 0xBF3C2818.toInt()
                    drawRect(-4.4f, -24f, 4.4f, -18f, fill)
                    gradient(metal) { drawRect(-4.6f, -40f, 4.6f, -23f, fill) }
                    path.rewind()
                    path.moveTo(-4f, -40f)
                    path.quadTo(-5.6f, -70f, -2f, -122f)
                    path.lineTo(2f, -122f)
                    path.quadTo(5.6f, -70f, 4f, -40f)
                    gradient(handle) { drawPath(path, fill) }
                }
            }
        }
        restoreToCount(saved)
    }

    private companion object {
        /** O tempo de cada quadro para pôr o desenho em dia. */
        const val STROKES_NANOS = 7_000_000L
        const val DEG = (180 / PI).toFloat()
        const val TABLE_W = 360
        const val SIGN = 26f
        const val TABLE_H = 720
        val AROUND = listOf(-1.2f to 0f, 1.2f to 0f, 0f to -1.2f, 0f to 1.4f, 0.8f to 0.9f)
    }
}
