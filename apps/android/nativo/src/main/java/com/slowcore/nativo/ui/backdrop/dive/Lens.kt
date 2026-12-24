package com.slowcore.nativo.ui.backdrop.dive

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.Shade
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.World.Companion.BLACK
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/** N7.7: por onde se olha o mar: a poeira do vinil, os defeitos da fita, a escotilha do rádio e o aquário do quarto. */
internal class Lens(private val sea: Sea) {
    private val b = sea.brush
    private val now = sea.now
    private val shade = Shade()

    fun draw() = with(sea) {
        if (this[Air.Vinyl] > 0.02f) {
            val f = (clock * 10).toInt()
            for (i in 0 until 10) b.spark(chance(f * 3 + i) * wide, lerp(top, 480f, chance(f * 7 + i * 3)), 0.5f + chance(f + i) * 0.8f, hex(0xFFECCE), 0.32f * this[Air.Vinyl])
        }
        if (this[Air.Tape] > 0.02f) tape(this[Air.Tape])
        if (this[Air.Radio] > 0.02f) porthole(this[Air.Radio])
        if (this[Air.Room] > 0.02f) aquarium(this[Air.Room])
    }

    private fun tape(a: Float) = with(sea) {
        val q = (clock * 13).toInt()
        val big = chance(q shr 2) > 0.86f || now.burst > 0.6f && chance(q) > 0.5f
        // faixas fora do lugar: um lado rosa, o outro azul
        for (i in 0 until if (big) 9 else 3) {
            val y0 = lerp(top, 460f, chance(q * 5 + i))
            val high = if (big) 4 + chance(q + i * 3) * 14 else 1.5f + chance(q + i) * 4
            val dx = (chance(q * 2 + i) - 0.5f) * wide * 0.6f
            b.box(dx, y0, middle + dx, y0 + high, fade(hex(0xFF5AC8), (if (big) 0.2f else 0.12f) * a))
            b.box(middle + dx, y0 + high * 0.4f, wide + dx, y0 + high * 1.4f, fade(hex(0x5AE1FF), (if (big) 0.2f else 0.12f) * a))
        }
        val y0 = top + wrap(clock * 46, 600f) - 60
        b.box(0f, y0, wide, y0 + 23, WHITE and 0xFFFFFF, fade(WHITE, 0.09f * a))
        b.box(0f, y0 + 23, wide, y0 + 46, fade(WHITE, 0.09f * a), WHITE and 0xFFFFFF)
        var line = top
        while (line < 486) {
            b.box(0f, line, wide, line + 1, fade(BLACK, 0.1f * a))
            line += 3
        }
        for (i in 0 until 9) {
            val px = chance(q * 3 + i) * wide
            val py = y0 + 16 + chance(q + i * 7) * 16
            b.box(px, py, px + 8 + chance(i + q) * 26, py + 1, fade(WHITE, 0.5f * a * chance(q + i)))
        }
    }

    private fun porthole(a: Float) = with(sea) {
        val f = (clock * 15).toInt()
        b.box(0f, top, wide, 490f, fade(if (chance(f) > 0.5f) WHITE else BLACK, a * 0.05f * chance(f * 3)))
        for (i in 0..1) if (chance(f * 5 + i) > 0.45f) (chance((f shr 2) * 9 + i) * wide).let { b.line(it, top, it + 1, 480f, 0.7f, fade(WHITE, a * 0.2f)) }
        val cx = middle
        val cy = up(262f)
        val r = lerp(330f, if (landscape) 250f else min(196f, (404 - top) * 0.46f), a)
        b.vignette(cx, cy, r + 4, r + 5, fade(hex(0x18120C), a))
        shade.of(cy - r, fade(hex(0xD6B274), a), cy - r * 0.1f, fade(hex(0x80623A), a)).add(cy + r, fade(hex(0x463420), a))
        b.begin()
        for (i in 0..60) {
            val c = cos(i * TAU / 60)
            val s = sin(i * TAU / 60)
            val tone = shade.at(cy + s * r)
            b.row(cx + c * (r + 15), cy + s * (r + 15), cx + c * (r - 9), cy + s * (r - 9), tone, tone)
        }
        b.path()
        b.arc(cx, cy, r - 9, r - 9, 0f, TAU)
        b.wire(hex(0xFAE0AA), a * 0.8f, 1.4f)
        b.path()
        b.arc(cx, cy, r + 15, r + 15, 0f, TAU)
        b.wire(hex(0x281C10), a, 1.6f)
        for (i in 0 until 18) {
            val u = i / 18f * TAU + 0.17f - roll * 0.5f
            b.dot(cx + cos(u) * (r + 3), cy + sin(u) * (r + 3), 4.6f, hex(0x5C4428), a)
            b.dot(cx + cos(u) * (r + 3) - 1, cy + sin(u) * (r + 3) - 1.2f, 3f, hex(0xE6C488), a)
        }
        b.path()
        b.arc(cx, cy, r - 32, r - 32, -2.6f, -1.75f)
        b.wire(WHITE, 0.16f * a, 9f)
    }

    /** O mar inteiro cabe num aquário, e o gato do vizinho acompanha tudo. */
    private fun aquarium(a: Float) = with(sea) {
        val high = up(56f)
        val low = 428 + (1 - a) * 80
        val left = 20 - (1 - a) * 60
        val right = wide - left
        val wall = mix(hex(0x221828), second, 0.08f)
        val dark = fade(wall, a)
        // o quarto escuro em volta do vidro
        b.box(-20f, top - 30, wide + 20, high, dark)
        b.box(-20f, low, wide + 20, 620f, dark)
        b.box(-20f, high, left, low, dark)
        b.box(right, high, wide + 20, low, dark)
        for (i in 0..3) {
            val x0 = if (i % 3 == 0) left else right
            val y0 = if (i < 2) high else low
            val cx = if (i % 3 == 0) left + ROUND else right - ROUND
            val cy = if (i < 2) high + ROUND else low - ROUND
            b.go(x0, y0)
            b.arc(cx, cy, ROUND, ROUND, PI + i * PI / 2, PI * 1.5f + i * PI / 2)
            b.fill(wall, a)
        }
        val shine = a * (0.4f + 0.3f * now.pulse)
        for (s in 0..1) b.lamp(s * wide, up(240f), 90f, above, shine * 0.5f, 2.4f)
        b.lamp(middle, low + 20, 240f, above, shine * 0.8f, 0.3f)
        // a água balança com o celular
        val slope = tan(roll * 0.5f) * 0.5f
        fun level(px: Float) = high + 20 - (px - middle) * slope + sin(px * 0.05f + clock * 2) * 2
        val air = fade(mix(wall, above, 0.2f), a * 0.9f)
        for (k in 0..1) {
            b.begin()
            var px = left
            while (true) {
                if (k == 0) b.row(px, high, px, level(px), air, air) else b.row(px, level(px) - 0.9f, px, level(px) + 0.9f, fade(mix(above, WHITE, 0.7f), a * 0.9f), fade(mix(above, WHITE, 0.7f), a * 0.9f))
                if (px >= right) break
                px = min(right, px + 8)
            }
        }
        b.path()
        b.arc(right - ROUND, high + ROUND, ROUND, ROUND, -PI / 2, 0f)
        b.arc(right - ROUND, low - ROUND, ROUND, ROUND, 0f, PI / 2)
        b.arc(left + ROUND, low - ROUND, ROUND, ROUND, PI / 2, PI)
        b.arc(left + ROUND, high + ROUND, ROUND, ROUND, PI, PI * 1.5f)
        b.to(right - ROUND, high)
        b.wire(mix(above, WHITE, 0.55f), a * 0.75f, 2.4f)
        val glass = fade(WHITE, 0.09f * a)
        b.patch(48f, high + 14, 82f, high + 14, 30f, low - 20, 50f, low - 20, glass, glass, glass, glass)
        b.patch(92f, high + 14, 101f, high + 14, 58f, low - 20, 66f, low - 20, glass, glass, glass, glass)
        for (i in 0 until ((right - left - 16) / 9.6f).toInt()) b.oval(left + 12 + i * 9.6f, low - 6 - chance(i) * 5, 7f, 5f, mix(PEBBLES[i % 3], below, 0.35f), a)
        cat(a, wide * 0.7f, low + 8)
    }

    private fun cat(a: Float, gx: Float, gy: Float) = with(sea) {
        val look = ((x - middle) / (wide * 0.42f)).coerceIn(-1f, 1f)
        val fur = hex(0x0D0A12)
        val rim = mix(above, WHITE, 0.4f)
        val paw = smooth(0.5f, 1f, now.kick)
        b.lamp(gx, gy - 40, 80f, above, 0.35f * a)
        b.at(gx, gy, 0.95f) {
            b.ghost(a) {
                val t = sin(clock * 1.4f) * 12 + now.pulse * 10
                b.go(28f, 2f)
                b.bend(62f, 4f, 70f, -30 + t * 0.4f, 56f, -46 + t)
                b.wire(fur, 1f, 9f)
                b.dot(56f, -46 + t, 4.4f, fur)
                b.go(-32f, 60f)
                b.bend(-36f, -12f, -18f, -30f, 0f, -30f)
                b.bend(18f, -30f, 36f, -12f, 34f, 60f)
                b.fill(shade.of(12f, fur, 52f, fade(fur, 0f)))
                b.at(look * 9, -44 - shake * 4, turn = look * 0.16f) {
                    b.oval(0f, 0f, 23f, 19f, fur)
                    val ear = -29 - now.pulse * 2
                    for (s in SIDES) {
                        b.go(s * 21, -5f)
                        b.to(s * 19, ear)
                        b.to(s * 5, -16f)
                        b.fill(fur)
                    }
                    b.go(-21f, -6f)
                    b.to(-19f, ear)
                    b.to(-7f, -17f)
                    b.curve(0f, -20f, 7f, -17f)
                    b.to(19f, ear)
                    b.to(21f, -6f)
                    b.wire(rim, 0.75f, 1.4f)
                }
                if (paw > 0.02f) {
                    b.go(-18f, -6f)
                    b.curve(-34f, -20f, -38 - look * 6, -44 - paw * 16)
                    b.wire(fur, 1f, 10f)
                    b.dot(-38 - look * 6, -44 - paw * 16, 5.4f, fur)
                }
            }
        }
    }

    private companion object {
        const val ROUND = 16f
        val SIDES = floatArrayOf(-1f, 1f)
        val PEBBLES = intArrayOf(hex(0xE678AA), hex(0x6EC8DC), hex(0xFAD278))
    }
}
