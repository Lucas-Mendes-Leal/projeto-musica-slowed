package com.slowcore.nativo.ui.backdrop.world

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** N7.6: o que está no céu do Mundo da Música: as cores do ar, as estrelas, a lua (que é a capa), as nuvens e quem voa. */
internal class Heaven(private val world: World) {
    private val b = world.brush
    private val now = world.now
    private val shade = Shade()

    fun back() = with(world) {
        shade.of(top, above, up(208f), middle).add(up(388f), low)
        b.box(-60f, top - 60, wide + 60, up(208f), above, middle)
        b.box(-60f, up(208f), wide + 60, up(388f), middle, low)
        b.box(-60f, up(388f), wide + 60, bottom + 60, low)
        val clear = 1 - maxOf(wet, max(this[Air.Water], this[Air.Mall]), max(this[Air.Concert] * 0.6f, this[Air.Radio] * 0.3f))
        if (dark * clear > 0.02f) for (s in stars) {
            val y = top + s.y * (330 - top)
            b.spark(s.x * wide, y, s.size * (1 + 0.5f * now.pulse), WHITE, dark * clear * (0.42f + 0.4f * sin(clock * 1.3f + s.phase)) * (1 - s.y * 0.85f))
        }
        if (deep * clear > 0.02f) galaxy(deep * clear)
        val aurora = dark * clear * smooth(0.5f, 0.95f, now.force) * (1 - this[Air.Tape]) * (1 - this[Air.Phonk]) * (1 - this[Air.Vinyl] * 0.7f) + night * 0.35f * clear
        if (aurora > 0.02f) aurora(min(1f, aurora))
    }

    private fun galaxy(a: Float) = with(world) {
        val x0 = wide / 2
        val y0 = up(130f)
        b.light {
            b.at(x0, y0, turn = -0.5f) {
                b.lamp(0f, 0f, 330f, mix(accent, hex(0x7878FF), 0.5f), 0.34f * a, 0.2f)
                b.lamp(-50f, -4f, 170f, mix(second, hex(0xFFBEF0), 0.5f), 0.3f * a, 0.22f)
                b.lamp(90f, 6f, 130f, hex(0xBEC8FF), 0.24f * a, 0.2f)
            }
            for (i in 0 until 80) {
                val u = chance(i) * 2 - 1
                val v = (chance(i + 500) + chance(i + 900) - 1) * 46
                val y = y0 - u * 120 + v * 0.88f
                if (y < 330) b.spark(x0 + u * 220 + v * 0.48f, y, 0.4f + chance(i + 70) * 0.9f, WHITE, a * (0.35f + 0.45f * abs(sin(clock * 0.6f + i))))
            }
        }
    }

    private fun aurora(a: Float) = with(world) {
        b.light {
            for (k in 0..1) {
                val color = if (k == 1) second else accent
                b.drape()
                var x = -10f
                while (x < wide + 20) {
                    val y = up(150f + k * 34) + sin(x * 0.018f + clock * 0.32f + k * 2) * 30 + sin(x * 0.043f - clock * 0.21f) * 12
                    val h = (95 + 30 * sin(x * 0.06f + clock * 0.5f + k)) * (1 + 0.35f * now.pulse)
                    b.pleat(x, y - h, y, y + 24, fade(color, a * (0.2f + 0.14f * sin(x * 0.09f + clock * 0.8f + k * 3))))
                    x += 7
                }
            }
        }
    }

    /** A baleia do Super Slowed: uma constelação que nada devagar por trás da lua. */
    fun whale(a: Float) = with(world) {
        val t = clock * 0.55f
        val u = wrap(clock / 54 + 0.32f, 1f)
        val fin = sin(t * 1.3f) * 13
        val color = mix(accent, hex(0xC8D7FF), 0.6f)
        b.at(lerp(-150f, wide + 150, u), up(104f) + sin(t * 0.5f) * 12, 0.86f, -0.06f) {
            b.go(92f, 2f)
            b.curve(78f, -30f, 26f, -31f)
            b.curve(-30f, -28f, -78f, -4 + fin * 0.5f)
            b.curve(-98f, -10 + fin, -118f, -20 + fin * 1.5f)
            b.curve(-108f, -2 + fin, -116f, 14 + fin * 1.4f)
            b.curve(-94f, 6 + fin, -76f, 6 + fin * 0.5f)
            b.curve(-20f, 30f, 34f, 27f)
            b.curve(80f, 24f, 92f, 2f)
            b.fill(shade.of(-32f, fade(color, 0.36f * a), 30f, fade(color, 0.05f * a)))
            b.wire(color, 0.55f * a, 1f)
            for (i in 0 until 5) {
                b.go(80f - i * 2, 8f + i * 3)
                b.curve(40f, 14 + i * 3.4f, 4f + i * 6, 10f + i * 3)
                b.wire(WHITE, 0.18f * a, 0.8f)
            }
            b.go(30f, 18f)
            b.curve(16f, 40 + fin * 0.6f, -10f, 46 + fin)
            b.curve(2f, 28f, 10f, 17f)
            b.fill(color, 0.34f * a)
            fun star(x: Float, y: Float, r: Float) {
                b.spark(x, y, r * 1.2f, WHITE, a)
                b.lamp(x, y, 8f, color, a * (0.6f + 0.4f * now.pulse))
            }
            star(92f, 2f, 1.6f)
            star(62f, -24f, 1.3f)
            star(26f, -31f, 1.7f)
            star(-24f, -22f, 1.2f)
            star(-78f, -3 + fin * 0.5f, 1.6f)
            star(-118f, -20 + fin * 1.5f, 1.9f)
            star(-116f, 14 + fin * 1.4f, 1.9f)
            star(-24f, 20f, 1.2f)
            star(34f, 27f, 1.5f)
            star(-10f, 46 + fin, 1.6f)
            star(68f, -3f, 1.8f)
        }
    }

    // ---- a lua, que é a capa ----

    /** O que fica atrás dela. A capa mesmo é da tela; sem ela, quem chama a desenha depois. */
    fun moon(places: Places) = with(world) {
        val burst = now.burst * (1 - this[Air.Mall] * 0.6f) * (1 - this[Air.Water] * 0.4f)
        b.light {
            if (burst > 0.03f) rays(burst)
            b.lamp(moonX, moonY, (190 + 26 * now.kick + 60 * now.burst) * moonSize, halo, (0.42f + 0.2f * now.pulse + 0.25f * now.burst) * (1 - 0.5f * this[Air.Radio]))
        }
        b.at(moonX, moonY, moonSize) {
            if (deep > 0.02f) giant(deep)
            if (this[Air.Round] > 0.02f) ring(this[Air.Round], front = false)
            if (this[Air.Bass] > 0.02f) places.speaker(this[Air.Bass])
            if (this[Air.Vinyl] > 0.02f) places.record(this[Air.Vinyl])
            if (this[Air.Tape] > 0.02f) places.sunset(this[Air.Tape])
            b.ring(0f, 0f, 62f, 62f, 1.8f + now.pulse, fade(mix(halo, WHITE, 0.4f), 0.75f))
        }
    }

    /** O que passa na frente da capa ou em volta dela. */
    fun overMoon(places: Places) = with(world) {
        b.at(moonX, moonY, moonSize) {
            if (this[Air.Round] > 0.02f) ring(this[Air.Round], front = true)
            if (this[Air.Vinyl] > 0.02f) places.arm(this[Air.Vinyl])
        }
    }

    /** No ápice, a lua explode em raios. */
    private fun rays(a: Float) = with(world) {
        for (i in 0 until 16) {
            val q = i / 16f * TAU + clock * 0.12f + chance(i) * 0.25f
            val far = (230 + 190 * chance(i + 3) + 40 * now.pulse) * moonSize
            val w = 0.05f + 0.05f * chance(i + 8)
            val color = fade(mix(halo, if (i % 2 == 1) accent else WHITE, 0.5f), 0.19f * a * (0.5f + chance(i + 5)))
            b.beam(moonX, moonY, moonX + cos(q - w) * far, moonY + sin(q - w) * far, moonX + cos(q + w) * far, moonY + sin(q + w) * far, color)
        }
    }

    /** No Super Slowed há outra lua, enorme e pálida, atrás da capa. */
    private fun giant(a: Float) = with(world) {
        val pale = mix(halo, WHITE, 0.5f)
        b.ellipse(0f, 0f, 142f, 142f, fade(halo, 0.24f * a))
        b.lamp(-44f, -48f, 96f, pale, 0.3f * a)
        for (i in 0 until 9) {
            val t = i * 2.4f
            val r = 84 + chance(i + 3) * 42
            val s = 7 + chance(i + 8) * 13
            b.oval(cos(t) * r, sin(t) * r, s, s * 0.82f, dim(halo, 0.35f), 0.16f * a, t)
        }
        b.ring(0f, 0f, 142f, 142f, 1.2f, fade(pale, 0.5f * a))
    }

    /** 8D Audio: a capa ganha anéis e três luas. */
    private fun ring(a: Float, front: Boolean) = with(world) {
        val color = mix(second, WHITE, 0.35f)
        b.at(0f, 0f, turn = -0.3f) {
            for (i in 0..2) {
                b.path()
                val r = RINGS[i * 3]
                b.arc(0f, 0f, r, r * 0.23f, if (front) 0f else PI, if (front) PI else TAU)
                b.wire(color, a * RINGS[i * 3 + 2], RINGS[i * 3 + 1])
            }
            for (i in 0..2) {
                val t = clock * (0.5f + 0.17f * i) + i * 2.2f
                if (sin(t) > 0 != front) continue
                val r = 98f + i * 20
                b.dot(cos(t) * r, sin(t) * r * 0.23f, 5f - i, mix(accent, WHITE, 0.35f + 0.2f * i), a)
            }
        }
    }

    // ---- as nuvens ----

    fun clouds() = with(world) {
        val a0 = (1 - this[Air.Water]) * (1 - this[Air.Mall]) * (1 - this[Air.Concert] * 0.7f) * (1 - this[Air.Phonk] * 0.6f)
        val color = mix(mix(low, WHITE, 0.45f), hex(0x3C4252), max(this[Air.Rain] * 0.55f, this[Air.Storm] * 0.85f))
        val span = wide + 260
        if (a0 > 0.02f) for (k in clouds) {
            val x = wrap(k.x * span - drift * (0.6f + k.phase) - from * 0.06f, span) - 130
            val a = (0.25f + k.phase * 0.5f) * lerp(0.46f, 0.2f, dark) * a0
            val y = up(k.y)
            for (i in 0..3) b.lamp(x + PUFFS[i * 3] * k.size, y + PUFFS[i * 3 + 1] * k.size, PUFFS[i * 3 + 2] * k.size * 1.5f, color, a, 0.34f)
        }
        val heavy = max(this[Air.Rain] * 0.8f, this[Air.Storm])
        if (heavy > 0.02f) {
            val gray = mix(if (this[Air.Storm] > this[Air.Rain]) hex(0x141924) else hex(0x566678), World.FLASH, bolt * 0.6f)
            val n = (13 * wide / 360).toInt()
            for (i in 0 until n) {
                val x = wrap(i * 47 - drift * (1.4f + chance(i)) * 1.4f, wide + 240) - 120
                b.lamp(x, top + 24 + chance(i + 4) * 52, 78 + chance(i + 9) * 52, gray, heavy * 0.78f, 0.42f)
            }
        }
    }

    // ---- quem voa ----

    private fun bird(x: Float, y: Float, size: Float, flap: Float, a: Float) {
        if (a < 0.02f) return
        val w = sin(flap) * 3.4f * size
        b.go(x - 6 * size, y - w)
        b.curve(x - 2.4f * size, y - w * 0.5f - 1.6f * size, x, y)
        b.curve(x + 2.4f * size, y - w * 0.5f - 1.6f * size, x + 6 * size, y - w)
        b.wire(world.ink, a, 1.3f)
    }

    fun flying() = with(world) {
        val quiet = (1 - this[Air.Water]) * (1 - this[Air.Mall]) * (1 - this[Air.Storm]) * (1 - this[Air.Concert]) * (1 - this[Air.Phonk])
        val day = (1 - dark) * quiet
        if (day > 0.05f) for (i in 0 until 5 + (sped * 6).toInt()) {
            val v = 14 + chance(i) * 8 + sped * 70
            bird(wrap(i * 17 + chance(i) * 30 + clock * v, wide + 120) - 60, up(96 + chance(i + 5) * 34 + i % 3 * 9) + sin(clock + i) * 4, 0.62f + chance(i + 2) * 0.3f, clock * (7 + sped * 7) + i, 0.62f * day)
        }
        // no ápice, um bando sai das árvores
        val t = now.since
        if (t < 4.5f && quiet > 0.05f) for (i in 0 until 16) {
            val a = -0.35f - chance(i + now.drop * 31) * 2.4f
            val v = 52 + chance(i + 7) * 70
            val x = hero + 40 + (chance(i + 3) - 0.5f) * 220 + cos(a) * v * t
            bird(x, 342 - abs(sin(a)) * v * t * 1.15f - 10 * t, 0.75f + chance(i) * 0.4f, clock * 15 + i, quiet * smooth(0f, 0.12f, t) * (1 - smooth(2.6f, 4.4f, t)) * 0.9f)
        }
        // no Nightcore, uma estrela cai a cada pancada forte
        val falling = night * (1 - this[Air.Water]) * (1 - this[Air.Mall])
        if (falling > 0.05f) b.light {
            for (k in 0..3) {
                if (now.strengthOf(k) < 0.42f) continue
                val u = now.ageOf(k) / rate / 0.85f
                if (u < 0 || u >= 1) continue
                val h = now.hit - k
                val x = 70 + chance(h) * (wide - 30) - 215 * u
                val y = up(10 + chance(h + 9) * 110) + 104 * u
                val color = if (h % 2 == 0) hex(0x78E6FF) else hex(0xFF82D2)
                b.line(x, y, x + 26, y - 13, 2.4f, fade(WHITE, 0.95f * (1 - u) * falling), fade(color, 0.6f * (1 - u) * falling))
                b.line(x + 26, y - 13, x + 86, y - 42, 2f, fade(color, 0.6f * (1 - u) * falling), color and 0xFFFFFF)
                b.lamp(x, y, 10f, WHITE, 0.8f * (1 - u) * falling)
            }
        }
    }

    private companion object {
        /** O raio, a largura e a opacidade de cada anel. */
        val RINGS = floatArrayOf(88f, 7f, 0.5f, 99f, 3f, 0.35f, 107f, 5f, 0.42f)
        val PUFFS = floatArrayOf(-34f, 4f, 26f, -10f, -5f, 34f, 20f, 1f, 30f, 46f, 6f, 20f)
    }
}
