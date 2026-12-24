package com.slowcore.nativo.ui.backdrop.mural

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.LEFT
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.LOW
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.RIGHT
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.SIDE
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.TOP
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.World.Companion.BLACK
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** N7.8: o que cada um dos 12 ambientes faz com o lugar, com a tinta e com o que passa na frente. */
internal class Airs(private val a: Atelier, private val stills: Stills, private val artist: Artist) {
    private val b = a.brush
    private val now = a.now

    /** O quanto do lugar da velocidade um ambiente trocou pelo dele. */
    val taken: Float get() = maxOf(a[Air.Mall], a[Air.Water], max(a[Air.Concert], a[Air.Radio]))

    fun places(before: Float) {
        var sum = before
        for (air in PLACES) {
            val w = a[air]
            if (w < 0.004f) continue
            sum += w
            b.ghost(w / sum) {
                when (air) {
                    Air.Mall -> mall()
                    Air.Water -> water()
                    Air.Concert -> concert()
                    else -> radio(w / sum)
                }
            }
        }
    }

    /** Shopping Vazio: o mural é a última vitrine acesa. */
    private fun mall() {
        val h = 334f
        val fl = if (chance((a.clock * 9).toInt()) > 0.12f) 1f else 0.35f
        b.box(a.left, a.ceiling, a.right, h, hex(0x1B0E38), hex(0x5D2F7E))
        for (i in 0..4) {
            val u = i / 5f
            val k = 0.18f + u * u * 1.1f
            for (s in SIDES) {
                val x = 180 + s * (120 + 190 * k)
                val w = 80 * k
                b.box(x - w / 2, h - 190 * k - 20, x + w / 2, h, mix(hex(0x281446), hex(0x562E78), 1 - u))
                b.box(x - w / 2 + 4 * k, h - 110 * k, x + w / 2 - 4 * k, h, hex(0x160C28))
                b.box(x - w / 2 + 4 * k, h - 136 * k, x + w / 2 - 4 * k, h - 120 * k, fade(if (i % 2 == 1) hex(0xFF60BE) else hex(0x5AE6F0), 0.55f * if (i == 2) fl else 1f))
            }
        }
        b.box(a.left, h, a.right, 480f, hex(0x7A3D96), hex(0x1A0D30))
        b.box(a.left, 480f, a.right, Stills.BOTTOM, hex(0x1A0D30))
        val tile = fade(hex(0xFFAAE6), 0.13f)
        val half = (a.span / 40).toInt()
        for (r in 0..7) {
            val y1 = (r / 8f).let { it * it }
            val y2 = ((r + 1) / 8f).let { it * it }
            val z1 = (0.5f + y1 * 2.6f) * 30
            val z2 = (0.5f + y2 * 2.6f) * 30
            for (i in -half until half) if ((i + r) % 2 != 0) b.patch(180 + i * z1, h + y1 * 150, 180 + (i + 1) * z1, h + y1 * 150, 180 + i * z2, h + y2 * 150, 180 + (i + 1) * z2, h + y2 * 150, tile, tile, tile, tile)
        }
        b.light {
            b.lamp(180f, 350f, 230f, hex(0xFF78D2), 0.28f, 0.4f)
            for (i in 0..3) b.box(60f + i * 66, 10f, 106f + i * 66, 14f, fade(hex(0xFFE6FA), 0.7f * if (i == 1) fl else 1f))
            b.lamp(83f, 14f, 60f, hex(0xFFC8F0), 0.3f)
        }
        for (s in SIDES) b.at(180 + s * 160, a.shelf - 6) {
            b.go(-9f, 0f)
            b.to(9f, 0f)
            b.to(7f, 20f)
            b.to(-7f, 20f)
            b.fill(hex(0x3C2450))
            for (i in 0..6) {
                val q = -2.9f + i * 0.45f
                b.go(0f, 0f)
                b.curve(cos(q) * 20, sin(q) * 34 - 8, cos(q) * 36, sin(q) * 26 + sin(a.clock + i) * 1.4f)
                b.wire(hex(0x329682), 1f, 3f)
            }
        }
    }

    /** Debaixo d'Água: o ateliê afundou. */
    private fun water() {
        b.box(a.left, a.ceiling, a.right, 480f, hex(0x127892), hex(0x052242))
        b.box(a.left, 480f, a.right, Stills.BOTTOM, hex(0x052242))
        b.light {
            val ray = fade(hex(0xBEFAFF), 0.07f + 0.05f * now.pulse)
            for (i in 0 until a.many(7)) {
                val x = a.left - 20 + i * 62 + sin(a.clock * 0.3f + i) * 18
                b.patch(x, a.ceiling, x + 24, a.ceiling, x - 40, 480f, x + 70, 480f, ray, ray, ray and 0xFFFFFF, ray and 0xFFFFFF)
            }
        }
        for (i in 0..8) {
            val x = 180 + (if (i % 2 == 1) 1 else -1) * (172 - chance(i) * 20)
            b.path()
            for (j in 0..(9 + chance(i) * 8).toInt()) b.to(x + sin(a.clock * 1.1f + j * 0.5f + i) * j * 0.9f, 450f - j * 13)
            b.wire(hex(0x0E5452), 0.95f, 5f)
        }
        val fish = mix(a.accent, hex(0xFFF0C8), 0.3f)
        for (i in 0 until a.many(9)) {
            val x = a.left - 30 + wrap(chance(i) * a.span + a.clock * (14 + chance(i) * 10), a.span + 60)
            val y = 30 + chance(i + 4) * 400
            val t = sin(a.clock * 8 + i) * 2.4f
            b.oval(x, y, 7f, 3f, fish, 0.85f)
            b.go(x - 6, y)
            b.to(x - 11, y - 3 + t)
            b.to(x - 11, y + 3 + t)
            b.fill(fish, 0.85f)
        }
    }

    /** Show ao Vivo: ele pinta no palco, na frente da plateia. */
    private fun concert() {
        b.box(a.left, a.ceiling, a.right, 480f, hex(0x0A0814), hex(0x1A1028))
        b.box(a.left, 480f, a.right, Stills.BOTTOM, hex(0x1A1028))
        b.box(a.left, 52f, a.right, 59f, hex(0x22222E))
        var x = a.left
        while (x < a.right) {
            b.line(x, 52f, x + 10, 59f, 1.4f, hex(0x343646))
            b.line(x + 10, 59f, x + 20, 52f, 1.4f, hex(0x343646))
            x += 20
        }
        b.light {
            for (i in 0 until a.many(6)) {
                val turn = sin(a.clock * (0.7f + i * 0.13f) + i * 2) * 0.42f
                val color = when (i % 3) { 0 -> a.accent; 1 -> a.second; else -> hex(0xFFD678) }
                b.at(a.left + 16 + i * 66, 58f, turn = PI / 2 - turn) {
                    b.fan(380f, 0.13f, color, 0.3f + 0.4f * now.pulse + 0.4f * now.burst)
                    b.lamp(0f, 0f, 26f, mix(color, WHITE, 0.5f), 0.8f)
                }
            }
            b.lamp(180f, 392f, 250f, a.accent, 0.3f + 0.3f * now.pulse, 0.3f)
        }
        for (s in SIDES) for (i in 0..3) {
            val l = if (s > 0) 316f else 2f
            val y = 240f + i * 36
            b.card(l, y, l + 42, y + 34, 3f, hex(0x101016))
            b.dot(l + 21, y + 17, 13f, hex(0x282832))
            b.dot(l + 21, y + 17, 7 + 3 * now.kick, hex(0x4C4E5C))
        }
    }

    /** Rádio Antigo: o desenho sai no jornal de amanhã, e o ponteiro do rádio anda com a música. */
    private fun radio(by: Float) {
        stills.draw("jornal", by) { q ->
            q.box(a.left, a.ceiling, a.right, Stills.BOTTOM, hex(0xD6CCB4), hex(0xB0A286))
            for (i in 0 until a.many(500)) {
                val x = a.across(chance(i))
                val y = lerp(a.ceiling, Stills.BOTTOM, chance(i + 700))
                q.box(x, y, x + 1 + chance(i + 3) * 2, y + 1, fade(hex(0x5A4C36), chance(i + 9) * 0.12f))
            }
            val ink = fade(hex(0x3A3228), 0.62f)
            fun column(x: Float, y: Float, w: Float, rows: Int) {
                for (i in 0 until rows) {
                    var at = x
                    var k = 0
                    while (at < x + w - 4) {
                        val long = 3 + chance(i * 31 + k++ + x.toInt() * 7) * 9
                        q.box(at, y + i * 5.4f, min(at + long, x + w), y + i * 5.4f + 2, ink)
                        at += long + 2
                    }
                    q.room()
                }
            }
            var x = 5f
            while (x > a.left - 20) {
                column(x, TOP + 4, 33f, 74)
                x -= 39
            }
            x = 322f
            while (x < a.right) {
                column(x, TOP + 4, 34f, 74)
                x += 40
            }
            column(LEFT, LOW + 42, SIDE, 20)
            q.box(a.left + 5, 72f, a.right - 5, 73.4f, hex(0x322A22))
            q.box(a.left + 5, 75f, a.right - 5, 75.7f, hex(0x322A22))
            q.box(LEFT, LOW + 10, LEFT + 190, LOW + 16, hex(0x2C2620))
            q.box(LEFT, LOW + 21, LEFT + 120, LOW + 25, fade(hex(0x2C2620), 0.8f))
        }
        b.at(180f, a.shelf - 4) {
            b.card(-128f, -24f, 128f, 26f, 9f, hex(0x56341E))
            b.box(-120f, -24f, 120f, -21f, fade(hex(0x96643E), 0.9f))
            b.light { b.lamp(0f, 0f, 130f, hex(0xFFBE60), 0.32f + 0.25f * now.pulse, 0.35f) }
            b.card(-104f, -14f, 104f, 10f, 4f, hex(0xFFDEA0))
            for (i in 0..26) b.box(-98 + i * 7.5f, -10f, -97 + i * 7.5f, if (i % 5 == 0) -1f else -5f, hex(0x5A321A))
            b.box(-99 + 196 * a.told, -13f, -96.6f + 196 * a.told, 9f, hex(0xD2221A))
        }
    }

    // ---- atrás do mural ----

    fun behind() {
        val storm = a[Air.Storm]
        if (storm > 0.02f) {
            b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, fade(hex(0x0A0E1A), 0.62f * storm))
            if (a.bolt > 0.03f) b.light {
                b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, fade(hex(0x82A0E6), a.bolt * 0.34f))
                var x = a.boltX
                var y = a.ceiling
                b.go(x, y)
                for (i in 0..8) {
                    x += (chance(a.boltSeed * 7 + i) - 0.5f) * 44
                    y += 26 + chance(a.boltSeed + i) * 20
                    b.to(x, y)
                }
                b.wire(hex(0x9AB4FF), a.bolt * 0.3f, 9f)
                b.wire(hex(0xDCE8FF), a.bolt, 2.4f)
            }
        }
        if (a[Air.Rain] > 0.02f) b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, fade(hex(0x1C2C42), 0.42f * a[Air.Rain]))
        val hot = a[Air.Phonk]
        if (hot > 0.02f) {
            b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, fade(hex(0x0E0206), 0.74f * hot))
            b.light {
                b.lamp(180f, 400f, 300f, hex(0xDC0E22), hot * (0.4f + 0.5f * now.kick), 0.5f)
                for (s in SIDES) b.lamp(180 + s * 170, 200f, 120f, hex(0xC80A1E), hot * (0.14f + 0.5f * now.kick))
            }
        }
        val bass = a[Air.Bass]
        if (bass > 0.02f) for (s in SIDES) for (i in 0..2) b.at(180 + s * 159, 128f + i * 92) {
            val k = 1 + 0.2f * now.kick
            b.card(-21f, -43f, 21f, 43f, 4f, hex(0x18161E), bass)
            b.dot(0f, 0f, 18.5f, hex(0x34323E), bass)
            b.dot(0f, 0f, 15.5f * k, hex(0x141319), bass)
            b.dot(0f, 0f, 6.6f * k, hex(0x605C70), bass)
            b.light {
                b.lamp(0f, 0f, 44f, a.accent, bass * now.kick * 0.9f)
                b.ring(0f, 0f, 18.5f, 18.5f, 1.4f, fade(a.accent, bass * (0.3f + 0.7f * now.kick)))
            }
        }
        if (a[Air.Round] > 0.02f) ribbon(a[Air.Round], front = false)
    }

    /** 8D Audio: a tinta solta-se da folha e dá a volta no mural, junto com o som no fone. */
    private fun ribbon(by: Float, front: Boolean) {
        for (j in 0..2) {
            val color = when (j) { 0 -> a.accent; 1 -> a.second; else -> mix(a.accent, WHITE, 0.5f) }
            var headX = 0f
            var headY = 0f
            var head = false
            for (i in 0 until 46) {
                val q = a.pan - i * 0.034f - j * 0.24f
                val z = sin(q)
                if (z > 0 != front) continue
                val fade = 1 - i / 46f
                val x = 180 + cos(q) * (174 + j * 4)
                val y = 206 + z * 56 + sin(q * 2 + a.clock + j * 2) * 13 + j * 16
                b.dot(x, y, fade * (4.4f + 2.2f * z + 3 * now.kick) * if (j == 0) 1f else 0.7f, if (front) color else dim(color, 0.55f), by * sqrt(fade))
                if (i == 0) {
                    headX = x
                    headY = y
                    head = true
                }
            }
            if (head) b.light { b.lamp(headX, headY, 26 + 14 * now.pulse, color, by * 0.8f) }
        }
    }

    // ---- na frente de tudo ----

    fun ahead() {
        if (a[Air.Vinyl] > 0.02f) vinyl(a[Air.Vinyl])
        if (a[Air.Round] > 0.02f) ribbon(a[Air.Round], front = true)
        if (a[Air.Rain] > 0.02f) rain(a[Air.Rain], storm = false)
        if (a[Air.Storm] > 0.02f) rain(a[Air.Storm], storm = true)
        if (a[Air.Rain] > 0.02f) artist.umbrella(a[Air.Rain])
        if (a[Air.Storm] > 0.02f) papers(a[Air.Storm])
        if (a[Air.Water] > 0.02f) under(a[Air.Water])
        if (a[Air.Bass] > 0.02f && now.hitAge < 0.7f) b.light {
            val left = 1 - now.hitAge / 0.7f
            for (i in 0..1) {
                val o = 6 + now.hitAge * 60 + i * 9
                frame(LEFT - o, TOP - o, RIGHT + o, LOW + o, 14f)
                b.wire(mix(a.accent, WHITE, 0.3f), a[Air.Bass] * left * 0.7f, 3 * left + 0.6f)
            }
        }
        if (a[Air.Concert] > 0.02f) crowd(a[Air.Concert])
        if (a[Air.Tape] > 0.02f) tape(a[Air.Tape])
        if (a[Air.Phonk] > 0.02f) car(a[Air.Phonk])
        if (a[Air.Radio] > 0.02f) {
            stills.draw("reticula", a[Air.Radio]) { q ->
                for (y in 0..45) {
                    for (x in 0..45) if ((x + y) % 2 == 1) q.dot(LEFT + x * 6, TOP + y * 6, 0.9f, fade(hex(0x282018), 0.18f))
                    q.room()
                }
            }
            b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, fade(hex(0xBE965A), 0.1f * a[Air.Radio]))
        }
        if (a[Air.Room] > 0.02f) door(a[Air.Room])
    }

    private fun frame(l: Float, t: Float, r: Float, bottom: Float, round: Float) {
        b.path()
        b.arc(r - round, t + round, round, round, -PI / 2, 0f)
        b.arc(r - round, bottom - round, round, round, 0f, PI / 2)
        b.arc(l + round, bottom - round, round, round, PI / 2, PI)
        b.arc(l + round, t + round, round, round, PI, PI * 1.5f)
        b.to(r - round, t)
    }

    private fun rain(by: Float, storm: Boolean) {
        val slope = (if (storm) 0.55f else 0f) - a.tilt * 0.4f
        for (i in 0 until a.many(if (storm) 90 else 58)) {
            val u = wrap(chance(i + 40) + a.clock * (1.5f + chance(i) * 0.8f) * if (storm) 1.25f else 0.9f, 1f)
            val x = a.left - 50 + wrap(chance(i * 3) * (a.span + 100) + u * 480 * slope, a.span + 100)
            val y = lerp(a.ceiling - 20, Stills.BOTTOM, u)
            val l = 11 + chance(i + 2) * 13
            b.line(x, y, x - l * slope, y - l, 1f, fade(hex(0xC8DEF5), by * (0.18f + 0.3f * chance(i + 7))))
        }
        // os pingos batem na beirada da tela
        for (i in 0..15) {
            val q = a.clock / 0.5f + chance(i)
            val u = q - floor(q)
            b.path()
            b.arc(LEFT + chance(i * 7 + floor(q).toInt()) * SIDE, TOP - 4, 1 + u * 6, 1 + u * 6, PI, TAU)
            b.wire(hex(0xDCECFF), by * (1 - u) * 0.8f, 1f)
        }
    }

    /** Os esboços voam com o vento. */
    private fun papers(by: Float) {
        for (i in 0..6) {
            val u = a.turn(i, 0.24f + 0.1f * chance(i + 1))
            val size = 0.8f + chance(i) * 0.6f
            b.at(lerp(a.left - 40, a.right + 50, u), 70 + chance(i + 5) * 300 + sin(u * 9 + i) * 30, size, size * cos(a.clock * 3 + i), a.clock * (2 + chance(i)) + i) {
                b.go(-9f, -6f)
                b.curve(0f, -9f, 9f, -5f)
                b.to(8f, 6f)
                b.curve(0f, 3f, -8f, 7f)
                b.fill(hex(0xECE6D8), by)
                b.line(-5f, -1f, 4f, -2f, 1f, fade(hex(0x464250), by * 0.7f))
                b.line(-4f, 3f, 3f, 1f, 1f, fade(hex(0x464250), by * 0.7f))
            }
        }
    }

    private fun under(by: Float) {
        b.light {
            for (i in 0..8) {
                b.path()
                var x = LEFT
                while (x <= RIGHT) {
                    b.to(x, TOP + 10 + i * 31 + sin(x * 0.035f + a.clock * 1.3f + i * 1.7f) * 8 + sin(x * 0.08f - a.clock) * 4)
                    x += 9
                }
                b.wire(hex(0xC8FFFF), by * (0.09f + 0.1f * now.pulse), 2.2f)
            }
        }
        // a tinta vira nuvem na ponta do pincel
        for (i in 0..8) {
            val u = wrap(a.clock * 0.24f + i / 9f, 1f)
            b.lamp(a.tipX + sin(u * 6 + i) * 14 * u, a.tipY - u * 70, 8 + u * 22, a.ink, 0.42f * by * (1 - u))
        }
        for (i in 0..13) {
            val u = a.turn(i, 0.16f)
            val r = 1.4f + chance(i) * 2.6f
            b.ring(a.x + sin(u * 9 + i) * 9 + (chance(i + 3) - 0.5f) * 20, a.y - 50 - u * 260, r, r, 1f, fade(hex(0xDCFAFF), by * (1 - u) * 0.9f))
        }
        b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, fade(hex(0x0A5A78), 0.16f * by))
    }

    private fun crowd(by: Float) {
        val sway = sin(now.beat * PI)
        for (r in 0..2) {
            val step = 360 / (10.4f - r)
            val color = mix(hex(0x0C0A14), a.accent, 0.12f + 0.06f * (2 - r))
            for (i in floor(a.left / step).toInt()..(a.right / step).toInt() + 1) {
                val id = r * 20 + i + 60
                val x = (i + 0.5f + r % 2 * 0.4f) * step - 6
                val y = a.shelf + 4 + r * 14 - max(0f, sin(now.beat * PI + chance(id) * 1.4f)) * (5 + 13 * now.force) + 40 * (1 - by)
                b.oval(x, y - 15, 6.6f, 7.6f, color)
                b.go(x - 14, y + 30)
                b.curve(x - 13, y - 7, x, y - 8)
                b.curve(x + 13, y - 7, x + 14, y + 30)
                b.fill(color)
                if (id % 2 == 0) {
                    val ax = x + 13 + sway * 3 * chance(id)
                    val ay = y - 25 - 8 * now.force
                    b.limb(4f, color, x + 9, y - 2, ax, ay)
                    if (id % 4 == 0) {
                        b.card(ax - 3, ay - 7, ax + 3, ay + 2, 1f, hex(0xD2E6FF), 0.95f)
                        b.lamp(ax, ay - 3, 15f, hex(0xB4D2FF), 0.5f * by)
                    }
                }
            }
        }
    }

    /** Fita Cassete: os carretéis andam com a música, e a imagem falha como numa fita gasta. */
    private fun tape(by: Float) {
        for (s in SIDES) b.at(180 + s * 96, a.shelf - 6) {
            val r = lerp(30f, 17f, if (s < 0) a.told else 1 - a.told)
            b.dot(0f, 0f, r + 2, hex(0x181212), by)
            b.dot(0f, 0f, r, hex(0x3E281E), by)
            for (i in 0..3) (r * (0.5f + i * 0.13f)).let { b.ring(0f, 0f, it, it, 0.8f, fade(hex(0x624232), by * 0.6f)) }
            b.dot(0f, 0f, 9f, hex(0xEEE8DC), by)
            for (i in 0..5) b.at(0f, 0f, turn = a.spin * 2.4f + i * TAU / 6) { b.box(-1.2f, -8f, 1.2f, -3.4f, fade(hex(0x3C3636), by)) }
        }
        b.line(84f, a.shelf + 24, 276f, a.shelf + 24, 2.6f, fade(hex(0x3E281E), by))
        val y = a.ceiling + wrap(a.clock * 46, 520 - a.ceiling) - 20
        val q = (a.clock * 14).toInt()
        b.light {
            b.box(a.left, y, a.right, y + 16, fade(WHITE, 0.07f * by))
            for (i in 0..4) {
                val x = a.across(chance(i + q))
                val up = y + chance(i + 3) * 14
                b.box(x, up, x + 20 + chance(i) * 60, up + 1, fade(WHITE, 0.4f * by))
            }
        }
        var line = a.ceiling
        while (line < 480) {
            b.box(a.left, line, a.right, line + 1, fade(BLACK, 0.09f * by))
            line += 4
        }
    }

    private fun car(by: Float) {
        val u = wrap(a.spin * 0.13f, 1f)
        b.at(lerp(a.left - 150, a.right + 150, u), a.shelf + 6 + sin(u * 9) * 2, turn = -0.06f) {
            for (i in 0..13) b.lamp(-60f - i * 13, 5 - i * 1.2f, 14 + i * 3.4f, hex(0xBEAAB0), by * 0.2f * (1 - i / 14f))
            b.go(-62f, 8f)
            b.to(-62f, -5f)
            b.to(-36f, -9f)
            b.curve(-20f, -24f, 2f, -24f)
            b.curve(20f, -23f, 32f, -9f)
            b.curve(60f, -7f, 63f, 2f)
            b.to(63f, 8f)
            b.fill(hex(0x08060A), by)
            for (s in SIDES) {
                b.dot(s * 38, 9f, 9f, hex(0x08060A), by)
                b.dot(s * 38, 9f, 4f, hex(0x5A141E), by)
            }
            b.light {
                b.line(-61f, -3f, -200f, -3f, 2f, fade(hex(0xFF1E32), by), 0xFF1E32)
                b.lamp(-60f, -3f, 22f, hex(0xFF1428), by)
                b.beam(62f, -2f, 190f, -28f, 190f, 26f, fade(hex(0xFFF0DC), 0.3f * by))
                b.lamp(62f, -1f, 18f, hex(0xFFF0DC), by)
            }
        }
    }

    /** O disco por trás da folha redonda. */
    fun disc(by: Float) = b.ghost(by) {
        for (i in 5 downTo 1) b.dot(180f, 218f + i * 2, SIDE / 2 + 20 + i * 1.4f, BLACK, 0.1f)
        b.dot(180f, 218f, SIDE / 2 + 20, hex(0x0E0D11))
        for (i in 0..6) (SIDE / 2 + 3 + i * 2.5f).let { b.ring(180f, 218f, it, it, 0.7f, fade(hex(0x3C3A44), 0.5f)) }
    }

    /** Lo-Fi Vinil: o mural vira um disco, com o brilho girando e o braço da vitrola riscando. */
    private fun vinyl(by: Float) = b.ghost(by) {
        val r = SIDE / 2
        b.light {
            for (i in 0..3) for (k in 0..4) {
                val q = a.spin * 1.9f + i * PI / 2
                val w = 0.05f * (k + 1)
                b.go(180f, 218f)
                b.arc(180f, 218f, r + 19, r + 19, q - w, q + w)
                b.fill(hex(0xFFF6E2), 0.022f + 0.018f * now.pulse)
            }
            var g = 24f
            while (g < r) {
                b.ring(180f, 218f, g, g, 0.8f, fade(hex(0xFFF4DC), 0.045f))
                g += 9
            }
        }
        b.dot(180f, 218f, 5f, hex(0xECE4D0))
        b.dot(180f, 218f, 2.2f, hex(0x1E1A1E))
        b.dot(338f, 96f, 11f, hex(0x464248))
        b.dot(338f, 96f, 6.4f, hex(0xB0AAA6))
        b.at(338f, 96f, turn = lerp(0.18f, 0.56f, a.told) + 0.012f * sin(a.clock * 2)) {
            b.limb(4.5f, hex(0x565452), 0f, -14f, 0f, 196f)
            b.limb(2.8f, hex(0xCECAC4), 0f, -14f, 0f, 196f)
            b.card(-5f, 190f, 5f, 208f, 2f, hex(0x343036))
            b.card(-6f, -24f, 6f, -10f, 3f, hex(0x544E52))
        }
        for (i in 0 until a.many(16)) b.spark(a.left + wrap(chance(i) * a.span + a.clock * 4, a.span), wrap(chance(i + 4) * 470 + a.clock * 3, 470f), 1f, hex(0xFFECC8), 0.3f)
        b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, fade(hex(0x96561E), 0.13f))
    }

    /** Quarto ao Lado: nós estamos no corredor escuro, e vemos o ateliê pela porta entreaberta. */
    private fun door(by: Float) {
        val l = lerp(-30f, 30f, by)
        val r = lerp(392f, 316f, by) + sin(a.clock * 0.5f) * 2
        val warm = mix(hex(0xFFCA82), a.accent, 0.25f)
        val k = 0.75f + 0.25f * now.pulse
        val wall = hex(0x0D0C12)
        val high = 58 * by
        b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, fade(hex(0x080810), 0.26f * by))
        b.box(a.left - 10, a.ceiling, l - 6, Stills.BOTTOM, wall)
        b.box(a.left - 10, a.ceiling, a.right + 10, high, wall)
        b.light {
            for (i in 0..2) {
                b.go(l + 6, 58f)
                b.to(a.left - 10, 20f - i * 26)
                b.to(a.left - 10, 470f)
                b.to(l + 6, 420f)
                b.fill(warm, 0.05f * by * k)
            }
        }
        // o batente, aceso pela luz que vaza
        val wood = hex(0x5C4232)
        val edge = fade(mix(warm, WHITE, 0.2f), 0.85f * k)
        b.box(l - 3, 50 * by, l + 7, Stills.BOTTOM, wood)
        b.box(l + 4.6f, 50 * by, l + 7, Stills.BOTTOM, edge)
        b.box(l - 3, 50 * by, r + 3, 50 * by + 9, wood)
        b.box(l - 3, 50 * by + 7, r + 3, 50 * by + 9, edge)
        // a porta, vista de lado, aberta para o nosso corredor
        val end = max(a.right, 364f) + 4
        val far = 364f
        val one = mix(hex(0x684A3A), warm, 0.25f * k)
        val mid = hex(0x46322C)
        val out = hex(0x1E171A)
        val m = lerp(r, far, 0.2f)
        b.patch(r, 56 * by, m, lerp(56 * by, 18f, 0.2f), r, Stills.BOTTOM, m, Stills.BOTTOM, one, mid, one, mid)
        b.patch(m, lerp(56 * by, 18f, 0.2f), far, 18f, m, Stills.BOTTOM, far, Stills.BOTTOM, mid, out, mid, out)
        if (end > far + 5) b.box(far, a.ceiling, end, Stills.BOTTOM, wall)
        for (i in 0..1) {
            val y = if (i == 0) 88f else 250f
            val h = if (i == 0) 132f else 130f
            b.go(r + 9, y)
            b.to(far - 7, y - 9)
            b.to(far - 7, y + h + 5)
            b.to(r + 9, y + h)
            b.fill(hex(0x2C2122), 0.9f)
        }
        b.box(r, 54 * by, r + 2.2f, Stills.BOTTOM, fade(mix(warm, WHITE, 0.3f), 0.9f * k))
        b.dot(r + 7, 236f, 4.6f, hex(0xD6B268))
        b.dot(r + 5.8f, 234.4f, 1.6f, fade(WHITE, 0.9f))
        b.light {
            b.lamp(180f, 470f, 230f, warm, 0.3f * by * k, 0.3f)
            b.lamp(l + 4, 240f, 46f, warm, 0.3f * by * k, 4f)
        }
    }

    private companion object {
        val SIDES = floatArrayOf(-1f, 1f)
        val PLACES = arrayOf(Air.Mall, Air.Water, Air.Concert, Air.Radio)
    }
}
