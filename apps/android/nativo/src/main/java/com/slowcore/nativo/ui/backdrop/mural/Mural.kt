package com.slowcore.nativo.ui.backdrop.mural

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.SketchPlan.Kind
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.blend
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.LEFT
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.LOW
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.RIGHT
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.SIDE
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.TOP
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.ZOOM
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.World.Companion.BLACK
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** N7.8: o mural: a folha pintada, o vento e a onda do ápice nela, o brilho da tinta molhada e a assinatura. */
internal class Mural(private val a: Atelier, private val airs: Airs) {
    private val b = a.brush
    private val now = a.now
    private val sheet = RectF(LEFT, TOP, RIGHT, LOW)
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val flash = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val round = Path()
    private val mesh = FloatArray(2 * (CELLS + 1) * (CELLS + 1))
    private val signature = "SlowCore, " + SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).format(Date())
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // letra de mão: a Motorola troca a família "cursive" pela letra dela, mas o arquivo do Android continua lá
        val pen = runCatching { File("/system/fonts/DancingScript-Regular.ttf").takeIf { it.canRead() }?.let(Typeface::createFromFile) }.getOrNull()
        typeface = pen ?: Typeface.create("cursive", Typeface.NORMAL)
        if (pen == null) textSkewX = -0.18f
        isFakeBoldText = true
        textSize = 24f
        strokeWidth = 3.4f
        strokeJoin = Paint.Join.ROUND
    }

    fun draw(board: SketchBoard) {
        val vinyl = a[Air.Vinyl]
        val shiver = a[Air.Tape] * (floor(a.clock * 8).toInt() % 3 - 1) * 0.9f
        val kick = 1 + a[Air.Bass] * now.kick * 0.02f
        val canvas = b.canvas
        b.flush()
        canvas.withSave {
            translate(180 + shiver, 218 - shiver * 0.6f)
            scale(kick, kick)
            translate(-180f, -218f)
            val solid = (1 - maxOf(a[Pace.Ultra], a[Pace.Night])) * (1 - vinyl * 2).coerceAtLeast(0f)
            if (vinyl > 0.02f) airs.disc(vinyl)
            if (solid > 0.02f) frame(solid)
            b.flush()
            filter()
            withSave {
                if (vinyl > 0.02f) {
                    round.rewind()
                    round.addRoundRect(sheet, SIDE / 2 * vinyl, SIDE / 2 * vinyl, Path.Direction.CW)
                    clipPath(round)
                }
                page(this, board)
            }
            b.light { wet(board) }
            if (solid > 0.02f) {
                // a luz de cima e o canto escuro dão volume à tela
                val high = fade(hex(0xFFFAEB), 0.13f * solid)
                val low = fade(hex(0x000014), 0.2f * solid)
                b.patch(LEFT, TOP, RIGHT, TOP, LEFT, LOW, RIGHT, LOW, high, 0xFFFFFF, 0x000014, low)
            }
            if (vinyl < 0.5f) edges(canvas)
            b.flush()
            if (a.told > 0.985f) sign(canvas)
        }
    }

    private fun frame(by: Float) = b.ghost(by) {
        for (i in 6 downTo 1) b.card(LEFT - 5 - i * 1.6f, TOP - 3 + i, RIGHT + 5 + i * 1.6f, LOW + 5 + i * 2.2f, 4f, BLACK, 0.09f)
        b.card(LEFT - 5, TOP - 5, RIGHT + 5, LOW + 5, 2f, mix(mix(hex(0xF3EDE0), hex(0x221E22), a[Pace.Super]), hex(0x3A302C), a[Pace.Day]))
        val day = a[Pace.Day]
        if (day > 0.02f) for (i in 0..7) {
            val at = i * (SIDE + 5) / 7 - 2.4f
            b.dot(LEFT + at, TOP - 2.4f, 1.5f, hex(0xB0926C), day)
            b.dot(LEFT + at, LOW + 2.4f, 1.5f, hex(0xB0926C), day)
            b.dot(LEFT - 2.4f, TOP + at, 1.5f, hex(0xB0926C), day)
            b.dot(RIGHT + 2.4f, TOP + at, 1.5f, hex(0xB0926C), day)
        }
    }

    private var tinted = -1f

    /** O ambiente muda a cor da folha inteira: jornal, preto e vermelho, azul do mar. */
    private fun filter() {
        val old = a[Air.Radio]
        val hot = a[Air.Phonk]
        val sea = a[Air.Water]
        val key = old + hot * 10 + sea * 100
        if (key == tinted) return
        tinted = key
        val tone = ColorMatrix()
        fun add(m: ColorMatrix) = tone.postConcat(m)
        fun contrast(c: Float) = ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, 127 * (1 - c), 0f, c, 0f, 0f, 127 * (1 - c), 0f, 0f, c, 0f, 127 * (1 - c), 0f, 0f, 0f, 1f, 0f))
        if (old > 0.01f) {
            add(ColorMatrix().apply { setSaturation(1 - old) })
            add(ColorMatrix().apply { setScale(1 + 0.05f * old, 1 - 0.03f * old, 1 - 0.18f * old, 1f) })
            add(contrast(1 + old * 0.25f))
        }
        if (hot > 0.01f) {
            add(ColorMatrix().apply { setSaturation(1 - hot) })
            add(contrast(1 + hot * 0.5f))
            add(ColorMatrix().apply { setScale(1 - 0.05f * hot, 1 - 0.8f * hot, 1 - 0.73f * hot, 1f) })
        }
        if (sea > 0.01f) add(ColorMatrix().apply { setScale(1 - 0.12f * sea, 1f, 1 + 0.04f * sea, 1f) })
        val filter = if (old + hot + sea > 0.01f) ColorMatrixColorFilter(tone) else null
        image.colorFilter = filter
        flash.colorFilter = filter
    }

    private fun page(canvas: Canvas, board: SketchBoard) {
        val flap = a[Air.Storm] * (5 + 6 * now.kick) + a[Air.Water] * 2.4f
        val waving = now.burst > 0.03f && now.since < 2.2f
        val moved = flap > 0.05f || waving
        if (moved) bend(flap, if (waving) a.ripple else 999f)
        put(canvas, board.page, 1f, image, moved)
        val before = board.before
        if (board.veil > 0.01f && before != null) put(canvas, before, board.veil, image, moved)
        // no ápice o desenho acende, e uma onda corre por ele
        if (waving) {
            put(canvas, board.page, 0.42f * now.burst, flash, moved)
            canvas.withClip(sheet) {
                b.light {
                    for (i in 0..1) {
                        val r = (a.ripple - i * 26).coerceAtLeast(1f)
                        b.path()
                        b.arc(180f, 218f, r, r, 0f, TAU)
                        b.wire(mix(a.accent, WHITE, 0.5f), now.burst * 0.5f, 3f)
                    }
                }
            }
        }
    }

    private fun put(canvas: Canvas, page: Bitmap, by: Float, paint: Paint, moved: Boolean) {
        paint.alpha = (by * 255).toInt().coerceIn(0, 255)
        if (moved) canvas.drawBitmapMesh(page, CELLS, CELLS, mesh, 0, null, 0, paint) else canvas.drawBitmap(page, null, sheet, paint)
    }

    /** A folha como um pano: a água e o vento a balançam, e a onda do ápice a estica por onde passa. */
    private fun bend(flap: Float, ripple: Float) {
        val quick = if (a[Air.Storm] > 0.3f) 7f else 1.6f
        for (j in 0..CELLS) for (i in 0..CELLS) {
            val u = i / CELLS.toFloat()
            var x = LEFT + u * SIDE
            var y = TOP + j / CELLS.toFloat() * SIDE
            val dx = x - 180
            val dy = y - 218
            if (ripple < 400) {
                val r = hypot(dx, dy)
                var push = 0f
                for (k in 0..2) push += (1 - abs(r - ripple + k * 26 + 10) / 14).coerceAtLeast(0f) * (1 - k * 0.25f)
                push *= 0.075f * now.burst
                x += dx * push
                y += dy * push
            }
            if (flap > 0.05f) y += sin(u * 7 - a.clock * quick) * flap * u.pow(0.6f) * 0.55f
            mesh[(j * (CELLS + 1) + i) * 2] = x
            mesh[(j * (CELLS + 1) + i) * 2 + 1] = y
        }
    }

    /** O traço de agora ainda está molhado, quente ou aceso. */
    private fun wet(board: SketchBoard) {
        val material = board.material
        val hot = material == Material.Copper
        val star = material == Material.Stars
        val bright = hot || star || material == Material.Spray
        val life = if (hot) 1.3f else if (star) 1.5f else if (material == Material.Spray) 1f else 0.9f
        for (w in board.wet) {
            val s = w.stroke ?: continue
            val v = 1 - w.age / life
            if (v <= 0) continue
            val wide = if (s.kind == Kind.Paint) s.width * 1.32f else 1.5f
            b.path()
            for (i in s.points.indices step 2) b.to(LEFT + s.points[i] / ZOOM, TOP + s.points[i + 1] / ZOOM)
            if (bright) {
                val color = if (hot) SketchBoard.ramp(v, HEAT) else if (star) blend(a.accent, WHITE, 0.4f) else blend(if (s.kind == Kind.Paint) s.color else a.accent, WHITE, 0.25f)
                val k = (if (hot) 0.62f else 0.4f) * if (s.kind == Kind.Paint) 0.6f else 1f
                b.wire(color, v * k * 0.2f, min(wide, 13f) * 0.4f + 3.5f)
                b.wire(color, v * k, min(wide * 0.16f, 1.7f) + 0.6f)
            } else b.wire(if (material == Material.Charcoal) hex(0xFFECCE) else WHITE, v * if (material == Material.Watercolor) 0.12f else 0.2f, min(wide * 0.5f, 8f))
        }
    }

    private fun edges(canvas: Canvas) {
        val day = a[Pace.Day]
        if (day > 0.02f) {
            // um reflexo passa pela chapa de cobre
            val x = LEFT + wrap(a.clock * 26, SIDE * 2.6f) - 60
            b.flush()
            canvas.withClip(sheet) {
                b.light {
                    val shine = fade(hex(0xFFD6A0), 0.12f * day)
                    b.patch(x, TOP, x + 34, TOP, x - 74, LOW, x - 40, LOW, shine, shine, shine, shine)
                }
            }
        }
        val night = a[Pace.Night]
        if (night > 0.02f) b.light {
            for (k in 0..1) {
                b.path()
                b.to(LEFT - 4, TOP - 4)
                b.to(RIGHT + 4, TOP - 4)
                b.to(RIGHT + 4, LOW + 4)
                b.to(LEFT - 4, LOW + 4)
                b.to(LEFT - 4, TOP - 5)
                b.wire(if (k == 0) a.accent else mix(a.accent, WHITE, 0.5f), night * (if (k == 0) 0.16f else 0.85f) * (0.5f + 0.5f * now.pulse + 0.4f * now.burst), if (k == 0) 8f else 2f)
            }
        }
        val space = a[Pace.Ultra]
        if (space > 0.02f) for (k in 0..3) {
            val x = if (k % 2 == 0) LEFT else RIGHT
            val y = if (k < 2) TOP else LOW
            b.go(x + if (k % 2 == 0) 16 else -16, y)
            b.to(x, y)
            b.to(x, y + if (k < 2) 16 else -16)
            b.wire(hex(0xBED2FF), space * 0.5f, 1f)
        }
    }

    private fun sign(canvas: Canvas) {
        val e = smooth(0.985f, 1f, a.told)
        if (e < 0.1f) return
        val disc = a[Air.Vinyl] > 0.5f
        letters.textAlign = if (disc) Paint.Align.CENTER else Paint.Align.RIGHT
        val x = if (disc) 180f else RIGHT - 10
        val y = if (disc) LOW - 46 else LOW - 13
        canvas.withClip(LEFT, TOP, LEFT + SIDE * (0.4f + 0.6f * smooth(0.1f, 0.85f, e)), LOW) {
            letters.style = Paint.Style.STROKE
            letters.color = 0xB3000000.toInt()
            drawText(signature, x, y, letters)
            letters.style = Paint.Style.FILL
            letters.color = WHITE
            drawText(signature, x, y, letters)
        }
    }

    private companion object {
        /** A folha dobra em tantos quadrados por lado. */
        const val CELLS = 24
        val HEAT = intArrayOf(hex(0x780C00), hex(0xFF6010), hex(0xFFD678), hex(0xFFFAE6))
    }
}
