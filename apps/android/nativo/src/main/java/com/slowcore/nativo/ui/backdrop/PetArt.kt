package com.slowcore.nativo.ui.backdrop

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.Glow.glow
import com.slowcore.nativo.ui.backdrop.Pet.Act
import com.slowcore.nativo.ui.backdrop.Pet.Sign
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** O corpo, a cara e os balões do Morador, nas cores da capa. */
internal class PetArt(palette: CoverPalette) {
    private val body = blend(palette.accent, 0xFFFFFAF0.toInt(), 0.34f)
    private val shaded = dim(body, 0.86f)
    private val outline = blend(dim(palette.accent, 0.42f), 0xFF281C3C.toInt(), 0.45f)
    private val note = blend(palette.second, WHITE, 0.25f)
    private val second = palette.second
    private val cap = blend(palette.second, 0xFF505ABE.toInt(), 0.4f)
    private val blanket = blend(palette.second, 0xFF6054AA.toInt(), 0.35f)
    private val confetti = intArrayOf(palette.accent, palette.second, 0xFFFFDC6E.toInt())
    private val skin = RadialGradient(-5f, -29f, 27f, intArrayOf(blend(body, WHITE, 0.42f), body, dim(body, 0.76f)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    private enum class Mouth { Smile, Flat, Angry, Small, Asleep, Open, Yawn }

    private inline fun Canvas.shape(color: Int, border: Float = 0f, build: Path.() -> Unit) {
        path.rewind()
        path.build()
        fill.color = color
        drawPath(path, fill)
        if (border > 0) stroke(outline, border)
    }

    private inline fun Canvas.trace(color: Int, width: Float, build: Path.() -> Unit) {
        path.rewind()
        path.build()
        stroke(color, width)
    }

    private fun Canvas.stroke(color: Int, width: Float) {
        pen.color = color
        pen.strokeWidth = width
        drawPath(path, pen)
    }

    /** Braço ou perna: uma linha grossa escura com outra clara por cima. */
    private inline fun Canvas.limb(outer: Float, inner: Float, color: Int, build: Path.() -> Unit) {
        trace(outline, outer, build)
        stroke(color, inner)
    }

    private fun Canvas.oval(x: Float, y: Float, rx: Float, ry: Float, color: Int) {
        fill.color = color
        drawOval(x - rx, y - ry, x + rx, y + ry, fill)
    }

    private fun Canvas.arc(x: Float, y: Float, r: Float, from: Float, to: Float, color: Int, width: Float) {
        pen.color = color
        pen.strokeWidth = width
        drawArc(x - r, y - r, x + r, y + r, from * DEG, (to - from) * DEG, false, pen)
    }

    fun draw(canvas: Canvas, pet: Pet, mood: Mood, playing: Boolean, screenWidth: Float, screenHeight: Float) = with(canvas) {
        if (pet.dark > 0.01f) {
            fill.color = fade(0xFF050612.toInt(), pet.dark)
            drawRect(0f, 0f, screenWidth, screenHeight, fill)
            glow(pet.x, pet.y - 24, 95f, 0xFFFFD696.toInt(), 0.3f * pet.dark)
        }
        figure(pet, mood, playing)
        for (b in pet.bubbles) sign(b)
    }

    private fun Canvas.figure(pet: Pet, mood: Mood, playing: Boolean) {
        val act = pet.act
        val t = pet.clock
        val q = pet.t
        val slow = mood.slowed
        val fast = mood.nightcore
        val asleep = act == Act.Sleep
        val beat = if (playing && !asleep) abs(sin(t * (3.1f + fast * 4 - slow * 1.4f))) else sin(t / 0.9f) * 0.25f + 0.25f
        var sx = 1f
        var sy = 1f
        var lean = 0f
        var up = 0f
        var armL = 0.5f
        var armR = 0.5f
        var leg = 0f
        var mouth = Mouth.Smile
        var eye = 1f
        var wide = 0f
        var turn = 0f
        var px = 0f
        var yawn = 0f
        val sit = act == Act.Sit || asleep
        when (act) {
            Act.Push -> {
                leg = if (playing) sin(t * (7 + fast * 8 + mood.sped * 4 - slow * 2.6f)) else 0f
                lean = 0.2f
                armL = -0.12f
                sy = 1 + abs(leg) * 0.04f
                mouth = Mouth.Small
                eye = 0.92f
            }
            Act.Jump -> {
                val k = (q / pet.duration).coerceIn(0f, 1f)
                val v = cos(k * PI.toFloat())
                sy = 1 + abs(v) * 0.16f
                sx = 1 / sy
                armL = 2.3f
                armR = 2.3f
                leg = 0.7f * v
                mouth = Mouth.Open
                wide = 0.12f
                turn = pet.face * sin(k * PI.toFloat()) * 0.16f
            }
            Act.Sit -> {
                armL = 0.25f
                armR = 0.25f
                lean = sin(t * (2.2f - slow * 0.8f)) * 0.06f
            }
            Act.Wait -> {
                leg = max(0f, sin(t / 0.16f)) * 0.35f
                mouth = Mouth.Flat
                armL = 0.35f
                armR = 0.35f
            }
            Act.Dance -> {
                val k = sin(t * (6 + fast * 5))
                sx = 1 + abs(k) * 0.07f
                sy = 1 - abs(k) * 0.07f
                armL = 1.6f + k * 1.1f
                armR = 1.6f - k * 1.1f
                leg = k
                turn = k * 0.13f
                mouth = Mouth.Open
                px = k * 3
            }
            Act.Read -> {
                lean = 0.16f
                mouth = Mouth.Small
                armL = 0.55f
                armR = 0.55f
                px = sin(q * 1.3f) * 22
                leg = cos(q * 1.3f) * 0.5f
            }
            Act.Hang -> {
                armL = 3.02f
                armR = 3.02f
                turn = sin(q * 3) * 0.2f
                leg = sin(q * 3) * 0.35f
                mouth = Mouth.Open
            }
            Act.Startle -> {
                val k = (q / pet.duration).coerceIn(0f, 1f)
                up = sin(min(1f, k * 1.6f) * PI.toFloat()) * 26
                sy = 1 + 0.2f * (1 - k)
                sx = 1 / sy
                wide = 0.5f
                mouth = Mouth.Open
                armL = 2.5f
                armR = 2.5f
            }
            Act.Cross -> {
                mouth = Mouth.Angry
                eye = 0.55f
                lean = -0.05f
                leg = max(0f, sin(t / 0.11f)) * 0.3f
            }
            Act.Cheer -> {
                val k = abs(sin(q * 7))
                up = k * 17
                sy = 1 + k * 0.08f
                sx = 1 / sy
                armL = 2.6f + sin(q * 16) * 0.4f
                armR = 2.6f - sin(q * 16) * 0.4f
                mouth = Mouth.Open
                eye = 0f
            }
            Act.Poke -> {
                val k = sin(q * 24) * exp(-q * 4)
                sx = 1 + k * 0.22f
                sy = 1 - k * 0.22f
                eye = 0f
                mouth = Mouth.Open
            }
            Act.Grab -> {
                armL = 3.05f
                armR = 3.05f
                turn = (-pet.ballSpeed * 0.0032f).coerceIn(-1.1f, 1.1f)
                wide = 0.4f
                mouth = Mouth.Open
                leg = (pet.ballSpeed * 0.004f).coerceIn(-1f, 1f)
            }
            Act.Yawn -> {
                yawn = sin((q / pet.duration).coerceIn(0f, 1f) * PI.toFloat())
                mouth = Mouth.Yawn
                eye = 1 - yawn
                armL = 0.5f + yawn * 2.1f
                sy = 1 + yawn * 0.07f
            }
            Act.Drink -> {
                armR = 2.05f
                mouth = Mouth.Small
                eye = 0.5f
                sx = 1 + sin(q * 60) * 0.02f * q.coerceIn(0f, 1f)
            }
            Act.Sleep -> {
                eye = 0f
                mouth = Mouth.Asleep
                sy = 0.94f + sin(t / 0.8f) * 0.03f
            }
        }
        if (slow > 0.4f && !asleep && act != Act.Startle && act != Act.Cheer) eye *= 0.5f
        if (fast > 0.5f && act != Act.Cross && act != Act.Yawn && eye > 0.4f) {
            wide = max(wide, 0.28f)
            px += sin(t / 0.022f) * 0.6f
        }
        if (pet.blinking) eye = 0f
        if (!sit && act != Act.Hang && act != Act.Grab) up += beat * 1.6f

        if (act != Act.Jump && act != Act.Hang && act != Act.Grab) oval(pet.x + px, pet.y + 1, 14 * SCALE * (1 - up / 70), 2.6f, 0x57000000)
        withSave {
            translate(pet.x + px, pet.y - up)
            scale(pet.face * SCALE, SCALE)
            if (act == Act.Hang || act == Act.Grab) {
                rotate(turn * pet.face * DEG)
                translate(0f, 42f)
            } else rotate((lean + turn) * DEG)
            scale(sx, sy)
            val hip = if (sit) -1f else -7f
            for (s in SIDES) limb(6.2f, 3.6f, shaded) {
                if (sit) {
                    moveTo(s * 5, -4f)
                    quadTo(s * 7 + 4, -2f, s * 6 + 4, 6 + if (asleep) 0f else sin(t * 2.4f + s) * 2)
                } else {
                    val l = leg * s
                    moveTo(s * 4.6f, hip)
                    lineTo(s * 4.8f + l * 6, min(0f, -max(0f, l) * 4))
                }
            }
            val cross = act == Act.Cross
            val push = act == Act.Push
            if (!cross && !push) arm(-1f, armL, shaded)
            path.rewind()
            path.moveTo(-14f, hip - 6)
            path.cubicTo(-16.5f, -30f, -11f, -40f, 0f, -40f)
            path.cubicTo(11f, -40f, 16.5f, -30f, 14f, hip - 6)
            path.cubicTo(13f, hip + 3, -13f, hip + 3, -14f, hip - 6)
            fill.color = WHITE
            fill.light = skin
            drawPath(path, fill)
            fill.shader = null
            stroke(outline, 1.7f)
            oval(1.5f, hip - 6.5f, 8.2f, 6.4f, 0x6BFFFFFF)
            headNote(t, fast, lean)
            if (asleep) nightCap(t) else headphones()
            face(pet, eye, wide, mouth, yawn, smiling = act == Act.Cheer || act == Act.Poke)
            when {
                cross -> for ((y, s) in CROSSED) limb(6f, 3.4f, body) {
                    moveTo(s * 13, -15f)
                    quadTo(s * 9, y + 4, -s * 6, y)
                }
                push -> for (y in PUSHING) limb(6f, 3.4f, body) {
                    moveTo(9f, y)
                    lineTo(17.5f, y + 3)
                }
                else -> {
                    arm(1f, armR, body)
                    if (act == Act.Drink) can(12.6f + sin(armR) * 11.5f, -17 + cos(armR) * 11.5f)
                }
            }
            val covered = if (asleep) 1f else if (act == Act.Sit || push || act == Act.Wait) slow else 0f
            if (covered > 0.05f) blanket(hip, covered)
        }
    }

    private fun Canvas.arm(s: Float, angle: Float, color: Int) = limb(6f, 3.4f, color) {
        moveTo(s * 12.6f, -17f)
        quadTo(s * 17.6f, -17 + cos(angle) * 4, s * (12.6f + sin(angle) * 11.5f), -17 + cos(angle) * 11.5f)
    }

    private fun Canvas.headNote(t: Float, fast: Float, lean: Float) {
        val x = sin(t * (3 + fast * 4)) * 2.4f - lean * 8
        trace(outline, 2.2f) {
            moveTo(0f, -39f)
            quadTo(0.5f, -46f, x + 1, -52f)
            quadTo(x + 8, -51f, x + 7, -45f)
        }
        withSave {
            translate(x - 2, -50.5f)
            rotate(-23f)
            oval(0f, 0f, 4.9f, 4f, outline)
            oval(0f, 0f, 3.6f, 2.7f, note)
        }
    }

    private fun Canvas.headphones() {
        arc(0f, -28f, 14.6f, PI.toFloat() * 1.06f, PI.toFloat() * 1.94f, DARK, 3f)
        for (s in SIDES) {
            fill.color = DARK
            drawRoundRect(s * 13.4f - 3.4f, -31.5f, s * 13.4f + 3.4f, -20f, 3f, 3f, fill)
            fill.color = second
            drawRoundRect(s * 14.4f - 1.7f, -29f, s * 14.4f + 1.7f, -22.4f, 1.6f, 1.6f, fill)
        }
    }

    private fun Canvas.nightCap(t: Float) {
        val tip = -46 + sin(t / 0.8f) * 1.4f
        shape(cap, 1.4f) {
            moveTo(-12.6f, -32f)
            quadTo(-4f, -50f, -21f, tip)
            quadTo(6f, -58f, 12.6f, -32f)
            close()
        }
        fill.color = WHITE
        drawRoundRect(-13.6f, -34f, 13.6f, -29f, 2.5f, 2.5f, fill)
        oval(-21f, tip, 3.8f, 3.8f, outline)
        oval(-21f, tip, 2.8f, 2.8f, WHITE)
    }

    private fun Canvas.face(pet: Pet, eye: Float, wide: Float, mouth: Mouth, yawn: Float, smiling: Boolean) {
        val y = -24.5f
        val lx = pet.lookX * pet.face * 1.5f
        val ly = pet.lookY * 1.5f
        for (s in SIDES) {
            val x = s * 5.6f + 1.6f
            if (eye < 0.14f) {
                if (smiling) arc(x, y + 1.4f, 2.7f, PI.toFloat() * 1.1f, PI.toFloat() * 1.9f, INK, 1.7f) else arc(x, y - 0.8f, 2.7f, PI.toFloat() * 0.12f, PI.toFloat() * 0.88f, INK, 1.7f)
                continue
            }
            val r = 3.5f * (1 + wide)
            val high = r * 1.16f * eye
            oval(x, y, r + 0.5f, high + 0.5f, outline)
            oval(x, y, r, high, WHITE)
            // a pupila fica dentro do olho, mesmo meio fechado
            val pupil = r * if (wide > 0.3f) 0.5f else 0.68f
            oval(x + lx.coerceIn(pupil - r, r - pupil), y + ly.coerceIn(-max(0f, high - pupil), max(0f, high - pupil)), pupil, min(pupil, high), INK)
            oval(x + lx - 1, y + ly - min(1.2f, high * 0.4f), 1f, min(1f, high * 0.4f), WHITE)
            if (mouth == Mouth.Angry) {
                pen.color = outline
                pen.strokeWidth = 1.8f
                drawLine(x - s - 2.8f, y - 4.2f + (if (s < 0) -1f else 1.2f), x - s + 2.8f, y - 4.2f + (if (s < 0) 1.2f else -1f), pen)
            }
        }
        for (s in SIDES) oval(s * 10 + 1.4f, -19.6f, 2.7f, 1.7f, 0x6BFF6E82)
        when (mouth) {
            Mouth.Smile -> arc(1.6f, -19.6f, 2.5f, 0.25f, PI.toFloat() - 0.25f, INK, 1.5f)
            Mouth.Angry -> arc(1.6f, -15.4f, 2.5f, PI.toFloat() + 0.35f, PI.toFloat() * 2 - 0.35f, INK, 1.5f)
            Mouth.Flat -> {
                pen.color = INK
                pen.strokeWidth = 1.5f
                drawLine(-0.6f, -17.6f, 3.8f, -17.9f, pen)
            }
            Mouth.Small, Mouth.Asleep -> {
                val h = if (mouth == Mouth.Asleep) 1.1f + sin(pet.clock / 0.8f) * 0.4f else 1.6f
                oval(1.6f, -17.6f, 2.1f, h + 0.7f, INK)
                oval(1.6f, -17.6f, 0.8f, h * 0.6f, MOUTH)
            }
            Mouth.Open, Mouth.Yawn -> {
                val k = if (mouth == Mouth.Yawn) 0.6f + yawn * 1.5f else 1f
                oval(1.6f, -17.4f, 2.7f * min(1.25f, k) + 0.7f, 2.7f * k + 0.7f, INK)
                oval(1.6f, -17.4f, 2.7f * min(1.25f, k), 2.7f * k, MOUTH)
                oval(1.6f, -15.8f + k * 0.6f, 1.6f, 1f, 0xFFFF8FA0.toInt())
            }
        }
    }

    private fun Canvas.can(x: Float, y: Float) = withSave {
        translate(x - 6, y - 3)
        rotate(-60f)
        fill.color = outline
        drawRoundRect(-4.2f, -7.6f, 4.2f, 6.6f, 2f, 2f, fill)
        fill.color = LIME
        drawRoundRect(-3.6f, -7f, 3.6f, 6f, 1.6f, 1.6f, fill)
        shape(DARK) { moveTo(1.4f, -4.4f); lineTo(-2f, 0.8f); lineTo(0.2f, 0.8f); lineTo(-1.2f, 4.4f); lineTo(2.2f, -0.8f); lineTo(0f, -0.8f) }
    }

    private fun Canvas.blanket(hip: Float, alpha: Float) {
        shape(fade(blanket, alpha)) {
            moveTo(-11f, -21f)
            cubicTo(-21f, -14f, -20f, 0f, -18f, hip + 7)
            quadTo(-9f, hip + 3, 0f, hip + 7)
            quadTo(9f, hip + 3, 18f, hip + 7)
            cubicTo(20f, 0f, 21f, -14f, 11f, -21f)
            quadTo(0f, -8f, -11f, -21f)
        }
        stroke(fade(outline, alpha), 1.6f)
        for ((x, y) in DOTS) oval(x, y, 1.5f, 1.5f, fade(WHITE, 0.34f * alpha))
    }

    private fun Canvas.sign(b: Pet.Bubble) {
        val k = b.t / b.life
        val alpha = 1 - smooth(0.6f, 1f, k)
        if (alpha <= 0.01f) return
        val size = overshoot(k * 5) * b.size
        withSave {
            translate(b.x + sin(b.t * 4 + b.turn * 9) * 3, b.y)
            rotate(b.turn * DEG)
            scale(size, size)
            when (b.sign) {
                Sign.Heart -> {
                    shape(fade(0xFFFF5F86.toInt(), alpha)) {
                        moveTo(0f, 3.15f)
                        cubicTo(-11.7f, -4.5f, -5f, -11.25f, 0f, -4.5f)
                        cubicTo(5f, -11.25f, 11.7f, -4.5f, 0f, 3.15f)
                    }
                    stroke(fade(0xFF280A1A.toInt(), alpha * 0.5f), 1.2f)
                }
                Sign.Confetti -> {
                    rotate(b.t * 7 * DEG)
                    fill.color = fade(confetti[(b.turn * 9 + 9).toInt() % 3], alpha)
                    drawRect(-3f, -1.8f, 3f, 1.8f, fill)
                }
                Sign.Bolt -> shape(fade(LIME, alpha)) { moveTo(2f, -8f); lineTo(-4f, 1f); lineTo(0f, 1f); lineTo(-2f, 8f); lineTo(5f, -2f); lineTo(1f, -2f) }
                else -> {
                    val text = TEXTS.getValue(b.sign)
                    letters.textSize = if (b.sign == Sign.Bang) 26f else if (text.length > 2) 14f else 17f
                    letters.style = Paint.Style.STROKE
                    letters.strokeWidth = 4f
                    letters.color = fade(0xFF0E0C18.toInt(), 0.85f * alpha)
                    drawText(text, 0f, 6f, letters)
                    letters.style = Paint.Style.FILL
                    letters.color = fade(if (b.sign == Sign.Bang) 0xFFFFD75E.toInt() else WHITE, alpha)
                    drawText(text, 0f, 6f, letters)
                }
            }
        }
    }

    private companion object {
        const val SCALE = 1.32f
        const val DEG = 57.29578f
        const val DARK = 0xFF23222D.toInt()
        const val INK = 0xFF1D1826.toInt()
        const val MOUTH = 0xFF5B2333.toInt()
        const val LIME = 0xFFD7FF3E.toInt()
        val SIDES = floatArrayOf(-1f, 1f)
        val PUSHING = floatArrayOf(-17f, -13f)
        val CROSSED = listOf(-12.4f to 1f, -10.4f to -1f)
        val DOTS = listOf(-12f to -9f, -6f to -3f, 2f to -4f, 10f to -9f, 13f to -1f, -13f to 2f)
        val TEXTS = mapOf(Sign.Bang to "!", Sign.Laugh to "hihi", Sign.Hmph to "hunf!", Sign.Phew to "ufa", Sign.Dots to "...", Sign.Sleepy to "z")
    }
}
