package com.slowcore.nativo.ui.backdrop.dive

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.Shade
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** N7.7: o que cada um dos 12 ambientes põe no mar. O que fica na lente por onde se olha está em [Lens]. */
internal class Climate(private val sea: Sea, private val water: Water) {
    private val b = sea.brush
    private val now = sea.now
    private val shade = Shade()

    // ---- Chuva e Tempestade: o teto de água visto de baixo ----

    fun rain(a: Float, storm: Boolean) = with(sea) {
        val st = if (storm) 1f else 0f
        val far = middle + 80
        fun f(x: Float) = sin(x * 0.03f + clock * (1.4f + st * 1.6f)) * (4 + st * 9) + sin(x * 0.075f - clock * 1.7f) * (2 + st * 5)
        val lit = mix(hex(0xA0CDD7), hex(0x788CAA), st)
        val high = fade(mix(lit, above, 0.2f + 0.35f * st), a * 0.95f)
        val low = fade(mix(lit, above, 0.55f), a * 0.6f)
        b.at(middle, up(54f), turn = -roll * 0.35f) {
            b.box(-far, -300f, far, -60f, high)
            b.begin()
            var x = -far
            while (x <= far) {
                b.row(x, -60f, x, f(x), high, low, 0f, 0f)
                x += 8
            }
            b.begin()
            x = -far
            while (x <= far) {
                b.row(x, f(x) - 0.8f, x, f(x) + 0.8f, fade(WHITE, 0.65f * a), fade(WHITE, 0.65f * a))
                x += 8
            }
            for (i in 0 until ((if (storm) 26 else 20) * wide / 360).toInt()) {
                val q = clock / (if (storm) 0.8f else 1.25f) + chance(i)
                val turn = floor(q).toInt()
                val u = q - turn
                val px = (chance(i * 3 + turn * 17) - 0.5f) * (wide + 40)
                val py = f(px)
                if (u < 0.55f) (u / 0.55f).let { v -> b.ring(px, py - 5, 3 + v * 17, (3 + v * 17) * 0.24f, 1.1f, fade(WHITE, 0.6f * a * (1 - v))) }
                // cada gota entra na água como um risco de bolhinhas
                val long = (if (storm) 230 else 190) * (0.5f + chance(i + turn) * 0.7f)
                val h = 1 - (1 - u).pow(2.2f)
                val v = a * (1 - u) * 0.85f
                val slant = long * st * 0.4f
                val back = max(0f, h - 0.25f)
                b.line(px + back * slant, py + back * long, px + h * slant, py + h * long, 1.2f, fade(hex(0xE1F5FF), 0f), fade(hex(0xE1F5FF), v * 0.75f))
                for (j in 0 until 4) {
                    val k = h * (1 - j * 0.18f)
                    b.spark(px + k * slant + sin(i + j * 2 + clock * 5) * 1.6f, py + k * long, 1.5f - j * 0.2f, hex(0xEBFAFF), v)
                }
            }
            for (i in 0 until (wide / 45).toInt()) {
                val px = i * 58 - middle - 20
                b.lamp(px, f(px) + 14, 50f, lit, 0.17f * a * (1 + now.pulse))
            }
        }
    }

    /** A corrente vira um redemoinho e o raio desce pela água. */
    fun maelstrom(a: Float) = with(sea) {
        val cx = wide * 0.695f + drift(0.12f)
        fun twist(y: Float) = cx + sin(y * 0.012f + clock * 0.9f) * 26 * y / 400
        fun reach(y: Float) = lerp(92f, 9f, smooth(40f, 440f, y).pow(0.7f)) * (1 + 0.1f * now.pulse)
        val tone = mix(hex(0x96B9CD), WHITE, 0.15f + 0.5f * bolt)
        var y = 48f
        while (y < 470) {
            val q = clock * (3 + y * 0.006f) + y * 0.09f
            b.path()
            b.arc(twist(y), up(y), reach(y), reach(y) * 0.2f, q % TAU, q % TAU + 3.8f)
            b.wire(tone, a * (0.1f + 0.13f * abs(sin(q))) * (1 + 0.8f * now.kick), 2.4f)
            y += 11
        }
        for (i in 0 until 26) {
            val h = lerp(60f, 450f, wrap(chance(i) + clock * (0.16f + 0.1f * chance(i + 3)), 1f))
            val q = clock * (3.4f + chance(i) * 2) + i
            if (sin(q) < -0.2f) continue
            val r = reach(h) * (0.85f + chance(i + 7) * 0.5f)
            b.at(twist(h) + cos(q) * r, up(h) + sin(q) * r * 0.2f, 0.7f + chance(i + 2), q) {
                b.go(-4f, -1f)
                b.to(3f, -2.4f)
                b.to(4.6f, 1.6f)
                b.to(-2f, 2.4f)
                b.fill(mix(Sea.DARK, above, 0.3f), a * 0.9f)
            }
        }
    }

    private val boltX = FloatArray(12)
    private val boltY = FloatArray(12)

    /** O raio, por cima do escuro que ele rasga. */
    fun strike(a: Float) = with(sea) {
        if (bolt < 0.03f) return@with
        b.light {
            b.lamp(boltX, up(60f), 260f, hex(0xAAC8FF), bolt * 0.6f * a)
            fork(boltX, up(40f), 11, 0, 2.4f, a)
            val x4 = this@Climate.boltX[4]
            val y4 = boltY[4]
            val x7 = this@Climate.boltX[7]
            val y7 = boltY[7]
            fork(x4, y4, 5, 40, 1.3f, a)
            fork(x7, y7, 4, 80, 1.1f, a)
        }
    }

    private fun fork(x: Float, y: Float, n: Int, s: Int, w: Float, a: Float) {
        boltX[0] = x
        boltY[0] = y
        for (i in 0 until n) {
            boltX[i + 1] = boltX[i] + (chance(sea.boltSeed * 7 + i * 3 + s) - 0.5f) * 40
            boltY[i + 1] = boltY[i] + 26 + chance(sea.boltSeed + i + s) * 14
        }
        for (k in 0..1) {
            b.path()
            for (i in 0..n) b.to(boltX[i], boltY[i])
            b.wire(hex(0xC8DCFF), sea.bolt * a * if (k == 0) 0.2f else 1f, if (k == 0) w * 5 else w)
        }
    }

    // ---- 8D Audio: o cardume dá a volta nele, junto com o som no fone ----

    fun orbit(a: Float, front: Boolean) = with(sea) {
        val c0 = cos(-roll)
        val s0 = sin(-roll)
        val tone = mix(accent, hex(0x78BEFF), 0.6f)
        for (j in 0..1) b.at(x, y, turn = -roll) {
            b.path()
            b.arc(0f, 0f, 132f + j * 12, 38f + j * 5, if (front) 0f else PI, if (front) PI else TAU)
            b.wire(tone, a * if (front) 0.6f else 0.22f, 1.5f)
        }
        for (i in 0 until 34) {
            val q = pan - i * 0.052f - chance(i) * 0.12f
            val z = sin(q)
            if (z > 0 != front) continue
            val r = 126 + chance(i + 7) * 26 + 18 * now.kick
            val px = cos(q) * r
            val py = z * r * 0.3f + (chance(i + 3) - 0.5f) * 34
            val size = (1.5f + 0.7f * z) * (0.8f + chance(i) * 0.5f)
            val first = i < 3
            val fx = x + px * c0 - py * s0
            val fy = y + px * s0 + py * c0
            if (first) b.lamp(fx, fy, 36 * size, accent, 0.7f * a)
            water.fish(fx, fy, size, if (z > 0) -1f else 1f, mix(mix(accent, WHITE, if (first) 0.7f else 0.35f), above, if (front) 0f else 0.5f), i.toFloat(), a * if (front) 1f else 0.75f)
        }
    }

    // ---- Bass Boosted: o sonar de cada pancada e as conchas gigantes ----

    private class Ring(val x: Float, val y: Float, val strong: Float) {
        var r = 12f
        var age = 0f
    }

    private val rings = ArrayList<Ring>()
    private var seen = -1

    fun step(passed: Float) {
        if (passed <= 0) return
        if (now.hit != seen && now.hitAge < 0.12f) {
            seen = now.hit
            if (sea[Air.Bass] > 0.3f) rings += Ring(sea.x, sea.y, (now.kick * 1.3f).coerceIn(0f, 1f))
        }
        for (r in rings) {
            r.age += passed
            r.r += passed * (250 - r.age * 70)
        }
        rings.removeAll { it.age > 1.5f }
    }

    fun sonar(a: Float) = with(sea) {
        if (rings.isEmpty()) return@with
        b.light {
            for (r in rings) {
                val v = 1 - r.age / 1.5f
                b.ring(r.x, r.y, r.r, r.r, 1 + 7 * v * r.strong, fade(mix(accent, WHITE, 0.35f), a * v * r.strong))
                b.ring(r.x, r.y, r.r * 0.82f, r.r * 0.82f, 1.4f, fade(mix(second, WHITE, 0.2f), a * v * r.strong * 0.45f))
            }
        }
    }

    fun clams(a: Float) = with(sea) {
        for (i in -2..3) {
            val n = floor(down / 172).toInt() + i
            val y0 = screen(n * 172f + 260)
            if (y0 < top - 40 || y0 > 500) continue
            val left = n and 1 == 0
            val open = 0.16f + 0.75f * now.kick + 0.2f * now.pulse
            val color = mix(if (left) hex(0xB06EBE) else accent, hex(0x3C285A), 0.3f)
            b.at((if (left) 48f else wide - 48) + drift(0.16f), y0, if (left) 1.15f else -1.15f, 1.15f, if (left) 0.12f else -0.12f) {
                b.ghost(a) {
                    b.lamp(8f, -6f, 70f, accent, 0.2f + 0.9f * now.kick)
                    shell(-0.62f, color)
                    b.oval(2f, -1f, 31f, 7 + open * 7, hex(0x2C1230))
                    for (k in 0 until 3) b.oval(5f, -6 * open - 2, PEARL[k * 2] * (1 + 0.3f * now.kick), PEARL[k * 2] * (0.75f + 0.3f * now.kick), mix(hex(0x461E50), mix(accent, WHITE, 0.6f), PEARL[k * 2 + 1]))
                    b.at(-30f, -1f, turn = -open * 0.75f) { b.at(30f, 0f) { shell(1f, color) } }
                }
            }
        }
    }

    private fun shell(high: Float, color: Int) {
        b.go(-34f, 0f)
        for (j in 0..6) (PI - j / 6f * PI).let { u -> b.to(cos(u) * (38 + j % 2 * 4), -sin(u) * (27 + j % 2 * 4) * high) }
        b.to(34f, 0f)
        b.fill(color)
        for (j in 1 until 6) (PI - j / 6f * PI).let { u -> b.line(-26f, 0f, cos(u) * 37, -sin(u) * 26 * high, 1.2f, fade(mix(color, WHITE, 0.3f), 0.7f)) }
    }

    // ---- Show ao Vivo: refletores e a plateia do fundo do mar ----

    fun stage(a: Float) = with(sea) {
        val beam = a * (0.2f + 0.3f * now.pulse + 0.35f * now.burst) * (0.5f + 0.7f * now.force)
        val y0 = up(48f)
        b.light {
            for (i in 0 until 5) {
                val px = wide * (0.067f + i * 0.217f)
                val q = sin(clock * (0.7f + i * 0.13f) + i * 2) * 0.42f + (x - px) * 0.0011f * if (i % 2 == 1) 2.4f else 0.6f
                val tone = when (i) { 1 -> second; 2 -> hex(0xFFD678); 4 -> hex(0x78C8FF); else -> accent }
                b.at(px, y0, turn = -q) {
                    b.at(0f, 0f, turn = PI / 2) { b.fan(430f, 0.15f, tone, beam * 1.7f) }
                    b.lamp(0f, 0f, 30f, mix(tone, WHITE, 0.5f), (beam * 2.6f).coerceAtMost(1f))
                }
            }
        }
        b.box(-20f, y0 - 8, wide + 20, y0 - 2, fade(hex(0x14141E), a))
        for (i in -1..(wide / 21).toInt() + 1) {
            b.line(i * 21f, y0 - 8, i * 21f + 10, y0 - 2, 1.4f, fade(hex(0x2C2E3C), a))
            b.line(i * 21f + 10, y0 - 2, i * 21f + 21, y0 - 8, 1.4f, fade(hex(0x2C2E3C), a))
        }
    }

    fun crowd(a: Float) = with(sea) {
        for (r in 0..2) {
            val gap = 360 / (10.4f - r)
            for (i in 0..(wide / gap).toInt()) {
                val id = r * 20 + i
                val jump = max(0f, sin(now.beat * PI + chance(id) * 1.4f)) * (5 + 13 * now.force) * (0.4f + 0.6f * now.quick)
                val color = mix(mix(Sea.DARK, above, 0.35f - 0.12f * r), accent, 0.09f)
                val kind = (chance(id + 3) * 3.99f).toInt()
                val lift = 0.5f + now.force
                val sway = sin(now.beat * PI / 2 + chance(id)) * 0.3f
                b.at((i + 0.5f + r % 2 * 0.4f) * gap - 6 + drift(0.1f + r * 0.09f), 432 + r * 17 - jump + 40 * (1 - a), 1 + r * 0.14f) {
                    b.ghost(a) {
                        for (s in SIDES) {
                            val ax = s * 13 + sway * 10
                            val ay = -19 - 9 * lift
                            b.go(s * 8, -2f)
                            b.curve(s * 17, -6f, ax, ay)
                            b.wire(color, 1f, 3.6f)
                            if ((id + s.toInt()) % 3 == 0) {
                                val tone = when (id % 3) { 0 -> accent; 1 -> second; else -> hex(0xFFE082) }
                                b.lamp(ax, ay - 5, 15f, tone, 0.9f)
                                b.line(ax, ay, ax + sway * 5, ay - 10, 2.4f, mix(tone, WHITE, 0.5f))
                            } else if (kind == 1) {
                                b.oval(ax - 2.6f, ay - 2, 2.4f, 4.6f, color, 1f, -0.5f)
                                b.oval(ax + 2.6f, ay - 2, 2.4f, 4.6f, color, 1f, 0.5f)
                            } else b.dot(ax, ay, 2.6f, color)
                        }
                        when (kind) {
                            1 -> {
                                b.oval(0f, 0f, 14f, 9f, color)
                                for (s in SIDES) {
                                    b.line(s * 4, -7f, s * 5, -13f, 1.6f, color)
                                    b.dot(s * 5, -14f, 2.2f, WHITE, 0.85f)
                                }
                            }
                            2 -> {
                                b.go(-10f, 14f)
                                b.bend(-15f, -22f, 15f, -22f, 10f, 14f)
                                b.fill(color)
                                for (s in SIDES) b.dot(s * 4, -6f, 2f, WHITE, 0.85f)
                            }
                            else -> {
                                b.oval(0f, 2f, 11f, 13f, color)
                                b.go(-6f, -8f)
                                b.curve(0f, -21f, 6f, -8f)
                                b.fill(color)
                                for (s in SIDES) b.dot(s * 4, -3f, 1.8f, WHITE, 0.85f)
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Shopping Vazio: um shopping dos anos 90 no fundo do mar, com a escada rolante ainda ligada ----

    fun mall(a: Float) = with(sea) {
        val dx = middle - 180 + drift(0.12f)
        for (i in -2..3) {
            val n = floor(down * 0.9f / 250).toInt() + i
            val y0 = n * 250 - down * 0.9f + 110
            if (y0 > 560 || y0 < top - 280) continue
            b.at(dx, y0) { b.ghost(a) { floor(n) } }
        }
        for (i in 0 until 5) b.lamp(wide * (0.14f + i * 0.18f), up(60 + chance(i) * 330), 60f, if (i % 2 == 1) PINK else AQUA, 0.12f * a)
        b.signs(letters)
    }

    private fun floor(n: Int) = with(sea) {
        val flip = n and 1 == 1
        val more = if (landscape) 3 else 0
        for (k in -more..2 + more) {
            val px = 62f + k * 92
            val tone = if (k and 1 == 1) PINK else AQUA
            val on = if (chance(n * 5 + k) > 0.28f) (if (chance((clock * 9).toInt() + k * 7 + n) > 0.94f) 0.25f else 1f) else 0.12f
            b.card(px - 36, -118f, px + 36, -26f, 3f, hex(0x160C2E), 0.95f)
            b.box(px - 31, -94f, px + 31, -30f, fade(mix(tone, hex(0x3C1864), 0.45f), 0.25f + 0.45f * on), fade(hex(0x32145A), 0.6f))
            for (s in SIDES) b.line(px + s * 31, -94f, px + s * 31, -30f, 1f, fade(mix(tone, WHITE, 0.2f), 0.45f * on))
            b.lamp(px, -104f, 34f, tone, 0.5f * on * (1 + 0.5f * now.pulse))
            b.sign(SHOPS[(chance(n * 11 + k * 3) * 3.99f).toInt()], px, -100.4f, 10f, mix(tone, WHITE, 0.35f), on)
            if (chance(n * 3 + k) > 0.5f) b.at(px, -30f, 0.95f) {
                val skin = mix(hex(0xE6DCF0), hex(0x5A328C), 0.35f)
                b.dot(0f, -42f, 4.6f, skin)
                b.go(-6f, -35f)
                b.to(6f, -35f)
                b.to(4f, -18f)
                b.to(7f, 0f)
                b.to(-7f, 0f)
                b.to(-4f, -18f)
                b.fill(skin)
            } else b.at(px, -32f) {
                for (j in 0 until 5) {
                    val u = (j / 4f - 0.5f) * 2.4f + sin(clock + j) * 0.08f
                    b.go(0f, 0f)
                    b.curve(sin(u) * 10, -26f, sin(u) * 22, -30 + abs(u) * 9)
                    b.wire(hex(0x32BE8C), 0.8f, 2.6f)
                }
                b.box(-6f, -4f, 6f, 4f, hex(0xD296BE))
            }
        }
        val far = middle + 60
        b.box(180 - far, -26f, 180 + far, -17f, hex(0x402268))
        b.box(180 - far, -18f, 180 + far, -16.2f, fade(if (flip) AQUA else PINK, 0.55f + 0.45f * now.pulse))
        val x0 = if (flip) 290f else 70f
        val x1 = if (flip) 90f else 270f
        b.patch(x0 - 13, -18f, x0 + 13, -18f, x1 - 13, 224f, x1 + 13, 224f, WAY, WAY, WAY, WAY)
        for (j in 0 until 15) {
            val u = wrap(j / 15f + clock * 0.035f, 1f)
            val px = lerp(x0, x1, u)
            val py = lerp(-18f, 224f, u)
            b.line(px - 12, py, px + 12, py, 1.6f, fade(hex(0xBEAADC), 0.55f * sin(u * PI).pow(0.4f)))
        }
        for (s in SIDES) b.line(x0 + s * 15, -27f, x1 + s * 15, 215f, 2.2f, fade(if (s > 0) PINK else AQUA, 0.85f))
    }

    // ---- Debaixo d'água: aqui é a casa dele ----

    fun home(a: Float) = with(sea) {
        b.light {
            for (r in 0 until 7) {
                b.path()
                var px = -10f
                val gap = max(12f, wide / 80)
                while (px <= wide + 10) {
                    b.to(px, up(64f + r * 58) + sin(px * 0.022f + clock * 0.9f + r * 2) * 13 + sin(px * 0.06f - clock * 1.2f + r) * 7 + cos(px * 0.011f + r * 4) * 16)
                    px += gap
                }
                b.wire(hex(0xBEFAFF), a * (0.2f + 0.14f * now.pulse), 1.4f + chance(r))
            }
        }
        for (i in 0 until 3) manta(i, a)
        for (i in 0 until (26 * wide / 360).toInt()) {
            val u = wrap(chance(i) + clock * (0.09f + 0.07f * chance(i + 3)), 1f)
            val r = 1.4f + chance(i + 9) * 4 * u
            b.ring(chance(i + 50) * wide + sin(clock * 1.3f + i) * 7 - roll * (1 - u) * 90, lerp(480f, up(60f), u), r, r, 1f, fade(hex(0xE1FAFF), a * 0.6f * sin(u * PI)))
        }
    }

    private fun manta(i: Int, a: Float) = with(sea) {
        val u = wrap(chance(i + 4) + clock * (0.028f + i * 0.006f), 1f)
        val d = if (i % 2 == 1) 1f else -1f
        shy(if (d > 0) lerp(-90f, wide + 90, u) else lerp(wide + 90, -90f, u), up(if (i == 0) 132f else if (i == 1) 356f else 226f) + sin(clock * 0.6f + i * 2) * 20, 90f, 0.7f)
        val f = sin(clock * 1.9f + i * 2)
        val size = if (i == 0) 0.95f else if (i == 1) 1.2f else 0.62f
        val color = mix(mix(hex(0x285A82), accent, 0.25f), above, if (i == 0) 0.25f else if (i == 1) 0.05f else 0.45f)
        b.at(shyX, shyY, d * size, size, 0.06f * f) {
            b.ghost(a) {
                b.go(-14f, 0f)
                b.curve(-40f, 4f, -62f, -3 + f * 5)
                b.wire(color, 1f, 1.7f)
                b.go(24f, 0f)
                b.curve(12f, -12f, -2f, -36 - f * 11)
                b.curve(-7f, -14f, -17f, -3f)
                b.to(-17f, 3f)
                b.curve(-7f, 11f, -6f, 25 + f * 9)
                b.curve(12f, 11f, 24f, 0f)
                b.fill(color)
                b.go(20f, 0f)
                b.curve(6f, -6f, -10f, 0f)
                b.curve(6f, 6f, 20f, 0f)
                b.fill(mix(color, WHITE, 0.35f), 0.6f)
                for (s in SIDES) b.line(21f, s * 2.4f, 29f, s * 4, 2.4f, color)
                b.dot(17f, -3f, 1.1f, WHITE)
            }
        }
    }

    // ---- Lo-Fi Vinil: o sol da tarde é um disco, a capa no meio, e folhas descem com ele ----

    private val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val label = RectF(-42f, -42f, 42f, 42f)

    fun record(a: Float, cover: Bitmap) = with(sea) {
        val x0 = middle + drift(0.07f)
        val y0 = up(236f)
        b.lamp(x0, y0, 256f, hex(0xFFB05A), 0.5f * a * (1 + 0.35f * now.pulse))
        b.dot(x0, y0, 128f, mix(hex(0x2E1A1A), below, 0.2f), a * 0.92f)
        for (i in 0 until 9) (50 + i * 8.6f + sin(i * 3 + floor(now.beat)) * now.pulse).let { r -> b.ring(x0, y0, r, r, 1f, fade(hex(0xFFBE78), a * if (i % 3 != 0) 0.13f else 0.26f)) }
        for (s in 0..1) (-0.7f + s * PI).let { q -> b.beam(x0, y0, x0 + cos(q - 0.26f) * 126, y0 + sin(q - 0.26f) * 126, x0 + cos(q + 0.26f) * 126, y0 + sin(q + 0.26f) * 126, fade(hex(0xFFCE8C), 0.45f * a)) }
        b.flush()
        b.canvas.withSave {
            translate(x0, y0)
            rotate(spin * 63)
            coverPaint.alpha = (255 * a).toInt()
            drawBitmap(cover, null, label, coverPaint)
        }
        b.ring(x0, y0, 42f, 42f, 2f, fade(hex(0xFFD296), a * 0.8f))
        b.dot(x0, y0, 3.4f, below, a)
        // o braço da vitrola é um galho de coral
        val arm = mix(hex(0xFFAA6E), hex(0x783C32), 0.35f)
        val nx = x0 + 90 - told * 24
        val ny = y0 - 2 + sin(clock * 2) * 0.8f
        b.go(x0 + 158, y0 - 140)
        b.curve(x0 + 138, y0 - 56, nx, ny)
        b.wire(arm, a, 4f)
        b.dot(nx, ny, 5f, hex(0xFFD6A0), a)
        b.dot(x0 + 158, y0 - 140, 9f, arm, a)
        for (i in 0 until (18 * wide / 360).toInt()) {
            val u = wrap(chance(i) + clock * (0.028f + 0.02f * chance(i + 2)), 1f)
            val sway = sin(clock * 1.1f + i * 2)
            shy(chance(i + 30) * wide + sway * 24 - roll * u * 120, lerp(up(40f), 480f, u), 56f)
            b.at(shyX, shyY, 0.8f + chance(i + 7) * 0.6f, sway * 0.8f + i) {
                b.go(-6f, 0f)
                b.curve(0f, -5f, 7f, 0f)
                b.curve(0f, 5f, -6f, 0f)
                b.fill(LEAVES[i % 3], a)
                b.line(-8f, 0f, 5f, 0f, 0.8f, fade(dim(LEAVES[i % 3], 0.6f), a))
            }
        }
    }

    // ---- Fita Cassete: fitas magnéticas no lugar das algas e cassetes que nadam ----

    fun tapes(a: Float) = with(sea) {
        for (i in 0..((wide - 20) / 64).toInt()) {
            val x0 = 20f + i * 64 + drift(0.12f + i % 2 * 0.1f)
            val color = fade(mix(hex(0x4A2622), hex(0xB45A96), i % 2 * 0.25f), a * 0.85f)
            val edge = fade(hex(0xFFAA8C), a * 0.35f)
            for (k in 0..1) {
                b.begin()
                var y0 = top - 10
                while (y0 <= 490) {
                    val px = x0 + sin(y0 * 0.016f + clock * 0.9f + i * 2) * 17 - roll * (470 - y0) * 0.3f
                    val half = cos(y0 * 0.02f + clock * 0.7f + i) * 5
                    if (k == 0) b.row(px - abs(half), y0, px + abs(half), y0, color, color) else b.row(px - half - 0.5f, y0, px - half + 0.5f, y0, edge, edge)
                    y0 += 12
                }
            }
        }
        for (i in 0 until 4) {
            val d = if (i % 2 == 1) 1f else -1f
            val u = wrap(chance(i + 3) + clock * (0.03f + 0.012f * i), 1f)
            shy(if (d > 0) lerp(-60f, wide + 60, u) else lerp(wide + 60, -60f, u), up(124f + i * 84) + sin(clock * 1.1f + i * 3) * 14, 80f, 0.8f)
            val size = 0.85f + (i * 3 % 4) * 0.13f
            b.at(shyX, shyY, d * size, size, sin(clock * 2 + i) * 0.08f) { b.ghost(a) { cassette(TAPES[i], sin(clock * 6 + i) * 5) } }
        }
    }

    private fun cassette(color: Int, tail: Float) {
        val dark = hex(0x281A28)
        b.go(-22f, 0f)
        b.to(-37f, -11 + tail)
        b.to(-33f, 0f)
        b.to(-37f, 11 + tail)
        b.fill(dim(color, 0.8f))
        b.go(-9f, -14f)
        b.to(1f, -22f)
        b.to(9f, -14f)
        b.fill(dim(color, 0.85f))
        b.card(-24f, -15f, 24f, 15f, 4f, color)
        b.card(-20f, -11f, 20f, 5f, 2f, hex(0xFAF0DC))
        b.box(-20f, -8f, 20f, -5f, dim(color, 0.55f))
        b.card(-14f, -4f, 14f, 5f, 4.4f, dark)
        for (s in SIDES) b.at(s * 8.4f, 0.5f, turn = sea.spin * 3) {
            b.dot(0f, 0f, 3.6f, WHITE)
            for (j in 0 until 3) b.line(0f, 0f, cos(j / 3f * TAU) * 3, sin(j / 3f * TAU) * 3, 1.2f, dark)
        }
        b.go(-12f, 15f)
        b.to(-9f, 8f)
        b.to(9f, 8f)
        b.to(12f, 15f)
        b.fill(dim(color, 0.6f))
    }

    // ---- Rádio Antigo: o submarino de latão ----

    fun submarine(a: Float) = with(sea) {
        val u = wrap(clock * 0.021f + 0.35f, 2f)
        val d = if (u < 1) 1f else -1f
        val x0 = if (d > 0) lerp(-110f, wide + 110, u) else lerp(wide + 110, -110f, u - 1)
        val y0 = up(184f) + sin(clock * 0.6f) * 8
        val color = mix(hex(0x967E5A), above, 0.18f)
        val dark = dim(color, 0.55f)
        for (i in 0 until 3) {
            val q = wrap(clock * 0.5f + i / 3f, 1f)
            val from = if (d > 0) -0.6f else PI - 0.6f
            b.path()
            b.arc(x0 + d * 66, y0 + 4, 14 + q * 110, 14 + q * 110, from, from + 1.2f)
            b.wire(hex(0xE6DCB4), a * (1 - q) * 0.5f, 1.3f)
        }
        b.at(x0, y0, d * 0.9f, 0.9f, sin(clock * 0.7f) * 0.04f) {
            b.ghost(a) {
                b.oval(-66f, 0f, 2.6f, 13 * abs(sin(clock * 14)) + 2, dark)
                b.go(-42f, -6f)
                b.to(-62f, -20f)
                b.to(-62f, 20f)
                b.to(-42f, 6f)
                b.fill(dark)
                b.card(-14f, -38f, 16f, -16f, 5f, dark)
                b.line(6f, -36f, 6f, -54f, 3.4f, dark)
                b.line(4.4f, -54f, 15f, -54f, 3.4f, dark)
                b.oval(0f, 0f, 60f, 22f, color)
                b.go(-50f, -9f)
                b.curve(0f, -26f, 50f, -9f)
                b.wire(mix(color, WHITE, 0.4f), 0.7f, 1.4f)
                for (i in 0 until 11) b.dot(-50f + i * 10, 11 - abs(i - 5) * 0.9f, 1f, mix(color, WHITE, 0.45f))
                for (i in 0 until 4) {
                    val on = if (Math.floorMod(floor(now.beat).toInt(), 4) == i) 1f else 0.5f
                    b.lamp(-30f + i * 19, -2f, 16f, hex(0xFFE296), on * 0.8f)
                    b.dot(-30f + i * 19, -2f, 6.4f, dark)
                    b.dot(-30f + i * 19, -2f, 4.7f, mix(hex(0x5A5032), hex(0xFFE8AA), on))
                }
                b.at(56f, 0f, turn = 0.03f) { b.fan(150f, 0.32f, hex(0xFFF0BE), 0.55f) }
            }
        }
    }

    // ---- Phonk: água negra e vermelha, tubarões rondando e só os olhos no escuro ----

    fun hunt(a: Float) = with(sea) {
        b.lamp(middle, 470f, 300f, hex(0xE6103C), a * (0.32f + 0.4f * now.pulse), 0.5f)
        for (i in 0 until 5) b.lamp(wrap(i * 97 + clock * (9 + i * 3), wide + 240) - 120, up(120f + i * 72), 130f, hex(0x960E32), 0.2f * a, 0.36f)
        for (i in 0 until 5) {
            val d = if (i % 2 == 1) 1f else -1f
            val u = wrap(chance(i + 6) + clock * (0.045f + 0.02f * chance(i)), 1f)
            val t = sin(clock * 4 + i) * 5
            val size = 0.6f + chance(i + 2) * 0.55f
            b.at(if (d > 0) lerp(-120f, wide + 120, u) else lerp(wide + 120, -120f, u), up(104f + i * 78) + sin(clock * 0.8f + i) * 12, d * size, size, 0f) {
                b.ghost(a) {
                    b.go(-54f, 0f)
                    b.bend(-30f, -18f, 20f, -18f, 52f, 0f)
                    b.bend(20f, 13f, -26f, 12f, -54f, 0f)
                    b.fill(MURK)
                    b.go(-50f, 0f)
                    b.to(-74f, -18 + t)
                    b.to(-64f, 0f)
                    b.to(-70f, 13 + t)
                    b.fill(MURK)
                    b.go(-14f, -12f)
                    b.to(-24f, -30f)
                    b.to(-30f, -9f)
                    b.fill(MURK)
                    b.lamp(34f, -3f, 11f, hex(0xFF2846), 1f)
                    b.dot(34f, -3f, 1.8f, hex(0xFF7878))
                }
            }
        }
    }

    /** Os olhos nas paredes, por cima do escuro. */
    fun eyes(a: Float) = with(sea) {
        for (i in 0 until 9) {
            val on = smooth(0.2f, 1f, sin(clock * 0.7f + i * 2.3f))
            if (on < 0.02f) continue
            val px = (if (i % 2 == 1) 14 + chance(i) * 40 else wide - 14 - chance(i) * 40) + drift(0.16f)
            val py = top + wrap(chance(i + 5) * 500 - down * 0.9f, 500 - top)
            for (s in SIDES) {
                b.lamp(px + s * 5, py, 9f, hex(0xFF283C), on * a)
                b.oval(px + s * 5, py, 2.6f, 1.3f * on, hex(0xFFBE96), on * a, s * 0.35f)
            }
        }
    }

    private companion object {
        val SIDES = floatArrayOf(-1f, 1f)
        val PINK = hex(0xFF6EC8)
        val AQUA = hex(0x5AE6F0)
        val WAY = hex(0x221240)
        val MURK = hex(0x10040C)
        val PEARL = floatArrayOf(13f, 0.25f, 9f, 0.55f, 4.6f, 1f)
        val SHOPS = listOf("ABERTO", "DISCOS", "24 H", "CINEMA")
        val LEAVES = intArrayOf(hex(0xEC8034), hex(0xD64E2A), hex(0xF6BA56))
        val TAPES = intArrayOf(hex(0xFF7A50), hex(0xF05AAA), hex(0xFFC45A), hex(0x6EBEE6))
    }
}
