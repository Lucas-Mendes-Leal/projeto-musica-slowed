package com.slowcore.nativo.ui.backdrop.performer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Process
import androidx.core.graphics.createBitmap
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.wrap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * N7.5: o quadro que a música pinta. Cada golpe que vale deixa uma marca, do jeito da música, e no fim ele aparece
 * inteiro. As marcas são pintadas numa linha à parte, uma vez cada; a tela só mostra a última folha pronta.
 */
internal class StagePainting(private val show: Show, private val inks: StageInks) {
    private val marks = show.dance.kept
    private var asked = -1

    /** A folha pronta para a tela. */
    @Volatile var page: Bitmap? = null
        private set

    // só na linha da pintura
    private val pages = arrayOfNulls<Bitmap>(3)
    private var turn = 0
    private var done = 0
    private var sheet: Bitmap? = null
    private lateinit var paper: Canvas
    private val mesh = InkMesh()
    private val body = Body()
    private val frame = DoubleArray(Motion.FRAME)
    private val average = floatArrayOf(0f, 0f, 0f, 0.3f, 0.3f, 0.3f).also { it[show.style.ordinal] = 1f }
    private val centerX: Float
    private val centerY: Float
    private val biggest = marks.filter { it.boom > 0 }.maxByOrNull { it.boom }

    init {
        val dice = Dice(show.dance.seed.toInt())
        centerX = (120 + dice.next() * 120).toFloat()
        centerY = (300 + dice.next() * 150).toFloat()
    }

    /** Pinta o que já foi tocado até [t]. Ao voltar no tempo, recomeça do papel em branco. */
    fun until(t: Double) {
        val end = marks.lower(t) { it.at }
        if (end == asked) return
        asked = end
        worker.execute { paint(end) }
    }

    private fun paint(end: Int) {
        if (end != asked) return // já pediram outro momento
        val sheet = sheet ?: createBitmap((WIDE * SCALE).roundToInt(), (HIGH * SCALE).roundToInt()).also {
            sheet = it
            paper = Canvas(it)
        }
        if (done > end) {
            sheet.eraseColor(0)
            done = 0
        }
        mesh.canvas = paper
        var shown = System.nanoTime()
        while (done < end) {
            if (asked != end && asked < done) return
            paper.save()
            paper.scale(SCALE, SCALE)
            val m = marks[done]
            // a cada parte nova da música, o que já estava pintado clareia um pouco
            if (done > 0 && show.dance.sections.any { it.from > marks[done - 1].at && it.from <= m.at }) {
                fader.alpha = ((2.2f / show.dance.sections.size).coerceIn(0.05f, 0.24f) * 255).roundToInt()
                paper.drawRect(0f, 0f, WIDE, HIGH, fader)
            }
            stain(m, done)
            mesh.flush()
            paper.restore()
            done++
            if (System.nanoTime() - shown > 150_000_000) {
                publish(sheet)
                shown = System.nanoTime()
            }
        }
        publish(sheet)
    }

    private fun publish(from: Bitmap) {
        turn = (turn + 1) % pages.size
        val next = pages[turn] ?: createBitmap(from.width, from.height).also { pages[turn] = it }
        next.eraseColor(0)
        Canvas(next).drawBitmap(from, 0f, 0f, null)
        next.prepareToDraw()
        page = next
    }

    /** O tamanho e a força vêm do golpe; o lugar vem do jeito: cada um arruma o papel de um modo. */
    private fun stain(mark: Mark, i: Int) {
        val v = mark.strength.toFloat() * (0.3f + average[mark.kind.ordinal] * 2).coerceIn(0.35f, 1f)
        val seed = i.toFloat()
        val u = (mark.at / show.seconds).toFloat()
        val c = inks.at(show, mark.at, if (mark.kind == Mark.Kind.Verse) 0.55f else v * 0.55f)
        val other = tone(c, inks.second, 0.6f)
        val gap = fade(inks.ground, 0.4f)
        show.pose(mark.at, frame)
        body.place(frame, 180.0, 344.0, Motion.BODY)
        val qx = body.x[mark.joint].toFloat()
        val qy = body.y[mark.joint].toFloat()
        when {
            mark.boom > 0 -> burst(mark, seed, c, gap)
            mark.kind == Mark.Kind.Fight -> { // estilhaços que saem de um mesmo ponto
                val a = atan2(qy - body.y[Body.HIP], qx - body.x[Body.HIP]).toFloat() * 0.35f + seed * 2.39996f + show.dance.seed % 6
                val far = 50 + 330 * sqrt(wrap(seed * 0.618f, 1f))
                val long = 60 + 240 * v
                val x = centerX + cos(a) * far * 0.72f
                val y = centerY + sin(a) * far * 1.15f
                val wide = 6 + v * 24
                line(x, y, a, long, InkMesh.noise(seed * 3) * long * 0.22f)
                mesh.stroke(fade(c, 0.42f + 0.28f * v), 0.35f, seed * 13, 0.6f, gap) { InkMesh.taper(it, 1f, wide, 0.8f, 0.72f) }
                mesh.splat(x + cos(a) * long * 0.42f, y + sin(a) * long * 0.42f, 2 + v * 8, fade(c, 0.6f), seed * 5, (4 + v * 9).toInt(), a, 1.5f)
            }
            mark.kind == Mark.Kind.Dance -> waves(seed, u, v, qx, qy, c, other, gap)
            mark.kind == Mark.Kind.Rock -> { // rasgos de cima a baixo
                val wide = if (mark.slam) 12 + 16 * v else 4 + v * 12
                val long = if (mark.slam) 200 + 330 * v else 90 + v * 260
                val x = 180 + InkMesh.noise(seed * 1.9f) * 165
                val y = centerY + InkMesh.noise(seed * 2.7f) * 250
                val a = HALF + (if (i % 2 == 1) 0.42f else -0.42f) + InkMesh.noise(seed * 4.1f) * 0.3f
                val n = if (mark.slam) 4 else 3
                for (k in 0 until n) {
                    val o = (k - (n - 1) / 2f) * (wide * 1.7f + 5)
                    line(x + o * sin(a), y - o * cos(a) * 0.4f + InkMesh.noise(seed + k * 3) * 18, a, long * (1 - 0.22f * abs(k - 1)), InkMesh.noise(seed) * 16, 14)
                    mesh.stroke(fade(if (k % 2 == 1) other else c, 0.42f + 0.3f * v), 0.75f, seed * 19 + k * 50, 0.8f, gap) { InkMesh.taper(it, wide * 0.5f, wide, 0.6f, 0.3f) }
                }
                if (mark.slam || v > 0.75f) mesh.splat(x, y + long * 0.4f, if (mark.slam) 24f else 9f, fade(c, 0.6f), seed * 7, 15, -HALF, 2.6f)
            }
            mark.kind == Mark.Kind.Lyric -> wings(seed, i, v, c, other)
            mark.kind == Mark.Kind.Verse -> { // uma página escrita, verso por verso
                val row = mark.line / 8 % 17
                val x = 338 - row * 19.6f + InkMesh.noise(seed) * 3
                val y = 66 + mark.line % 8 * 86 + InkMesh.noise(seed * 3) * 9
                val z = 14 + v * 9
                for (k in 0..2) {
                    val a = TURN[k] + InkMesh.noise(seed * 5 + k * 7) * 0.7f
                    line(x + InkMesh.noise(seed * 2 + k) * 7, y + (k - 1) * z * 0.75f, a, z * LONG[k], InkMesh.noise(seed + k * 4) * 7, 6)
                    mesh.stroke(fade(if (k == 1) other else c, 0.85f), 0.3f, seed * 3 + k, 0.4f, gap) { InkMesh.taper(it, 1f, 5.5f - k * 0.8f, 0.5f, 0.22f) }
                }
            }
            else -> { // um lago com as gotas que caíram
                val r = 16 + v * 70
                val x = 30 + wrap(seed * 0.618f + InkMesh.noise(seed) * 0.1f, 1f) * 300
                val y = 430 + wrap(seed * 0.383f, 1f) * 330
                for (k in 0..2) mesh.ring(x, y, r * (1 - k * 0.3f), r * (1 - k * 0.3f) * 0.34f, 2.4f - k * 0.6f, fade(if (k > 0) c else other, 0.55f - 0.14f * k))
                mesh.ellipse(x, y, r, r * 0.34f, fade(c, 0.07f))
                line(x, y - 40 - r, HALF, 30 + r, 0f, 4)
                mesh.stroke(fade(c, 0.45f)) { it * 2.6f + 0.3f }
                mesh.dot(x, y - r * 0.5f - 22, 1.6f + v * 2.4f, fade(c, 0.8f))
            }
        }
    }

    private fun burst(mark: Mark, seed: Float, c: Int, gap: Int) {
        val top = mark === biggest
        val b = mark.boom.toFloat() * if (top) 1f else 0.42f
        val x = if (top) centerX else 50 + 260 * wrap(seed * 0.618f, 1f)
        val y = if (top) centerY else 90 + 620 * wrap(seed * 0.383f, 1f)
        for (k in 0 until 30) {
            val a = k * InkMesh.TAU / 30 + InkMesh.noise(seed + k) * 0.2f
            val long = (140 + 330 * abs(InkMesh.noise(k * 3 + seed))) * b
            val from = 26 + 26 * InkMesh.noise(k + seed * 2)
            val wide = 4 + 17 * abs(InkMesh.noise(k * 5 + seed))
            line(x + cos(a) * (from + long / 2), y + sin(a) * (from + long / 2), a, long, InkMesh.noise(k * 9f) * 18, 6)
            mesh.stroke(fade(if (k % 3 > 0) c else inks.second, 0.6f), 0.5f, k * 17 + seed, 0.5f, gap) { (1 - it) * wide + 0.6f }
        }
        mesh.splat(x, y, 34 * b, fade(c, 0.55f), seed * 3, 22)
    }

    /** Ondas que atravessam o papel, uma embaixo da outra. */
    private fun waves(seed: Float, u: Float, v: Float, qx: Float, qy: Float, c: Int, other: Int, gap: Int) {
        val y = 60 + wrap(u * 2 + seed * 0.013f, 1f) * 690
        val high = (344 - qy) * 0.42f + 14
        val pace = 0.8f + abs(InkMesh.noise(seed * 1.7f)) * 1.1f
        val phase = seed * 0.7f + qx * 0.03f
        val wide = 5 + v * 20
        val end = 0.25f + 0.75f * wrap(seed * 0.618f, 1f)
        fun lay(k: Float) {
            mesh.path()
            for (j in 0 until 26) {
                val s = j / 25f
                mesh.to(-24 + s * 408, y + high * sin(s * InkMesh.TAU * pace + phase + k * 0.13f) * (0.55f + 0.45f * sin(s * PI.toFloat())) + k * 6)
            }
        }
        fun share(s: Float) = smooth(0f, 0.14f, s) * (1 - smooth(end * 0.82f + 0.1f, end * 0.86f + 0.14f, s))
        lay(0f)
        mesh.stroke(fade(c, 0.36f), 0.1f, seed, 0.5f, gap) { share(it).let { s -> s * wide * (0.55f + 0.45f * sin(it * 9 + seed)) + 0.3f * s } }
        for (k in 1..3) {
            lay(k * 1.5f)
            mesh.stroke(fade(if (k % 2 == 1) other else c, 0.5f), 0.1f, seed + k * 40) { share(it) * 2.1f }
        }
    }

    /** Asas: tudo o que ele faz de um lado se repete do outro. */
    private fun wings(seed: Float, i: Int, v: Float, c: Int, other: Int) {
        val a = -1.45f + wrap(seed * 0.29f, 1f) * 2.5f
        val long = 150 + 190 * v
        val wide = 30 + v * 52
        for (s in intArrayOf(1, -1)) {
            mesh.path()
            for (k in 0 until 18) {
                val t = k / 17f
                val d = 22 + t * long
                val z = a + sin(t * 2.6f) * 0.55f - t * t * 0.5f
                mesh.to(180 + s * cos(z) * d, centerY + sin(z) * d * 1.35f)
            }
            mesh.stroke(fade(other, 0.13f), 0.08f, seed) { sin(PI.toFloat() * (it * 0.96f + 0.02f).coerceIn(0f, 1f)).pow(0.8f) * wide + 1 }
            mesh.stroke(fade(c, 0.62f), 0.15f, seed + 4) { sin(PI.toFloat() * it) * 4.5f + 0.7f }
            for (k in 6 until 18 step 5) mesh.dot(mesh.px[k] + s * InkMesh.noise(seed + k) * 22, mesh.py[k] + InkMesh.noise(i - k.toFloat()) * 22, 2.2f, fade(c, 0.6f))
        }
    }

    private fun line(x: Float, y: Float, turn: Float, long: Float, bend: Float, n: Int = 8) {
        mesh.path()
        for (k in 0 until n) {
            val s = k / (n - 1f)
            val d = (s - 0.5f) * long
            val o = sin(s * PI.toFloat()) * bend
            mesh.to(x + cos(turn) * d - sin(turn) * o, y + sin(turn) * d + cos(turn) * o)
        }
    }

    companion object {
        const val WIDE = 360f
        const val HIGH = 802f

        /** Pontos por unidade: a tinta é macia, e a folha menor pesa menos na placa de vídeo. */
        private const val SCALE = 1.5f
        private const val HALF = (PI / 2).toFloat()
        private val TURN = floatArrayOf(-0.35f, 1.45f, 0.75f)
        private val LONG = floatArrayOf(1.5f, 2.2f, 1.3f)
        private val fader = Paint().apply {
            color = WHITE
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }
        private val worker = Executors.newSingleThreadExecutor { r ->
            Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "slowcore-ink").apply { isDaemon = true }
        }
    }
}

/** As cores da cena, tiradas da capa: claras o bastante para brilhar no escuro. */
internal class StageInks(accent: Int, second: Int) {
    private val first = bright(accent)
    private val other = bright(second)
    private val dark = tone(NIGHT, dark(first, 0.2f), 0.42f)
    var accent = first
        private set
    var second = other
        private set
    var ground = dark
        private set

    /** O Rádio Antigo tira as cores: tudo fica no marrom das fotos velhas. */
    fun sepia(by: Float) {
        accent = tone(first, old(first), by)
        second = tone(other, old(other), by)
        ground = tone(dark, old(dark), by)
    }

    private fun old(color: Int): Int = tone(0xFF000000.toInt(), SEPIA, light(color) * 1.3f)

    /** A tinta de um momento: o som agudo puxa para a segunda cor, e o golpe forte para o branco. */
    fun at(show: Show, t: Double, strength: Float): Int = tone(tone(accent, second, smooth(0.2f, 0.8f, show.tone(t))), WHITE, 0.12f + 0.3f * strength)

    companion object {
        private const val NIGHT = 0xFF090A10.toInt()

        fun dark(color: Int, by: Float): Int = tone(0xFF000000.toInt(), color, by)

        /** Uma capa escura ou apagada ainda dá uma tinta que aparece. */
        fun bright(color: Int): Int {
            val r = color shr 16 and 0xFF
            val g = color shr 8 and 0xFF
            val b = color and 0xFF
            val top = maxOf(r, g, b, 1)
            val up = maxOf(1f, 225f / top)
            val lifted = (0xFF shl 24) or ((r * up).toInt().coerceAtMost(255) shl 16) or ((g * up).toInt().coerceAtMost(255) shl 8) or (b * up).toInt().coerceAtMost(255)
            val light = light(lifted)
            return if (light < 0.42f) tone(lifted, WHITE, (0.42f - light) * 0.9f) else lifted
        }

        private const val SEPIA = 0xFFE8CDA0.toInt()

        private fun light(color: Int) = ((color shr 16 and 0xFF) * 0.3f + (color shr 8 and 0xFF) * 0.59f + (color and 0xFF) * 0.11f) / 255
    }
}
