package com.slowcore.nativo.ui.backdrop.world

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** N7.6: o que cada ambiente põe atrás das montanhas e em volta da lua do Mundo da Música. */
internal class Places(private val world: World) {
    private val b = world.brush
    private val now = world.now
    private val shade = Shade()

    // ---- Shopping Vazio: teto de vidro, dois andares de lojas fechadas e letreiros que ainda piscam ----

    fun mall(a: Float) = with(world) {
        b.ghost(a) {
            val steel = mix(above, hex(0xBE96E6), 0.3f)
            val wall = mix(above, hex(0x341854), 0.6f)
            val x0 = wide / 2
            for (i in -7..7) b.line(x0 + i * 13, 205f, x0 + i * 92, -30f, 1.4f, fade(steel, 0.34f))
            for (i in 0 until 6) {
                val y = 196 - i * i * 7.5f - i * 9
                b.go(-10f, y + 18)
                b.curve(x0, y - 16, wide + 10, y + 18)
                b.wire(steel, 0.3f, 1.2f)
            }
            val o = from * 0.32f
            for (i in floor((o - SHOP) / SHOP).toInt()..floor((o + wide + 20) / SHOP).toInt()) shop(i, i * SHOP - o, steel, wall)
        }
    }

    private fun shop(i: Int, x: Float, steel: Int, wall: Int) = with(world) {
        val neon = NEONS[Math.floorMod(i * 7, NEONS.size)]
        val on = if (chance(i + 20) < 0.2f) (if (sin(clock * 21 + i) * sin(clock * 3.1f + i) > 0.2f) 1f else 0.25f) else 0.72f + 0.28f * now.pulse
        b.box(x, 204f, x + SHOP, 300f, wall, mix(wall, low, 0.16f))
        b.box(x, 300f, x + SHOP, 414f, mix(wall, World.BLACK, 0.25f), mix(wall, low, 0.34f))
        for (floor in 0..1) {
            val y = if (floor == 0) 222f else 318f
            val high = if (floor == 0) 66f else 84f
            val lit = 0.12f + 0.3f * chance(i * 3 + y.toInt())
            b.go(x + 16, y + high)
            b.to(x + 16, y + 24)
            b.curve(x + 18, y, x + SHOP / 2 + 3, y)
            b.curve(x + SHOP - 12, y, x + SHOP - 10, y + 24)
            b.to(x + SHOP - 10, y + high)
            b.fill(shade.of(y, fade(mix(neon, World.BLACK, 0.5f), lit + 0.12f), y + high, fade(mix(neon, World.BLACK, 0.2f), lit)))
            b.wire(mix(neon, WHITE, 0.2f), 0.24f, 1.2f)
            for (j in 1..3) b.bar(x + 17.5f + j * 18, y + 4, x + 18.5f + j * 18, y + high, neon, 0.1f)
        }
        // o guarda-corpo do segundo andar
        b.line(x, 286f, x + SHOP, 286f, 2f, fade(mix(steel, WHITE, 0.2f), 0.6f))
        for (j in 0..8) b.bar(x + j * 11.6f, 286f, x + j * 11.6f + 1, 300f, mix(steel, WHITE, 0.1f), 0.35f)
        b.line(x, 302f, x + SHOP, 302f, 1.6f, fade(neon, 0.75f * on))
        val sx = x + SHOP / 2 + 3
        val sy = if (i % 2 != 0) 262f else 352f
        b.lamp(sx, sy, 48f, neon, 0.6f * on)
        b.at(sx, sy) { sign(Math.floorMod(i, 5), mix(neon, WHITE, 0.45f), on) }
    }

    private fun sign(kind: Int, color: Int, a: Float) {
        when (kind) {
            0 -> {
                b.go(-6f, 8f)
                b.to(-6f, -10f)
                b.to(8f, -13f)
                b.to(8f, 5f)
                b.wire(color, a, 2.2f)
                b.ring(-9.5f, 8f, 3.5f, 3.5f, 2.2f, fade(color, a))
                b.ring(4.5f, 5f, 3.5f, 3.5f, 2.2f, fade(color, a))
            }
            1 -> {
                b.go(0f, 10f)
                b.bend(-18f, -2f, -10f, -15f, 0f, -6f)
                b.bend(10f, -15f, 18f, -2f, 0f, 10f)
                b.wire(color, a, 2.2f)
            }
            2 -> {
                b.go(0f, 12f)
                b.to(0f, 5f)
                b.to(-13f, -9f)
                b.to(13f, -9f)
                b.to(0f, 5f)
                b.wire(color, a, 2.2f)
                b.line(-7f, 12f, 7f, 12f, 2.2f, fade(color, a))
                b.line(4f, -9f, 9f, -17f, 2.2f, fade(color, a))
            }
            3 -> {
                // CINE, letra por letra
                val c = fade(color, a)
                b.path()
                b.arc(-15f, 0f, 5f, 6.5f, -0.9f, 0.9f - TAU)
                b.wire(color, a, 1.8f)
                b.line(-6f, -6.5f, -6f, 6.5f, 1.8f, c)
                b.go(-1f, 6.5f)
                b.to(-1f, -6.5f)
                b.to(7f, 6.5f)
                b.to(7f, -6.5f)
                b.wire(color, a, 1.8f)
                b.go(19f, -6.5f)
                b.to(12f, -6.5f)
                b.to(12f, 6.5f)
                b.to(19f, 6.5f)
                b.wire(color, a, 1.8f)
                b.line(12f, 0f, 17.5f, 0f, 1.8f, c)
            }
            else -> {
                b.path()
                b.arc(0f, -2f, 11f, 11f, 0.3f, TAU - 0.3f)
                b.wire(color, a, 2.2f)
                b.line(-5f, -2f, 5f, -2f, 2.2f, fade(color, a))
            }
        }
    }

    // ---- Tempestade: a cada raio aparece quem estava ali o tempo todo ----

    fun colossus(a: Float) = with(world) {
        val x = hero + 164 - sin(clock * 0.05f) * 16
        val sway = sin(clock * 0.45f)
        val flash = min(1f, bolt * 1.2f)
        val color = mix(mix(low, middle, 0.75f), hex(0x05070C), lerp(0.42f, 0.96f, flash))
        val seen = a * lerp(0.42f, 1f, flash)
        b.at(x, 392 + sway * 3, turn = sway * 0.012f) {
            b.ghost(seen) {
                b.go(-84f, 20f)
                b.bend(-88f, -60f, -94f, -104f, -70f, -140f)
                b.bend(-58f, -164f, -36f, -168f, -20f, -172f)
                b.bend(-24f, -190f, -17f, -212f, 1f, -213f)
                b.bend(20f, -212f, 27f, -190f, 21f, -172f)
                b.bend(40f, -168f, 62f, -162f, 73f, -138f)
                b.bend(94f, -100f, 90f, -60f, 86f, 20f)
                b.fill(color)
                // chifres de árvore seca
                for (s in SIDES) {
                    b.go(s * 9, -208f)
                    b.curve(s * 22, -220f, s * 21, -240f)
                    b.wire(color, 1f, 3.4f)
                    b.go(s * 19, -222f)
                    b.curve(s * 32, -226f, s * 36, -238f)
                    b.wire(color, 1f, 3f)
                    b.line(s * 21, -232f, s * 13, -243f, 3f, color)
                }
            }
            val e = a * (0.35f + 0.35f * now.pulse + 0.4f * flash) * if (sin(clock * 0.8f) > -0.94f) 1f else 0.05f
            for (s in SIDES) {
                b.lamp(s * 7.5f + 1, -192f, 15 + 6 * now.kick, accent, e)
                b.dot(s * 7.5f + 1, -192f, 2.1f, mix(accent, WHITE, 0.55f), e + 0.15f)
            }
        }
    }

    private val boltPath = FloatArray(20)

    fun strike() = with(world) {
        if (bolt < 0.03f) return@with
        var x = boltX
        val y0 = top - 10
        val step = (324 - y0) / 9
        for (i in 0..9) {
            boltPath[i * 2] = x
            boltPath[i * 2 + 1] = y0 + i * step
            x += (chance(boltSeed + (i) * 3) - 0.5f) * 56
        }
        fun trunk(color: Int, a: Float, width: Float) {
            b.path()
            for (i in 0..9) b.to(boltPath[i * 2], boltPath[i * 2 + 1])
            b.wire(color, a, width)
        }
        fun branch(i: Int, n: Int, side: Float) {
            var bx = boltPath[i * 2]
            var by = boltPath[i * 2 + 1]
            b.go(bx, by)
            for (j in 0 until n) {
                bx += side * (8 + chance(boltSeed + j + i) * 20)
                by += 12 + chance(boltSeed + j * 7) * 14
                b.to(bx, by)
            }
            b.wire(WHITE, bolt * 0.7f, 1.2f)
        }
        b.light {
            b.lamp(boltPath[8], boltPath[9], 210f, hex(0xAABEFF), bolt * 0.55f)
            trunk(hex(0x96AAFF), bolt * 0.4f, 9f)
            trunk(WHITE, bolt, 2.3f)
            branch(3, 4, -1f)
            branch(5, 3, 1f)
        }
    }

    // ---- Show ao Vivo: canhões de luz atrás das montanhas, um por batida ----

    fun beams(a: Float) = with(world) {
        val n = (7 * wide / 360).toInt()
        b.light {
            for (k in 0 until n) {
                val x = -10f + k * 63
                val on = if (Math.floorMod(now.count + k * 3, 4) == 0) 1f else if (Math.floorMod(now.count + k, 2) == 1) 0.42f else 0.22f
                val turn = sin(now.beat * 0.39f + k * 1.9f) * 0.5f + (wide / 2 - x) * 0.0016f * 360 / wide
                val color = if (k % 2 == 1) accent else mix(second, WHITE, 0.15f)
                val power = a * (on * (0.24f + 0.42f * now.pulse * now.force) + 0.3f * now.burst)
                b.at(x, 398f, turn = turn) {
                    val none = color and 0xFFFFFF
                    // o meio forte e as beiradas sumindo
                    b.patch(-41f, -420f, 0f, -420f, -6f, 0f, 0f, 0f, none, none, none, fade(color, power))
                    b.patch(0f, -420f, 41f, -420f, 0f, 0f, 6f, 0f, none, none, fade(color, power), none)
                    b.patch(-22f, -420f, 22f, -420f, -3f, 0f, 3f, 0f, none, none, fade(color, power * 0.5f), fade(color, power * 0.5f))
                }
                b.lamp(x, 392f, 46f, color, power)
            }
        }
    }

    // ---- Fita Cassete: os rolos esvaziam e enchem conforme a música anda ----

    /** Em volta da lua, na medida dela. */
    fun reels(a: Float) = with(world) {
        val left = lerp(27f, 62f, sqrt(1 - told))
        val right = lerp(27f, 62f, sqrt(told))
        val shell = mix(above, World.BLACK, 0.35f)
        val hub = mix(accent, WHITE, 0.72f)
        b.at(moonX, moonY, moonSize) {
            b.ghost(a) {
                for (k in 0..1) {
                    val r = if (k == 0) left else right
                    val turn = spin * 1.5f * 28 / r
                    b.at(if (k == 0) -REEL_X else REEL_X, REEL_Y) {
                        b.oval(0f, 0f, 70f, 70f, shell, 0.5f)
                        b.ring(0f, 0f, 70f, 70f, 1.4f, fade(mix(low, WHITE, 0.35f), 0.35f))
                        b.ellipse(0f, 0f, r, r, TAPE)
                        var i = 27f
                        while (i < r) {
                            b.ring(0f, 0f, i, i, 0.8f, fade(hex(0x965C50), 0.35f))
                            i += 7
                        }
                        b.path()
                        b.arc(0f, 0f, r, r, turn * 0.3f, turn * 0.3f + 1.4f)
                        b.wire(hex(0xBE7864), 0.6f, 1.2f)
                        b.ellipse(0f, 0f, 23f, 23f, hub)
                        val dark = mix(above, World.BLACK, 0.3f)
                        for (j in 0 until 6) b.at(0f, 0f, turn = turn + j * TAU / 6) { b.bar(-2.6f, -22f, 2.6f, -14f, dark) }
                        b.ellipse(0f, 0f, 8.5f, 8.5f, dark)
                        for (j in 0 until 3) b.at(0f, 0f, turn = turn + j * TAU / 3) { b.bar(-1.5f, -9f, 1.5f, -4.6f, hub) }
                    }
                }
                // a fita passa por trás da lua, de um rolo ao outro
                val y = -92 + sin(clock * 3) * 2 * (1 + now.kick * 2)
                for (i in 0..1) {
                    b.go(-REEL_X - 20, REEL_Y - left + 4 - i)
                    b.curve(0f, y - i, REEL_X + 20, REEL_Y - right + 4 - i)
                    b.wire(if (i == 0) TAPE else hex(0xBE7864), if (i == 0) 1f else 0.7f, if (i == 0) 3.4f else 1f)
                }
            }
        }
    }

    /** O sol listrado, atrás da capa. */
    fun sunset(a: Float) {
        val r = 96f
        shade.of(-r, hex(0xFFD95E), 0f, hex(0xFF7A5C)).add(r, hex(0xE0318C))
        b.ghost(a) {
            for (i in 0 until 13) {
                val y = max(-r, -r + i * 15 - 3)
                val end = min(r, -r + i * 15 - 3 + 15.4f - max(0f, (i - 4) * 1.35f))
                var from = y
                while (from < end - 0.05f) {
                    val to = min(end, from + if (abs(from) > 70) 2f else 6f)
                    val w0 = sqrt(max(0f, r * r - from * from))
                    val w1 = sqrt(max(0f, r * r - to * to))
                    b.patch(-w0, from, w0, from, -w1, to, w1, to, shade.at(from), shade.at(from), shade.at(to), shade.at(to))
                    from = to
                }
            }
        }
        b.light { b.lamp(0f, 0f, 170f, hex(0xFF6E78), 0.3f * a) }
    }

    // ---- 8D Audio: uma luz dá a volta no viajante no mesmo passo do som ----

    fun orbit(a: Float, front: Boolean) = with(world) {
        val t = pan
        val reach = min(wide / 2 - 4, 176f)
        val x0 = if (landscape) hero + 48 else wide / 2
        orbZ = sin(t)
        orbX = x0 + cos(t) * reach
        orbY = 296 + orbZ * 52
        if (orbZ > 0 != front) return@with
        b.light {
            for (i in 22 downTo 0) {
                val u = t - i * 0.055f
                val z = sin(u)
                b.lamp(x0 + cos(u) * reach, 296 + z * 52, (22 - i * 0.72f) * (1 + 0.45f * z), if (i < 6) mix(accent, WHITE, 0.4f) else accent, a * (1 - i / 23f) * 0.4f)
            }
            b.lamp(orbX, orbY, 58 * (1 + 0.4f * orbZ), mix(accent, WHITE, 0.3f), a * (0.36f + 0.34f * now.pulse))
            b.dot(orbX, orbY, 4.4f * (1 + 0.35f * orbZ) * (1 + 0.4f * now.kick), WHITE, a)
        }
    }

    // ---- Bass Boosted: a lua é um alto-falante, e o cone empurra a cada pancada ----

    private val coneStops = floatArrayOf(0.58f, 0.82f, 0.91f, 0.955f, 1f)
    private val coneTones = IntArray(5)

    fun speaker(a: Float) = with(world) {
        val k = now.kick
        val r = 104 + 4 * k
        b.ghost(a) {
            coneStops[1] = 0.82f + 0.05f * k
            coneTones[0] = hex(0x0A090E)
            coneTones[1] = mix(hex(0x181620), accent, 0.12f + 0.35f * k)
            coneTones[2] = hex(0x0B0A10)
            coneTones[3] = mix(hex(0x2C2838), accent, 0.3f * k)
            coneTones[4] = hex(0x0A0A0F)
            b.halo(0f, 0f, coneStops, coneTones, r, 1f, 5)
            b.ring(0f, 0f, r - 15 + k * 2, r - 15 + k * 2, 9f, mix(hex(0x464256), accent, 0.25f))
            b.path()
            b.arc(0f, 0f, r - 18 + k * 2, r - 18 + k * 2, PI * 1.05f, PI * 1.85f)
            b.wire(mix(hex(0x807A96), accent, 0.4f), 0.8f, 1.4f)
            for (i in 0 until 20) {
                val c = cos(i * TAU / 20)
                val s = sin(i * TAU / 20)
                b.line(c * 65, s * 65, c * (r - 21), s * (r - 21), 1.4f, 0x7F08070B)
            }
            b.ring(0f, 0f, r, r, 2f, fade(mix(accent, WHITE, 0.3f), 0.35f + 0.6f * k))
            for (i in 0 until 8) {
                val t = i * TAU / 8 + 0.39f
                b.dot(cos(t) * (r - 5), sin(t) * (r - 5), 1.9f, hex(0x9692AA), 1f)
            }
            for (i in 0..2) {
                val t = now.ageOf(i) / rate
                if (t !in 0f..0.9f) continue
                b.ring(0f, 0f, r + t * 150, r + t * 150, 2.4f * (1 - t), fade(accent, (1 - t / 0.9f) * 0.5f * now.strengthOf(i)))
            }
        }
    }

    // ---- Lo-Fi / Vinil: a lua gira como disco, com o braço da agulha andando junto com a música ----

    fun record(a: Float) = with(world) {
        val r = 112f
        b.oval(0f, 0f, r, r, hex(0x0D0B0D), a)
        var i = 68f
        while (i < r - 2) {
            b.ring(0f, 0f, i, i, 0.8f, fade(hex(0x786054), 0.24f * a))
            i += 5.4f
        }
        b.ring(0f, 0f, r, r, 1.2f, fade(hex(0xFFD6A0), 0.4f * a))
        val shine = fade(hex(0xFFDCAA), 0.2f * a)
        val none = shine and 0xFFFFFF
        for (s in 0..1) b.at(0f, 0f, turn = s * PI - 0.6f + sin(spin * 2.2f) * 0.05f) {
            b.patch(62f, -14f, r, -26f, 62f, 0f, r, 0f, none, none, shine, shine)
            b.patch(62f, 0f, r, 0f, 62f, 14f, r, 26f, shine, shine, none, none)
        }
    }

    fun arm(a: Float) = with(world) {
        val r = lerp(108f, 70f, told)
        val x0 = 134f
        val y0 = -94f
        val x = cos(0.55f) * r
        val y = sin(0.55f) * r + sin(spin * 3.4f) * 0.7f
        val cream = hex(0xECDCC8)
        b.go(x0, y0 + 2)
        b.curve(x0 + 4, y - 40, x + 16, y - 6)
        b.to(x, y + 2)
        b.wire(hex(0x1E1818), 0.5f * a, 6f)
        b.go(x0, y0)
        b.curve(x0 + 4, y - 42, x + 16, y - 8)
        b.to(x + 2, y)
        b.wire(cream, a, 2.6f)
        b.dot(x0, y0, 10f, hex(0x342A2A), a)
        b.dot(x0, y0, 5f, cream, a)
        b.at(x + 4, y - 1, turn = 2.5f) {
            b.line(-8f, 0f, 6f, 0f, 8f, fade(hex(0x282022), a))
            b.line(-8f, 0f, -5f, 0f, 8f, fade(accent, a))
        }
    }

    // ---- Phonk Drive: a cidade ao longe é um equalizador ----

    fun city(a: Float) = with(world) {
        val o = from * 0.38f
        val color = mix(ground, hex(0x24061C), 0.6f)
        for (i in floor((o - BLOCK) / BLOCK).toInt()..floor((o + wide + 10) / BLOCK).toInt()) {
            val x = i * BLOCK - o
            val tall = i % 5 == 0
            val h = 34 + chance(i) * 74 + chance(i * 3) * if (tall) 44 else 8
            val y = 388 - h
            b.box(x, y, x + BLOCK + 0.4f, y + h + 30, fade(mix(color, low, 0.1f), a), fade(mix(color, low, 0.42f), a))
            if (tall) b.bar(x + 7.4f, y - 16, x + 8.6f, y, mix(color, low, 0.2f), a)
            val n = (h / 8).toInt()
            val level = n * (0.12f + 0.5f * now.force * (0.5f + chance(i + 99)) + 0.55f * now.kick * abs(sin(i * 1.7f + now.hit))).coerceIn(0f, 1f)
            for (j in 0 until n - 1) {
                val on = j < level
                val shown = if (on) 0.9f else if (chance(i * 31 + j) > 0.72f) 0.32f else 0.05f
                if (!on && shown < 0.1f) continue
                val tone = fade(if (on) mix(hex(0xFF466E), accent, j / n.toFloat()) else hex(0xFFBE8C), a * shown)
                b.box(x + 3.5f, 382f - j * 8, x + 6.9f, 385.6f - j * 8, tone)
                b.box(x + 10, 382f - j * 8, x + 13.4f, 385.6f - j * 8, tone)
            }
        }
    }

    // ---- Rádio Antigo: um dirigível cruza o céu, com as janelas acesas na batida ----

    fun airship(a: Float) = with(world) {
        val color = mix(ground, middle, 0.25f)
        b.at(wrap(-clock * 7 + 250, wide + 200) - 100, up(112f) + sin(clock * 0.6f) * 4) {
            b.go(-46f, 0f)
            b.bend(-38f, -20f, 24f, -20f, 44f, -2f)
            b.to(44f, 2f)
            b.bend(24f, 20f, -38f, 18f, -46f, 0f)
            b.fill(color, a)
            b.go(34f, -6f)
            b.to(54f, -17f)
            b.to(52f, 16f)
            b.to(34f, 6f)
            b.fill(color, a)
            b.bar(-15f, 14f, 9f, 21f, color, a)
            for (i in 0 until 4) b.bar(-12.5f + i * 5.4f, 16f, -9.5f + i * 5.4f, 18.6f, hex(0xFFE2AA), a * (0.4f + 0.6f * now.pulse))
            for (d in -1..1) {
                b.go(-44f, d * 0.9f)
                b.curve(0f, d * 13.5f, 44f, d * 1.35f)
                b.wire(mix(color, WHITE, 0.18f), a * 0.6f, 0.8f)
            }
        }
    }

    companion object {
        val SIDES = floatArrayOf(-1f, 1f)
        const val SHOP = 104f
        const val BLOCK = 17f
        const val REEL_X = 106f
        const val REEL_Y = 80f
        val TAPE = hex(0x2E1A1E)
        val NEONS = intArrayOf(hex(0xFF5FB9), hex(0x5AE6FF), hex(0xFFCD5F), hex(0x967DFF))
    }
}
