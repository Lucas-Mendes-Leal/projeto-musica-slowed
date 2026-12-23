package com.slowcore.nativo.ui.backdrop

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.Glow.glow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * 21 · O Mundo da Música: as montanhas são a onda da música e um viajante anda por elas, do amanhecer (começo) à noite
 * (fim). A capa é a lua. Slowed + Reverb põe um lago que reflete tudo; Nightcore, vento, corrida e estrelas cadentes.
 */
internal class WorldBackdrop(art: CoverArt, story: SongStory, live: SceneLive) : StoryBackdrop(art, story, live) {
    private class Tree(val x: Float, val size: Float, val phase: Float)
    private class Star(val x: Float, val y: Float, val size: Float, val phase: Float)
    private class Cloud(val x: Float, val y: Float, val size: Float, val alpha: Float, val speed: Float)

    private val long = story.seconds * PER_SECOND
    private val gray = art.palette.accent.let { maxOf(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) - minOf(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) } < 24
    private val ground = blend(0xFF090B12.toInt(), dim(second, 0.18f), 0.5f)
    private val ink = blend(ground, 0xFF000000.toInt(), 0.35f)
    private var trees = emptyList<Tree>()
    private var front = emptyList<Tree>()
    private var stars = emptyList<Star>()
    private var clouds = emptyList<Cloud>()
    private var flies = emptyList<Star>()
    private lateinit var far: List<Strip>
    private lateinit var path1: Strip
    private lateinit var near: Strip
    private lateinit var pine: Stamp
    private lateinit var puff: Stamp
    private lateinit var beam: Stamp
    private lateinit var moon: Bitmap
    private lateinit var moonPaint: Paint
    private val masks = Paint(Paint.FILTER_BITMAP_FLAG)
    private val screen = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    private val skyFade = Fade()
    private val farFades = List(2) { Fade() }
    private val hazeFades = List(2) { Fade() }
    private val groundFade = Fade()
    private val nearFade = Fade()
    private val lakeFade = Fade()
    private val grass = FloatArray(4 * 400)
    private var stride = 0f
    private var drift = 0f
    private var shot: FloatArray? = null
    private val random = Random(story.seed)

    override val stillAt = 0.66f

    override fun start() {
        val r = Random(story.seed + 1)
        trees = buildList {
            var x = -200f
            while (x < long + 900) {
                if (r.nextFloat() > height(x) * 1.05f - 0.05f) add(Tree(x, 0.75f + r.nextFloat() * 0.95f, r.nextFloat()))
                x += 7 + r.nextFloat() * 26
            }
        }
        front = buildList {
            var x = -300f
            while (x < long * NEAR + 1500) {
                add(Tree(x, 1.3f + r.nextFloat() * 0.8f, r.nextFloat()))
                x += 30 + r.nextFloat() * 120
            }
        }
        stars = List(90) { Star(r.nextFloat(), r.nextFloat().pow(1.3f), 0.4f + r.nextFloat() * 1.1f, r.nextFloat() * 6.3f) }
        clouds = List(7) { Cloud(r.nextFloat(), 70 + r.nextFloat() * 190, 0.6f + r.nextFloat() * 1.1f, 0.25f + r.nextFloat() * 0.5f, r.nextFloat()) }
        flies = List(14) { Star(r.nextFloat(), r.nextFloat(), 0.5f + r.nextFloat(), r.nextFloat() * 6.3f) }
        val density = size.width / if (size.height > size.width) WIDTH else WIDTH * size.width / size.height
        far = List(2) { k -> hills(density, 190f, 420f) { farAt(k, it) } }
        path1 = hills(density, 296f, 430f, ::ridge)
        near = hills(density, 408f, 440f) { 434 - story.noise(it / 60 + 300) * 20 }
        pine = Stamp.of(RectF(-9f, -27f, 9f, 4f), density * 1.8f) { drawPath(pinePath(), it) }
        puff = Stamp.of(128, RectF(-110f, -30f, 110f, 30f)) { x, y ->
            var a = 0f
            for ((cx, cy, cr) in PUFFS) {
                val d = kotlin.math.hypot((x * 110 - cx * 1.0f) / (cr * 1.5f), (y * 30 - cy) / (cr * 0.5f))
                a = max(a, 0f) + max(0f, 1 - d).pow(1.6f) * 0.7f
            }
            a
        }
        beam = Stamp.of(64, RectF(-0.5f, 0f, 0.5f, 1f)) { x, y -> (if (y < 0.6f) (y + 1) / 1.6f else (1 - y) / 0.4f) * (1 - x * x * 0.4f) }
        val side = 256
        moon = createBitmap(side, side)
        moonPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        Canvas(moon).drawCircle(side / 2f, side / 2f, side / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(art.sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(side.toFloat() / art.sharp.width, side.toFloat() / art.sharp.height) }) }
        })
    }

    private fun hills(density: Float, high: Float, low: Float, edge: (Float) -> Float) = Strip(PIECE, density, RectF(-1f, high, PIECE + 1, low)) { from, paint ->
        val shape = Path()
        shape.moveTo(-1f, low)
        var x = -1f
        while (x <= PIECE + 1) {
            shape.lineTo(x, edge(from + x))
            x += 2
        }
        shape.lineTo(PIECE + 1, low)
        shape.close()
        drawPath(shape, paint)
    }

    private fun pinePath() = Path().apply {
        moveTo(-1f, 3f)
        lineTo(-1f, -5.2f)
        for (i in 0..2) {
            val b = 26 * (0.16f + i * 0.24f)
            val w = 8.2f - i * 2
            lineTo(-w, -b)
            lineTo(-w * 0.35f, -b - 5.2f)
        }
        lineTo(0f, -26f)
        for (i in 2 downTo 0) {
            val b = 26 * (0.16f + i * 0.24f)
            val w = 8.2f - i * 2
            lineTo(w * 0.35f, -b - 5.2f)
            lineTo(w, -b)
        }
        lineTo(1f, -5.2f)
        lineTo(1f, 3f)
        close()
    }

    private fun height(x: Float) = story.force(x / long)

    private fun ridge(x: Float): Float {
        val edge = smooth(-140f, 60f, x) * (1 - smooth(long - 60, long + 120, x))
        return 397 - height(x) * 73 * lerp(0.2f, 1f, edge) - story.noise(x / 19) * 4 - story.noise(x / 7 + 90) * 1.6f
    }

    private fun farAt(k: Int, x: Float): Float {
        val u = x / (if (k == 1) 0.5f else 0.24f) / long
        val m = story.slow(wrap(u, 1f))
        val q = abs(story.noise(x / (if (k == 1) 46 else 70) + k * 77) - 0.5f) * 2
        val q2 = abs(story.noise(x / (if (k == 1) 17 else 25) + k * 31) - 0.5f) * 2
        return if (k == 1) 372 - (m * 0.5f + 0.5f) * (1 - q) * 78 - (1 - q2) * 12 else 352 - (m * 0.45f + 0.55f) * (1 - q) * 104 - (1 - q2) * 14
    }

    /** O que o efeito muda no lugar: o normal e o que cada um soma. */
    private fun env(normal: Float, slowed: Float, sped: Float, nightcore: Float) =
        normal + mood.slowed * (slowed - normal) + mood.sped * (sped - normal) + mood.nightcore * (nightcore - normal)

    override fun advance(seconds: Float) {
        stride += passed * env(6f, 4.6f, 7.6f, 12f)
        drift += passed * env(5f, 3f, 35f, 15f)
        shot = shot?.also { it[2] += passed }?.takeIf { it[2] < 0.7f }
        if (passed > 0 && mood.nightcore > 0.5f && shot == null && random.nextFloat() < 0.02f) shot = floatArrayOf(60 + random.nextFloat() * wide * 0.8f, 20 + random.nextFloat() * 110, 0f)
    }

    private class Sky(val top: Int, val middle: Int, val low: Int)

    private fun sky(p: Float): Sky {
        var i = 0
        while (i < SKY.size - 2 && p > SKY[i + 1].first) i++
        val (fromP, a) = SKY[i]
        val (toP, b) = SKY[i + 1]
        val t = ((p - fromP) / (toP - fromP)).coerceIn(0f, 1f)
        return Sky(
            blend(blend(a[0], b[0], t), dim(second, 0.3f), 0.32f),
            blend(blend(a[1], b[1], t), dim(accent, 0.6f), 0.32f),
            blend(blend(a[2], b[2], t), accent, 0.3f),
        )
    }

    // o momento desenhado
    private var c = Sky(0, 0, 0)
    private var x0 = 0f
    private var hero = 132f
    private var night = 0f
    private var wind = 0f
    private var halo = 0
    private val disc = RectF()

    override fun Canvas.scene() {
        val p = at
        val sp = (p + mood.slowed * (0.8f - 0.8f * p) + mood.nightcore * (0.72f - 0.72f * p)).coerceIn(0f, 1f)
        c = sky(sp)
        night = smooth(0.62f, 0.95f, sp)
        hero = if (wide > WIDTH + 1) wide * 0.44f else 132f
        x0 = p * long - hero
        wind = env(0.25f, 0.12f, 0.55f, 1f)
        halo = blend(0xFFFFCE8C.toInt(), blend(if (gray) 0xFFC8D0E8.toInt() else accent, 0xFFE1E8FF.toInt(), 0.55f), night)
        val cover = spot(live.spots.cover)
        if (cover != null) disc.set(cover) else {
            val r = if (still) (bottom - top) * 0.24f else 62f
            val y = if (still) top + (bottom - top) * 0.34f else top + (bottom - top) * 0.22f
            disc.set(wide / 2 - r, y - r, wide / 2 + r, y + r)
        }
        val lake = mood.slowed

        fill.light = skyFade.of(top, 400f, c.top, c.middle, c.low, stops = SKY_STOPS)
        drawRect(0f, top, wide, bottom + 1, fill)
        fill.shader = null
        starsAndAurora(smooth(0.5f, 0.95f, sp), p)
        glow(disc.centerX(), disc.centerY(), disc.width() * 1.55f, halo, 0.5f, light = true)
        if (cover == null) drawBitmap(moon, null, disc, moonPaint.also { it.alpha = 255 })
        shootingStar()
        cloudsPass()
        for (k in 0..1) mountains(k, mirrored = false)
        path(p, mirrored = false)
        traveller(ridge(x0 + hero), if (live.playing || still) 1f else 0f)
        if (wind > 0.6f) windLines()
        foreground(1 - lake)
        if (lake > 0.01f) lake(lake)
        val fog = env(0.25f, 1f, 0.12f, 0.08f)
        if (fog > 0.15f) for (i in 0 until 4) {
            glow(wrap(i * 190 - clock * (7 + i * 3) - x0 * 0.7f, wide + 400) - 200, 372f + i % 3 * 14, 198f, blend(c.low, 0xFFD2D7EB.toInt(), 0.45f), 0.34f * fog, flat = 0.13f)
        }
        fireflies()
        edges(0xFF08090E.toInt(), 404f, 470f)
    }

    private fun Canvas.starsAndAurora(seen: Float, p: Float) {
        if (seen > 0.01f) for (s in stars) {
            val y = top + s.y * (330 - top)
            glow(s.x * wide, y, s.size * 1.9f, WHITE, seen * (0.6f + 0.4f * sin(clock * 1.3f + s.phase)) * (1 - s.y * 0.85f))
        }
        val aurora = night * smooth(0.55f, 1f, story.force(p))
        if (aurora <= 0.02f) return
        masks.xfermode = screen
        for (b in 0..1) {
            val color = if (b == 1) second else accent
            var x = -10f
            while (x < wide + 10) {
                val y = 150 + b * 34 + sin(x * 0.018f + clock * 0.32f + b * 2) * 30 + sin(x * 0.043f - clock * 0.21f) * 12
                val h = 95 + 30 * sin(x * 0.06f + clock * 0.5f + b)
                masks.color = fade(color, aurora * (0.2f + 0.14f * sin(x * 0.09f + clock * 0.8f + b * 3)))
                beam.draw(this, x, y - h, 16f, h + 24, masks)
                x += 12
            }
        }
        masks.xfermode = null
    }

    private fun Canvas.shootingStar() {
        val s = shot ?: return
        val k = s[2] / 0.7f
        val x = s[0] - 190 * k
        val y = max(top, 0f) + s[1] + 92 * k
        for (i in 0 until 6) {
            line.color = fade(WHITE, 0.95f * (1 - k) * (1 - i / 6f))
            line.strokeWidth = 2 - i * 0.25f
            drawLine(x + i * 12, y - i * 5.8f, x + (i + 1) * 12, y - (i + 1) * 5.8f, line)
        }
    }

    private fun Canvas.cloudsPass() {
        val color = blend(c.low, WHITE, 0.45f)
        val span = wide + 260
        for (k in clouds) {
            masks.color = fade(color, k.alpha * lerp(0.42f, 0.16f, night))
            puff.draw(this, wrap(k.x * span - drift * (0.6f + k.speed) - x0 * 0.06f, span) - 130, k.y, k.size, k.size, masks)
        }
    }

    /** [mirrored] = no lago: em fatias finas que balançam com a água. */
    private fun Canvas.strip(strip: Strip, offset: Float, mirrored: Boolean) {
        if (!mirrored) return strip.each(offset, offset + wide) { stamp, x -> stamp.draw(this, x, 0f, 1f, 1f, masks) }
        var y = WATER - 1.95f * 186
        while (y < WATER) {
            withSave {
                clipRect(0f, y, wide, min(WATER, y + BAND))
                val dx = ripple(y)
                strip.each(offset - dx, offset - dx + wide) { stamp, x -> stamp.draw(this, x, 0f, 1f, 1f, masks) }
            }
            y += BAND
        }
    }

    private fun ripple(y: Float): Float {
        val i = (WATER - y) / 1.95f
        return sin(i * 0.33f - clock * 1.5f + sin(i * 0.11f + clock)) * (0.3f + i / 186 * 3)
    }

    private fun Canvas.mountains(k: Int, mirrored: Boolean) {
        val color = blend(blend(c.low, c.middle, 0.55f), ground, if (k == 1) 0.6f else 0.3f)
        masks.color = WHITE
        masks.light = farFades[k].of(if (k == 1) 282f else 236f, 404f, blend(color, WHITE, if (k == 1) 0.1f else 0.22f), color, blend(color, c.low, 0.38f), stops = FAR_STOPS)
        strip(far[k], x0 * (if (k == 1) 0.5f else 0.24f), mirrored)
        masks.shader = null
        // a neblina entre as camadas
        val haze = blend(c.low, c.middle, 0.35f)
        fill.light = hazeFades[k].of(316f + k * 22, 408f, fade(c.low, 0f), fade(haze, 0.18f + 0.55f * env(0.25f, 1f, 0.12f, 0.08f)))
        drawRect(0f, 316f + k * 22, wide, 420f, fill)
        fill.shader = null
    }

    private fun Canvas.pineAt(x: Float, y: Float, size: Float, sway: Float) = withSave {
        translate(x, y)
        skew(-sway * 1.5f / 26, 0f)
        scale(size, size)
        pine.draw(this, masks)
    }

    private fun Canvas.path(p: Float, mirrored: Boolean) {
        val gust = (sin(clock * 2.3f) * 0.5f + 0.9f) * wind
        masks.shader = null
        masks.color = ink
        for (t in trees) {
            val x = t.x - x0
            if (x < -20) continue
            if (x > wide + 20) break
            pineAt(x, ridge(t.x) + 1, t.size, gust * (3 + 2 * sin(clock * 3 + t.phase * 6)))
        }
        landmarks(p)
        masks.color = WHITE
        masks.light = groundFade.of(296f, 430f, blend(ground, c.middle, 0.34f), ground, 0xFF0B0D14.toInt(), stops = GROUND_STOPS)
        path1.each(x0, x0 + wide) { stamp, x -> stamp.draw(this, x, 0f, 1f, 1f, masks) }
        masks.shader = null
        if (mirrored) return
        fill.color = 0xFF0B0D14.toInt()
        drawRect(0f, 429f, wide, bottom + 1, fill)
        // o capim e a luz da lua na beirada
        var n = 0
        var x = ceil(x0 / 2) * 2
        var beforeY = ridge(x)
        var i = 0
        while (x < x0 + wide && n + 8 <= grass.size) {
            val y = ridge(x + 2)
            line.color = fade(blend(halo, WHITE, 0.2f), lerp(0.1f, 0.75f, 1 - abs((x - x0) / wide * 2 - 1)))
            line.strokeWidth = 1.5f
            if (i % 8 == 0) edge(x, line)
            val h = (story.noise(x * 0.031f + 40) - 0.42f) * 9 + story.noise(x * 0.9f) * 2.6f
            if (h >= 1.6f) {
                val a = x - x0 + story.noise(x * 1.7f) * 1.6f
                grass[n++] = a
                grass[n++] = beforeY + 1
                grass[n++] = a + gust * 4 + sin(clock * 4 + x) * (0.4f + wind * 1.4f)
                grass[n++] = beforeY - h
            }
            beforeY = y
            x += 2
            i++
        }
        line.color = ink
        line.strokeWidth = 1f
        drawLines(grass, 0, n, line)
    }

    private val rim = FloatArray(32)

    private fun Canvas.edge(from: Float, paint: Paint) {
        for (i in 0 until 8) {
            rim[i * 4] = from + i * 2 - x0
            rim[i * 4 + 1] = ridge(from + i * 2)
            rim[i * 4 + 2] = from + i * 2 + 2 - x0
            rim[i * 4 + 3] = ridge(from + i * 2 + 2)
        }
        drawLines(rim, paint)
    }

    /** A barraca do começo, a bandeira do ponto mais alto e a casa do fim. */
    private fun Canvas.landmarks(p: Float) {
        val here = p * long
        var x = -46 - x0
        if (x > -60 && x < wide + 40) {
            val y = ridge(-46f) + 1
            shape(ink) { moveTo(x - 15, y + 3); lineTo(x, y - 18); lineTo(x + 15, y + 3) }
            shape(0xD9FFBE69.toInt()) { moveTo(x - 4, y + 1); lineTo(x, y - 11); lineTo(x + 4, y + 1) }
        }
        x = story.peak * long - x0
        if (x > -40 && x < wide + 40) {
            val y = ridge(story.peak * long)
            fill.color = ink
            drawRect(x - 0.8f, y - 34, x + 0.8f, y + 2, fill)
            val f = sin(clock * 5) * 2
            shape(if (here >= story.peak * long - 4) blend(accent, WHITE, 0.25f) else 0xFF787D8C.toInt()) {
                moveTo(x + 0.8f, y - 34)
                quadTo(x + 9, y - 37 + f, x + 18, y - 31 + f)
                lineTo(x + 17, y - 24 + f)
                quadTo(x + 8, y - 27 + f, x + 0.8f, y - 23)
            }
        }
        x = long + 34 - x0
        if (x > -60 && x < wide + 60) {
            val y = ridge(long + 34) + 3
            val lit = smooth(long - 140, long - 10, here)
            glow(x - 3, y - 9, 70f, 0xFFFFBE69.toInt(), 0.45f * lit)
            fill.color = ink
            drawRect(x - 17, y - 17, x + 17, y + 3, fill)
            drawRect(x + 8, y - 33, x + 13, y - 21, fill)
            shape(ink) { moveTo(x - 22, y - 15); lineTo(x, y - 33); lineTo(x + 22, y - 15) }
            fill.color = blend(0xFF282A37.toInt(), 0xFFFFCD7D.toInt(), lit)
            drawRect(x - 11, y - 12, x - 3, y - 4, fill)
            drawRect(x + 3, y - 12, x + 10, y + 3, fill)
        }
    }

    private fun Canvas.traveller(y: Float, moving: Float) {
        val run = mood.nightcore
        val swing = lerp(0.62f, 1f, run)
        val up = abs(sin(stride)) * lerp(0.8f, 1.8f, run) * moving
        val slope = (ridge(x0 + hero + 7) - ridge(x0 + hero - 7)) / 14
        val dark = 0xFF07080D.toInt()
        glow(hero + 12, y - 17.5f, 66f, 0xFFFFC470.toInt(), 0.16f + 0.36f * night)
        withSave {
            translate(hero, y + 0.5f - up * 1.4f)
            scale(1.4f, 1.4f)
            rotate((slope.coerceIn(-0.5f, 0.5f) * 0.22f + lerp(0.05f, 0.2f, run)) * DEG)
            for (s in 0..1) {
                val a = sin(stride + s * PI.toFloat()) * swing * moving
                val k = max(0f, cos(stride + s * PI.toFloat())) * 0.7f * moving
                val kneeX = sin(a + k * 0.4f) * 5
                val kneeY = -9 + cos(a) * 5
                trace(dark, 2.3f) {
                    moveTo(0f, -9.5f)
                    lineTo(kneeX, kneeY)
                    lineTo(kneeX + sin(a - k) * 5, min(up, kneeY + cos(a - k) * 5))
                }
            }
            shape(dark) {
                moveTo(-1.6f, -21f)
                quadTo(-6 - wind * 4, -13f, -5.4f - wind * 3 + sin(stride) * 0.5f, -6.4f)
                lineTo(4f, -6.8f)
                quadTo(4.6f, -15f, 1.8f, -21f)
            }
            dot(0.6f, -23.6f, 3.5f, dark)
            // o cachecol na cor da capa
            val l = 9 + wind * 9
            trace(blend(accent, WHITE, 0.2f), 2.4f) {
                moveTo(1.6f, -20.4f)
                quadTo(-3f, -21f, -l * 0.6f, -20 + sin(clock * 6) * 1.6f * (0.4f + wind))
                quadTo(-l * 0.8f, -19f, -l - 2, -21 + sin(clock * 6 + 1.4f) * 2.6f * (0.4f + wind) + (1 - wind) * 5)
            }
            line.color = dark
            line.strokeWidth = 1.8f
            drawLine(1f, -17.5f, 8.4f, -16.2f, line)
            line.strokeWidth = 0.8f
            drawLine(8.4f, -16.2f, 8.4f, -13.8f, line)
            fill.color = 0xFFFFE3A6.toInt()
            drawRoundRect(6.7f, -13.9f, 10.2f, -9.3f, 1f, 1f, fill)
        }
    }

    private fun Canvas.windLines() {
        for (i in 0 until 7) {
            val x = wrap(i * 97 - clock * (320 + i * 40), wide + 160) - 80
            val y = 250f + i * 53 % 130
            for (k in 0 until 4) {
                line.color = fade(WHITE, 0.28f * wind * sin((k + 0.5f) / 4 * PI.toFloat()))
                line.strokeWidth = 1f
                drawLine(x + k * 15, y - sin(k / 4f * PI.toFloat()) * 3, x + k * 15 + 15, y - sin((k + 1) / 4f * PI.toFloat()) * 3, line)
            }
        }
    }

    /** Pinheiros grandes e escuros na frente, mais rápidos que o caminho. */
    private fun Canvas.foreground(alpha: Float) {
        if (alpha <= 0.02f) return
        val o = x0 * NEAR
        val color = blend(ground, 0xFF05060A.toInt(), 0.72f)
        masks.color = fade(color, alpha)
        for (t in front) {
            val x = t.x - o
            if (x < -50) continue
            if (x > wide + 50) break
            pineAt(x, 438 - story.noise(t.x / 60 + 300) * 20, t.size, wind * (4 + 2 * sin(clock * 2.4f + t.phase * 6)))
        }
        near.each(o, o + wide) { stamp, x -> stamp.draw(this, x, 0f, 1f, 1f, masks) }
        fill.light = nearFade.of(404f, 470f, fade(color, alpha), fade(BG, alpha))
        drawRect(0f, 439f, wide, bottom + 1, fill)
        fill.shader = null
    }

    /** Tudo o que está acima da água, de cabeça para baixo e amassado. */
    private fun Canvas.lake(alpha: Float) {
        val saved = if (alpha < 0.98f) saveLayerAlpha(0f, WATER, wide, bottom + 1, (alpha * 255).toInt()) else save()
        clipRect(0f, WATER, wide, bottom + 1)
        fill.color = BG
        drawRect(0f, WATER, wide, bottom + 1, fill)
        withSave {
            translate(0f, WATER)
            scale(1f, -1 / 1.95f)
            translate(0f, -WATER)
            clipRect(0f, WATER - 1.95f * 186, wide, WATER)
            fill.light = skyFade.of(top, 400f, c.top, c.middle, c.low, stops = SKY_STOPS)
            drawRect(0f, min(top, WATER - 370), wide, WATER, fill)
            fill.shader = null
            glow(disc.centerX(), disc.centerY(), disc.width() * 1.3f, halo, 0.45f, light = true)
            // a lua em fatias
            val from = android.graphics.Rect()
            val to = RectF()
            val parts = 32
            moonPaint.alpha = 230
            for (i in 0 until parts) {
                val y = disc.top + disc.height() * i / parts
                from.set(0, moon.height * i / parts, moon.width, moon.height * (i + 1) / parts)
                val dx = ripple(y)
                to.set(disc.left + dx, y, disc.right + dx, y + disc.height() / parts + 0.4f)
                drawBitmap(moon, from, to, moonPaint)
            }
            for (k in 0..1) mountains(k, mirrored = true)
            path(at, mirrored = true)
            traveller(ridge(x0 + hero), if (live.playing || still) 1f else 0f)
        }
        fill.light = lakeFade.of(WATER, WATER + 260, fade(c.middle, 0.1f), 0x6B0B0D14, 0xFF0B0D14.toInt(), 0xFF0B0D14.toInt(), stops = LAKE_STOPS)
        drawRect(0f, WATER, wide, bottom + 1, fill)
        fill.shader = null
        glow(wide / 2, WATER, wide / 2, halo, 0.55f, flat = 0.006f)
        restoreToCount(saved)
    }

    private fun Canvas.fireflies() {
        if (night <= 0.05f) return
        for (f in flies) {
            val x = wrap(f.x * wide * 1.4f - x0 * 0.9f + sin(clock * 0.6f + f.phase) * 14, wide * 1.4f) - 30
            val a = night * max(0f, sin(clock * 1.7f + f.phase * 3)) * 0.9f
            if (a > 0.03f) glow(x, ridge(x + x0) - 4 + f.y * 70 + sin(clock * 0.9f + f.phase) * 6, 6 * f.size + 3, 0xFFFFE28C.toInt(), a)
        }
    }

    /** A capa vira a lua: a sombra de um lado e o brilho em volta. */
    override fun DrawScope.paintOnCover(t: Float) {
        val r = size.width / 2
        drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = 0.06f), 0.6f to Color.Transparent, 1f to Color(0f, 0f, 0.04f, 0.55f), center = androidx.compose.ui.geometry.Offset(r * 0.65f, r * 0.6f), radius = r * 1.62f))
        drawCircle(Color(blend(halo, WHITE, 0.4f)).copy(alpha = 0.75f), radius = r - density, style = Stroke(1.8f * density))
    }

    private companion object {
        const val PER_SECOND = 9f
        const val WATER = 402f
        const val NEAR = 1.7f
        const val PIECE = 128f
        const val BAND = 9f
        const val DEG = 57.29578f
        val PUFFS = listOf(Triple(-34f, 4f, 26f), Triple(-10f, -5f, 34f), Triple(20f, 1f, 30f), Triple(46f, 6f, 20f))
        val SKY_STOPS = floatArrayOf(0f, 0.55f, 1f)
        val FAR_STOPS = floatArrayOf(0f, 0.35f, 1f)
        val GROUND_STOPS = floatArrayOf(0f, 0.55f, 1f)
        val LAKE_STOPS = floatArrayOf(0f, 0.4f, 0.71f, 1f)

        /** O céu do amanhecer à noite: em cima, no meio e perto do chão. */
        val SKY = listOf(
            0f to intArrayOf(0xFF1C1C40.toInt(), 0xFF5A3F70.toInt(), 0xFFDD8F7C.toInt()),
            0.3f to intArrayOf(0xFF285489.toInt(), 0xFF5F97BD.toInt(), 0xFFF0DCAE.toInt()),
            0.6f to intArrayOf(0xFF33205A.toInt(), 0xFFB04A5C.toInt(), 0xFFFF9A4A.toInt()),
            0.78f to intArrayOf(0xFF12132F.toInt(), 0xFF352C60.toInt(), 0xFF97507F.toInt()),
            1f to intArrayOf(0xFF04060E.toInt(), 0xFF0B1226.toInt(), 0xFF2A3866.toInt()),
        )
    }
}
