package com.slowcore.nativo.ui.backdrop.world

import com.slowcore.nativo.ui.backdrop.StoryBackdrop.Companion.BG
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** N7.6: o que passa na frente de tudo no Mundo da Música: chuva, folhas, confete, o mar, e a lente por onde se olha. */
internal class Weather(private val world: World, private val traveller: Traveller) {
    private val b = world.brush
    private val now = world.now
    private val shade = Shade()

    fun draw() = with(world) {
        if (wet > 0.02f) rain()
        fall(this[Air.Vinyl], 20, AUTUMN, 3.4f, 16f, 15f)
        fall(this[Air.Storm] * 0.9f, 26, stormLeaves(), 3.4f, 310f, 60f)
        fall(night * (1 - this[Air.Water]), 24, petals, 3.2f, 120f, 26f)
        if (this[Air.Concert] > 0.05f && now.since < 7) party(this[Air.Concert])
        if (this[Air.Water] > 0.02f) sea(this[Air.Water])
        val gale = sped * 0.8f + night
        if (gale > 0.05f) for (i in 0 until 10) {
            val x = wrap(i * 97 - clock * (340 + i * 46), wide + 190) - 95
            val y = 246f + i * 53 % 140
            b.streak(x, y, x + 84, y - 2, 1.2f, fade(WHITE, 0.34f * gale))
        }
        val paper = slowed * (1 - this[Air.Water]) * (1 - this[Air.Mall])
        if (paper > 0.03f) lanterns(paper)
        if (fog > 0.15f && deep < 0.5f) for (i in 0 until 4)
            b.lamp(wrap(i * 190 - clock * (7 + i * 3) - from * 0.7f, wide + 400) - 200, 372f + i % 3 * 14, 198f, mix(low, hex(0xD2D7EB), 0.45f), 0.32f * fog * (1 - this[Air.Phonk] * 0.5f), 0.13f)
        val fly = dark * (1 - wet) * (1 - this[Air.Water]) * (1 - this[Air.Mall]) * (1 - this[Air.Concert]) * (1 - this[Air.Phonk])
        if (fly > 0.05f) b.light {
            val span = wide * 1.4f
            for (f in flies) {
                val x = wrap(f.x * span - from * 0.9f + sin(clock * 0.6f + f.phase) * 14, span) - 30
                val y = land(x) - 4 + f.y * 70 - (if (f.y > 0.5f) 54 else 0) + sin(clock * 0.9f + f.phase) * 6
                val a = fly * max(0f, sin(clock * 1.7f + f.phase * 3)) * (0.55f + 0.6f * now.pulse)
                if (a > 0.03f) {
                    b.lamp(x, y, 7 * f.size + 3, hex(0xFFE28C), a)
                    b.spark(x, y, f.size, hex(0xFFF0B4), a)
                }
            }
        }
    }

    // ---- a chuva, que para no guarda-chuva e espirra onde cai ----

    private fun rain() = with(world) {
        val storm = this[Air.Storm] > this[Air.Rain]
        val slant = if (storm) 150f else 26f
        val open = this[Air.Rain] > 0.4f && !storm && traveller.walking
        val ux = hero + 10
        val uy = traveller.y - 73
        val n = ((if (storm) 92 else 58) * wide / 360).toInt()
        val long = if (storm) 30f else 20f
        for (i in 0 until n) {
            val q = clock / (0.5f + chance(i) * 0.22f) + chance(i + 40)
            val turn = floor(q).toInt()
            val u = q - turn
            val x1 = chance(i * 7 + turn * 131) * (wide + 80) - 40
            val near = i % 4 == 0
            var y1 = if (near) 404 + chance(i + turn) * 26 else land(x1)
            var high = 5f
            if (open && !near && abs(x1 - ux) < 28) {
                val cloth = uy + 22 - sqrt(1 - ((x1 - ux) / 28) * ((x1 - ux) / 28)) * 20
                if (cloth < y1) {
                    y1 = cloth
                    high = 7f
                }
            }
            if (u < 0.84f) {
                val y = lerp(top - 40, y1, u / 0.84f)
                val x = x1 + (y1 - y) * slant / 430
                b.line(x, y, x + long * slant / 430, y - long, if (near) 1.5f else 1f, fade(RAIN, wet * if (near) 0.55f else 0.34f))
            } else {
                val v = (u - 0.84f) / 0.16f
                val h = sin(v * PI) * high
                for (s in Places.SIDES) b.line(x1 + s * v * 5, y1 - h, x1 + s * (v * 5 + 1.6f), y1 - h + 1, 1f, fade(RAIN, wet * (1 - v) * 0.8f))
                if (near && lake < 0.5f) b.ring(x1, y1, 2 + v * 9, (2 + v * 9) * 0.26f, 1f, fade(RAIN, wet * (1 - v) * 0.45f))
            }
        }
        if (lake > 0.3f && !storm) for (i in 0 until 12) {
            val q = clock * 0.9f + chance(i)
            val turn = floor(q).toInt()
            val v = q - turn
            b.ring(chance(i + turn * 17) * wide, World.WATER + 8 + chance(i * 3 + turn) * 60, 2 + v * 13, (2 + v * 13) * 0.22f, 1f, fade(WHITE, 0.32f * (1 - v) * wet * lake))
        }
    }

    // ---- folhas e pétalas: o mesmo voo, com outra matéria ----

    private val petals = intArrayOf(hex(0xFFAAD7), hex(0xFFCDE8), mix(world.accent, WHITE, 0.4f))
    private val torn = IntArray(2)
    private fun stormLeaves() = torn.also {
        it[0] = mix(world.ink, WHITE, 0.2f)
        it[1] = mix(world.ink, WHITE, 0.1f)
    }

    private fun fall(a: Float, n: Int, colors: IntArray, size: Float, vx: Float, vy: Float) {
        if (a < 0.02f) return
        with(world) {
            for (i in 0 until (n * wide / 360).toInt()) {
                val s = 0.6f + chance(i) * 0.7f
                val x = wrap(chance(i + 20) * wide * 1.4f - clock * vx * s - from * 0.6f, wide + 60) - 30
                val y = up(wrap(chance(i + 60) * 420 + clock * vy * s, 420f)) - 14 + sin(clock * 2 + i) * 7
                if (y > 408) continue
                b.oval(x, y, size * s, size * s * 0.5f * abs(sin(clock * 3 * s + i)) + 0.5f, colors[i % colors.size], a * smooth(408f, 380f, y), clock * 2 * s + i)
            }
        }
    }

    /** Show ao Vivo: no ápice, confete e fogos. */
    private fun party(a: Float) = with(world) {
        val t = now.since / rate
        for (i in 0 until 70) {
            val s = chance(i + now.drop * 77)
            val x = wide / 2 + (chance(i + 5) - 0.5f) * wide * 1.2f + sin(t * 2 + i) * 10
            val y = top - 20 - chance(i + 9) * 130 + t * (62 + s * 44)
            if (y < top - 5 || y > 402) continue
            val flat = abs(cos(t * 6 + i))
            val color = if (i % 4 == 0) accent else if (i % 4 == 1) second else if (i % 4 == 2) hex(0xFFDC78) else WHITE
            b.at(x, y, turn = t * 3 + i) { b.line(-2.4f, 0f, 2.4f, 0f, 2.8f * flat + 0.4f, fade(color, a * smooth(7f, 5f, now.since))) }
        }
        b.light {
            for (k in 0..3) {
                val v = (t - k * 0.32f) / 1.5f
                if (v <= 0 || v >= 1) continue
                val fx = wide * FIRES[k * 2]
                val fy = up(FIRES[k * 2 + 1])
                val color = if (k == 0) accent else if (k == 1) hex(0xFFDC78) else if (k == 2) second else WHITE
                for (i in 0 until 26) {
                    val q = i / 26f * TAU
                    val r = 66 * (1 - (1 - v) * (1 - v) * (1 - v)) * (0.75f + 0.25f * chance(i + k))
                    val x = fx + cos(q) * r
                    val y = fy + sin(q) * r + v * v * 26
                    b.line(x, y, x - cos(q) * 9 * (1 - v), y - sin(q) * 9 * (1 - v), 1.6f, fade(color, (1 - v) * a))
                }
                b.lamp(fx, fy, 90 * (1 - v), color, 0.6f * (1 - v) * a)
            }
        }
    }

    /** Slowed: lanternas de papel sobem devagar, e mais delas nas partes fortes. */
    private fun lanterns(a: Float) = with(world) {
        for (i in 0 until 11) {
            val u = wrap(chance(i) + clock * 0.021f * (0.7f + chance(i + 3) * 0.6f), 1f)
            val shown = a * smooth(0f, 0.12f, u) * smooth(1f, 0.8f, u) * smooth(i / 11f - 0.25f, i / 11f + 0.1f, 0.35f + now.force * 0.8f)
            if (shown < 0.03f) continue
            val s = (0.6f + chance(i + 8) * 0.7f) * (1 - 0.35f * u)
            b.at(wrap(chance(i + 30) * wide * 1.3f - from * 0.3f + sin(clock * 0.4f + i) * 9, wide + 40) - 20, lerp(398f, up(70f), u), s) {
                b.lamp(0f, 0f, 22f, hex(0xFFAA5A), shown * 0.8f)
                b.go(-3.4f, 5f)
                b.curve(-6f, -4f, -3.4f, -6f)
                b.to(3.4f, -6f)
                b.curve(6f, -4f, 3.4f, 5f)
                b.fill(hex(0xFFCE84), shown)
                b.bar(-2f, 3.4f, 2f, 5f, hex(0xFF783C), shown)
            }
        }
    }

    // ---- Debaixo d'água: a superfície lá em cima, os raios de sol, as águas-vivas e as bolhas ----

    private fun sea(a: Float) = with(world) {
        val sun = hex(0x96E6FF)
        b.light {
            for (i in 0 until (6 * wide / 360).toInt()) {
                val x = -20 + i * 74 + sin(clock * 0.3f + i) * 18
                val w = 15 + chance(i) * 20
                val tone = fade(sun, 0.26f * a * (0.65f + 0.35f * sin(clock * 0.7f + i * 2) + 0.3f * now.pulse))
                val none = sun and 0xFFFFFF
                // o meio do raio brilha e as beiradas somem
                b.patch(x, top - 10, x + w / 2, top - 10, x - 90, 400f, x + w * 1.3f - 80, 400f, none, tone, none, none)
                b.patch(x + w / 2, top - 10, x + w, top - 10, x + w * 1.3f - 80, 400f, x + w * 2.6f - 70, 400f, tone, none, none, none)
            }
            for (r in 0..2) {
                b.begin()
                val tone = fade(hex(0xC8F5FF), a * (0.5f - 0.13f * r))
                var x = -10f
                while (x <= wide + 10) {
                    val y = top + 20 + r * 9 + sin(x * 0.035f + clock * 1.1f + r * 2) * 4 + sin(x * 0.08f - clock * 0.8f) * 2.4f
                    val w = 1.1f - r * 0.25f
                    b.row(x, y - w, x, y + w, tone, tone)
                    x += 8
                }
            }
        }
        shoal(a, front = false)
        shoal(a, front = true)
        for (i in 0..2) jelly(i, a)
        for (i in 0 until 22) {
            val near = i < 8
            val u = wrap(chance(i) + clock * (0.1f + 0.06f * chance(i + 3)), 1f)
            val x = if (near) hero + 6 + sin(clock * 2 + i) * 4 + u * 14 else chance(i + 50) * wide + sin(clock * 1.3f + i) * 7
            val y = if (near) traveller.y - 44 - u * 190 else lerp(404f, top + 30, u)
            val r = (if (near) 1.4f else 1.6f) + chance(i + 9) * 2.4f * u
            b.ring(x, y, r, r, 1f, fade(hex(0xD7F5FF), a * 0.65f * (1 - u * 0.6f)))
        }
    }

    /** O cardume dá a volta na lua e se espalha a cada pancada; [front] = a parte que passa na frente dela. */
    fun shoal(a: Float, front: Boolean) = with(world) {
        for (i in 0 until 30) {
            val q = clock * 0.42f - i * 0.05f - chance(i) * 0.55f
            val z = sin(q)
            if (z >= -0.1f != front) continue
            val r = (96 + chance(i + 7) * 32 + 24 * now.kick * chance(i + 2) + 34 * now.burst * chance(i + 9)) * moonSize
            val x = moonX + cos(q) * r * 1.22f
            val y = moonY + 22 * moonSize + z * r * 0.62f
            if (!front && hypot(x - moonX, y - moonY) < moonR + 3) continue
            val s = 0.75f + 0.3f * z + chance(i + 3) * 0.25f
            val color = fade(mix(mix(hex(0xC8F0FF), accent, 0.45f), hex(0x0A466E), if (front) 0.05f else 0.45f), a)
            b.at(x, y, s, atan2(cos(q) * 0.5f, -z)) {
                b.ellipse(0f, 0f, 6f, 2.3f, color)
                val flap = sin(clock * 12 + i)
                b.go(-5f, 0f)
                b.to(-9f, -2.8f + flap)
                b.to(-9f, 2.8f + flap)
                b.fill(color, a)
                b.dot(3.4f, -0.5f, 0.7f, Traveller.DARK, a)
            }
        }
    }

    private fun jelly(i: Int, a: Float) = with(world) {
        val u = wrap(chance(i + 4) + clock * 0.013f, 1f)
        val k = a * smooth(0f, 0.12f, u) * smooth(1f, 0.85f, u)
        if (k < 0.02f) return@with
        val squeeze = 1 - 0.24f * now.pulse
        val s = 0.8f + chance(i) * 0.5f
        val color = mix(if (i == 0) hex(0xFF96D7) else if (i == 1) accent else second, WHITE, 0.25f)
        b.at(wide * JELLIES[i] + sin(clock * 0.4f + i) * 9, lerp(410f, up(60f), u), s) {
            b.lamp(0f, 0f, 34f, color, 0.4f * k * (1 + now.pulse))
            b.go(-11 * squeeze, 3f)
            b.bend(-11 * squeeze, -13 / squeeze, 11 * squeeze, -13 / squeeze, 11 * squeeze, 3f)
            b.curve(5f, 0f, 0f, 3f)
            b.curve(-5f, 0f, -11 * squeeze, 3f)
            b.fill(color, 0.62f * k)
            for (j in -2..2) {
                b.go(j * 3.6f * squeeze, 3f)
                b.bend(j * 3.6f + 3 * sin(clock * 2 + j), 11f, j * 3f - 3 * sin(clock * 2 + j), 18f, j * 3f + 2 * sin(clock * 1.6f + j), 26f)
                b.wire(color, 0.5f * k, 1.1f)
            }
        }
    }

    // ---- a lente: o grão do vinil, as falhas da fita, a foto velha do rádio e a fechadura ----

    fun lens() = with(world) {
        val end = 430f
        val high = end - top
        if (this[Air.Vinyl] > 0.02f) {
            val f = floor(clock * 10).toInt()
            for (i in 0 until 10) b.spark(chance(f * 3 + i) * wide, top + chance(f * 7 + i * 3) * high, 0.5f + chance(f + i) * 0.8f, hex(0xFFECCE), 0.32f * this[Air.Vinyl])
        }
        if (this[Air.Tape] > 0.02f) tape(this[Air.Tape], high)
        if (this[Air.Radio] > 0.02f) {
            val a = this[Air.Radio]
            val f = floor(clock * 15).toInt()
            b.box(0f, top, wide, end, fade(if (chance(f) > 0.5f) WHITE else World.BLACK, a * 0.05f * chance(f * 3)))
            for (i in 0..1) if (chance(f * 5 + i) > 0.45f) {
                val x = chance((f shr 2) * 9 + i) * wide
                b.line(x, top, x + 1, end, 0.7f, fade(WHITE, a * 0.2f))
            }
            for (i in 0 until 6) b.spark(chance(f * 11 + i) * wide, top + chance(f * 13 + i) * high, 0.6f + chance(f + i * 5) * 1.6f, if (chance(f + i) > 0.4f) World.BLACK else WHITE, 0.45f * a)
            val x = if (landscape) wide / 2 else moonX
            val far = max(1f, wide / 360)
            b.vignette(x, 215f, 150f * far, 262f * far, fade(hex(0x140C06), 0.5f * a))
            b.vignette(x, 215f, 240f * far, 330f * far, fade(hex(0x0E0804), 0.92f * a))
        }
        if (this[Air.Room] > 0.02f) keyhole(this[Air.Room])
    }

    private fun tape(a: Float, high: Float) = with(world) {
        val f = floor(clock * 13).toInt()
        val torn = chance(f shr 2) > 0.86f || now.burst > 0.6f && chance(f) > 0.5f
        // as falhas: tiras da imagem que saem do lugar, em rosa e azul
        for (i in 0 until if (torn) 9 else 3) {
            val y = top + chance(f * 5 + i) * high
            val h = if (torn) 5 + chance(f + i * 3) * 20 else 2 + chance(f + i) * 5
            val push = (chance(f * 2 + i) - 0.5f) * (if (torn) 34 else 9)
            val tone = if (push > 0) hex(0xFF3CB4) else hex(0x3CDCFF)
            b.box(0f, y, wide, y + h, fade(tone, a * min(0.2f, abs(push) * 0.012f)), fade(mix(low, WHITE, 0.3f), a * 0.1f))
            b.line(0f, y, wide, y, 0.7f, fade(WHITE, a * 0.16f))
        }
        val y = top + wrap(clock * 46, high + 130) - 60
        b.box(0f, y, wide, y + 23, WHITE and 0xFFFFFF, fade(WHITE, 0.09f * a))
        b.box(0f, y + 23, wide, y + 46, fade(WHITE, 0.09f * a), WHITE and 0xFFFFFF)
        for (i in 0 until 9) {
            val x = chance(f * 3 + i) * wide
            val w = 8 + chance(i + f) * 26
            val yy = y + 16 + chance(f + i * 7) * 16
            b.line(x, yy, x + w, yy, 1f, fade(WHITE, 0.5f * a * chance(f + i)))
        }
    }

    /** Quarto ao Lado: a gente espia o mundo pelo buraco da fechadura. */
    private fun keyhole(a: Float) = with(world) {
        val zoom = lerp(3.2f, 1f, smooth(0f, 1f, a))
        val size = if (landscape) ((404 - top) / 290).coerceIn(0.5f, 1f) else max(1f, moonSize)
        val x0 = if (landscape) hero + 18 else moonX
        val y0 = if (landscape) top + 126 * size else moonY + 6
        val foot = (430 - y0)
        val r = 119 * size * zoom
        val neck = 66 * size * zoom
        val fall = sqrt(r * r - neck * neck)
        /** A meia largura do buraco na altura [y]. */
        fun half(y: Float): Float {
            val d = y - y0
            if (d < fall) return if (d < -r) 0f else sqrt(max(0f, r * r - d * d))
            return lerp(neck, 152 * size * zoom, ((d - fall) / max(1f, foot * zoom - fall)).coerceIn(0f, 1f))
        }
        val wood = hex(0x181114)
        val brass = mix(hex(0x5C462E), accent, 0.12f)
        val x1 = x0 - 158 * size
        val x2 = x0 + 158 * size
        val plateTop = y0 - 144 * size
        val glow = mix(hex(0xFFBE6E), low, 0.3f)
        val shine = 0.55f + 0.3f * now.pulse + 0.25f * now.kick
        // a porta em faixas: madeira, o espelho de latão e a luz que vaza em volta do buraco
        var y = top - 2
        while (y < bottom) {
            val next = min(bottom + 2, y + if (y < y0 + 280) 6f else 60f)
            val h0 = half(y)
            val h1 = half(next)
            val metal0 = plate(brass, y, plateTop)
            val metal1 = plate(brass, next, plateTop)
            b.box(-5f, y, x1, next, wood)
            b.box(x2, y, wide + 5, next, wood)
            val on0 = if (y >= plateTop) metal0 else wood
            val on1 = if (next >= plateTop) metal1 else wood
            for (s in Places.SIDES) {
                val side = if (s < 0) x1 else x2
                b.patch(side, y, x0 + s * h0, y, side, next, x0 + s * h1, next, on0, on0, on1, on1)
                b.patch(x0 + s * (h0 + 26), y, x0 + s * h0, y, x0 + s * (h1 + 26), next, x0 + s * h1, next, glow and 0xFFFFFF, fade(glow, 0.5f * shine * a), glow and 0xFFFFFF, fade(glow, 0.5f * shine * a))
            }
            y = next
        }
        for (i in 0 until 26) {
            val x = i * 15 * wide / 360 - 6 + chance(i) * 6
            if (x > x1 && x < x2) continue
            b.go(x, top - 5)
            b.bend(x + (chance(i) - 0.5f) * 14, top + 150, x + (chance(i + 9) - 0.5f) * 18, 300f, x + (chance(i + 5) - 0.5f) * 8, 450f)
            b.wire(mix(wood, hex(0x785442), 0.35f), 0.35f, 0.8f + chance(i + 3))
        }
        for (s in Places.SIDES) b.line(x0 + s * 158 * size, plateTop, x0 + s * 158 * size, 470f, 1.4f, fade(hex(0xC49C62), 0.55f))
        b.line(x1, plateTop, x2, plateTop, 1.4f, fade(hex(0xC49C62), 0.55f))
        // a beirada do buraco
        val edge = fade(mix(hex(0xFFD696), WHITE, 0.2f), 0.8f * a)
        for (s in Places.SIDES) {
            b.begin()
            y = y0 - r
            while (y < 460) {
                val h = half(y)
                b.row(x0 + s * (h - 0.8f), y, x0 + s * (h + 0.8f), y, edge, edge)
                y += if (abs(y - y0) > r * 0.8f && y < y0) 0.8f else 5f
            }
        }
        b.box(-5f, 380f, wide + 5, 470f, BG and 0xFFFFFF, fade(BG, a))
        b.box(-5f, 470f, wide + 5, bottom + 2, fade(BG, a))
        // o pó na luz
        for (i in 0 until 14) {
            val x = x0 - 110 + chance(i) * 220 + sin(clock * 0.3f + i) * 12
            val yy = wrap(chance(i + 9) * 330 - clock * 5 * chance(i + 2), 330f) + y0 - 100
            b.spark(x, yy, 0.8f + chance(i + 4), hex(0xFFE2B4), 0.4f * a * abs(sin(clock * 0.5f + i)))
        }
    }

    private fun plate(brass: Int, y: Float, from: Float): Int {
        shade.of(from, brass, from + 206, hex(0x362820)).add(from + 412, hex(0x1A1414))
        return shade.at(y)
    }

    private companion object {
        val RAIN = hex(0xC3D9EE)
        val AUTUMN = intArrayOf(hex(0xEC8034), hex(0xD64E2A), hex(0xF6BA56))
        val FIRES = floatArrayOf(0.19f, 118f, 0.8f, 92f, 0.42f, 60f, 0.64f, 140f)
        val JELLIES = floatArrayOf(0.105f, 0.894f, 0.694f)
    }
}
