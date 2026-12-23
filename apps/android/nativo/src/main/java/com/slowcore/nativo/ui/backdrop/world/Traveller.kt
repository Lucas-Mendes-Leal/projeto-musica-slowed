package com.slowcore.nativo.ui.backdrop.world

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * N7.6: o viajante do Mundo da Música. Vai a pé, de bicicleta (Sped Up), levado pela lanterna (Super Slowed) ou de carro
 * (Phonk), sempre no passo da batida, com o que cada ambiente pede: guarda-chuva, capacete, fone, chapéu.
 */
internal class Traveller(private val world: World) {
    enum class Way { Walk, Float, Bike, Car }

    private val b = world.brush
    private val now = world.now
    private val scarf = mix(world.accent, WHITE, 0.2f)
    private val shade = Shade()
    private var way = Way.Walk
    private var want = Way.Walk
    private var since = 1f
    private var puff = GONE

    /** Onde ele pisa agora. */
    var y = 350f
        private set

    /** Está trocando de jeito, ou a nuvenzinha da troca ainda está no ar. */
    val busy: Boolean get() = way != want || since < 0.65f || puff < GONE
    val walking: Boolean get() = way == Way.Walk

    fun step(seconds: Float) {
        val next = wanted()
        if (next != want) {
            want = next
            if (want != way) since = 0f
        }
        since += seconds
        if (way != want && since > 0.2f) {
            way = want
            puff = 0f
        }
        if (puff < GONE) puff += seconds
    }

    /** Sem animação, a troca é na hora. */
    fun snap() {
        want = wanted()
        way = want
        since = 1f
        puff = GONE
    }

    private fun wanted() = if (world[Air.Phonk] > 0.5f) Way.Car else if (world.deep > 0.5f) Way.Float else if (world.sped > 0.5f) Way.Bike else Way.Walk

    /** Some encolhendo e volta passando um pouco do tamanho. */
    private fun grown(): Float {
        if (way != want) return 1 - since / 0.2f
        if (since >= 0.65f) return 1f
        val u = ((since - 0.2f) / 0.4f).coerceIn(0f, 1f) - 1
        return 1 + 2.2f * u * u * u + 1.2f * u * u
    }

    fun draw(moving: Float) = with(world) {
        val span = if (way == Way.Car) 20f else if (way == Way.Bike) 13f else 7f
        val x = hero
        val left = land(x - span)
        val right = land(x + span)
        y = if (way == Way.Walk) land(x) + 0.5f else (left + right) / 2 + if (way == Way.Car) 1.5f else 0.5f
        val slope = ((right - left) / (2 * span)).coerceIn(-0.7f, 0.7f) * if (way == Way.Walk) 0.22f else 0.8f
        company(x, moving)
        b.lamp(x + 12, y - 22, 74 + 8 * now.pulse, hex(0xFFC470), (0.16f + 0.3f * dark) * (1 - this[Air.Mall] * 0.3f))
        val k = grown()
        if (slowed > 0.04f && way == Way.Walk) {
            // o eco do Slowed: cópias dele que chegam atrasadas
            val before = stride
            for (i in 3 downTo 1) {
                stride = before - i * 0.55f
                val ex = x - i * 17
                b.ghost(slowed * (0.34f - 0.09f * i)) { b.at(ex, land(ex) + 0.5f - i * 2, SIZE * (1 + i * 0.05f)) { walk(moving, plain = true) } }
            }
            stride = before
        }
        if (night > 0.04f) b.light {
            for (i in 0..2) {
                val color = if (i == 0) hex(0xFF5ABE) else if (i == 1) hex(0x6EE1FF) else mix(accent, WHITE, 0.3f)
                b.begin()
                for (j in 0..18) {
                    val q = j * 7f
                    val ty = land(x - 4 - q) - 13 - i * 6 + sin(q * 0.05f - clock * 9 + i) * 3
                    val tone = fade(color, 0.5f * night * (1 - j / 18f))
                    b.row(x - 4 - q, ty - 1.1f, x - 4 - q, ty + 1.1f, tone, tone)
                }
            }
        }
        if (k > 0.02f) b.at(x, y, SIZE * k, slope) {
            when (way) {
                Way.Walk -> walk(moving)
                Way.Float -> float()
                Way.Bike -> bike(moving)
                Way.Car -> car(moving)
            }
        }
        if (puff < GONE) {
            val u = puff / GONE
            for (i in 0 until 9) {
                val q = i / 9f * TAU
                b.lamp(x + cos(q) * (10 + u * 36), y - 22 + sin(q) * (8 + u * 24), 14 + u * 12, mix(low, WHITE, 0.6f), (1 - u) * 0.6f)
            }
        }
    }

    // ---- o corpo ----

    private fun legs(hx: Float, hy: Float, moving: Float, swing: Float, lift: Float) {
        for (side in 1 downTo 0) {
            val f = world.stride + side * PI
            val a = sin(f) * swing * moving
            val k = max(0f, cos(f)) * lift * moving
            val kx = hx + sin(a + k * 0.55f) * 5.1f
            val ky = hy + cos(a + k * 0.55f) * 5.1f
            val fx = kx + sin(a - k) * 5.2f
            val fy = ky + cos(a - k) * 5.2f
            b.limb(2.4f, DARK, hx, hy, kx, ky, fx, fy)
            b.limb(2.2f, DARK, fx, fy, fx + 1.7f, fy - 0.1f)
        }
    }

    private fun wrapScarf(x: Float, y: Float, long: Float, lift: Float) {
        val t = world.clock * 6
        val w = 0.35f + world.wind
        b.go(x, y)
        b.curve(x - long * 0.35f, y - 1 + lift * 0.2f, x - long * 0.62f, y + lift * 0.6f + sin(t) * 1.7f * w)
        b.curve(x - long * 0.8f, y + lift * 0.8f + 1, x - long, y + lift + sin(t + 1.4f) * 2.8f * w)
        b.wire(scarf, 1f, 2.5f)
    }

    private fun lantern(x: Float, y: Float, swing: Float) = b.at(x, y, turn = swing) {
        b.line(0f, 0f, 0f, 2.4f, 0.8f, DARK)
        b.lamp(0f, 5f, 13 + 4 * now.pulse, hex(0xFFC878), 0.75f)
        b.bar(-1.8f, 2.4f, 1.8f, 7.2f, hex(0xFFE3A6))
        b.line(-2.1f, 2.3f, 2.1f, 2.3f, 1f, DARK)
    }

    /** A cabeça, com o que ela usa em cada ambiente. */
    private fun head(x: Float, y: Float) = with(world) {
        val r = 3.5f
        b.ellipse(x, y, r, r, DARK)
        val phones = max(this[Air.Vinyl], this[Air.Tape])
        if (phones > 0.03f) {
            b.path()
            b.arc(x, y - 0.2f, r + 1.1f, r + 1.1f, PI * 1.04f, PI * 1.96f)
            b.wire(scarf, phones, 1.5f)
            b.oval(x - 0.2f, y + 0.6f, 1.7f, 2.4f, scarf, phones)
        }
        if (this[Air.Radio] > 0.03f) b.at(x, y, this[Air.Radio]) {
            b.go(-3.4f, -2f)
            b.bend(-3.6f, -7.4f, 3.6f, -7.4f, 3.4f, -2f)
            b.fill(DARK)
            b.limb(1.5f, DARK, -5.6f, -1.9f, 5.9f, -1.9f)
            b.line(-3.2f, -2.9f, 3.4f, -2.9f, 1f, scarf)
        }
        if (this[Air.Water] > 0.03f) {
            val a = this[Air.Water]
            val out = r + 3.2f
            b.oval(x, y, out, out, hex(0xBEEBFA), 0.2f * a)
            b.ring(x, y, out, out, 1.1f, fade(hex(0xE1F5FF), 0.8f * a))
            b.path()
            b.arc(x, y, out - 1.7f, out - 1.7f, -1.2f, -0.4f)
            b.wire(WHITE, 0.8f * a, 1f)
            b.line(x - 4, y + out - 1, x + 4, y + out - 1, 2f, fade(mix(DARK, scarf, 0.55f), a))
        }
    }

    /** O guarda-chuva; na tempestade ele vira do avesso. */
    private fun brolly(x: Float, y: Float, a: Float, flipped: Boolean) = b.at(x, y, a, if (flipped) 0.62f + sin(world.clock * 9) * 0.09f else 0.05f + sin(world.clock * 1.7f) * 0.03f) {
        b.line(0f, 0f, 0f, -24f, 1.2f, DARK)
        val shadow = mix(scarf, World.BLACK, 0.24f)
        for (i in 0 until 4) {
            if (!flipped) {
                val x0 = -19 + i * 9.5f
                val x1 = x0 + 9.5f
                b.go(0f, -34f)
                b.curve(x0 * 0.92f, -32f, x0, -20f)
                b.curve((x0 + x1) / 2, -23.4f, x1, -20f)
                b.curve(x1 * 0.92f, -32f, 0f, -34f)
            } else {
                val x0 = -15 + i * 7.5f
                val x1 = x0 + 7.5f
                val f = sin(world.clock * 17 + i) * 1.3f
                b.go(0f, -23f)
                b.curve(x0 * 0.4f, -28f, x0 + 4, -41 + f)
                b.curve((x0 + x1) / 2 + 4, -36f, x1 + 4, -41 - f)
                b.curve(x1 * 0.4f, -28f, 0f, -23f)
            }
            b.fill(if ((i % 2 == 1) != flipped) shadow else scarf)
        }
        if (!flipped) b.line(0f, -34f, 0f, -37f, 1f, DARK)
    }

    // ---- a pé ----

    private fun walk(moving: Float, plain: Boolean = false) = with(world) {
        val run = night
        val hop = this[Air.Water] * max(0f, sin(now.beat * PI * 0.5f)) * 7 * moving
        // no ápice ele pula junto com a batida
        val joy = (6 + 6 * night) * smooth(0.3f, 0.7f, now.burst) * abs(sin(now.beat * PI / 2)) * moving
        val up = abs(cos(stride)) * lerp(0.7f, 2.4f, run) * moving + hop + joy
        b.at(0f, -up, turn = lerp(0.05f, 0.24f, run) + this[Air.Storm] * 0.2f + this[Air.Radio] * sin(stride) * 0.12f) {
            legs(0f, -9.8f, moving, lerp(0.58f, 1.02f, run) * (1 - 0.3f * this[Air.Water]) * (1 - 0.35f * this[Air.Radio]), lerp(0.75f, 1.35f, run))
            val flap = min(1.5f, wind)
            b.go(-1.6f, -21f)
            b.curve(-6 - flap * 3.2f, -13f, -5.2f - flap * 3.6f + sin(stride) * 0.6f, -6.6f)
            b.to(4f, -7f)
            b.curve(4.6f, -15f, 1.8f, -21f)
            b.fill(DARK)
            val rain = this[Air.Rain]
            val storm = this[Air.Storm]
            val cheer = max(this[Air.Concert] * smooth(0.3f, 0.75f, now.force + 0.3f * now.burst), smooth(0.38f, 0.5f, now.burst) * moving) > 0.4f
            if (cheer) {
                val v = sin(now.beat * PI) * 2.2f
                b.limb(1.9f, DARK, -0.6f, -18f, -6 + v, -25f, -5 + v, -31.5f)
            }
            if (this[Air.Radio] > 0.4f) {
                val v = sin(stride) * 4
                b.limb(1.8f, DARK, 0f, -17.5f, -4.5f, -12.8f)
                b.line(-4.5f, -12.8f, -9 - v, 0f, 1.1f, scarf)
            }
            if (max(rain, storm) > 0.04f) {
                b.limb(1.9f, DARK, 0.6f, -18f, 5.4f, -16f, 7f, -19.5f)
                if (!plain) brolly(6.6f, -15.6f, max(rain, storm), storm > rain)
                lantern(-3.6f, -11f, sin(clock * 4) * 0.3f * (1 + storm))
            } else if (cheer) {
                b.limb(1.9f, DARK, 0.8f, -18f, 6f, -24f, 7.6f, -31f)
                lantern(7.6f, -31f, sin(now.beat * PI) * 0.4f)
            } else {
                b.limb(1.9f, DARK, 0.8f, -17.6f, 8.4f, -16.2f)
                lantern(8.4f, -16.2f, sin(stride) * 0.22f)
            }
            head(0.7f, -23.8f)
            wrapScarf(1.4f, -20.4f, 10 + min(1.6f, wind) * 9, (1 - min(1f, wind)) * 6 - this[Air.Water] * 5)
        }
    }

    // ---- Super Slowed: a lanterna virou balão e o leva ----

    private fun float() = with(world) {
        val v = sin(clock * 0.9f)
        val t = clock * 0.8f
        b.at(0f, -20 + v * 4, turn = -0.1f + v * 0.05f) {
            for (i in 0..1) {
                val s = i * 1.7f
                val a = -0.45f + sin(t + s) * 0.24f
                val k = 0.5f + 0.3f * sin(t + s + 1)
                val kx = sin(a) * 5.2f
                val ky = -9.8f + cos(a) * 5.2f
                b.limb(2.4f, DARK, 0f, -9.8f, kx, ky, kx + sin(a - k) * 5.2f, ky + cos(a - k) * 5.2f)
            }
            b.go(-1.6f, -21f)
            b.bend(-7f, -15f, -9f, -9f, -11 + sin(t * 1.3f) * 1.6f, -4 + cos(t) * 1.6f)
            b.curve(-3f, -3.4f, 3.4f, -7.4f)
            b.curve(4.6f, -15f, 1.8f, -21f)
            b.fill(DARK)
            val x = 7 + sin(t * 0.7f) * 2
            val y = -52 + sin(t) * 1.6f
            b.limb(1.9f, DARK, 0.8f, -18f, 4.6f, -24f, 6f, -29.6f)
            b.go(6f, -29.6f)
            b.curve(6.6f, -36f, x, y + 9)
            b.wire(mix(DARK, WHITE, 0.35f), 0.9f, 0.8f)
            b.light { b.lamp(x, y, 34 + 7 * now.pulse, hex(0xFFBE6E), 0.62f) }
            b.go(x - 3.4f, y + 8.6f)
            b.bend(x - 11, y, x - 8, y - 11, x, y - 11.4f)
            b.bend(x + 8, y - 11, x + 11, y, x + 3.4f, y + 8.6f)
            b.fill(hex(0xFFD692))
            for (d in -1..1) {
                b.go(x + d * 1.7f, y + 8.4f)
                b.curve(x + d * 6.8f, y - 2, x, y - 11.2f)
                b.wire(hex(0xE68C50), 0.55f, 0.8f)
            }
            b.limb(1.6f, DARK, x - 3.4f, y + 9, x + 3.4f, y + 9)
            head(0.9f, -24f)
            wrapScarf(1.4f, -20.4f, 17f, -7 + sin(t) * 3)
        }
    }

    // ---- Sped Up: de bicicleta, com uma pipa amarrada na garupa ----

    private fun knee(ax: Float, ay: Float, bx: Float, by: Float, width: Float) {
        val dx = bx - ax
        val dy = by - ay
        val far = min(2 * THIGH - 0.01f, hypot(dx, dy))
        val a = atan2(dy, dx) - acos((far / (2 * THIGH)).coerceIn(-1f, 1f))
        b.limb(width, DARK, ax, ay, ax + cos(a) * THIGH, ay + sin(a) * THIGH, bx, by)
        b.limb(width, DARK, bx, by, bx + 2, by + 0.2f)
    }

    private fun bike(moving: Float) = with(world) {
        val turn = stride * 0.5f
        val spin = clock * 9 * moving
        for (s in Places.SIDES) {
            val x = 0.1f + s * 10.7f
            b.ring(x, -8f, 7.4f, 7.4f, 1.7f, DARK)
            for (i in 0 until 5) b.line(x, -8f, x + cos(spin + i * TAU / 5) * 7, -8 + sin(spin + i * TAU / 5) * 7, 0.6f, fade(mix(DARK, WHITE, 0.4f), 0.55f))
        }
        fun tube(x0: Float, y0: Float, x1: Float, y1: Float) = b.limb(1.5f, scarf, x0, y0, x1, y1)
        tube(-10.6f, -8f, -1f, -7.4f)
        tube(-1f, -7.4f, 6.4f, -16.4f)
        tube(6.4f, -16.4f, -4f, -15.6f)
        tube(-4f, -15.6f, -1f, -7.4f)
        tube(-10.6f, -8f, -4f, -15.6f)
        tube(-4f, -15.6f, -4.6f, -18.4f)
        tube(10.8f, -8f, 6.4f, -16.4f)
        tube(6.4f, -16.4f, 7.4f, -19.4f)
        tube(7.4f, -19.4f, 9.6f, -20f)
        b.limb(2f, DARK, -7.2f, -18.8f, -2.4f, -18.8f)
        for (side in 1 downTo 0) knee(-4.4f, -21.4f, -1 + cos(turn + side * PI) * 3.7f, -7.4f + sin(turn + side * PI) * 3.7f, 2.4f)
        b.go(-6.8f, -20.6f)
        b.curve(-6.4f, -30f, 1.4f, -33f)
        b.to(4f, -31f)
        b.curve(1f, -26f, -2f, -20.4f)
        b.fill(DARK)
        b.limb(1.9f, DARK, 2f, -30.4f, 5.4f, -24.4f, 9f, -20.6f)
        head(4f, -35.6f)
        wrapScarf(1.6f, -32f, 20f, -2f)
        lantern(10.6f, -18.8f, 0.25f + sin(clock * 7) * 0.12f)
        val kx = -58 + sin(clock * 1.3f) * 9
        val ky = -84 + sin(clock * 1.9f) * 8
        b.go(-9f, -17f)
        b.curve(-24f, -40f, kx, ky)
        b.wire(WHITE, 0.4f, 0.7f)
        b.at(kx, ky, turn = -0.5f + sin(clock * 2) * 0.16f) {
            b.go(0f, -12f)
            b.to(9f, 0f)
            b.to(0f, 13f)
            b.to(-9f, 0f)
            b.fill(scarf)
            val other = mix(second, WHITE, 0.4f)
            b.go(0f, -12f)
            b.to(9f, 0f)
            b.to(0f, 0f)
            b.fill(other)
            b.go(0f, 13f)
            b.to(-9f, 0f)
            b.to(0f, 0f)
            b.fill(other)
            b.go(0f, 13f)
            for (i in 1..4) b.to(-i * 4 + sin(clock * 6 + i) * 2.4f, 13f + i * 6)
            b.wire(scarf, 0.9f, 1.2f)
        }
    }

    // ---- Phonk Drive: de carro, com a traseira escapando nos ápices ----

    private fun car(moving: Float) = with(world) {
        val k = now.kick
        val drift = now.burst * 0.2f * sin(clock * 2.2f + 1)
        val paint = mix(hex(0x1A0C18), accent, 0.3f)
        b.light {
            val lamp = fade(hex(0xFFECBE), 0.52f)
            val none = lamp and 0xFFFFFF
            b.patch(26f, -9f, 122f, -22f, 26f, -7f, 122f, -6f, lamp, none, lamp, none)
            b.patch(26f, -7f, 122f, -6f, 26f, -5f, 122f, 10f, lamp, none, lamp, none)
            b.lamp(0f, 1f, 42f, mix(accent, hex(0xFF3282), 0.4f), 0.75f + 0.25f * k, 0.24f)
        }
        for (s in 0..1) for (i in 0 until 7) {
            val u = wrap(clock * (1 + 0.25f * s) + i / 7f, 1f)
            b.lamp(-24 - u * 54, -3 - u * (9 + s * 7), 6 + u * 18, mix(low, WHITE, 0.4f), (1 - u) * (0.16f + 0.55f * now.burst) * moving)
        }
        b.at(0f, -1.6f * k + sin(clock * 13) * 0.25f * moving, turn = -drift * 0.5f) {
            b.go(-30f, -4f)
            b.to(-30.4f, -11f)
            b.curve(-30f, -13.4f, -25f, -13.8f)
            b.to(-19f, -14.2f)
            b.to(-11f, -21.6f)
            b.curve(-9.6f, -22.8f, -7f, -22.8f)
            b.to(5f, -22.4f)
            b.curve(7.6f, -22f, 9.4f, -20f)
            b.to(14f, -14f)
            b.to(26f, -12.2f)
            b.curve(30.4f, -11.2f, 30.6f, -7.6f)
            b.to(30.4f, -3.6f)
            b.to(-30f, -3.6f)
            b.fill(DARK)
            b.go(-30.2f, -11f)
            b.curve(-30f, -13.4f, -25f, -13.8f)
            b.to(14f, -14f)
            b.to(26f, -12.2f)
            b.curve(29.6f, -11.2f, 30.4f, -8.6f)
            b.to(-30.3f, -8.6f)
            b.fill(paint)
            val glass = hex(0xFFBE96)
            b.go(-15.4f, -14.8f)
            b.to(-9.6f, -20.2f)
            b.to(-2.4f, -20.6f)
            b.to(-2.4f, -14.8f)
            b.fill(glass, 0.3f)
            b.go(-0.6f, -14.8f)
            b.to(-0.6f, -20.6f)
            b.to(5.4f, -20.4f)
            b.to(9.8f, -14.8f)
            b.fill(glass, 0.3f)
            b.ellipse(3f, -17.6f, 2.6f, 2.6f, DARK)
            b.limb(2.2f, DARK, -31.4f, -19f, -22.6f, -17.4f)
            b.line(-25.4f, -17.4f, -25f, -13.6f, 1.5f, DARK)
            b.line(-29f, -10.4f, 29f, -10f, 1.4f, mix(paint, WHITE, 0.35f))
            wrapScarf(1f, -18.4f, 24f, -5f)
            b.bar(-30.8f, -11.4f, -28.4f, -8.4f, hex(0xFF3C46))
            b.bar(27f, -10.6f, 30.4f, -7.6f, hex(0xFFF1C9))
            b.light {
                b.lamp(-30f, -10f, 13 + 9 * k, hex(0xFF283C), 0.95f)
                b.line(-31f, -10f, -64 - 10 * now.quick, -10 + drift * 20, 1.5f, fade(hex(0xFF2846), 0.5f * moving), 0xFF2846)
            }
            for (s in Places.SIDES) {
                b.ellipse(s * 18.6f, -4.6f, 5.8f, 5.8f, hex(0x050508))
                b.ellipse(s * 18.6f, -4.6f, 3.4f, 3.4f, mix(paint, WHITE, 0.5f))
                for (i in 0 until 5) {
                    val a = clock * 12 * moving + i * TAU / 5
                    b.line(s * 18.6f, -4.6f, s * 18.6f + cos(a) * 3.2f, -4.6f + sin(a) * 3.2f, 1f, hex(0x140E14))
                }
            }
        }
    }

    // ---- os bichos que acompanham: cada lugar tem o seu ----

    private enum class Beast { Fox, Cat, Dog }

    private fun beast(kind: Beast, x: Float, y: Float, size: Float, phase: Float, color: Int, a: Float) = b.at(x, y, size) {
        val fox = kind == Beast.Fox
        val cat = kind == Beast.Cat
        val hop = if (fox) max(0f, sin(phase)) * 3.4f else abs(sin(phase)) * 0.5f
        b.thin(a)
        b.move(0f, -hop, 1f, if (fox) -cos(phase) * 0.12f else 0f)
        for (i in 0 until 4) {
            val q = phase + if (fox) (if (i < 2) 0.4f else 2.7f) + i % 2 * 0.45f else GAIT[i]
            val an = sin(q) * if (fox) 1f else 0.42f
            val bn = max(0f, cos(q)) * if (fox) 1f else 0.6f
            val hx = if (i < 2) 5.2f else -5.4f
            val kx = hx + sin(an + bn * 0.4f) * 3.6f
            val ky = -6.6f + cos(an + bn * 0.4f) * 3.6f
            b.limb(if (i % 2 == 1) 1.5f else 1.8f, if (i % 2 == 1) mix(color, World.BLACK, if (fox) 0.18f else 0.3f) else color, hx, -6.6f, kx, ky, kx + sin(an - bn) * 3.5f, min(hop, ky + cos(an - bn) * 3.5f))
        }
        b.go(-7.4f, -8.4f)
        b.bend(-6f, -12.4f, 3f, -11.4f, 6.6f, -12.2f)
        b.bend(9f, -10f, 8f, -6.6f, 5.6f, -5.6f)
        b.bend(1f, -6.4f, -3f, -6f, -6.6f, -5.2f)
        b.curve(-8.4f, -6.4f, -7.4f, -8.4f)
        b.fill(color)
        val r = if (cat) 3.2f else 2.8f
        b.ellipse(9.4f, -12.6f, r, r, color)
        if (cat) {
            for (e in EARS) {
                b.go(7.9f + e, -14.6f)
                b.to(9.4f + e, -18.2f)
                b.to(10.9f + e, -14.4f)
                b.fill(color)
            }
            b.go(-7.2f, -8.4f)
            b.bend(-13f, -9f, -11f, -18f, -14 + sin(world.clock * 2.2f) * 4, -21f)
            b.wire(color, 1f, 1.7f)
            b.ellipse(10.7f, -12.9f, 0.7f, 0.7f, hex(0xFFDC78))
        } else {
            b.go(9.6f, -14.8f)
            b.to(15.6f, -11.2f)
            b.to(9.6f, -10.2f)
            b.fill(color)
            for (e in EARS) {
                b.go(7.2f + e, -14.4f)
                b.to(8.2f + e, -18.8f)
                b.to(10.6f + e, -14.6f)
                b.fill(color)
            }
            val w = sin(phase + 1) * 2.4f
            b.go(-6.6f, -9.4f)
            b.bend(-12f, -14f, -18f, -13 + w, if (fox) -22f else -13f, -10 + w)
            b.bend(-17f, -6.6f + w * 0.5f, -11f, -6f, -6.6f, -6.8f)
            b.fill(if (fox) mix(color, WHITE, 0.4f) else color)
        }
    }

    private fun company(x: Float, moving: Float) = with(world) {
        val behind = land(x - 40)
        if (this[Air.Vinyl] > 0.04f) beast(Beast.Cat, x - 40, behind + 1, 1.12f, stride, DARK, this[Air.Vinyl])
        if (this[Air.Radio] > 0.04f) beast(Beast.Dog, x - 42 - this[Air.Vinyl] * 26, behind + 1, 1.05f, stride * 1.5f, DARK, this[Air.Radio])
        if (night > 0.04f && this[Air.Phonk] < 0.5f) {
            // Nightcore: uma raposa de luz corre junto
            val fx = x - 46
            val fy = land(fx)
            val color = mix(hex(0xFFBEEB), second, 0.25f)
            b.light {
                for (i in 5 downTo 1) b.lamp(fx - i * 13, land(fx - i * 13) - 14 + sin(stride - i * 0.5f) * 3, 17f - i, color, night * 0.2f * (1 - i / 6f))
                b.lamp(fx, fy - 14, 34f, color, 0.26f * night)
            }
            beast(Beast.Fox, fx, fy, 1.35f, stride, color, night)
        }
        if (this[Air.Rain] > 0.04f && this[Air.Rain] >= this[Air.Storm]) frog(x - 38, moving, this[Air.Rain])
        if (this[Air.Water] > 0.04f) turtle(x - 46 + sin(clock * 0.5f) * 5, land(x) - 52 + sin(clock * 0.8f) * 7, this[Air.Water])
        if (this[Air.Bass] > 0.04f) for (i in STONES.indices) {
            // as pedras pulam quando a onda da pancada passa por elas
            val q = x + STONES[i]
            val t = now.hitAge / rate - abs(q - x) / 330
            val h = if (t > 0 && t < 0.55f) sin(t / 0.55f * PI) * (9 + chance(i) * 15) * this[Air.Bass] * now.strengthOf(0) else 0f
            b.at(q, land(q) - 2.4f - h, 0.75f + chance(i + 4) * 0.6f, h * 0.12f) {
                b.go(-4f, 2.6f)
                b.to(-3.2f, -2f)
                b.to(0.6f, -3.6f)
                b.to(4f, -0.6f)
                b.to(3f, 2.8f)
                b.fill(mix(ink, accent, 0.14f), this[Air.Bass])
            }
        }
    }

    private fun frog(x: Float, moving: Float, a: Float) = with(world) {
        val h = sin(wrap(now.beat, 1f) * PI) * 11 * moving
        val color = mix(hex(0x70C868), ink, 0.3f)
        b.at(x, land(x) + 1 - h, 1.35f) {
            b.thin(a)
            val s = if (h > 1.5f) 1f else 0f
            b.limb(1.8f, color, -4f, -2.4f, -7 - s * 2.4f, s * 3.4f - 1, -4.6f - s * 4, s * 5)
            b.oval(0f, -3.6f, 5.6f, 3.7f, color, 1f, -0.22f - s * 0.2f)
            b.ellipse(3.6f, -6.6f, 2.9f, 2.9f, color)
            b.ellipse(4.4f, -8.8f, 1.6f, 1.6f, color)
            b.ellipse(4.9f, -8.9f, 0.8f, 0.8f, hex(0xFFEB96))
            b.limb(1.5f, color, 3f, -2.4f, 4.6f + s * 2, 0f)
        }
    }

    private fun turtle(x: Float, y: Float, a: Float) = with(world) {
        val f = sin(now.beat * PI * 0.5f)
        val color = mix(hex(0x225652), ink, 0.2f)
        b.at(x, y, 1.05f, -0.08f + f * 0.07f) {
            b.thin(a)
            b.go(6f, 1f)
            b.curve(2f, 9 + f * 4, -6f, 11 + f * 7)
            b.curve(-2f, 4f, 0f, 2f)
            b.fill(mix(color, WHITE, 0.14f))
            b.go(-9f, 1f)
            b.to(-16f, 4 + f * 3)
            b.to(-9f, 3f)
            b.fill(mix(color, WHITE, 0.1f))
            b.ellipse(-1f, 0f, 11.6f, 6.6f, color)
            b.go(-12f, -0.6f)
            b.bend(-8f, -10f, 7f, -10f, 10f, -1f)
            b.fill(mix(color, accent, 0.3f))
            for (i in intArrayOf(-6, 0, 5)) b.line(i.toFloat(), -7.4f + abs(i) * 0.3f, i - 1f, -1f, 0.8f, fade(DARK, 0.4f))
            b.ellipse(14f, -1.4f, 4f, 2.9f, mix(color, WHITE, 0.18f))
            b.ellipse(15.4f, -2.2f, 0.8f, 0.8f, DARK)
        }
    }

    companion object {
        val DARK = hex(0x07080D)
        const val SIZE = 1.6f
        private const val GONE = 0.8f
        private const val THIGH = 8.2f
        private val EARS = floatArrayOf(-1.6f, 1.5f)
        private val GAIT = floatArrayOf(0f, PI, 4.7f, 1.57f)
        private val STONES = floatArrayOf(-74f, -52f, -30f, 38f, 60f, 84f, 118f, 160f, 196f)
    }
}
