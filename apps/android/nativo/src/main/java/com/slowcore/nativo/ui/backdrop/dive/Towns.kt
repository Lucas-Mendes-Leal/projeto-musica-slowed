package com.slowcore.nativo.ui.backdrop.dive

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/** N7.7: os lugares das velocidades: a cidade de ferro do Daycore, o recife do Sped Up e o mar de neon do Nightcore. */
internal class Towns(private val sea: Sea, private val water: Water) {
    private val b = sea.brush
    private val now = sea.now

    // ---- Daycore: a cidade que afundou inteira ----

    /** Visita os prédios à vista: a camada, o número, a largura, a altura e o lado para onde fica o meio do mar. */
    private inline fun buildings(a: Float, draw: (near: Boolean, n: Int, w: Float, high: Float, side: Float) -> Unit) = with(sea) {
        for (k in 0..1) {
            val z = if (k == 1) 0.6f else 0.3f
            val step = if (k == 1) 236f else 170f
            val high = if (k == 1) 430f else 380f
            val first = floor(down * z / step).toInt()
            for (i in -3..3) {
                val n = first + i
                val y = n * step - down * z + 120
                if (y > 520 || y + high + 90 < top) continue
                val left = n and 1 == 0
                val w = (if (k == 1) 52 else 38) * (0.85f + chance(n * 3 + k) * 0.4f)
                val x = (if (left) lerp(20f, 112f, chance(n * 5 + k)) else lerp(wide - 112, wide - 20, chance(n * 5 + k))) + drift(z * 0.22f)
                b.at(x, y) { b.ghost(a) { draw(k == 1, n, w, high, if (left) 1f else -1f) } }
            }
        }
    }

    private fun shown(a: Float) = a * smooth(50f, 260f, sea.down)

    /** As formas, antes do escuro. */
    fun city(by: Float) = with(sea) {
        val a = shown(by)
        if (a < 0.02f) return@with
        buildings(a) { near, n, w, high, side ->
            val color = if (near) mix(mix(above, below, 0.45f), hex(0x071114), 0.72f) else mix(mix(above, below, 0.45f), mix(above, WHITE, 0.1f), 0.3f)
            val edge = mix(color, hex(0x96C8BE), if (near) 0.3f else 0.16f)
            b.line(0f, -128f, 0f, -80f, 2.4f, color)
            for (i in 0 until 5) {
                b.box(-w * STEPS[i * 2], STEPS[i * 2 + 1], w * STEPS[i * 2], high, color)
                b.box(-w * STEPS[i * 2] - 2, STEPS[i * 2 + 1], w * STEPS[i * 2] + 2, STEPS[i * 2 + 1] + 4, mix(color, edge, 0.5f))
            }
            for (s in SIDES) {
                b.line(s * w * 0.3f, -44f, s * w * 0.3f, high, 1f, fade(edge, 0.6f))
                b.line(s * w * 0.58f, -10f, s * w * 0.58f, high, 1f, fade(edge, 0.6f))
                b.line(s * w * 0.9f, 74f, s * w * 0.9f, high, 1f, fade(edge, 0.6f))
            }
            // o leque de metal no topo, típico desses prédios
            for (j in -3..3) b.line(0f, -12f, sin(j * 0.3f) * w * 0.55f, -12 - cos(j * 0.3f) * 30, 1.2f, fade(edge, 0.7f))
            if (near && chance(n * 13) > 0.45f) gear(side * w * 1.1f, 150f, color, side)
            // o túnel de vidro que liga um prédio ao outro
            if (near && chance(n * 17) > 0.35f) {
                b.box(if (side > 0) w - 4 else -w - 150, 235f, if (side > 0) w + 150 else -w + 4, 265f, color)
                b.box(if (side > 0) w else -w - 146, 239f, if (side > 0) w + 146 else -w, 261f, fade(mix(above, hex(0x78C8BE), 0.3f), 0.5f))
                for (j in 0 until 7) b.ring(side * (w + 10 + j * 22), 250f, 4f, 12f, 2.4f, color)
            }
        }
        for (s in SIDES) {
            val x = (if (s < 0) 34f else wide - 34) + drift(0.16f)
            val color = mix(below, hex(0x3C2C1E), 0.45f)
            b.line(x, top - 10, x, 490f, 9f, fade(color, a))
            b.line(x - 2, top - 10, x - 2, 490f, 1.6f, fade(mix(color, hex(0xDCAA6E), 0.35f), a * 0.7f))
            for (i in 0 until 6) {
                val y = top + wrap(i * 92 - down, 552f) - 30
                b.card(x - 7.5f, y, x + 7.5f, y + 11, 2f, mix(color, hex(0x966E46), 0.3f), a)
            }
        }
    }

    /** A engrenagem anda um dente por batida. */
    private fun gear(x: Float, y: Float, color: Int, side: Float) = b.at(x, y, turn = (floor(now.beat) + smooth(0f, 0.35f, wrap(now.beat, 1f))) * PI / 10 * side) {
        b.ring(0f, 0f, 27f, 27f, 7f, color)
        for (j in 0 until 10) {
            val u = j / 10f * TAU
            b.line(cos(u) * 28, sin(u) * 28, cos(u) * 35, sin(u) * 35, 7f, color)
        }
        for (j in 0 until 3) {
            val u = j / 3f * PI
            b.line(-cos(u) * 25, -sin(u) * 25, cos(u) * 25, sin(u) * 25, 4f, color)
        }
    }

    /** As janelas, os letreiros falhando e o farol, por cima do escuro. */
    fun cityLights(by: Float) = with(sea) {
        val a = shown(by)
        if (a < 0.02f) return@with
        b.flush()
        buildings(a) { near, n, w, _, side ->
            for (j in 0 until 16) {
                val on = chance(n * 31 + j * 7 + if (near) 5 else 0)
                if (on < 0.66f) continue
                val row = j / 2
                val px = (if (j % 2 == 1) 1 else -1) * w * if (row % 2 == 1) 0.44f else 0.74f
                val py = 94f + row * 36
                val v = (if (on > 0.93f && chance((clock * 7).toInt() + j) > 0.6f) 0.2f else 1f) * (if (near) 0.95f else 0.5f) * (0.55f + 0.45f * now.force + 0.25f * now.pulse)
                b.lamp(px, py, if (near) 20f else 12f, AMBER, 0.6f * v)
                if (near) b.card(px - 3, py - 7, px + 3, py + 7, 3f, mix(AMBER, WHITE, 0.25f), v) else b.bar(px - 2, py - 4, px + 2, py + 4, mix(AMBER, WHITE, 0.25f), v)
            }
            if (near && chance(n * 13 + 4) > 0.3f) {
                val word = WORDS[Math.floorMod(n, WORDS.size)]
                val v = (if (chance((clock * 8).toInt() + n) > 0.88f) 0.25f else 1f) * (0.5f + 0.35f * now.pulse + 0.3f * now.force)
                val tone = if (Math.floorMod(n, 3) != 0) AMBER else hex(0x6EE6CD)
                for (j in word.indices) {
                    val dead = if (j == Math.floorMod(n, word.length)) 0.18f else 1f
                    b.lamp(side * w * 0.2f, 104f + j * 17, 18f, tone, 0.42f * v * dead)
                    b.sign(word.substring(j, j + 1), side * w * 0.2f, 108f + j * 17, 12f, mix(tone, WHITE, 0.35f), v * dead)
                }
            }
            if (near && Math.floorMod(n, 3) == 0) {
                val q = clock * 0.35f + n
                for (f in 0..1) b.at(0f, -128f, turn = sin(q + f * PI) * 1.2f + f * PI) { b.fan(260f, 0.13f, hex(0xFFE2AA), 0.4f) }
                b.lamp(0f, -128f, 20f, hex(0xFFE6B4), 0.9f)
            }
            if (near && chance(n * 17) > 0.35f) for (j in 0 until 3) b.lamp(side * (w + 32 + j * 44), 250f, 17f, AMBER, 0.5f * if (Math.floorMod(floor(now.beat).toInt(), 3) == j) 1f else 0.4f)
        }
        // o vapor que escapa dos canos
        for (i in 0 until 14) {
            val right = i % 2 == 1
            val u = wrap(chance(i) + clock * 0.16f, 1f)
            val px = (if (right) wide - 46 else 46f) + drift(0.16f) + (if (right) -1 else 1) * sin(u * 2) * 16 + sin(clock * 2 + i) * 3
            b.ring(px, top + wrap(i / 5 * 184 - down, 552f) - u * 110, 1.4f + u * 3.4f, 1.4f + u * 3.4f, 1f, fade(hex(0xC8E6DC), a * 0.45f * (1 - u)))
        }
        b.signs(letters)
    }

    // ---- Sped Up: um recife em festa ----

    fun reef(a: Float) = with(sea) {
        for (k in 0..1) {
            val z = if (k == 1) 0.8f else 0.42f
            val gap = if (k == 1) 58f else 44f
            val first = floor(down * z * 1.7f / gap).toInt()
            for (i in -2..((500 - top) / gap).toInt() + 1) {
                val n = first + i
                val left = chance(n * 3 + k) > 0.5f
                val tone = chance(n * 5 + k * 9)
                val color = mix(if (this[Air.Phonk] > 0.5f) water.hue(tone) else REEF[(tone * 4.99f).toInt()], above, if (k == 1) 0.06f else 0.45f)
                val size = (if (k == 1) 1.15f else 0.8f) * (0.8f + tone * 0.5f) * (1 + 0.13f * now.pulse + 0.12f * now.burst)
                val d = if (left) 1f else -1f
                val sway = sin(clock * 2 + n) * 3 - roll * d * 14
                b.at((if (left) 18 + chance(n) * 46 else wide - 18 - chance(n) * 46) + drift(z * 0.25f), top + n * gap - down * z * 1.7f, d * size, size, 0f) {
                    b.ghost(a) {
                        when ((chance(n * 9 + k) * 2.99f).toInt()) {
                            0 -> for (j in -2..2) {
                                val px = 24f - abs(j) * 4
                                val py = j * 13 + sway * 0.4f
                                b.go(-14f, j * 3f)
                                b.curve(8f, j * 8f, px, py)
                                b.wire(color, 1f, 6f)
                                b.dot(px, py, 3f, color)
                            }
                            1 -> {
                                b.oval(0f, 0f, 26f, 21f, color)
                                for (j in 0 until 5) {
                                    b.go(-10f + j * 2, -14f + j * 7)
                                    b.curve(6f, -18f + j * 8, 20f, -10f + j * 6)
                                    b.wire(mix(color, WHITE, 0.35f), 0.7f, 1.6f)
                                }
                            }
                            else -> for (j in 0 until 9) {
                                val u = (j / 8f - 0.5f) * 2.2f
                                val px = 28 * cos(u) + sway * 0.3f
                                val py = 28 * sin(u) + sway
                                b.go(-6f, 0f)
                                b.curve(12 * cos(u), 12 * sin(u), px, py)
                                b.wire(color, 1f, 3.4f)
                                b.dot(px, py, 3f, mix(color, WHITE, 0.45f))
                            }
                        }
                    }
                }
            }
        }
        // correm com ele, um pouco à frente
        for (i in 0 until 14) {
            val u = clock * 2.2f + i * 1.3f
            shy(x + way * (52 + i % 5 * 17) + sin(u) * 12 - way * (if (i > 8) 150 else 0), y + (chance(i) - 0.5f) * 150 + cos(u * 0.8f) * 8, 40f)
            water.fish(shyX, shyY, 1.15f + chance(i + 4) * 0.6f, way, water.hue(chance(i + 2)), i * 3f, a)
        }
        // a corrente passa
        for (i in 0 until 9) {
            val q = clock * (1.1f + chance(i) * 0.8f) + chance(i + 5)
            val u = wrap(q, 1f)
            val px = chance(i + q.toInt() * 13) * wide
            val py = lerp(470f, top - 60, u)
            b.go(px, py)
            b.curve(px + 5 - roll * 20, py + 34, px - speed * 0.12f, py + 70)
            b.wire(WHITE, 0.3f * a * sin(u * PI), 1.3f)
        }
    }

    // ---- Nightcore: o mar aceso ----

    private class Sparkle(var x: Float, var y: Float, val size: Float, val pink: Boolean) {
        var age = 0f
    }

    private val sparkles = ArrayList<Sparkle>()
    private val random = Random(3)

    fun step(passed: Float) = with(sea) {
        if (passed <= 0) return@with
        if (pace == Pace.Night && this[Air.Phonk] < 0.5f) for (k in 0..1) if (random.nextFloat() < passed * 34) sparkles += Sparkle(x - face * (18 + random.nextFloat() * 20), y + (random.nextFloat() - 0.5f) * 34 - 8, random.nextFloat(), k == 0)
        for (s in sparkles) {
            s.age += passed
            s.y -= passed * 66
            s.x -= speed * passed * 0.4f + face * passed * 20
        }
        sparkles.removeAll { it.age > 1.1f }
    }

    /** O plâncton vira fogos na batida e deixa rastro atrás dos golfinhos. */
    fun neon(a: Float) = with(sea) {
        b.light {
            for (i in 0 until (64 * wide / 360).toInt()) {
                val z = 0.4f + chance(i) * 0.9f
                val px = wrap(chance(i + 3) * wide + drift(z * 0.4f) + sin(clock + i) * 8, wide)
                val py = top + wrap(chance(i + 70) * 500 - clock * 46 * z - down * z, 500 - top)
                b.lamp(px, py, (5 + 7 * now.pulse) * z, if (i % 3 != 0) CYAN else PINK, 0.75f * a)
                b.spark(px, py, 1.1f * z, WHITE, a)
            }
            // arcos de luz que batem nas paredes, um por batida
            for (j in 0 until 3) {
                val u = (wrap(now.beat, 1f) + j) / 3
                for (s in SIDES) {
                    val from = if (s > 0) -1f else PI - 1
                    b.path()
                    b.arc(x, y + 20, 30 + u * 230, 20 + u * 170, from, from + 2)
                    b.wire(if (s > 0) hex(0x50E1FF) else hex(0xFF5AC8), a * (1 - u) * 0.42f, 2.4f * (1 - u) + 0.5f)
                }
            }
            for (s in sparkles) {
                val v = 1 - s.age / 1.1f
                b.lamp(s.x, s.y, (13 + s.size * 8) * v, if (s.pink) PINK else CYAN, 0.8f * v * a)
                b.spark(s.x, s.y, (2.2f + s.size * 3) * v, WHITE, v * a)
            }
        }
    }

    private companion object {
        val SIDES = floatArrayOf(-1f, 1f)
        val AMBER = hex(0xFFBE60)
        val CYAN = hex(0x5AE1FF)
        val PINK = hex(0xFF6ED2)
        val STEPS = floatArrayOf(0.16f, -86f, 0.36f, -46f, 0.62f, -14f, 0.84f, 24f, 1f, 70f)
        val WORDS = listOf("TEATRO", "HOTEL", "RÁDIO", "BAILE", "CINE", "CAFÉ")
        val REEF = intArrayOf(hex(0xFF7060), hex(0xFFC448), hex(0xFF68BA), hex(0x58E8BE), hex(0x9678FF))
    }
}
