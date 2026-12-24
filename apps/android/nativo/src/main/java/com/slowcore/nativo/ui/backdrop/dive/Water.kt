package com.slowcore.nativo.ui.backdrop.dive

import com.slowcore.nativo.ui.backdrop.StoryBackdrop.Companion.BG
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.Shade
import com.slowcore.nativo.ui.backdrop.world.World.Companion.BLACK
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** N7.7: a água, a superfície, as paredes com os corais e os bichos do mar. */
internal class Water(private val sea: Sea) {
    private val b = sea.brush
    private val now = sea.now
    private val shade = Shade()

    /** A folha inteira tem uma sobra em volta: a câmera treme. */
    fun back() = with(sea) {
        b.box(-20f, top - 30, wide + 20, top + (480 - top) / 2, above, mix(above, below, 0.5f))
        b.box(-20f, top + (480 - top) / 2, wide + 20, 480f, mix(above, below, 0.5f), below)
        b.box(-20f, 480f, wide + 20, 560f, below)
        if (sun <= 0.01f) return@with
        val tone = mix(mix(hex(0xBEF0FF), hex(0xFFE296), this[Air.Vinyl] * 0.8f), accent, 0.12f)
        b.light {
            b.at(middle, top - 40, turn = -roll * 0.8f) {
                val n = (8 * wide / 360).toInt()
                for (i in 0 until n) {
                    val x = -middle - 10 + i * 54 + sin(clock * 0.25f + i * 1.7f) * 24 + drift(0.12f)
                    val w = 16 + 12 * sin(clock * 0.4f + i * 2.3f)
                    val a = fade(tone, sun * (0.13f + 0.08f * sin(clock * 0.7f + i * 1.9f) + 0.08f * now.pulse))
                    val none = tone and 0xFFFFFF
                    val h = 510 - top
                    b.patch(x - w * 0.7f, 0f, x, 0f, x - w * 1.8f - 60, h, x + w * 0.2f - 60, h, none, a, none, none)
                    b.patch(x, 0f, x + w * 0.7f, 0f, x + w * 0.2f - 60, h, x + w * 2.2f - 60, h, a, none, none, none)
                }
            }
        }
    }

    /** A linha da água fica deitada de verdade, mesmo com o celular inclinado. */
    fun surface() = with(sea) {
        val y = screen(-152f)
        if (y < top - 150) return@with
        val rough = 1 + this[Air.Storm] * 3.4f + this[Air.Rain] * 0.4f
        fun f(x: Float) = sin(x * 0.032f + clock * 1.5f) * 4 * rough + sin(x * 0.071f - clock * 1.1f) * 2 * rough
        val storm = this[Air.Storm]
        val dusk = mix(mix(accent, hex(0xFFDEAA), 0.65f), hex(0x788CA0), max(this[Air.Rain] * 0.7f, storm) * 0.9f)
        shade.of(-190f, dim(mix(accent, hex(0x3C508C), 0.6f), 1 - storm * 0.7f), 0f, dim(dusk, 1 - storm * 0.6f))
        val far = middle + 140
        b.at(middle, y, turn = -roll) {
            b.box(-far, -700f, far, -190f, shade.at(-190f))
            b.box(-far, -190f, far, -14 * rough, shade.at(-190f), shade.at(0f))
            // a beirada de baixo do céu acompanha a onda
            b.begin()
            var x = -far
            while (x <= far) {
                b.row(x, -14 * rough - 1, x, f(x), shade.at(0f), shade.at(0f), 0.2f, 0.2f)
                x += 8
            }
            b.begin()
            x = -far
            while (x <= far) {
                b.row(x, f(x) - 1, x, f(x) + 1, fade(WHITE, 0.8f), fade(WHITE, 0.8f))
                x += 8
            }
            for (i in 0 until (9 * wide / 360).toInt()) {
                val u = i * 52 - middle - 20
                b.lamp(u, 8 + f(u), 34f, hex(0xC8F5FF), 0.26f)
            }
            // o barquinho de onde ele pulou
            val boat = wide * 0.2f
            b.at(boat, f(boat), turn = cos(clock * 1.5f + 2) * 0.05f * rough) {
                val wood = hex(0x3A2430)
                b.go(-40f, -9f)
                b.to(44f, -9f)
                b.curve(30f, 13f, -22f, 12f)
                b.fill(wood)
                b.box(-38f, -9f, 42f, -5.6f, accent)
                b.bar(-1f, -46f, 1.4f, -8f, wood)
                b.go(3f, -45f)
                b.curve(20f, -30f, 28f, -13f)
                b.to(3f, -13f)
                b.fill(hex(0xF4EFE4))
            }
        }
    }

    /** As paredes: as de longe andam menos. No Nightcore a beirada é neon. */
    fun walls(near: Boolean, a: Float) = with(sea) {
        if (a < 0.02f) return@with
        val s = down * (if (near) 1f else 0.5f)
        val dx = drift(if (near) 0.16f else 0.05f)
        val neon = if (near) this[Pace.Night] * (1 - this[Air.Phonk]) else 0f
        val color = fade(if (near) mix(dim(below, 0.42f), dim(second, 0.07f), 0.35f) else mix(mix(below, above, 0.35f), dim(second, 0.12f), 0.3f), if (near) a else a * 0.8f)
        for (left in SIDES) {
            fun edge(y: Float) = wall(y + s - level, left, near).let { if (left) it + dx else wide - it + dx }
            b.begin()
            var y = top - 20
            while (y < 500) {
                val e = edge(y)
                if (left) b.row(-70f, y, e, y, color, color) else b.row(e, y, wide + 70, y, color, color)
                y += 8
            }
            if (!near) continue
            val glow = if (left) hex(0xFF46BE) else hex(0x46DCFF)
            if (neon > 0.03f) for (k in 0..1) {
                val w = if (k == 0) 3.6f else 0.8f
                val tone = fade(glow, (if (k == 0) 0.16f else 0.85f) * neon * a * (0.45f + 0.55f * now.pulse + 0.4f * now.burst))
                b.begin()
                y = top - 20
                while (y < 500) {
                    val e = edge(y)
                    b.row(e - w, y, e + w, y, tone, tone, if (k == 0) 3f else b.soft)
                    y += 8
                }
            } else {
                val tone = fade(mix(above, WHITE, 0.3f), (0.16f + 0.12f * lit) * a)
                b.begin()
                y = top - 20
                while (y < 500) {
                    val e = edge(y)
                    b.row(e - 0.5f, y, e + 0.5f, y, tone, tone)
                    y += 8
                }
            }
        }
    }

    fun hue(v: Float): Int = when {
        sea[Air.Phonk] > 0.5f -> PHONK[(v * 2.99f).toInt()]
        sea[Pace.Sped] > 0.5f -> REEF[(v * 3.99f).toInt()]
        v < 0.5f -> sea.accent
        v < 0.85f -> sea.second
        else -> hex(0x78FFD6)
    }

    fun corals(a: Float) {
        if (a < 0.02f) return
        val few = sea.lonely(0.72f, 0.94f, 0.8f)
        for (c in sea.corals) if (c.rare >= few) coral(c, a)
    }

    private fun coral(c: Sea.Coral, a: Float) = with(sea) {
        val y0 = screen(c.y)
        if (y0 < top - 10 || y0 > 470) return@with
        val e = wall(c.y, c.left, near = true)
        val x0 = (if (c.left) e else wide - e) + drift(0.16f)
        val d = if (c.left) 1f else -1f
        val near = max(0f, 1 - hypot(x0 - x, y0 - y) / 120)
        val shine = (smooth(0.05f, 0.4f, told + this[Pace.Night] * 0.4f + this[Pace.Sped] * 0.4f) * (0.2f + 0.85f * lit) + near * 0.6f + wave(x0, y0)).coerceIn(0f, 1f)
        val color = hue(c.tone)
        val ink = mix(mix(dim(color, 0.34f), dim(below, 0.6f), 0.35f), mix(color, WHITE, 0.22f), shine)
        if (shine > 0.08f) b.lamp(x0 + 10 * d, y0, 36 * c.size, color, shine * 0.42f * a)
        b.at(x0 - d * 3, y0, d * c.size, c.size, 0f) {
            when (c.kind) {
                0 -> for (i in -2..2) {
                    val q = i * 0.42f + sin(clock * 0.9f + c.phase + i) * 0.09f - roll * d * 0.3f
                    val px = 18 * cos(q * 0.8f)
                    val py = 18 * sin(q * 0.8f) - 3
                    b.go(0f, 0f)
                    b.curve(9 * cos(q), 9 * sin(q), px, py)
                    b.wire(ink, a, 2.2f)
                    b.dot(px, py, 2.4f + now.pulse, mix(ink, WHITE, 0.25f * shine), a)
                }
                1 -> {
                    b.path()
                    b.arc(2f, 0f, 9f, 12f, -PI / 2, PI / 2)
                    b.fill(ink, a)
                    for (i in 0 until 5) b.spark(5 + sin(i * 2f) * 3, -7 + i * 3.4f, 1.1f, mix(ink, WHITE, 0.5f), 0.8f * a)
                }
                else -> for (i in 0 until 4) {
                    val s = sin(clock * 1.1f + c.phase + i) * 4 - roll * d * 16
                    b.go(0f, i * 2f - 3)
                    b.bend(10f, -6f + i * 2, 14 + i * 2 + s, -16f, 10 + i * 4 + s, -30f + i * 3)
                    b.wire(ink, a, 1.8f)
                }
            }
        }
    }

    // ---- os bichos ----

    /** Uma água-viva: aperta o sino na batida e se inclina com a água. */
    fun medusa(x: Float, y: Float, size: Float, color: Int, phase: Float, shine: Float, a: Float) = with(sea) {
        if (a < 0.02f) return@with
        val pu = max(0f, sin(clock * 1.6f + phase)) * 0.4f + now.pulse * 0.8f
        val w = 22 * size * (1.06f - pu * 0.16f)
        val h = 19 * size * (0.94f + pu * 0.2f)
        b.lamp(x, y, 72 * size, color, 0.5f * shine * a)
        b.at(x, y, turn = -roll * 1.1f) {
            val arm = mix(color, WHITE, 0.3f)
            for (i in 0 until 6) {
                val from = (i - 2.5f) * w * 0.3f
                b.go(from, 1f)
                for (k in 1..6) b.to(from + sin(clock * 2 - k * 0.8f + i + phase) * 1.2f * k * size, k * (8 + i % 3 * 1.8f) * size * (1 + pu * 0.12f))
                b.wire(arm, (0.26f + 0.4f * shine) * a, (if (i % 5 == 0) 2.2f else 1.1f) * max(0.7f, size))
            }
            shade.of(-h * 1.1f, fade(mix(color, WHITE, 0.62f), (0.46f + 0.42f * shine) * a), 4 * size, fade(color, (0.3f + 0.3f * shine) * a))
            b.go(-w, 2f)
            b.bend(-w * 1.05f, -h * 1.45f, w * 1.05f, -h * 1.45f, w, 2f)
            for (i in 0 until 5) b.curve(w - (i + 0.5f) * w * 0.4f, 6 * size, w - (i + 1) * w * 0.4f, 2f)
            b.fill(shade)
            b.lamp(0f, -h * 0.5f, w * 0.75f, mix(color, WHITE, 0.8f), 0.3f * a * (0.5f + shine))
        }
    }

    fun jellies() = with(sea) {
        if (this[Pace.Ultra] >= 0.5f || this[Air.Phonk] > 0.6f) return@with
        val few = lonely(0.7f, 1f, 1f)
        val a = (1 - 0.7f * this[Air.Mall] - 0.5f * this[Pace.Sped]).coerceAtLeast(0f)
        for (j in jellies) {
            val y0 = screen(j.y) + sin(clock * 0.8f + j.phase) * 9
            if (j.rare < few || y0 < top - 60 || y0 > 480) continue
            shy(j.x * wide + sin(clock * 0.3f + j.phase) * 16 + drift(0.08f), y0, 60f, 0.5f)
            val near = max(0f, 1 - hypot(shyX - x, shyY - y) / 110)
            medusa(shyX, shyY, j.size, j.color, j.phase, (0.28f + 0.6f * lit + near * 0.7f + wave(shyX, shyY)).coerceIn(0f, 1f), a)
        }
    }

    fun fish(x: Float, y: Float, size: Float, way: Float, color: Int, k: Float, a: Float = 1f) {
        val t = sin(sea.clock * 9 + k) * 2.4f
        b.at(x, y, way * size, size, 0f) {
            b.ellipse(0f, 0f, 6.4f, 2.7f, fade(color, a))
            b.go(-5f, 0f)
            b.to(-10f, -3 + t)
            b.to(-10f, 3 + t)
            b.fill(color, a)
            b.spark(3.6f, -0.7f, 0.7f, Sea.DARK, 0.9f * a)
        }
    }

    fun shoals() = with(sea) {
        if (this[Pace.Ultra] >= 0.5f || this[Air.Phonk] >= 0.5f) return@with
        val few = lonely(0.75f, 1f, 0.6f)
        for (f in shoals) {
            val y0 = screen(f.y)
            if (f.rare < few || y0 < top - 40 || y0 > 500) continue
            val x0 = wrap(f.x * wide + f.way * clock * f.speed * (1 + this[Pace.Sped] + this[Pace.Night] * 2) + drift(0.06f), wide + 180) - 90
            val shine = smooth(0.15f, 0.5f, told) * lit
            val color = mix(mix(hex(0xB0D6E2), hex(0x3C6482), told), mix(accent, WHITE, 0.3f), 0.2f + shine)
            if (shine > 0.1f) b.lamp(x0, y0, 70f, accent, 0.24f * shine)
            for (i in 0 until f.count) {
                shy(x0 + sin(i * 2.4f + f.phase) * 36 + sin(clock * 0.9f + i) * 4, y0 + cos(i * 1.7f + f.phase) * 19 + sin(clock * 1.3f + i * 2) * 3, 86f)
                fish(shyX, shyY, f.size * (0.8f + i % 3 * 0.16f), f.way, if (this[Pace.Sped] > 0.05f) mix(color, REEF[(chance(i + f.count) * 3.99f).toInt()], this[Pace.Sped] * 0.9f) else color, i.toFloat())
            }
        }
    }

    /** O contorno da baleia, também usado pela de estrelas. */
    fun whaleShape(flap: Float) {
        b.go(-92f, 2f)
        b.bend(-88f, -34f, -20f, -42f, 34f, -22f)
        b.bend(70f, -10f, 92f, -4f, 112f, flap * 0.6f)
        b.to(140f, -16 + flap)
        b.curve(132f, flap, 142f, 14 + flap)
        b.to(110f, flap * 0.6f + 6)
        b.bend(70f, 16f, 34f, 34f, -20f, 30f)
        b.bend(-62f, 28f, -90f, 20f, -92f, 2f)
    }

    fun whale() = with(sea) {
        if (this[Pace.Ultra] + this[Pace.Slowed] + this[Pace.Super] + this[Pace.Day] > 0.5f || this[Air.Mall] > 0.5f || this[Air.Vinyl] > 0.5f) return@with
        val t = (down - whaleAt) / deep * story.seconds / 22 + 0.5f
        if (t <= 0 || t >= 1) return@with
        val a = smooth(0f, 0.12f, t) * (1 - smooth(0.88f, 1f, t)) * 0.85f
        val f = sin(clock * 1.1f) * 9
        val color = mix(mix(above, hex(0x3A709E), 0.5f), dim(second, 0.6f), 0.25f)
        b.at(lerp(wide + 190, -210f, t), up(150f) + t * 70 + sin(clock * 0.6f) * 5, 1.15f) {
            whaleShape(f)
            b.fill(color, a)
            b.go(-26f, 20f)
            b.curve(-8f, 46 + f * 0.6f, 18f, 52 + f)
            b.curve(12f, 30f, 4f, 18f)
            b.fill(dim(color, 0.85f), a)
            for (i in 0 until 6) {
                b.go(-86f + i * 4, 8f + i * 3)
                b.curve(-52f, 18 + i * 2.4f, -18f + i * 3, 16 + i * 2.2f)
                b.wire(hex(0xBEE1F0), 0.28f * a, 1f)
            }
            b.dot(-64f, -4f, 1.9f, hex(0xE6F5FF), a)
        }
    }

    fun angler() = with(sea) {
        val y0 = screen(anglerAt)
        if (y0 < top - 60 || y0 > 480 || this[Pace.Sped] + this[Pace.Super] + this[Pace.Ultra] > 0.5f || this[Air.Mall] > 0.5f) return@with
        val wag = sin(clock * 4) * 3
        b.at(wide * 0.783f + sin(clock * 0.5f) * 10 + drift(0.1f), y0 + sin(clock * 0.9f) * 5) {
            b.lamp(-40f, -26f, 62f, hex(0xBEFFD6), 0.8f * (0.6f + 0.4f * now.pulse))
            b.oval(0f, 0f, 29f, 21f, Sea.DARK)
            b.go(24f, 0f)
            b.to(46f, -13 + wag)
            b.to(44f, 13 + wag)
            b.fill(Sea.DARK)
            b.go(-8f, -18f)
            b.curve(-26f, -44f, -40f, -27f)
            b.wire(Sea.DARK, 1f, 2f)
            b.dot(-40f, -26f, 4f, hex(0xE9FFE4))
            for (i in 0 until 6) {
                b.go(-24 + i * 4.4f, 1 + i * 1.1f)
                b.to(-22 + i * 4.4f, 7 + i * 0.7f)
                b.to(-20 + i * 4.4f, 2.2f + i * 1.1f)
                b.fill(hex(0xEAF6EA))
            }
            b.dot(-12f, -8f, 3.6f, hex(0xFFF7C9))
            b.dot(-13f, -8f, 1.6f, BLACK)
        }
    }

    // ---- o fundo e o tesouro ----

    /** O quanto o baú está aberto, passando um pouco do ponto. */
    private fun open(): Float {
        val o = smooth(0.955f, 0.992f, sea.told)
        return if (o <= 0) 0f else 1 - kotlin.math.exp(-o * 6) * cos(o * 9)
    }

    /** A capa sai do baú: [cover] pinta ela no lugar (x, y, lado e giro). */
    inline fun seabed(cover: (Float, Float, Float, Float) -> Unit) {
        val y0 = sea.screen(sea.deep + sea.bed)
        if (y0 > 500 || sea[Pace.Ultra] >= 0.5f && sea.told < 0.9f) return
        val cx = sea.wide * 0.661f + sea.drift(0.16f)
        val open = sand(y0, cx)
        if (open > 0.02f) cover(cx, y0 - 40 - 28 * open + sin(sea.clock * 1.4f) * 3, 62 * open, sin(sea.clock * 0.9f) * 0.06f)
        chest(cx, y0 - 4, open)
    }

    fun sand(y0: Float, cx: Float): Float = with(sea) {
        val open = open()
        val cy = y0 - 4
        b.lamp(cx, cy - 30, 150 * open + 10, mix(accent, hex(0xFFD882), 0.5f), 0.75f * open)
        shade.of(y0 - 12, mix(mix(hex(0x5C5C68), second, 0.2f), above, 0.3f), y0 + 90, BG)
        b.drape()
        var px = -20f
        while (px <= wide + 20) {
            b.drape(px, y0 - sin(px * 0.025f + 1) * 5 - sin(px * 0.06f) * 2, shade, 600f)
            px += 10
        }
        if (open > 0.02f) {
            val high = cy - 36 - 28 * open + sin(clock * 1.4f) * 3
            for (i in 0 until 9) {
                val q = i / 9f * 2 * PI + clock * 0.25f
                b.beam(cx, high, cx + cos(q) * 120, high + sin(q) * 120, cx + cos(q + 0.2f) * 120, high + sin(q + 0.2f) * 120, fade(hex(0xFFE296), 0.3f * open))
            }
        }
        open
    }

    fun chest(cx: Float, cy: Float, open: Float) {
        val gold = hex(0xE6B250)
        b.at(cx, cy) {
            b.card(-31f, -22f, 31f, 8f, 4f, hex(0x5A3520))
            b.box(-31f, -22f, 31f, -18.6f, gold)
            b.box(-22f, -22f, -17f, 8f, gold)
            b.box(17f, -22f, 22f, 8f, gold)
            b.box(-6f, -19f, 6f, -7f, gold)
            b.dot(0f, -13.5f, 2f, hex(0x3A2010))
            b.at(0f, -22f, 1f, lerp(1f, -0.75f, open.coerceIn(0f, 1f)), 0f) {
                b.go(-31f, 0f)
                b.bend(-31f, -22f, 31f, -22f, 31f, 0f)
                b.fill(hex(0x6B4027))
                b.box(-31f, -3f, 31f, 0f, gold)
            }
        }
    }

    // ---- a neve do mar ----

    fun snow() = with(sea) {
        val fast = this[Pace.Sped] * 200 + this[Pace.Night] * 230
        val a = (0.3f + 0.4f * smooth(0.1f, 0.5f, told)) * (1 - this[Air.Water] * 0.5f)
        for (i in 0 until (80 * wide / 360).toInt()) {
            val z = 0.35f + chance(i + 500) * 0.9f
            val y0 = top + wrap(chance(i + 300) * 800 - down * z * 1.2f - clock * (5 + fast) * z, 470 - top)
            val x0 = wrap(chance(i + 100) * wide + sin(clock * 0.5f + i) * 8 + drift(z * 0.35f) + this[Air.Storm] * clock * 120 * z, wide + 10) - 5
            if (fast > 30) b.line(x0, y0, x0, y0 + fast * 0.06f * z, 0.8f * z, fade(hex(0xD7F0FF), a * 0.5f)) else b.spark(x0, y0, z * (1 + 0.5f * now.pulse), hex(0xD7EEFA), a * z)
        }
    }

    companion object {
        val SIDES = booleanArrayOf(true, false)
        val PHONK = intArrayOf(hex(0xBE1834), hex(0x78102C), hex(0xE63C3C))
        val REEF = intArrayOf(hex(0xFF7860), hex(0xFFCE54), hex(0xFF7ABE), hex(0x78F0BE))
    }
}
