package com.slowcore.nativo.ui.backdrop.world

import com.slowcore.nativo.ui.backdrop.StoryBackdrop.Companion.BG
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** N7.6: a terra do Mundo da Música: as montanhas, o que cresce no caminho, o chão e o que passa na frente dele. */
internal class Land(private val world: World, private val places: Places) {
    private val b = world.brush
    private val now = world.now
    private val shade = Shade()

    // ---- as montanhas ----

    fun mountains() = with(world) {
        for (k in 0..1) {
            val off = from * (if (k == 1) 0.5f else 0.24f)
            var color = mix(mix(low, middle, 0.55f), ground, if (k == 1) 0.6f else 0.3f)
            if (bolt > 0.02f) color = mix(color, hex(0x141824), bolt * 0.75f)
            val a = 1 - this[Air.Mall] * 0.96f - if (k == 1) this[Air.Phonk] * 0.55f else 0f
            if (a > 0.03f) {
                val beat = this[Air.Bass] * (if (k == 1) 9 else 14) * now.kick
                val y0 = if (k == 1) 282f else 236f
                shade.of(y0, fade(mix(color, WHITE, (if (k == 1) 0.1f else 0.22f) + 0.12f * now.burst), a), y0 + (404 - y0) * 0.35f, fade(color, a)).add(404f, fade(mix(color, low, 0.38f), a))
                fun height(x: Float) = far(k, x + off) - if (beat > 0.1f) beat * abs(sin((x + off) * 0.055f + now.hit * 1.3f)) else 0f
                b.drape()
                var x = -60f
                while (x <= wide + 60) {
                    b.drape(x, height(x), shade, 420f)
                    x += 4
                }
                // no Nightcore, o contorno é um fio de neon
                if (night > 0.03f) {
                    val neon = fade(if (k == 1) hex(0xFF6ECD) else hex(0x6ED7FF), a * night * (0.35f + 0.5f * now.pulse))
                    b.begin()
                    x = -60f
                    while (x <= wide + 60) {
                        val y = height(x)
                        b.row(x, y - 0.7f, x, y + 0.7f, neon, neon)
                        x += 4
                    }
                }
            }
            if (k == 1 && this[Air.Phonk] > 0.02f) places.city(this[Air.Phonk])
            val haze = (0.18f + 0.55f * fog) * (1 - this[Air.Mall] * 0.6f)
            b.box(-60f, 316f + k * 22, wide + 60, 408f, low and 0xFFFFFF, fade(mix(low, middle, 0.35f), haze))
        }
        // com a chuva e a música forte, de dia, sai um arco-íris
        val bow = this[Air.Rain] * smooth(0.6f, 0.95f, now.force) * (1 - dark * 0.7f)
        if (bow > 0.03f) b.light {
            for (i in RAINBOW.indices) {
                b.path()
                b.arc(wide * 0.64f, 398f, 196f - i * 5, 214f - i * 5, PI, TAU)
                b.wire(RAINBOW[i], bow * 0.2f, 5.4f)
            }
        }
    }

    // ---- o que cresce no caminho ----

    private enum class Plant { Pine, Cherry, Autumn, Kelp, Potted, Palm, Tower, Boxes, Mill }

    private fun plants() = with(world) {
        var here: Plant? = null
        var hereBy = 0.02f
        for ((a, plant) in GROWS) if (this[a] > hereBy) {
            hereBy = this[a]
            here = plant
        }
        val byEffect = if (night > 0.02f && night >= sped) Plant.Cherry else if (sped > 0.02f) Plant.Mill else null
        val effectBy = max(night, sped)
        val gust = (sin(clock * 2.3f) * 0.5f + 0.9f) * wind
        val sparse = here == Plant.Kelp || here == Plant.Potted || here == Plant.Palm
        var i = trees.binarySearchBy(from - 40) { it.x }.let { if (it < 0) -it - 1 else it }
        while (i < trees.size) {
            val t = trees[i++]
            val x = t.x - from
            if (x > wide + 50) break
            if (deep > 0.5f && !islandAt(t.x)) continue
            var kind = Plant.Pine
            var size = t.size
            // na troca, cada árvore murcha e nasce outra, uma por vez
            fun swap(to: Plant, by: Float) {
                val u = smooth(t.phase * 0.5f, t.phase * 0.5f + 0.5f, by)
                if (u > 0.5f) kind = to
                size *= abs(u * 2 - 1)
            }
            if (byEffect != null) swap(byEffect, effectBy)
            if (here != null) swap(here, hereBy)
            if (sparse && kind != Plant.Pine && chance(t.id) > if (kind == Plant.Kelp) 0.62f else 0.36f) continue
            if (kind == Plant.Cherry && t.phase > 0.6f || kind == Plant.Tower && t.phase > 0.42f || kind == Plant.Boxes && t.phase > 0.36f || kind == Plant.Mill && t.phase > 0.34f) kind = Plant.Pine
            if (size < 0.06f) continue
            val lit = wave(x)
            val y = land(x) + 1 - lit * 9
            val sway = gust * (1 + 0.7f * sin(clock * 3 + t.phase * 6)) + now.kick * 0.16f * (t.phase - 0.5f)
            if (deep > 0.05f) {
                b.go(x - 7 * size, y + 1)
                b.curve(x - 3 * size, y + 7 * size, x + 1, y + 11 * size)
                b.curve(x + 4 * size, y + 6 * size, x + 7 * size, y + 1)
                b.fill(mix(ink, ground, 0.4f), deep)
            }
            grow(kind, t, x, y, size * (1 + 0.12f * lit), sway)
            if (lit > 0.08f) b.lamp(x, y - 20 * size, 26f, mix(accent, WHITE, 0.35f), lit * 0.75f)
        }
    }

    private fun grow(kind: Plant, t: World.Tree, x: Float, y: Float, s: Float, sway: Float) = with(world) {
        when (kind) {
            Plant.Pine -> {
                pine(x, y, s, sway * 3, ink)
                // no show, as luzes da árvore piscam na batida
                if (this[Air.Concert] > 0.3f) for (i in 0 until 4)
                    b.dot(x + (if (i % 2 == 1) 1 else -1) * (5.6f - i * 1.2f) * s, y - (6 + i * 5) * s, 1.1f, if (i % 2 == 1) accent else hex(0xFFDC96), this[Air.Concert] * if (Math.floorMod(now.count + i, 2) == 1) 0.35f else 0.95f)
            }
            Plant.Cherry -> {
                round(x, y, s, sway, mix(hex(0xFF96CD), accent, 0.2f))
                b.lamp(x + sway * 2.4f, y - 21 * s, 17 * s, hex(0xFF82CD), 0.3f * now.pulse)
            }
            Plant.Autumn -> round(x, y, s, sway, LEAVES[(t.phase * 3).toInt().coerceAtMost(2)])
            Plant.Kelp -> kelp(t, x, y, s, null)
            Plant.Potted -> {
                val pot = mix(hex(0x965ABE), ink, 0.45f)
                val green = mix(hex(0x28BE96), ink, 0.42f)
                for (i in 0 until 7) frond(x, y - 10 * s, (13 + chance(i) * 4) * s, -PI * (0.08f + i * 0.14f), 5 * s, 2.1f * s, mix(green, ink, if (i % 2 == 1) 0.3f else 0f))
                b.go(x - 6 * s, y - 9 * s)
                b.to(x + 6 * s, y - 9 * s)
                b.to(x + 4.4f * s, y + 1)
                b.to(x - 4.4f * s, y + 1)
                b.fill(pot)
                b.line(x - 6.6f * s, y - 9.4f * s, x + 6.6f * s, y - 9.4f * s, 2f, mix(pot, WHITE, 0.25f))
            }
            Plant.Palm -> {
                val h = 46 * s
                b.go(x, y + 2)
                b.curve(x - 2 * s, y - h * 0.55f, x + 7 * s, y - h)
                b.wire(ink, 1f, 2.6f * s)
                for (i in 0 until 7) frond(x + 7 * s, y - h, (15 + i % 3 * 2) * s, -PI * (-0.04f + i * 0.18f) + sin(clock * 2 + i) * 0.05f * (1 + sway), 7 * s, 2.2f * s, ink)
            }
            Plant.Tower -> tower(x, y, s)
            Plant.Boxes -> for (i in 0 until if (t.phase < 0.18f) 2 else 1) {
                val z = 15 * s
                val yy = y - i * z * 1.3f + 2
                b.bar(x - z * 0.52f, yy - z * 1.28f, x + z * 0.52f, yy, mix(ink, hex(0x3C364A), 0.55f))
                b.ellipse(x, yy - z * 0.46f, z * 0.36f, z * 0.36f, hex(0x0A090E))
                b.ellipse(x, yy - z * 0.46f, z * (0.27f + 0.05f * now.kick), z * (0.27f + 0.05f * now.kick), mix(hex(0x3A344A), accent, 0.25f + 0.6f * now.kick))
                b.ellipse(x, yy - z * 0.46f, z * 0.1f, z * 0.1f, hex(0x0E0C12))
                b.ellipse(x, yy - z, z * 0.15f, z * 0.15f, mix(hex(0x3A344A), second, 0.3f + 0.5f * now.pulse))
            }
            Plant.Mill -> {
                val h = 30 * s
                b.line(x, y + 2, x, y - h, 1.4f, mix(ink, WHITE, 0.35f))
                for (i in 0 until 4) b.at(x, y - h, turn = clock * 7 + t.phase * 9 + i * TAU / 4) {
                    b.go(0f, 0f)
                    b.to(9 * s, -1f)
                    b.to(5 * s, -7 * s)
                    b.fill(if (i % 2 == 1) mix(accent, WHITE, 0.25f) else mix(second, WHITE, 0.4f))
                }
                b.ellipse(x, y - h, 1.5f, 1.5f, WHITE)
            }
        }
    }

    private fun pine(x: Float, y: Float, s: Float, sway: Float, color: Int) {
        val h = 26 * s
        b.bar(x - s, y - h * 0.25f, x + s, y + 3, color)
        // três saias, uma em cima da outra, que o vento empurra mais no alto
        for (i in 0..2) {
            val low = h * (0.16f + i * 0.24f)
            val w = (8.2f - i * 2) * s
            val end = if (i == 2) h else low + h * 0.36f
            b.begin()
            b.row(x - w + sway * i * 0.3f, y - low, x + w + sway * i * 0.3f, y - low, color, color)
            b.row(x - 0.15f * s + sway * (if (i == 2) 1.5f else (i + 1) * 0.4f), y - end, x + 0.15f * s + sway * (if (i == 2) 1.5f else (i + 1) * 0.4f), y - end, color, color)
        }
    }

    private fun round(x: Float, y: Float, s: Float, sway: Float, leaf: Int) {
        val lean = sway * 2.4f
        val ink = world.ink
        b.go(x, y + 2)
        b.curve(x, y - 9 * s, x + lean, y - 17 * s)
        b.wire(ink, 1f, 2 * s)
        b.line(x + lean * 0.6f, y - 11 * s, x + lean + 5 * s, y - 18 * s, 1.6f * s, ink)
        for (i in 0..3) b.ellipse(x + lean + CROWN[i * 4] * s, y + CROWN[i * 4 + 1] * s, CROWN[i * 4 + 2] * s, CROWN[i * 4 + 2] * s * 0.92f, mix(ink, leaf, CROWN[i * 4 + 3]))
    }

    private fun kelp(t: World.Tree, x: Float, y: Float, s: Float, color: Int?) = with(world) {
        val n = 3 + (t.phase * 3).toInt()
        val green = mix(hex(0x126E60), second, 0.22f)
        for (i in 0 until n) {
            val h = (20 + chance(i + t.id * 7) * 26) * s
            val x0 = x + (i - n / 2f) * 3.4f * s
            val q = clock * 1.1f + t.phase * 6 + i * 0.7f
            b.go(x0, y + 3)
            for (j in 1..6) {
                val u = j / 6f
                b.to(x0 + sin(q - u * 2.6f) * 7 * u * s, y + 3 - h * u)
            }
            b.wire(color ?: mix(green, ink, if (i % 2 == 1) 0.55f else 0.25f), 1f, 2.6f * s)
        }
        if (color == null && t.phase > 0.72f) for (i in -2..2) {
            b.go(x + 8 * s, y + 2)
            b.curve(x + (8 + i * 2) * s, y - 6 * s, x + (8 + i * 4.4f) * s, y - (12 - abs(i) * 2) * s)
            b.wire(mix(hex(0xFF6E78), accent, 0.4f), 0.9f, 2.4f * s)
        }
    }

    private fun frond(x: Float, y: Float, far: Float, turn: Float, droop: Float, width: Float, color: Int) {
        b.go(x, y)
        b.curve(x + cos(turn) * far * 0.55f, y + sin(turn) * far * 0.9f - droop * 0.35f, x + cos(turn) * far, y + sin(turn) * far + droop)
        b.wire(color, 1f, width)
    }

    /** Rádio Antigo: a torre manda ondas a cada pancada. */
    private fun tower(x: Float, y: Float, s: Float) = with(world) {
        val h = 50 * s
        b.line(x - 7 * s, y + 2, x, y - h, 1.3f, ink)
        b.line(x + 7 * s, y + 2, x, y - h, 1.3f, ink)
        for (i in 0 until 5) {
            val u = i / 5f
            val v = (i + 1) / 5f
            b.line(x - 7 * s * (1 - u), y - h * u, x + 7 * s * (1 - v), y - h * v, 1.1f, ink)
            b.line(x + 7 * s * (1 - u), y - h * u, x - 7 * s * (1 - v), y - h * v, 1.1f, ink)
        }
        for (i in 0..2) {
            val v = now.ageOf(i) / rate
            if (v !in 0f..1.1f) continue
            for (side in 0..1) {
                b.path()
                b.arc(x, y - h, 5 + v * 30, 5 + v * 30, side * PI - 0.7f, side * PI + 0.7f)
                b.wire(WHITE, (1 - v / 1.1f) * 0.6f, 1.3f)
            }
        }
        b.dot(x, y - h, 1.9f, WHITE, 0.6f + 0.4f * now.pulse)
    }

    /** A barraca do começo, a bandeira do ponto mais alto e a casa do fim. */
    private fun landmarks() = with(world) {
        val here = told * long
        var x = -46 - from
        if (x > -60 && x < wide + 40) {
            val y = land(x) + 1
            b.go(x - 15, y + 3)
            b.to(x, y - 18)
            b.to(x + 15, y + 3)
            b.fill(ink)
            b.go(x - 4, y + 1)
            b.to(x, y - 11)
            b.to(x + 4, y + 1)
            b.fill(hex(0xFFBE69), 0.6f + 0.35f * now.pulse)
        }
        x = story.peak * long - from
        if (x > -40 && x < wide + 40) {
            val y = land(x)
            val won = here >= story.peak * long - 4
            val f = sin(clock * 5) * 2
            b.bar(x - 0.8f, y - 34, x + 0.8f, y + 2, ink)
            b.go(x + 0.8f, y - 34)
            b.curve(x + 9, y - 37 + f, x + 18, y - 31 + f)
            b.to(x + 17, y - 24 + f)
            b.curve(x + 8, y - 27 + f, x + 0.8f, y - 23)
            b.fill(if (won) mix(accent, WHITE, 0.25f) else hex(0x787D8C))
            if (won) b.lamp(x + 9, y - 30, 30f, accent, 0.35f)
        }
        x = long + 34 - from
        if (x > -60 && x < wide + 60) {
            val y = land(x) + 3
            val near = smooth(long - 190, long - 10, here)
            b.lamp(x - 3, y - 9, 80f, hex(0xFFBE69), 0.5f * near)
            b.bar(x - 17, y - 17, x + 17, y + 3, ink)
            b.bar(x + 8, y - 33, x + 13, y - 21, ink)
            b.go(x - 22, y - 15)
            b.to(x, y - 33)
            b.to(x + 22, y - 15)
            b.fill(ink)
            val lit = mix(hex(0x282A37), hex(0xFFCD7D), near)
            b.bar(x - 11, y - 12, x - 3, y - 4, lit)
            b.bar(x + 3, y - 12, x + 10, y + 3, lit)
            if (near > 0.2f) for (i in 0 until 4) {
                val u = wrap(clock * 0.16f + i / 4f, 1f)
                b.dot(x + 10 + sin(u * 5 + i) * 4 + u * 8, y - 34 - u * 34, 2 + u * 5, mix(low, WHITE, 0.4f), (1 - u) * 0.34f * near)
            }
        }
    }

    // ---- o chão ----

    /** Uma linha que acompanha o chão, mais clara perto do viajante. */
    private fun rim(dy: Float, color: Int, a: Float, width: Float) = with(world) {
        b.begin()
        var x = -60f
        var on = true
        while (x <= wide + 60) {
            val here = deep < 0.5f || islandAt(x + from)
            if (here && !on) b.begin()
            if (here) {
                val near = if (x < hero) x / hero else 1 - (x - hero) / (wide - hero)
                val tone = fade(color, a * lerp(0.12f, 1f, near.coerceIn(0f, 1f)))
                val y = land(x) + dy
                b.row(x, y - width / 2, x, y + width / 2, tone, tone)
            }
            on = here
            x += 3
        }
    }

    fun ground() = with(world) {
        plants()
        landmarks()
        if (deep < 0.98f) {
            shade.of(296f, fade(mix(ground, middle, 0.34f), 1 - deep), 370f, fade(ground, 1 - deep)).add(430f, fade(hex(0x0B0D14), 1 - deep))
            b.drape()
            var x = -60f
            while (x <= wide + 60) {
                b.drape(x, land(x), shade, bottom + 2)
                x += 3
            }
        }
        if (deep > 0.02f) islands()
        val plain = (1 - this[Air.Tape]) * (1 - this[Air.Phonk])
        rim(0f, mix(halo, WHITE, 0.2f), (0.55f + 0.25f * now.pulse) * max(0.15f, plain), 1.6f)
        if (this[Air.Tape] > 0.03f) {
            rim(1f, hex(0x3C2224), min(1f, this[Air.Tape] * 4), 5f)
            rim(-0.6f, hex(0xD68C70), this[Air.Tape], 1.2f)
        }
        if (this[Air.Phonk] > 0.03f) road(this[Air.Phonk])
        if (this[Air.Mall] > 0.03f) stairs(this[Air.Mall])
        b.light {
            if (night > 0.03f) {
                val a = night * (0.6f + 0.4f * now.pulse)
                rim(-1.6f - 2 * now.pulse, hex(0xFF50BE), a, 2f)
                rim(1.6f + 2 * now.pulse, hex(0x46DCFF), a, 2f)
            }
            if (this[Air.Phonk] > 0.03f) rim(0f, hex(0xFF3C78), this[Air.Phonk] * 0.95f, 1.7f)
            // a onda do ápice correndo pelo caminho, e a luz do 8D
            val t = now.since / rate
            if (t < 1.6f) for (s in Places.SIDES) {
                val x = hero + s * t * 300
                if (x > -60 && x < wide + 60) b.lamp(x, land(x), 60f, mix(accent, WHITE, 0.45f), 0.9f * (1 - t / 1.6f), 0.6f)
            }
            if (this[Air.Round] > 0.02f) b.lamp(orbX, land(orbX), 92f, accent, this[Air.Round] * (0.35f + 0.3f * (orbZ + 1)), 0.32f)
        }
        val grass = (1 - this[Air.Mall]) * (1 - this[Air.Phonk]) * (1 - this[Air.Water]) * (1 - deep)
        if (grass > 0.05f) grass(grass)
    }

    private fun grass(a: Float) = with(world) {
        val gust = (sin(clock * 2.3f) * 0.5f + 0.9f) * wind
        val tone = fade(ink, a)
        var x = ceil((from - 20) / 3) * 3
        while (x < from + wide + 20) {
            val h = (story.noise(x * 0.031f + 40) - 0.42f) * 9 + story.noise(x * 0.9f) * 2.6f
            if (h >= 1.6f) {
                val sx = x - from + story.noise(x * 1.7f) * 1.6f
                val y = land(sx)
                b.line(sx, y + 1, sx + gust * 4 + sin(clock * 4 + x) * (0.4f + wind * 1.2f), y - h, 1f, tone)
            }
            x += 3
        }
    }

    /** Super Slowed: o chão vira ilhas que boiam, cada uma no seu passo. */
    private fun islands() = with(world) {
        shade.of(320f, fade(mix(ground, middle, 0.42f), deep), 392f, fade(mix(ground, low, 0.12f), deep)).add(440f, fade(mix(ground, low, 0.42f), deep))
        for (i in floor((from - 60) / World.ISLAND).toInt()..floor((from + wide + 60) / World.ISLAND).toInt()) {
            val x0 = (i + 0.05f) * World.ISLAND - from
            val x1 = (i + 0.93f) * World.ISLAND - from
            b.drape()
            for (k in 0..36) {
                val u = k / 36f
                val x = lerp(x0, x1, u)
                val y = land(x)
                b.drape(x, y, shade, y + 2 + sin(u * PI).coerceAtLeast(0f).pow(0.7f) * (24 + lerp(chance(i * 13 + k / 4), chance(i * 13 + k / 4 + 1), k % 4 / 4f) * 20))
            }
            val y = land((x0 + x1) / 2)
            for (k in 0 until 4) b.dot(x0 + chance(i * 5 + k) * (x1 - x0), y + 44 + chance(i * 7 + k) * 26 + sin(clock + k) * 3, 1.4f + chance(k + i) * 2.8f, mix(ground, low, 0.2f), deep)
        }
    }

    private fun road(a: Float) = with(world) {
        val asphalt = fade(hex(0x160C16), a)
        b.begin()
        var x = -60f
        while (x <= wide + 60) {
            val y = land(x)
            b.row(x, y - 0.5f, x, y + 10.5f, asphalt, asphalt)
            x += 4
        }
        x = -wrap(from, 26f) - 26
        while (x < wide + 26) {
            b.line(x, land(x) + 6, x + 13, land(x + 13) + 6, 2f, fade(hex(0xFFE296), 0.75f * a))
            x += 26
        }
    }

    private fun stairs(a: Float) = with(world) {
        var x = -wrap(from, World.STAIR) - World.STAIR
        while (x < wide + World.STAIR) {
            b.line(x + 0.5f, land(x + 1), x - 14, 404f, 1f, fade(mix(low, WHITE, 0.4f), 0.3f * a))
            b.line(x + 2, land(x + 8) + 1.5f, x + World.STAIR - 2, land(x + 8) + 1.5f, 1.4f, fade(hex(0x78EBFF), 0.65f * a * (0.6f + 0.4f * now.pulse)))
            x += World.STAIR
        }
    }

    // ---- na frente do caminho ----

    /** O que passa mais rápido que o caminho, grande e escuro. */
    fun front() = with(world) {
        val o = from * World.NEAR
        fun base(x: Float) = 434 - story.noise((x + o) / 60 + 300) * 20
        val a = (1 - lake) * (1 - deep)
        if (a < 0.02f) return@with
        val color = mix(ground, hex(0x05060A), 0.72f)
        b.ghost(a) {
            val pines = (1 - this[Air.Concert]) * (1 - this[Air.Water]) * (1 - this[Air.Phonk])
            var i = front.binarySearchBy(o - 60) { it.x }.let { if (it < 0) -it - 1 else it }
            while (i < front.size) {
                val t = front[i++]
                val x = t.x - o
                if (x > wide + 60) break
                if (pines > 0.5f) pine(x, base(x) + 4, t.size, wind * (4 + 2 * sin(clock * 2.4f + t.phase * 6)), color)
                if (this[Air.Water] > 0.3f) kelp(t, x, base(x) + 6, t.size * 0.8f, color)
            }
            if (this[Air.Phonk] > 0.3f) {
                var x = -wrap(o, 46f) - 46
                while (x < wide + 46) {
                    b.bar(x, 398f, x + 4, 428f, color)
                    x += 46
                }
                b.line(-60f, 403.5f, wide + 60, 403.5f, 7f, mix(color, hex(0xFF3C6E), 0.16f))
                b.line(-60f, 405f, wide + 60, 405f, 2f, color)
            }
            shade.of(404f, color, 470f, BG)
            b.drape()
            var x = -60f
            while (x <= wide + 60) {
                b.drape(x, base(x), shade, bottom + 2)
                x += 6
            }
        }
    }

    /** Show ao Vivo: a plateia, com as lanternas dos celulares. */
    fun crowd(a: Float) = with(world) {
        val o = from * 1.2f
        val edge = mix(ground, accent, 0.3f)
        for (row in 0..1) {
            val step = if (row == 1) 25f else 19f
            val s = if (row == 1) 1.25f else 1f
            val color = fade(if (row == 1) mix(ground, World.BLACK, 0.55f) else mix(ground, low, 0.2f), a)
            for (i in floor((o - 40) / step).toInt()..floor((o + wide + 50) / step).toInt()) {
                val r = chance(i * 2 + row)
                val x = i * step - o + r * 6 + row * 8
                val jump = max(0f, sin(wrap(now.beat, 1f) * PI)) * (2.5f + 7 * now.force) * (0.5f + 0.5f * chance(i + 3))
                val y = (if (row == 1) 416 else 402) - jump + (1 - a) * 40
                if (chance(i * 5 + row) < 0.28f + 0.5f * now.force + 0.3f * now.burst) {
                    val side = if (r > 0.5f) 1 else -1
                    val hx = x + side * 8 * s + sin(clock * 2.2f + r * 2) * 4
                    val hy = y - 21 * s - jump * 0.5f
                    b.line(x + side * 6 * s, y + 5, hx, hy, 3.6f * s, color)
                    if (chance(i * 9 + row) < 0.42f) {
                        b.bar(hx - 1.6f, hy - 5, hx + 1.6f, hy, WHITE, a)
                        b.lamp(hx, hy - 3, 13 + 5 * now.pulse, mix(WHITE, accent, 0.35f), a * 0.7f)
                    }
                }
                b.ellipse(x, y, 5.4f * s, 5.4f * s, color)
                b.ellipse(x, y + 15 * s, 9.4f * s, 11 * s, color)
                if (row == 0) {
                    b.path()
                    b.arc(x, y, 5.4f, 5.4f, PI * 1.1f, PI * 1.9f)
                    b.wire(edge, a * 0.55f, 1f)
                }
            }
        }
        b.box(-60f, 414f, wide + 60, 474f, BG and 0xFFFFFF, fade(BG, a))
        b.box(-60f, 474f, wide + 60, bottom + 2, fade(BG, a))
    }

    /** Super Slowed: não há chão embaixo, só um mar de nuvens. */
    fun cloudSea(a: Float) = with(world) {
        val span = wide + 240
        val n = (9 * wide / 360).toInt()
        for (r in 0..2) for (i in 0 until n) {
            val x = wrap(i * 62 + r * 23 - clock * (5 + r * 4) - from * (0.5f + r * 0.5f), span) - 120
            b.lamp(x, 402f + r * 17 + sin(clock * 0.5f + i + r) * 3, 74f - r * 6, mix(mix(low, WHITE, 0.34f - r * 0.12f), BG, r * 0.22f), a * 0.62f, 0.36f)
        }
        b.box(-60f, 408f, wide + 60, 476f, BG and 0xFFFFFF, fade(BG, a))
        b.box(-60f, 476f, wide + 60, bottom + 2, fade(BG, a))
    }

    private companion object {
        val GROWS = listOf(Air.Water to Plant.Kelp, Air.Mall to Plant.Potted, Air.Phonk to Plant.Palm, Air.Vinyl to Plant.Autumn, Air.Radio to Plant.Tower, Air.Bass to Plant.Boxes)
        val RAINBOW = intArrayOf(hex(0xFF5A5A), hex(0xFFAA50), hex(0xFFF078), hex(0x6EE68C), hex(0x5AAAFF), hex(0xAA6EFF))
        val LEAVES = intArrayOf(hex(0xE87830), hex(0xD64E2A), hex(0xF0AC48))

        /** As bolas da copa: para o lado, para cima, o tamanho e o quanto da cor da folha. */
        val CROWN = floatArrayOf(-6f, -19f, 6.6f, 0.55f, 6f, -19f, 6.2f, 0.5f, 0f, -25f, 7.4f, 0.8f, 2f, -19f, 6.6f, 0.68f)
    }
}
