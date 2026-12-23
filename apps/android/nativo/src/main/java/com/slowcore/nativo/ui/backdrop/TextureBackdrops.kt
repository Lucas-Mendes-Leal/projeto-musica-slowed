package com.slowcore.nativo.ui.backdrop

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** As gotas do vidro: nascem, crescem, juntam-se e, pesadas, escorrem deixando gotinhas. Medidas em pontos da tela. */
internal class RainDrops(private val width: Float, private val height: Float, private val dp: Float, private val max: Int, private val random: Random) {
    class Drop(var x: Float, var y: Float, var r: Float, val seed: Float) {
        var speed = 0f
        var gone = false
    }

    class Bead(val x: Float, val y: Float, val r: Float) {
        var life = 1f
    }

    val drops = ArrayList<Drop>()

    /** O rastro: gotinhas que secam. */
    val beads = ArrayDeque<Bead>()

    fun move(seconds: Float) {
        val ms = seconds * 1000
        repeat(3) {
            if (drops.size < max && random.nextFloat() < seconds * 15) {
                drops += Drop(random.nextFloat() * width, random.nextFloat() * height * 0.95f, (2 + random.nextFloat() * 5) * dp, random.nextFloat() * 6)
            }
        }
        for (d in drops) {
            d.r += 0.0025f * ms * dp * random.nextFloat()
            if (d.r > HEAVY * dp) d.speed = minOf(d.speed + 0.0018f * ms * dp, (0.12f + d.r / (60 * dp)) * dp)
            if (d.speed <= 0) continue
            d.y += d.speed * ms
            d.x += sin(d.y / (14 * dp) + d.seed) * 0.05f * d.speed * ms
            if (random.nextFloat() < seconds * 13) beads += Bead(d.x, d.y - d.r * 0.8f, d.r * (0.25f + random.nextFloat() * 0.2f))
        }
        for (i in drops.indices) for (j in i + 1 until drops.size) {
            val a = drops[i]
            val b = drops[j]
            if (a.gone || b.gone || hypot(a.x - b.x, a.y - b.y) >= (a.r + b.r) * 0.8f) continue
            val (big, small) = if (a.r >= b.r) a to b else b to a
            big.r = minOf(hypot(a.r, b.r), BIGGEST * dp)
            small.gone = true
        }
        drops.removeAll { it.gone || it.y > height + BIGGEST * 2 * dp }
        for (b in beads) b.life -= 0.0016f * ms * 0.35f
        beads.removeAll { it.life <= 0 }
        while (beads.size > MAX_BEADS) beads.removeFirst()
    }

    companion object {
        const val HEAVY = 8f
        const val BIGGEST = 15f
        const val MAX_BEADS = 160
    }
}

/** 12 · Chuva no vidro: cada gota é uma lente que mostra a capa nítida de cabeça para baixo. */
internal class RainBackdrop(art: CoverArt) : Backdrop(art) {
    private lateinit var glass: RainDrops

    /** A capa pode ser desenhada antes do fundo. */
    private var onCover: RainDrops? = null
    private lateinit var mist: ImageBitmap
    private lateinit var fade: Brush
    private val lens = BitmapShader(art.sharp, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
    private val lensPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        shader = lens
        colorFilter = LightingColorFilter(0xFFB4B4B4.toInt(), 0) // capa clara: a gota não pode brilhar mais que o texto
    }
    private val matrix = Matrix()

    override fun start() {
        glass = RainDrops(size.width, size.height, dp, max = 60, Random(12))
        // o vidro já começa molhado
        repeat(240) { glass.move(1 / 30f) }
        mist = mist()
        fade = shade(0.45f, 0.8f)
    }

    /** O vidro embaçado: milhares de gotinhas paradas, desenhadas uma vez. */
    private fun mist(): ImageBitmap {
        val random = Random(5)
        val image = createBitmap(size.width.roundToInt(), size.height.roundToInt())
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat((size.width * size.height / (150 * dp * dp)).roundToInt()) {
            paint.color = android.graphics.Color.argb(12 + random.nextInt(30), 255, 255, 255)
            canvas.drawCircle(random.nextFloat() * size.width, random.nextFloat() * size.height, (0.3f + random.nextFloat() * 0.9f) * dp, paint)
        }
        return image.asImageBitmap()
    }

    override fun move(seconds: Float, rate: Float) {
        glass.move(seconds)
        onCover?.move(seconds * 0.8f)
    }

    override fun DrawScope.paint(t: Float) {
        val side = maxOf(size.width, size.height) * 1.1f
        drawSquare(art.blurred, side, center)
        drawImage(mist)
        val scale = side / art.sharp.width
        for (b in glass.beads) drawDrop(b.x, b.y, b.r * minOf(1f, b.life * 1.6f), 1f)
        drawIntoCanvas { canvas ->
            for (d in glass.drops) {
                // a gota mostra uma área 5 vezes maior, invertida
                matrix.setScale(scale, scale)
                matrix.postTranslate(center.x - side / 2 - d.x, center.y - side / 2 - d.y)
                matrix.postScale(0.2f, -0.2f)
                matrix.postTranslate(d.x, d.y)
                lens.setLocalMatrix(matrix)
                val high = d.r * if (d.speed > 0) 1.25f else 1f
                canvas.nativeCanvas.drawOval(d.x - d.r, d.y - high, d.x + d.r, d.y + high, lensPaint)
            }
        }
        for (d in glass.drops) drawDrop(d.x, d.y, d.r, if (d.speed > 0) 1.25f else 1f)
        drawRect(fade)
    }

    override fun DrawScope.paintOnCover(t: Float) {
        val fit = size.width / (COVER_DP * density)
        val onCover = onCover ?: RainDrops(COVER_DP * density, COVER_DP * density, density * 0.7f, max = 11, Random(21)).also { rain ->
            repeat(240) { rain.move(1 / 30f) }
            onCover = rain
        }
        for (b in onCover.beads) drawDrop(b.x * fit, b.y * fit, b.r * minOf(1f, b.life * 1.6f), 1f)
        for (d in onCover.drops) drawDrop(d.x * fit, d.y * fit, d.r, if (d.speed > 0) 1.25f else 1f)
    }

    private fun DrawScope.drawDrop(x: Float, y: Float, r: Float, stretch: Float) {
        if (r < 0.7f) return
        drawImage(
            DROP, IntOffset.Zero, IntSize(DROP.width, DROP.height),
            IntOffset((x - r).roundToInt(), (y - r * stretch).roundToInt()), IntSize((2 * r).roundToInt(), (2 * r * stretch).roundToInt()),
        )
    }

    private companion object {
        const val COVER_DP = 280f

        /** O brilho em cima e a sombra na beirada de uma gota. */
        val DROP: ImageBitmap by lazy {
            val r = 32f
            createBitmap(64, 64).also {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                val canvas = Canvas(it)
                paint.shader = RadialGradient(r, r, r, intArrayOf(0, 0, 0x73000000), floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP)
                canvas.drawCircle(r, r, r - 1, paint)
                paint.shader = RadialGradient(r * 0.7f, r * 0.55f, r * 0.42f, 0xB3FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
                canvas.drawCircle(r, r, r - 1, paint)
            }.asImageBitmap()
        }
    }
}

/** 16 · Retícula: a capa em pontos de gibi. Os milhares de pontos vão para a placa de vídeo num desenho só. */
internal class DotsBackdrop(art: CoverArt) : Backdrop(art) {
    private var columns = 0
    private var rows = 0
    private var cell = 0f
    private var radius = FloatArray(0)
    private var corners = FloatArray(0)
    private var texture = FloatArray(0)
    private var colors = IntArray(0)
    private var triangles = ShortArray(0)
    private lateinit var fade: Brush
    private val dot = createBitmap(DOT_SIDE, DOT_SIDE).also {
        Canvas(it).drawCircle(DOT_SIDE / 2f, DOT_SIDE / 2f, DOT_SIDE / 2f - 1, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(dot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }

    /** Antes do Android 10 a placa de vídeo não aceita esse desenho: os pontos ficam parados. */
    override val animated: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    override fun start() {
        cell = minOf(size.width, size.height) / DOTS_ACROSS
        columns = ceil(size.width / cell).toInt()
        rows = ceil(minOf(size.height, coverTop + coverSide) / cell).toInt()
        val count = columns * rows
        radius = FloatArray(count)
        corners = FloatArray(count * 8)
        texture = FloatArray(count * 8)
        colors = IntArray(count * 8)
        triangles = ShortArray(count * 6)
        val across = ceil(coverSide / cell).toInt()
        val pixels = CoverArt.pixels(art.sharp, across)
        val left = (across - columns) / 2
        val top = (-coverTop / cell).roundToInt()
        fun lightOf(pixel: Int) = ((pixel shr 16 and 0xFF) * 0.3f + (pixel shr 8 and 0xFF) * 0.59f + (pixel and 0xFF) * 0.11f) / 255
        // do mais escuro ao mais claro da capa: numa capa escura os pontos também mudam de tamanho
        val lights = FloatArray(pixels.size) { lightOf(pixels[it]) }.sortedArray()
        val darkest = lights[lights.size * 5 / 100]
        val spread = (lights[lights.size * 95 / 100] - darkest).coerceAtLeast(0.15f)
        for (j in 0 until rows) for (i in 0 until columns) {
            val n = j * columns + i
            val pixel = pixels[(j + top).coerceIn(0, across - 1) * across + (i + left).coerceIn(0, across - 1)]
            val light = lightOf(pixel)
            radius[n] = cell * 0.58f * (0.14f + 0.86f * ((light - darkest) / spread).coerceIn(0f, 1f))
            val color = dim(pixel, (0.44f / light.coerceAtLeast(0.01f)).coerceIn(0.5f, 1.5f))
            for (k in 0 until 4) colors[n * 4 + k] = color
            val s = DOT_SIDE.toFloat()
            floatArrayOf(0f, 0f, s, 0f, s, s, 0f, s).copyInto(texture, n * 8)
            for ((k, corner) in CORNERS.withIndex()) triangles[n * 6 + k] = (n * 4 + corner).toShort()
        }
        fade = shadeCover()
    }

    private fun dim(color: Int, by: Float): Int {
        fun part(shift: Int) = ((color shr shift and 0xFF) * by).roundToInt().coerceAtMost(255) shl shift
        return (0xFF shl 24) or part(16) or part(8) or part(0)
    }

    private fun wave(n: Int, t: Float) = 0.84f + 0.16f * sin(t * 1.1f + n % columns * 0.35f + n / columns * 0.22f)

    override fun DrawScope.paint(t: Float) {
        drawRect(Color(0xFF0B0D14))
        if (!animated) {
            for (n in radius.indices) drawCircle(Color(colors[n * 4]), radius[n] * wave(n, 0f), Offset((n % columns + 0.5f) * cell, (n / columns + 0.5f) * cell))
        } else {
            for (n in radius.indices) {
                val x = (n % columns + 0.5f) * cell
                val y = (n / columns + 0.5f) * cell
                val r = radius[n] * wave(n, t)
                val at = n * 8
                corners[at] = x - r
                corners[at + 1] = y - r
                corners[at + 2] = x + r
                corners[at + 3] = y - r
                corners[at + 4] = x + r
                corners[at + 5] = y + r
                corners[at + 6] = x - r
                corners[at + 7] = y + r
            }
            drawIntoCanvas {
                it.nativeCanvas.drawVertices(
                    Canvas.VertexMode.TRIANGLES, corners.size, corners, 0, texture, 0, colors, 0, triangles, 0, triangles.size, paint,
                )
            }
        }
        drawRect(fade)
    }

    private companion object {
        const val DOT_SIDE = 32
        const val DOTS_ACROSS = 48
        val CORNERS = intArrayOf(0, 1, 2, 0, 2, 3)
    }
}

/** 20 · Fumaça: nuvens nas cores da capa que sobem, crescem e somem. */
internal class SmokeBackdrop(art: CoverArt) : Backdrop(art) {
    private class Puff(val x: Float, val phase: Float, val radius: Float, val spin: Float, val color: ColorFilter, var age: Float)

    private val random = Random(20)
    private val colors = listOf(art.palette.accent, art.palette.second, art.palette.accent, art.palette.light).map { ColorFilter.tint(Color(it)) }
    private var puffs = emptyList<Puff>()
    private lateinit var room: Brush
    private lateinit var fade: Brush

    override fun start() {
        // já começa com a fumaça espalhada
        // num quadro pequeno (a miniatura do painel), menos nuvens: todas juntas viravam um clarão
        val count = (COUNT * size.width * size.height / (FULL_AREA_DP * dp * dp)).roundToInt().coerceIn(6, COUNT)
        puffs = List(count) { born(it, it.toFloat() / count) }
        room = Brush.verticalGradient(listOf(lerp(Color(0xFF0B0D14), Color(art.palette.base), 0.75f), Color(0xFF0B0D14)))
        fade = shade(0.5f, 0.85f)
    }

    private fun born(i: Int, age: Float) =
        Puff(0.1f + random.nextFloat() * 0.8f, random.nextFloat() * 6.3f, 70 + random.nextFloat() * 60, (random.nextFloat() - 0.5f) * 60, colors[i % colors.size], age)

    override fun move(seconds: Float, rate: Float) {
        puffs = puffs.mapIndexed { i, it -> if (it.age >= 1) born(i, 0f) else it.also { p -> p.age += seconds * rate / LIFE_S } }
    }

    override fun DrawScope.paint(t: Float) {
        drawRect(room)
        for (p in puffs) {
            val y = size.height * (0.98f - 1.05f * p.age)
            val x = size.width * p.x + sin(p.age * 5 + p.phase) * 34 * density
            val r = p.radius * density * (0.7f + 1.1f * p.age)
            val alpha = 0.85f * minOf(1f, p.age * 5) * (1 - p.age)
            rotate(p.phase * 57 + p.spin * p.age * 2, Offset(x, y)) {
                drawImage(
                    CLOUD, IntOffset.Zero, IntSize(CLOUD.width, CLOUD.height),
                    IntOffset((x - r).roundToInt(), (y - r).roundToInt()), IntSize((2 * r).roundToInt(), (2 * r).roundToInt()),
                    alpha = alpha, colorFilter = p.color, blendMode = BlendMode.Plus,
                )
            }
        }
        drawRect(fade)
    }

    private companion object {
        const val COUNT = 26
        const val FULL_AREA_DP = 360 * 600f
        const val LIFE_S = 22f

        /** Uma nuvem redonda e irregular, em branco; a cor entra na hora de desenhar. */
        val CLOUD: ImageBitmap by lazy {
            val side = 128
            val noise = Array(3) { Random(it + 3).let { r -> FloatArray(33 * 33) { r.nextFloat() } } }
            fun smooth(v: Float) = v * v * (3 - 2 * v)
            fun value(layer: Int, x: Float, y: Float): Float {
                val i = x.toInt()
                val j = y.toInt()
                val u = smooth(x - i)
                val v = smooth(y - j)
                fun at(a: Int, b: Int) = noise[layer][(b % 33) * 33 + a % 33]
                return (at(i, j) * (1 - u) + at(i + 1, j) * u) * (1 - v) + (at(i, j + 1) * (1 - u) + at(i + 1, j + 1) * u) * v
            }
            val pixels = IntArray(side * side) { n ->
                val x = (n % side + 0.5f) / side
                val y = (n / side + 0.5f) / side
                val far = hypot(x - 0.5f, y - 0.5f) * 2
                val cloud = value(0, x * 4, y * 4) * 0.55f + value(1, x * 8, y * 8) * 0.3f + value(2, x * 16, y * 16) * 0.15f
                val alpha = smooth((1 - far).coerceIn(0f, 1f)) * ((cloud - 0.22f) * 1.9f).coerceIn(0f, 1f)
                ((alpha * 255).roundToInt() shl 24) or 0xFFFFFF
            }
            Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
}
