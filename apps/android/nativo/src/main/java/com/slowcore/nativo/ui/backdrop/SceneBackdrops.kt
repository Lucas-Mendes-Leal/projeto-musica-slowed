package com.slowcore.nativo.ui.backdrop

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import com.slowcore.nativo.ui.StudioColors
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** 11 · Profundidade: três camadas que andam em passos diferentes com a inclinação do celular; a capa inclina junto. */
internal class DepthBackdrop(art: CoverArt, private val tilt: Tilt) : Backdrop(art) {
    private class Ball(val x: Float, val y: Float, val radius: Float, val brush: Brush)
    private class Speck(val x: Float, val y: Float, val radius: Float, val phase: Float)

    private var balls = emptyList<Ball>()
    private var specks = emptyList<Speck>()
    private lateinit var fade: Brush
    private var at = Offset.Zero
    private var clock = 0f

    override fun start() {
        val random = Random(11)
        val colors = listOf(art.palette.accent, art.palette.light, art.palette.second).map(::Color)
        balls = List(11) {
            val radius = (24 + random.nextFloat() * 52) * dp
            Ball(random.nextFloat(), random.nextFloat() * 0.85f, radius, glow(colors[it % 3], 0.22f + random.nextFloat() * 0.25f, radius))
        }
        specks = List(30) { Speck(random.nextFloat(), random.nextFloat() * 0.8f, (0.7f + random.nextFloat() * 1.1f) * dp, random.nextFloat() * 6.3f) }
        fade = shade(0.4f)
    }

    override fun move(seconds: Float, rate: Float) {
        clock += seconds
        // com o celular parado na mesa, um balanço leve mantém a profundidade
        val goal = Offset(tilt.x + 0.32f * sin(clock / 3.1f), tilt.y + 0.24f * cos(clock / 4.3f))
        at += (goal - at) * (1 - exp(-seconds * 4f))
    }

    override val coverTilt: Offset get() = Offset(at.x * 10f, at.y * 8f)

    override fun DrawScope.paint(t: Float) {
        val reach = 34 * dp
        fun slide(depth: Float) = Offset(-at.x * reach * depth, at.y * reach * depth)
        drawSquare(art.blurred, maxOf(size.width, size.height) + reach * 1.2f, center + slide(0.35f))
        val middle = slide(1.1f)
        for (it in balls) translate(it.x * size.width + middle.x, it.y * size.height + middle.y) {
            drawCircle(it.brush, it.radius, Offset.Zero, blendMode = BlendMode.Plus)
        }
        val near = slide(2.2f)
        for (it in specks) {
            drawCircle(Color.White.copy(alpha = 0.45f + 0.35f * sin(t * 1.4f + it.phase)), it.radius, Offset(it.x * size.width, it.y * size.height) + near)
        }
        drawRect(fade)
    }

    /** O reflexo que corre pela capa. */
    override fun DrawScope.paintOnCover(t: Float) {
        val spot = Offset(size.width * (0.5f + at.x * 0.8f), size.height * (0.3f - at.y * 0.8f))
        drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0f)), spot, size.width * 0.7f))
    }
}

/** 13 · Horizonte retrô: a grade corre na velocidade do efeito; a capa ganha borda neon e o reflexo do sol. */
internal class RetroBackdrop(art: CoverArt) : Backdrop(art) {
    private val dark = Color(0xFF07040F)
    private val main = Color(art.palette.accent)
    private val sunny = Color(art.palette.light)
    private val line = lerp(main, Color.White, 0.12f)
    private var phase = 0f
    private var stars = emptyList<Offset>()
    private var horizon = 0f
    private var sunRadius = 0f
    private lateinit var sky: Brush
    private lateinit var sun: Brush
    private lateinit var halo: Brush
    private lateinit var haze: Brush
    private lateinit var fade: Brush
    private val hills = Path()

    override fun start() {
        val random = Random(13)
        horizon = size.height * 0.56f
        sunRadius = minOf(size.width * 0.36f, size.height * 0.24f)
        sky = Brush.verticalGradient(listOf(dark, lerp(dark, Color(art.palette.base), 0.9f), lerp(dark, main, 0.45f)), 0f, horizon)
        sun = Brush.verticalGradient(listOf(lerp(lerp(sunny, main, 0.45f), dark, 0.25f), lerp(Color(art.palette.second), dark, 0.45f)), -sunRadius, sunRadius)
        halo = glow(main, 0.4f, sunRadius * 1.7f)
        haze = Brush.verticalGradient(listOf(main.copy(alpha = 0.45f), main.copy(alpha = 0f)), horizon, horizon + size.height * 0.12f)
        fade = Brush.verticalGradient(0.56f to StudioColors.Bg.copy(alpha = 0.15f), 0.95f to StudioColors.Bg.copy(alpha = 0.8f))
        stars = List(60) { Offset(random.nextFloat() * size.width, random.nextFloat() * horizon * 0.75f) }
        hills.reset()
        hills.moveTo(0f, horizon)
        HILLS.forEachIndexed { i, high -> hills.lineTo(size.width * i / (HILLS.size - 1), horizon - high * size.height * 0.085f) }
        hills.lineTo(size.width, horizon)
        hills.close()
    }

    override fun move(seconds: Float, rate: Float) {
        phase = (phase + seconds * rate / 1.1f) % 1f
    }

    override fun DrawScope.paint(t: Float) {
        drawRect(sky, size = Size(size.width, horizon))
        stars.forEachIndexed { i, it -> drawCircle(Color.White.copy(alpha = 0.35f + 0.3f * sin(t * 1.2f + i)), (0.6f + i % 3 * 0.3f) * dp, it) }
        translate(size.width / 2, horizon - sunRadius * (0.62f + 0.1f * sin(t / 3f))) {
            drawCircle(halo, sunRadius * 1.7f, Offset.Zero, blendMode = BlendMode.Plus)
            // as listras são o céu que aparece entre as fatias
            for ((from, to) in SLICES) clipRect(-sunRadius, sunRadius * from, sunRadius, sunRadius * to) { drawCircle(sun, sunRadius, Offset.Zero) }
        }
        drawPath(hills, lerp(dark, Color(art.palette.base), 0.35f))

        drawRect(dark, Offset(0f, horizon), Size(size.width, size.height - horizon))
        val floor = size.height - horizon
        val vanish = Offset(size.width / 2, horizon)
        for (i in -14..14) drawLine(line.copy(alpha = 0.55f), vanish + Offset(i * size.width * 0.02f, 0f), Offset(size.width / 2 + i * size.width * 0.32f, size.height), 1.2f * dp)
        for (i in 0 until 16) {
            // a linha nasce no horizonte e acelera ao chegar perto
            val near = (i + phase) / 16
            drawLine(line.copy(alpha = 0.2f + 0.6f * near), Offset(0f, horizon + floor * near.pow(2.6f)), Offset(size.width, horizon + floor * near.pow(2.6f)), (0.8f + near) * dp)
        }
        drawRect(haze, Offset(0f, horizon), Size(size.width, size.height * 0.12f))
        drawRect(fade)
    }

    override fun DrawScope.paintAroundCover(round: Boolean) {
        val corner = if (round) size.width / 2 else 24 * density
        for (i in 12 downTo 1) {
            val out = i * 1.5f * density
            drawRoundRect(
                main.copy(alpha = 0.2f * (1 - i / 13f).pow(2)), Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out),
                CornerRadius(corner + out), Stroke(3 * density),
            )
        }
        drawRoundRect(lerp(main, Color.White, 0.35f), Offset(-density, -density), Size(size.width + 2 * density, size.height + 2 * density), CornerRadius(corner + density), Stroke(2 * density))
    }

    override fun DrawScope.paintOnCover(t: Float) {
        val glow = Brush.verticalGradient(0.5f to main.copy(alpha = 0f), 1f to main.copy(alpha = 0.32f))
        for ((from, to) in SLICES) clipRect(top = size.height * (0.5f + from / 2), bottom = size.height * (0.5f + to / 2)) { drawRect(glow, blendMode = BlendMode.Screen) }
    }

    private companion object {
        /** De cima (-1) a baixo (1) do sol. */
        val SLICES = listOf(-1f to -0.06f, 0f to 0.15f, 0.22f to 0.34f, 0.43f to 0.53f, 0.64f to 0.72f, 0.84f to 1f)
        val HILLS = listOf(0.45f, 0.7f, 0.42f, 0.88f, 0.4f, 0.6f, 0.3f, 0.65f, 0.38f, 0.92f, 0.5f, 0.72f, 0.45f, 0.6f)
    }
}

/** 14 · Estrelas: vêm na direção de quem olha; no acelerado viram riscos. */
internal class StarsBackdrop(art: CoverArt) : Backdrop(art) {
    private val random = Random(14)
    private val x = FloatArray(COUNT)
    private val y = FloatArray(COUNT)
    private val z = FloatArray(COUNT)
    private var speed = 0f
    private lateinit var cloud: Brush
    private lateinit var warm: Brush
    private lateinit var cold: Brush
    private lateinit var fade: Brush

    override fun start() {
        for (i in 0 until COUNT) born(i, 0.05f + random.nextFloat() * 0.95f)
        cloud = glow(Color(art.palette.base), 0.9f, size.width * 0.95f)
        // duas nebulosas nas cores da capa, que rodam devagar em volta do centro
        warm = glow(Color(art.palette.accent), 0.42f, size.width * 0.62f)
        cold = glow(Color(art.palette.second), 0.38f, size.width * 0.55f)
        fade = shade(0.5f, 0.75f)
        speed = pace(1f)
    }

    private fun born(i: Int, depth: Float) {
        x[i] = (random.nextFloat() - 0.5f) * 2
        y[i] = (random.nextFloat() - 0.5f) * 2
        z[i] = depth
    }

    /** A diferença entre devagar e acelerado é aumentada, para dar para ver. */
    private fun pace(rate: Float) = 0.2f * rate.pow(3.2f)

    override fun move(seconds: Float, rate: Float) {
        speed = pace(rate)
        val middle = Offset(size.width / 2, size.height * MIDDLE)
        for (i in 0 until COUNT) {
            z[i] -= speed * seconds
            val spread = size.width * 0.5f / z[i].coerceAtLeast(0.02f)
            if (z[i] <= 0.02f || kotlin.math.abs(x[i] * spread) > size.width || middle.y + y[i] * spread !in 0f..size.height) born(i, 1f)
        }
    }

    override fun DrawScope.paint(t: Float) {
        drawRect(Color(0xFF080910))
        val middle = Offset(size.width / 2, size.height * MIDDLE)
        translate(middle.x, middle.y) { drawCircle(cloud, size.width * 0.95f, Offset.Zero) }
        val turn = Offset(cos(t / 14f), sin(t / 14f)) * (size.width * 0.3f)
        translate(middle.x + turn.x, middle.y + turn.y) { drawCircle(warm, size.width * 0.62f, Offset.Zero, blendMode = BlendMode.Plus) }
        translate(middle.x - turn.x, middle.y - turn.y) { drawCircle(cold, size.width * 0.55f, Offset.Zero, blendMode = BlendMode.Plus) }
        val colored = Color(art.palette.light)
        for (i in 0 until COUNT) {
            val near = 1 - z[i]
            val now = size.width * 0.5f / z[i]
            val before = size.width * 0.5f / (z[i] + speed * TRAIL_S)
            val place = Offset(x[i], y[i])
            drawLine(
                (if (i % 3 == 0) colored else Color.White).copy(alpha = (near * 1.1f).coerceIn(0.05f, 0.95f)),
                middle + place * before, middle + place * now, (0.6f + near * 1.9f) * dp, StrokeCap.Round,
            )
        }
        drawRect(fade)
    }

    private companion object {
        const val COUNT = 150
        const val MIDDLE = 0.32f
        const val TRAIL_S = 0.09f
    }
}
