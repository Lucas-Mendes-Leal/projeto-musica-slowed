package com.slowcore.nativo.ui.backdrop

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.Glow.glow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 23 · O Mergulho: a música é uma descida, da superfície ao fundo do mar, onde a capa sai de um baú. Nas partes fortes o
 * mar acende; os versos sobem em bolhas; no Nightcore, dois golfinhos puxam o mergulhador.
 */
internal class DiveBackdrop(art: CoverArt, story: SongStory, live: SceneLive) : StoryBackdrop(art, story, live) {
    private class Jelly(val y: Float, val x: Float, val size: Float, val phase: Float, val color: Int)
    private class Shoal(val y: Float, val way: Float, val speed: Float, val x: Float, val count: Int, val phase: Float, val size: Float)
    private class Coral(val y: Float, val left: Boolean, val kind: Int, val size: Float, val phase: Float, val color: Int)
    private class Flake(val x: Float, val y: Float, val depth: Float, val phase: Float)
    private class Bubble(val x: Float, var y: Float, val radius: Float, val phase: Float)
    private class Word(val text: String, val x: Float, var y: Float, val phase: Float, val radius: Float) {
        var age = 0f
    }

    private val deep = min(5200f, story.seconds * 20)
    private val random = Random(story.seed + 21)
    private var whaleAt = 0f
    private var anglerAt = 0f
    private var jellies = emptyList<Jelly>()
    private var shoals = emptyList<Shoal>()
    private var corals = emptyList<Coral>()
    private var snow = emptyList<Flake>()
    private lateinit var walls: List<Strip>
    private lateinit var ray: Stamp
    private lateinit var coralShapes: List<Stamp>
    private lateinit var bell: Stamp
    private lateinit var fishes: List<Stamp>
    private lateinit var torch: Stamp
    private lateinit var ring: Stamp
    private val masks = Paint(Paint.FILTER_BITMAP_FLAG)
    private val screen = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    private val water = Fade()
    private val dusk = Fade()
    private val sand = Fade()
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val arms = FloatArray(4 * 6 * 6)
    private val streaks = FloatArray(4 * 70)

    private var bubbles = ArrayList<Bubble>()
    private var words = ArrayList<Word>()
    private var breath = 0f
    private var nextWord = 0f
    private var lane = -1
    private var lit = 0f
    private var kick = 0f
    private var before = -1f

    override val stillAt = 0.52f

    override fun start() {
        val r = Random(story.seed + 21)
        whaleAt = deep * (0.44f + r.nextFloat() * 0.1f)
        anglerAt = deep * (0.76f + r.nextFloat() * 0.06f)
        fun color() = r.nextFloat().let { if (it < 0.5f) accent else if (it < 0.85f) second else 0xFF96DCFF.toInt() }
        fun every(from: Float, to: Float, gap: Float, more: Float) = generateSequence(from) { it + gap + r.nextFloat() * more }.takeWhile { it < to }.toList()
        jellies = every(deep * 0.16f, deep - 190, 95f, 120f).map { Jelly(it, 0.53f + r.nextFloat() * 0.39f, 0.55f + r.nextFloat() * 0.9f, r.nextFloat() * 6, color()) }
        shoals = every(120f, deep * 0.72f, 210f, 260f).map { Shoal(it, if (r.nextBoolean()) 1f else -1f, 16 + r.nextFloat() * 22, r.nextFloat(), 9 + r.nextInt(12), r.nextFloat() * 6, 0.7f + r.nextFloat() * 0.7f) }
        corals = every(170f, deep + 80, 17f, 32f).map { Coral(it, r.nextBoolean(), r.nextInt(3), 0.6f + r.nextFloat() * 0.9f, r.nextFloat() * 6, color()) }
        snow = List(60) { Flake(r.nextFloat(), r.nextFloat(), 0.35f + r.nextFloat() * 0.9f, r.nextFloat() * 6) }

        val density = size.minDimension / WIDTH
        // 0 e 1: perto, esquerda e direita; 2 e 3: longe
        walls = List(4) { i ->
            val left = i % 2 == 0
            val k = i / 2
            Strip(PIECE, density, RectF(0f, -1f, 108f, PIECE + 1)) { from, paint ->
                val shape = Path()
                shape.moveTo(0f, -1f)
                var y = -1f
                while (y < PIECE + 6) {
                    shape.lineTo(wall(from + y, left, k), y)
                    y += 5
                }
                shape.lineTo(0f, PIECE + 6)
                shape.close()
                drawPath(shape, paint)
            }
        }
        ray = Stamp.of(96, RectF(-1f, 0f, 1f, 1f)) { x, y ->
            val v = (y + 1) / 2
            val half = lerp(0.18f, 0.85f, v)
            (1 - v) * smooth(half, half * 0.35f, abs(x))
        }
        coralShapes = List(3) { kind -> Stamp.of(RectF(-4f, -36f, 36f, 26f), density * 1.5f) { coralShape(kind, it) } }
        bell = Stamp.of(RectF(-1.05f, -1.15f, 1.05f, 0.35f), 50f) {
            val shape = Path()
            shape.moveTo(-1f, 0.1f)
            shape.cubicTo(-1.05f, -1.45f, 1.05f, -1.45f, 1f, 0.1f)
            for (i in 0 until 5) shape.quadTo(1 - (i + 0.5f) * 0.4f, 0.32f, 1 - (i + 1) * 0.4f, 0.1f)
            drawPath(shape, it)
        }
        fishes = List(3) { i -> Stamp.of(RectF(-11f, -6f, 7f, 6f), density * 2) { fishShape((i - 1) * 2.2f, it) } }
        torch = Stamp.of(160, RectF(0f, -110f, 215f, 110f)) { x, y ->
            val dx = (x + 1) / 2 * 215 - 18
            val dy = y * 110
            val far = hypot(dx, dy)
            val angle = kotlin.math.atan2(dy, dx)
            if (dx <= 0) 0f else (1 - far / 196).coerceIn(0f, 1f).pow(1.1f) * smooth(0.36f, 0.2f, abs(angle))
        }
        ring = Stamp.of(64, RectF(-1f, -1f, 1f, 1f)) { x, y ->
            val r2 = hypot(x, y)
            max(0.2f * smooth(0.94f, 0.88f, r2) + 0.25f * smooth(0.6f, 0.9f, r2) * smooth(0.98f, 0.92f, r2), smooth(0.8f, 0.9f, r2) * smooth(1f, 0.93f, r2))
        }
    }

    private fun Canvas.coralShape(kind: Int, paint: Paint) {
        val pen = Paint(paint).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val shape = Path()
        when (kind) {
            0 -> for (i in -2..2) {
                val a = i * 0.42f
                val x = 18 * cos(a * 0.8f)
                val y = 18 * sin(a * 0.8f) - 3
                pen.strokeWidth = 2.2f
                shape.rewind()
                shape.moveTo(0f, 0f)
                shape.quadTo(9 * cos(a), 9 * sin(a), x, y)
                drawPath(shape, pen)
                drawCircle(x, y, 2.6f, paint)
            }
            1 -> {
                drawArc(-6f, -12f, 12f, 12f, -90f, 180f, true, paint)
                pen.strokeWidth = 1.2f
                for (i in 0 until 3) drawArc(-5f - i, -14f - i * 3, 13f + i * 3, 14f + i * 3, -50f, 100f, false, pen)
            }
            else -> {
                pen.strokeWidth = 1.8f
                for (i in 0 until 4) {
                    shape.rewind()
                    shape.moveTo(0f, i * 2f - 3)
                    shape.cubicTo(10f, -6f + i * 2, 14f + i * 2, -16f, 10f + i * 4, -30f + i * 3)
                    drawPath(shape, pen)
                }
            }
        }
    }

    /** O olho é um furo: por ele se vê a água. */
    private fun Canvas.fishShape(tail: Float, paint: Paint) {
        val shape = Path()
        shape.fillType = Path.FillType.EVEN_ODD
        shape.addOval(-6.4f, -2.7f, 6.4f, 2.7f, Path.Direction.CW)
        shape.addCircle(3.6f, -0.7f, 0.85f, Path.Direction.CW)
        drawPath(shape, paint)
        shape.rewind()
        shape.moveTo(-5f, 0f)
        shape.lineTo(-10f, -3 + tail)
        shape.lineTo(-10f, 3 + tail)
        shape.close()
        drawPath(shape, paint)
    }

    private fun wall(y: Float, left: Boolean, k: Int): Float {
        val n = story.noise(y / 58 + k * 40 + if (left) 0 else 90) * 0.62f + story.noise(y / 19 + k * 17 + if (left) 5 else 70) * 0.28f
        return (if (k == 1) 6 else 20) + n * (if (k == 1) 46 else 78) * smooth(20f, 360f, y)
    }

    // ---- o momento ----

    private var p = 0f
    private var down = 0f
    private var diverX = 128f
    private var dark = 0f

    private fun onScreen(y: Float) = y - down + DIVER_Y

    override fun advance(seconds: Float) {
        val now = at
        // pulou de lugar: as bolhas de antes não fazem sentido
        if (abs(now - before) > 0.03f) {
            bubbles.clear()
            words.clear()
        }
        before = now
        lit = lerp(lit, smooth(0.35f, 0.95f, story.force(now)), 1 - kotlin.math.exp(-seconds * 2.5f))
        if (passed <= 0) return
        val n = mood.nightcore
        kick += passed * (3 + n * 7 + mood.sped * 2 - mood.slowed * 1.2f)
        breath += passed
        if (breath > 2.6f - n * 1.4f) {
            breath = 0f
            repeat(5) { bubbles += Bubble(diverX + 6 + random.nextFloat() * 8, DIVER_Y - 2 - it * 7, 1.5f + random.nextFloat() * 3.4f, random.nextFloat() * 6) }
        }
        nextWord -= passed
        if (nextWord < 0 && live.words.isNotEmpty() && live.dragged == null) {
            val text = live.words.removeFirst()
            // uma de cada lado, para uma bolha não cobrir a outra
            lane = (lane + 1) % LANES.size
            letters.textSize = WORD
            val radius = max(17f, letters.measureText(text) / 2 + 7)
            nextWord = 0.55f + radius * 0.012f
            words += Word(text, diverX + LANES[lane], DIVER_Y - 30, random.nextFloat() * 6, radius)
        }
        val surface = onScreen(-146f)
        for (b in bubbles) b.y -= passed * (34 + b.radius * 9)
        bubbles.removeAll { it.y < max(top + 90, surface) }
        for (w in words) {
            w.age += passed
            w.y -= passed * (40 + n * 22)
        }
        words.removeAll { it.y <= wordTop() }
    }

    /** A altura em que as palavras estouram: abaixo do nome da música e da superfície. */
    private fun wordTop() = max((spot(live.spots.cover)?.bottom ?: (top + 60)) + 26, onScreen(-112f))

    override fun Canvas.scene() {
        p = at
        down = p * deep
        dark = smooth(0.1f, 0.5f, p)
        if (still) lit = 0.8f
        diverX = (if (wide > WIDTH + 1) wide * 0.5f else 128f) + sin(clock * 0.6f) * 5
        water()
        surface()
        whale()
        rocks(1)
        for (s in shoals) shoal(s)
        rocks(0)
        for (c in corals) coral(c)
        for (j in jellies) jelly(j)
        angler()
        seabed()
        diver()
        floating()
        val s = mood.slowed
        if (s > 0.02f) {
            for (i in 0 until 4) glow(wrap(i * 130 + clock * 6, wide + 200) - 100, 170f + i * 66, 120f, blend(accent, 0xFF78A0DC.toInt(), 0.5f), 0.16f * s)
            fill.color = fade(0xFF020612.toInt(), 0.22f * s)
            drawRect(0f, top, wide, bottom + 1, fill)
        }
        if (!still && p > 0.02f && live.spots.play != null) {
            letters.textAlign = Paint.Align.RIGHT
            letters.textSize = 12f
            val y = (spot(live.spots.cover)?.bottom ?: (top + 80)) + 14
            val text = "${(p * story.seconds * 5).toInt()} m de fundo"
            letters.color = 0xA0000A19.toInt()
            drawText(text, wide - 21, y + 1, letters)
            letters.color = 0xD9E1F0FA.toInt()
            drawText(text, wide - 22, y, letters)
            letters.textAlign = Paint.Align.CENTER
        }
        edges(0xFF040A14.toInt(), 382f, 478f)
    }

    private fun Canvas.water() {
        var i = 0
        while (i < DEPTHS.size - 2 && p > DEPTHS[i + 1].first) i++
        val t = ((p - DEPTHS[i].first) / (DEPTHS[i + 1].first - DEPTHS[i].first)).coerceIn(0f, 1f)
        val n = mood.slowed
        val tint = dim(second, 0.5f)
        val q = 0.16f + 0.1f * n
        fill.light = water.of(
            top, 480f,
            dim(blend(blend(DEPTHS[i].second, DEPTHS[i + 1].second, t), tint, q), 1 - n * 0.25f),
            dim(blend(blend(DEPTHS[i].third, DEPTHS[i + 1].third, t), tint, q), 1 - n * 0.3f),
        )
        drawRect(0f, top, wide, bottom + 1, fill)
        fill.shader = null
        // os raios de sol somem com a profundidade
        val sun = (1 - smooth(0.02f, 0.5f, p)) * 0.8f + n * 0.12f
        if (sun <= 0.01f) return
        masks.xfermode = screen
        for (k in 0 until 7) {
            val x = (20 + k * 56) * wide / WIDTH + sin(clock * 0.25f + k * 1.7f) * 24
            val w = 16 + 12 * sin(clock * 0.4f + k * 2.3f)
            masks.color = fade(0xFFBEF0FF.toInt(), sun * (0.14f + 0.09f * sin(clock * 0.7f + k * 1.9f)))
            withSave {
                translate(x, top - 10)
                skew(-0.15f, 0f)
                ray.draw(this, 0f, 0f, 14 + w * 1.6f, 420f, masks)
            }
        }
        masks.xfermode = null
    }

    private fun Canvas.surface() {
        val y = onScreen(-150f)
        if (y < top - 20) return
        fun wave(x: Float) = y + sin(x * 0.032f + clock * 1.5f) * 4 + sin(x * 0.071f - clock * 1.1f) * 2
        fill.light = dusk.of(y - 150, y, blend(accent, 0xFF3C508C.toInt(), 0.6f), blend(accent, 0xFFFFDEAA.toInt(), 0.65f))
        path.rewind()
        path.moveTo(0f, top - 5)
        path.lineTo(wide, top - 5)
        var x = wide
        while (x > -8) {
            path.lineTo(x, wave(x))
            x -= 8
        }
        drawPath(path, fill)
        fill.shader = null
        trace(0xBFFFFFFF.toInt(), 2f) {
            moveTo(0f, wave(0f))
            var at = 8f
            while (at < wide + 8) {
                lineTo(at, wave(at))
                at += 8
            }
        }
        // o barquinho de onde ele pulou
        val bx = 246f
        val by = wave(bx)
        shape(WOOD) { moveTo(bx - 40, by - 9); lineTo(bx + 44, by - 9); quadTo(bx + 30, by + 13, bx - 22, by + 12) }
        fill.color = accent
        drawRect(bx - 38, by - 9, bx + 42, by - 5.6f, fill)
        fill.color = WOOD
        drawRect(bx - 1, by - 44, bx + 1.4f, by - 8, fill)
        shape(0xFFF4EFE4.toInt()) { moveTo(bx + 3, by - 43); lineTo(bx + 3, by - 13); lineTo(bx + 28, by - 13) }
    }

    private fun Canvas.rocks(k: Int) {
        val offset = down * (if (k == 1) 0.5f else 1f) + top
        masks.color = if (k == 1) fade(blend(dim(second, 0.12f), 0xFF081E36.toInt(), 0.7f), 0.75f) else blend(dim(second, 0.07f), 0xFF030A16.toInt(), 0.75f)
        for (side in 0..1) walls[k * 2 + side].each(offset, offset + 480 - top) { stamp, y ->
            // o pedaço encosta no vizinho num ponto inteiro da tela, sem sobrar nem faltar: senão aparece um risco
            val from = ((top + y) * unit).roundToInt() / unit
            withClip(0f, from, wide, from + PIECE) { stamp.draw(this, if (side == 0) 0f else wide, from, if (side == 0) 1f else -1f, 1f, masks) }
        }
    }

    private fun Canvas.coral(c: Coral) {
        val y = onScreen(c.y)
        if (y < top + 10 || y > 470) return
        // a parede está desenhada a partir da folha, e não do mergulhador
        val edge = wall(y + down, c.left, 0)
        val into = if (c.kind == 1) 7 else 2
        val x = if (c.left) edge - into else wide - edge + into
        val shine = smooth(0.12f, 0.45f, p) * (0.18f + 1.05f * lit) * (0.75f + 0.25f * sin(clock * 1.6f + c.phase))
        if (shine > 0.08f) glow(x + (if (c.left) 10 else -10) * c.size, y, 34 * c.size, c.color, shine * 0.55f)
        masks.color = blend(blend(dim(c.color, 0.34f), 0xFF0A1E2E.toInt(), 0.3f), blend(c.color, WHITE, 0.25f), shine.coerceIn(0f, 1f))
        withSave {
            translate(x, y)
            scale(if (c.left) c.size else -c.size, c.size)
            rotate(sin(clock * 0.9f + c.phase) * if (c.kind == 1) 0f else 6f)
            coralShapes[c.kind].draw(this, masks)
        }
    }

    private fun Canvas.jelly(j: Jelly) {
        val y = onScreen(j.y) + sin(clock * 0.8f + j.phase) * 9
        if (y < top + 20 || y > 470) return
        val x = j.x * wide + sin(clock * 0.3f + j.phase) * 16
        val pulse = sin(clock * 2 + j.phase)
        val w = 22 * j.size * (1 + pulse * 0.1f)
        val h = 19 * j.size * (1 - pulse * 0.12f)
        val shine = 0.34f + 0.75f * lit
        glow(x, y, 74 * j.size, j.color, 0.5f * shine)
        var n = 0
        for (i in 0 until 6) {
            val from = x + (i - 2.5f) * w * 0.3f
            var px = from
            var py = y + 1
            for (k in 1..6) {
                val nx = from + sin(clock * 2 - k * 0.8f + i + j.phase) * 1.2f * k * j.size
                val ny = y + k * (8 + i % 3 * 1.6f) * j.size * (1 - pulse * 0.05f)
                arms[n++] = px
                arms[n++] = py
                arms[n++] = nx
                arms[n++] = ny
                px = nx
                py = ny
            }
        }
        line.color = fade(blend(j.color, WHITE, 0.3f), 0.24f + 0.4f * shine)
        line.strokeWidth = 1.3f
        drawLines(arms, line)
        masks.color = fade(blend(j.color, WHITE, 0.12f), 0.32f + 0.32f * shine)
        bell.draw(this, x, y, w, h, masks)
        glow(x, y - h * 0.5f, w * 0.95f, blend(j.color, WHITE, 0.75f), 0.35f + 0.35f * shine, flat = h / w * 0.8f)
    }

    private fun Canvas.shoal(s: Shoal) {
        val y = onScreen(s.y)
        if (y < top || y > 480) return
        val x = wrap(s.x * wide + s.way * clock * s.speed * (1 + mood.sped + mood.nightcore * 2), wide + 160) - 80
        val shine = smooth(0.15f, 0.5f, p) * lit
        if (shine > 0.1f) glow(x, y, 70f, accent, 0.3f * shine)
        masks.color = blend(blend(0xFFB0D6E2.toInt(), 0xFF3C6482.toInt(), p), blend(accent, WHITE, 0.3f), (0.2f + shine).coerceAtMost(1f))
        for (i in 0 until s.count) {
            val big = s.size * (0.8f + i % 3 * 0.16f)
            val tail = fishes[(sin(clock * 9 + i) * 1.4f + 1.5f).toInt().coerceIn(0, 2)]
            tail.draw(this, x + sin(i * 2.4f + s.phase) * 34 + sin(clock * 0.9f + i) * 4, y + cos(i * 1.7f + s.phase) * 18 + sin(clock * 1.3f + i * 2) * 3, s.way * big, big, masks)
        }
    }

    private fun Canvas.whale() {
        val t = (down - whaleAt) / deep * story.seconds / 22 + 0.5f
        if (t <= 0 || t >= 1) return
        val alpha = smooth(0f, 0.12f, t) * (1 - smooth(0.88f, 1f, t)) * 0.85f
        val f = sin(clock * 1.1f) * 9
        val color = fade(blend(0xFF3A709E.toInt(), dim(second, 0.6f), 0.3f), alpha)
        withSave {
            translate(lerp(wide + 190, -210f, t), onScreen(whaleAt) * 0.55f + 118 + sin(clock * 0.6f) * 5)
            shape(color) {
                moveTo(-92f, 2f)
                cubicTo(-88f, -34f, -20f, -42f, 34f, -22f)
                cubicTo(70f, -10f, 92f, -4f, 112f, f * 0.6f)
                lineTo(140f, -16 + f)
                quadTo(132f, f, 142f, 14 + f)
                lineTo(110f, f * 0.6f + 6)
                cubicTo(70f, 16f, 34f, 34f, -20f, 30f)
                cubicTo(-62f, 28f, -90f, 20f, -92f, 2f)
            }
            shape(fade(dim(color, 0.85f), alpha)) { moveTo(-26f, 20f); quadTo(-8f, 46 + f * 0.6f, 18f, 52 + f); quadTo(12f, 30f, 4f, 18f) }
            for (i in 0 until 6) trace(fade(0xFFBEE1F0.toInt(), 0.3f * alpha), 1f) { moveTo(-86f + i * 4, 8f + i * 3); quadTo(-52f, 18 + i * 2.4f, -18f + i * 3, 16 + i * 2.2f) }
            dot(-64f, -4f, 1.9f, fade(0xFFE6F5FF.toInt(), alpha))
        }
    }

    private fun Canvas.angler() {
        val y = onScreen(anglerAt)
        if (y < top || y > 470) return
        val wag = sin(clock * 4) * 3
        withSave {
            translate(wide * 0.783f + sin(clock * 0.5f) * 10, y + sin(clock * 0.9f) * 5)
            glow(-40f, -26f, 58f, 0xFFBEFFD6.toInt(), 0.75f * (0.6f + 0.4f * sin(clock * 2.3f)))
            fill.color = NIGHT
            drawOval(-29f, -21f, 29f, 21f, fill)
            shape(NIGHT) { moveTo(24f, 0f); lineTo(46f, -13 + wag); lineTo(44f, 13 + wag) }
            trace(NIGHT, 2f) { moveTo(-8f, -18f); quadTo(-26f, -44f, -40f, -27f) }
            dot(-40f, -26f, 4f, 0xFFE9FFE4.toInt())
            shape(0xFF02060C.toInt()) { moveTo(-28f, -1f); quadTo(-14f, 17f, 3f, 8f); quadTo(-10f, 3f, -28f, -1f) }
            for (i in 0 until 6) shape(0xFFEAF6EA.toInt()) { moveTo(-24 + i * 4.4f, 1 + i * 1.1f); lineTo(-22 + i * 4.4f, 7 + i * 0.7f); lineTo(-20 + i * 4.4f, 2.2f + i * 1.1f) }
            dot(-12f, -8f, 3.6f, 0xFFFFF7C9.toInt())
            dot(-13f, -8f, 1.6f, 0xFF000000.toInt())
        }
    }

    private val sharpFrom = Rect(0, 0, art.sharp.width, art.sharp.height)
    private val treasure = RectF()
    private val rounded = Path()

    /** O fundo do mar e o tesouro: a capa sai do baú. */
    private fun Canvas.seabed() {
        val y = onScreen(deep + 82)
        if (y > 500) return
        val open = overshoot(smooth(0.955f, 0.995f, p))
        val cx = wide * 0.661f
        val cy = y - 4
        glow(cx, cy - 30, 150 * open + 10, blend(accent, 0xFFFFD882.toInt(), 0.5f), 0.75f * open)
        fill.light = sand.of(y - 12, y + 90, blend(0xFF5C5C68.toInt(), second, 0.2f), BG)
        path.rewind()
        path.moveTo(0f, bottom + 1)
        var x = 0f
        while (x < wide + 8) {
            path.lineTo(x, y - sin(x * 0.025f + 1) * 5 - sin(x * 0.06f) * 2)
            x += 8
        }
        path.lineTo(wide + 8, bottom + 1)
        drawPath(path, fill)
        fill.shader = null
        if (open > 0.02f) {
            val s = 58 * open
            val high = cy - 34 - 26 * open + sin(clock * 1.4f) * 3
            for (i in 0 until 9) {
                val a = i / 9f * 2 * PI.toFloat() + clock * 0.25f
                shape(fade(0xFFFFE296.toInt(), 0.13f * open)) { moveTo(cx, high); lineTo(cx + cos(a) * 110, high + sin(a) * 110); lineTo(cx + cos(a + 0.2f) * 110, high + sin(a + 0.2f) * 110) }
            }
            withSave {
                translate(cx, high)
                rotate(sin(clock * 0.9f) * 3.4f)
                treasure.set(-s / 2, -s / 2, s / 2, s / 2)
                rounded.rewind()
                rounded.addRoundRect(treasure, 9f, 9f, Path.Direction.CW)
                withSave {
                    clipPath(rounded)
                    drawBitmap(art.sharp, sharpFrom, treasure, masks.also { it.color = WHITE })
                }
                line.color = 0xFFFFE09A.toInt()
                line.strokeWidth = 2f
                drawPath(rounded, line)
            }
        }
        withSave {
            translate(cx, cy)
            fill.color = 0xFF5A3520.toInt()
            drawRoundRect(-31f, -22f, 31f, 8f, 4f, 4f, fill)
            fill.color = GOLD
            drawRect(-31f, -22f, 31f, -18.6f, fill)
            drawRect(-22f, -22f, -17f, 8f, fill)
            drawRect(17f, -22f, 22f, 8f, fill)
            drawRoundRect(-6f, -19f, 6f, -7f, 2f, 2f, fill)
            dot(0f, -13.5f, 2f, 0xFF3A2010.toInt())
            translate(0f, -22f)
            scale(1f, lerp(1f, -0.75f, open))
            shape(0xFF6B4027.toInt()) { moveTo(-31f, 0f); cubicTo(-31f, -22f, 31f, -22f, 31f, 0f) }
            fill.color = GOLD
            drawRect(-31f, -3f, 31f, 0f, fill)
        }
        if (open > 0.4f) for (i in 0 until 10) {
            val a = wrap(clock * 0.35f + i / 10f, 1f)
            glow(cx + sin(i * 2.6f) * 44 * (0.4f + a), cy - 20 - a * 110, 6f, 0xFFFFE28C.toInt(), sin(a * PI.toFloat()) * 0.9f * open)
        }
    }

    private fun Canvas.dolphin(x: Float, y: Float, k: Int) {
        val j = sin(clock * 5 + k)
        val color = blend(0xFF80A4BE.toInt(), second, 0.18f)
        withSave {
            translate(x, y + j * 5)
            rotate((0.72f + j * 0.13f) * DEG)
            shape(dim(color, 0.8f)) { moveTo(-31f, 0f); lineTo(-44f, -8 - j * 4); quadTo(-38f, 0f, -44f, 8 - j * 4) }
            shape(color) { moveTo(-34f, 0f); cubicTo(-18f, -16f, 10f, -15f, 24f, -4f); lineTo(37f, -1f); quadTo(36f, 3f, 24f, 4f); cubicTo(6f, 12f, -18f, 10f, -34f, 0f) }
            shape(color) { moveTo(-6f, -11f); quadTo(-13f, -23f, -20f, -22f); quadTo(-15f, -14f, -15f, -8f) }
            shape(blend(color, WHITE, 0.6f)) { moveTo(26f, 3f); cubicTo(8f, 10f, -8f, 9f, -20f, 5f); quadTo(4f, 5f, 26f, 3f) }
            dot(19f, -3f, 1.5f, 0xFF0B1420.toInt())
        }
    }

    private fun Canvas.diver() {
        val n = mood.nightcore
        val x = diverX
        val y = DIVER_Y + sin(clock * 0.9f) * 4
        if (n > 0.03f) {
            // chegam nadando de baixo quando o Nightcore começa
            val px = x + 66 + (1 - n) * 160
            val py = y + 62 + (1 - n) * 120
            for (k in 0..1) {
                trace(fade(0xFFEBE1C8.toInt(), 0.85f * n), 1.4f) { moveTo(x + 18, y + 10); quadTo(x + 38, y + 42 + k * 8, px + k * 42 - 22, py - k * 34 - 8) }
                dolphin(px + k * 42, py - k * 34, k * 2)
            }
        }
        withSave {
            translate(x, y)
            rotate((lerp(0.32f, 0.78f, n) + sin(clock * 0.7f) * 0.05f) * DEG)
            if (dark > 0.02f) {
                masks.color = fade(0xFFFFEEBE.toInt(), 0.5f * dark)
                masks.xfermode = screen
                withSave {
                    translate(2f, 2f)
                    rotate(27f)
                    torch.draw(this, masks)
                }
                masks.xfermode = null
            }
            for (s in 0..1) {
                val a = sin(kick + s * PI.toFloat()) * 0.4f
                withSave {
                    translate((if (s == 1) -3.5f else 3.5f) - 5, -7f)
                    rotate((PI.toFloat() + a * 0.8f - 0.1f) * DEG)
                    fill.color = if (s == 1) SUIT_DARK else SUIT
                    drawRoundRect(-4f, -1f, 4f, 16f, 4f, 4f, fill)
                    shape(0xFF26303D.toInt()) { moveTo(-4f, 14f); lineTo(4f, 14f); lineTo(6.5f + a * 5, 28f); lineTo(-6.5f + a * 5, 28f) }
                }
            }
            fill.color = 0xFF4B5668.toInt()
            drawRoundRect(-17f, -13f, -9f, 9f, 4f, 4f, fill)
            fill.color = SUIT
            drawRoundRect(-11f, -13f, 9f, 12f, 8f, 8f, fill)
            fill.color = SUIT_DARK
            drawRect(-11f, -3f, 9f, 0f, fill)
            fill.color = BRASS
            drawRect(-3f, -4f, 2f, 1f, fill)
            line.color = SUIT
            line.strokeWidth = 6.4f
            drawLine(4f, 1f, 17f, 10f, line)
            dot(18f, 11f, 3.4f, 0xFFE9EDF2.toInt())
            withSave {
                translate(19f, 11f)
                rotate(34f)
                fill.color = 0xFF333C49.toInt()
                drawRect(-2f, -2.6f, 7f, 2.6f, fill)
                fill.color = 0xFFFFF3C4.toInt()
                drawRect(6f, -2.6f, 8f, 2.6f, fill)
            }
            dot(4f, 20f, 13f, BRASS)
            fill.color = 0xFFB9832F.toInt()
            drawRect(-8f, 8.4f, 11f, 12.4f, fill)
            dot(7f, 21f, 9.3f, 0xFFF6D58C.toInt())
            dot(7f, 21f, 7.9f, 0xFF0D2A3A.toInt())
            dot(7f, 21f, 7f, fade(blend(0xFF4696B0.toInt(), accent, 0.5f), 0.5f + 0.4f * (0.35f + lit).coerceAtMost(1f)))
            withSave {
                translate(4f, 18f)
                rotate(34f)
                fill.color = 0xBFFFFFFF.toInt()
                drawOval(-2f, -3.3f, 2f, 3.3f, fill)
            }
        }
    }

    private fun Canvas.floating() {
        val n = mood.nightcore
        var i = 0
        for (f in snow) {
            val y = wrap(f.y * 430 - down * f.depth * 1.15f - clock * 4, 430f) + max(top, 0f) + 40
            val x = f.x * wide + sin(clock * 0.4f + f.phase) * 8
            val alpha = (0.16f + 0.4f * smooth(0.1f, 0.6f, p)) * f.depth
            if (n > 0.2f) {
                streaks[i++] = x
                streaks[i++] = y
                streaks[i++] = x - 9 * n
                streaks[i++] = y - 15 * n * f.depth
            } else glow(x, y, f.depth * 2.4f, 0xFFD7EEFA.toInt(), alpha * 1.3f)
        }
        if (i > 0) {
            line.color = fade(0xFFD7F0FF.toInt(), 0.4f * n)
            line.strokeWidth = 0.9f
            drawLines(streaks, 0, i, line)
        }
        masks.color = 0xBFE1F6FF.toInt()
        for (b in bubbles) ring.draw(this, b.x + sin(clock * 3 + b.phase) * 3, b.y, b.radius, b.radius, masks)
        if (words.isEmpty()) return
        letters.textSize = WORD
        val end = wordTop()
        for (w in words) {
            val x = (w.x + sin(clock * 0.9f + w.phase) * 7 + w.age * 4).coerceIn(w.radius + 6, wide - w.radius - 6)
            val pop = ((end + 16 - w.y) / 16).coerceIn(0f, 1f)
            val alpha = 1 - pop
            val s = overshoot(w.age / 0.5f) * (1 + pop * 0.35f)
            withSave {
                translate(x, w.y)
                scale(s, s * (1 + sin(clock * 2.4f + w.phase) * 0.03f))
                glow(0f, 0f, w.radius, accent, 0.3f * alpha)
                masks.color = fade(blend(accent, WHITE, 0.6f), 0.75f * alpha)
                ring.draw(this, 0f, 0f, w.radius, w.radius, masks)
                withSave {
                    translate(-w.radius * 0.45f, -w.radius * 0.5f)
                    rotate(-40f)
                    fill.color = fade(WHITE, 0.85f * alpha)
                    drawOval(-w.radius * 0.17f, -w.radius * 0.1f, w.radius * 0.17f, w.radius * 0.1f, fill)
                }
                letters.color = fade(0xFF001428.toInt(), 0.7f * alpha)
                drawText(w.text, 0.8f, 5.4f, letters)
                letters.color = fade(WHITE, alpha)
                drawText(w.text, 0f, 4.6f, letters)
            }
        }
    }

    private companion object {
        const val DIVER_Y = 286f
        const val WORD = 13f
        val LANES = floatArrayOf(8f, 104f, 48f, 150f)
        const val PIECE = 160f
        const val DEG = 57.29578f
        const val WOOD = 0xFF3A2430.toInt()
        const val NIGHT = 0xFF0A1420.toInt()
        const val GOLD = 0xFFD9A544.toInt()
        const val SUIT = 0xFFC8743A.toInt()
        const val SUIT_DARK = 0xFF9A5227.toInt()
        const val BRASS = 0xFFE0AD52.toInt()

        /** A cor da água em cima e embaixo, da superfície ao fundo. */
        val DEPTHS = listOf(
            Triple(0f, 0xFF4ABECC.toInt(), 0xFF1E78A8.toInt()),
            Triple(0.22f, 0xFF1870A0.toInt(), 0xFF0C467A.toInt()),
            Triple(0.55f, 0xFF093060.toInt(), 0xFF051A40.toInt()),
            Triple(1f, 0xFF04112A.toInt(), 0xFF020714.toInt()),
        )
    }
}
