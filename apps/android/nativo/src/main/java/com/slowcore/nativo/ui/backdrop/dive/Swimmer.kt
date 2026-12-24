package com.slowcore.nativo.ui.backdrop.dive

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.overshoot
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.World.Companion.BLACK
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** N7.7: o mergulhador, do jeito de cada velocidade, quem o acompanha, as bolhas e os versos que sobem nelas. */
internal class Swimmer(private val sea: Sea) {
    private enum class Ride { Swim, Sink, Void, Brass, Scooter, Dolphins, Shark }
    private class Bubble(var x: Float, var y: Float, var vx: Float, val r: Float, val phase: Float) {
        var age = 0f
    }
    private class Word(val text: String, var x: Float, var y: Float, val r: Float) {
        var age = 0f
    }

    private val b = sea.brush
    private val now = sea.now
    private val random = Random(7)
    private var ride = Ride.Swim

    /** 1 = inteiro; ao trocar de jeito ele some e volta numa nuvem de bolhas. */
    private var here = 1f
    private var follow = 1f
    private val bubbles = ArrayList<Bubble>()
    private val words = ArrayList<Word>()
    private var breath = 0f
    private var nextWord = 0f
    private var lane = 1
    private var shaken = false

    /** Onde as palavras estouram: abaixo do nome da música. */
    var ceiling = 90f

    private val wanted: Ride
        get() = if (sea[Air.Phonk] > 0.5f) Ride.Shark else when (sea.pace) {
            Pace.Normal, Pace.Slowed -> Ride.Swim
            Pace.Super -> Ride.Sink
            Pace.Ultra -> Ride.Void
            Pace.Day -> Ride.Brass
            Pace.Sped -> Ride.Scooter
            Pace.Night -> Ride.Dolphins
        }

    val busy: Boolean get() = ride != wanted || here < 1

    fun snap() {
        ride = wanted
        here = 1f
    }

    /** A música pulou de lugar: as bolhas de antes não fazem sentido. */
    fun clear() {
        bubbles.clear()
        words.clear()
    }

    fun puff(n: Int, x: Float, y: Float, size: Float, spread: Float) = repeat(n) {
        if (bubbles.size < MOST) bubbles += Bubble(x + (random.nextFloat() - 0.5f) * spread, y + (random.nextFloat() - 0.5f) * spread, (random.nextFloat() - 0.5f) * spread * 2.4f, (1.2f + random.nextFloat() * 3.2f) * size, random.nextFloat() * 6)
    }

    fun step(seconds: Float, passed: Float, lines: ArrayDeque<String>?) = with(sea) {
        val want = wanted
        if (want != ride) {
            here -= seconds * 5
            if (here <= 0) {
                ride = want
                here = 0f
                puff(26, x, y, 1.2f, 46f)
            }
        } else here = min(1f, here + seconds * 3.2f)
        if (passed <= 0) return@with
        follow = lerp(follow, face, 1 - exp(-passed * 1.1f * ease))
        breathe(passed)
        val ux = -sin(roll)
        val uy = -cos(roll)
        val fast = (1 + this[Pace.Night] * 0.6f + this[Pace.Sped] * 0.4f) * (1 - 0.45f * this[Pace.Ultra] - 0.3f * this[Pace.Slowed])
        val high = max(top - 10, screen(-150f))
        for (q in bubbles) {
            val v = (30 + q.r * 9) * fast
            q.age += passed
            q.vx *= exp(-passed * 2)
            q.x += (q.vx + ux * v * 2.2f + sin(q.age * 4 + q.phase) * 8) * passed
            q.y += uy * v * passed
        }
        bubbles.removeAll { it.y < high || it.y > 440 || it.x < -20 || it.x > wide + 20 }
        nextWord -= passed
        if (nextWord < 0 && !lines.isNullOrEmpty()) {
            letters.textSize = WORD
            val r = max(17f, letters.measureText(lines.first()) / 2 + 7)
            // uma de cada lado, só onde uma bolha não cobre a outra; sem lugar, espera a de antes subir
            for (k in 0..1) {
                lane = -lane
                val px = x + lane * (30 + r)
                if (px < r + 10 || px > wide - r - 10 || words.any { hypot(it.x - px, it.y - (y - 26)) < it.r + r + 2 }) continue
                words += Word(lines.removeFirst(), px, y - 26, r)
                nextWord = 0.5f
                break
            }
        }
        for (w in words) {
            w.age += passed
            w.y += uy * (40 + this[Pace.Night] * 22 + this[Pace.Sped] * 14) * passed
            w.x = (w.x + (ux * 60 + sin(clock * 0.9f + w.r) * 6) * passed).coerceIn(w.r + 10, max(w.r + 10, wide - w.r - 10))
        }
        words.removeAll { it.y <= wordTop(it.r) }
    }

    private fun wordTop(r: Float) = max(ceiling + r * 0.7f, sea.screen(-116f))

    private fun breathe(passed: Float) = with(sea) {
        breath += passed
        val every = lerp(2.6f, 1.2f, max(this[Pace.Night], this[Pace.Sped])) + 1.6f * this[Pace.Slowed] + 2.6f * this[Pace.Super]
        if (breath > every && this[Air.Water] < 0.5f) {
            breath = 0f
            puff(5, x + face * 14, y - 8, 1f, 9f)
        }
        if (ride == Ride.Scooter && random.nextFloat() < passed * 26) puff(1, x - face * 40, y + 3, 0.8f, 8f)
        if (ride == Ride.Brass && now.hitAge < passed * 1.5f && now.kick > 0.35f) puff(4, x - face * 3, y - 34, 1.1f, 8f)
        if (shake > 0.35f && !shaken) puff(14, x, y, 1.1f, 60f)
        shaken = shake > 0.2f
    }

    fun drawBubbles() = with(sea) {
        for (q in bubbles) {
            // atrás do nome da música não passa nada
            val a = smooth(0f, 0.12f, q.age) * 0.75f * smooth(ceiling - 2, ceiling + 22, q.y)
            if (a < 0.01f) continue
            b.ring(q.x, q.y, q.r, q.r, 1f, fade(hex(0xDCF6FF), a))
            b.spark(q.x - q.r * 0.3f, q.y - q.r * 0.35f, q.r * 0.26f, WHITE, a)
        }
        if (words.isEmpty()) return@with
        for (w in words) {
            val end = wordTop(w.r)
            val burst = ((end + 16 - w.y) / 16).coerceIn(0f, 1f)
            val a = smooth(0f, 0.3f, w.age) * (1 - burst)
            val r = w.r * overshoot((w.age / 0.5f).coerceAtMost(1f)) * (1 + burst * 0.35f)
            b.lamp(w.x, w.y, r * 1.5f, accent, 0.3f * a)
            b.dot(w.x, w.y, r, mix(above, WHITE, 0.25f), 0.22f * a)
            b.path()
            b.arc(w.x, w.y, r - 0.7f, r - 0.7f, 0f, TAU)
            b.wire(mix(accent, WHITE, 0.72f), 0.75f * a, 1.6f)
            b.oval(w.x - r * 0.45f, w.y - r * 0.5f, r * 0.17f, r * 0.1f, WHITE, 0.8f * a, -0.7f)
            b.sign(w.text, w.x + 0.8f, w.y + 5.2f, WORD, hex(0x001428), 0.7f * a)
            b.sign(w.text, w.x, w.y + 4.4f, WORD, WHITE, a)
        }
        b.signs(letters)
    }

    // ---- a lanterna ----

    private val swimTurn: Float get() = lerp(0.62f, 0.12f, abs(sea.lean)) + sin(sea.clock * 0.7f) * 0.06f - 0.22f * now.hold - 0.3f * now.burst

    /** Conta ao mar onde a lanterna ilumina, antes de o escuro ser pintado. */
    fun aim() = when (ride) {
        Ride.Swim -> sea.aimBeam(swimTurn + 0.25f, 26f, 16f, here)
        Ride.Sink -> sea.aimBeam(sea.swing, 24f, 6f, sea.lamp * here)
        Ride.Brass -> sea.aimBeam(0.35f + sea.lean * sea.way * 0.22f, 22f, 8f, here)
        else -> sea.aimBeam(0f, 0f, 0f, 0f)
    }

    private fun torch(long: Float, by: Float = 1f) = with(sea) {
        val dark = (smooth(0.1f, 0.45f, told) + 0.4f * this[Air.Storm] + 0.5f * this[Air.Phonk] + 0.5f * this[Air.Concert] + 0.6f * this[Pace.Super] + 0.35f * this[Pace.Day] + 0.3f * abyss).coerceAtMost(1f) * (1 - this[Pace.Sped] * 0.6f) * by
        if (dark < 0.03f) return@with
        b.light {
            b.fan(long * 1.08f, 0.36f, hex(0xFFF0C4), (0.5f + 0.16f * abyss) * dark)
            b.lamp(2f, 0f, 15f, hex(0xFFF0C8), 0.9f * dark)
        }
    }

    // ---- o corpo ----

    private val suit: Int get() = mix(hex(0x222E46), sea.above, 0.2f)

    private fun limb(color: Int, w: Float, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float) {
        b.limb(w, color, x0, y0, x1, y1)
        b.limb(w * 0.8f, color, x1, y1, x2, y2)
    }

    /** De lado, nadando para a direita; o meio do corpo é o zero. Debaixo d'água ele está em casa: ganha cauda. */
    private fun body(strong: Float = 1f, ax: Float = 15f, ay: Float = 8f, hx: Float = 25f, hy: Float = 6f, free: Boolean = false) = with(sea) {
        val k = kick * 2.2f
        val rim = mix(above, WHITE, 0.7f)
        val suit = suit
        val fin = mix(accent, WHITE, 0.1f)
        val tail = this[Air.Water]
        if (tail < 0.98f) b.ghost(1 - tail) {
            for (s in 0..1) {
                val q = k + s * PI
                val a = sin(q) * strong
                val fx = -34f
                val fy = 3 + a * 8.5f
                limb(if (s == 0) dim(suit, 0.7f) else suit, 6.4f, -8f, 1f, -20f, 2 + a * 4, fx, fy)
                b.at(fx, fy, turn = -a * 0.55f + cos(q) * 0.4f) {
                    b.go(1f, -2.4f)
                    b.curve(-9f, -4.5f, -18f, -5.5f)
                    b.curve(-16f, 0f, -18f, 5.5f)
                    b.curve(-9f, 4.5f, 1f, 2.4f)
                    b.fill(if (s == 0) dim(fin, 0.55f) else fin)
                    b.line(-2f, 0f, -15f, 0f, 0.8f, fade(mix(fin, BLACK, 0.35f), 0.7f))
                }
            }
        }
        if (tail > 0.02f) b.ghost(tail) {
            val from = mix(accent, WHITE, 0.3f)
            val to = mix(dim(accent, 0.6f), hex(0x14788C), 0.4f)
            b.begin()
            for (i in 0..8) {
                val r = lerp(6.4f, 1.5f, i / 8f)
                val w = sin(k * 0.8f - i * 0.75f) * i * 1.25f
                b.row(-6 - i * 5.4f, w - r, -6 - i * 5.4f, w + r, from, to)
            }
            b.at(-49.2f, sin(k * 0.8f - 6) * 10, turn = cos(k * 0.8f - 6) * 0.5f) {
                for (s in SIDES) {
                    b.go(2f, 0f)
                    b.curve(-7f, s * 3, -17f, s * 13)
                    b.curve(-13f, s * 3, -9f, 0f)
                    b.fill(mix(accent, WHITE, 0.35f), 0.92f)
                }
            }
        }
        limb(dim(suit, 0.7f), 4.6f, 8f, 2f, 14f, 9f, 22f, 8f)
        b.card(-10f, -13f, 8f, -6f, 3.4f, mix(accent, hex(0xD2DCE6), 0.2f))
        b.line(-8f, -11.1f, 5f, -11.1f, 1.8f, fade(mix(accent, WHITE, 0.6f), 0.8f))
        b.bar(7f, -11.6f, 10.4f, -8f, hex(0x96A0B0))
        b.go(-11f, -4.6f)
        b.curve(0f, -8.4f, 11f, -5f)
        b.curve(14f, 0f, 11f, 5f)
        b.curve(0f, 7f, -11f, 5f)
        b.fill(suit)
        b.go(-9f, 3.2f)
        b.curve(1f, 4.8f, 10f, 2.6f)
        b.wire(accent, 0.9f, 1.8f)
        b.go(-10f, -5f)
        b.curve(0f, -8.6f, 10f, -5.6f)
        b.wire(rim, 0.8f, 1.3f)
        // cabeça, máscara e respirador
        b.go(9f, -9.6f)
        b.curve(17f, -14.5f, 23f, -4f)
        b.wire(hex(0x788292), 1f, 1.6f)
        b.dot(18f, -1.6f, 7.2f, suit)
        b.oval(21.4f, -0.4f, 3.6f, 5.2f, SKIN, 1f, 0.1f)
        b.card(19.5f, -5.9f, 26.7f, 1.1f, 2.5f, hex(0x141A26))
        b.card(20.7f, -4.7f, 25.6f, -0.1f, 1.6f, mix(hex(0x78E6FF), WHITE, 0.35f + 0.4f * now.pulse))
        b.card(22f, 1f, 26.6f, 4.6f, 1.4f, hex(0x3A4252))
        b.path()
        b.arc(18f, -1.6f, 7f, 7f, -2.9f, -1f)
        b.wire(rim, 0.5f, 1f)
        limb(suit, 5f, 7f, 1.4f, ax, ay, hx, hy)
        b.dot(hx, hy, 2.3f, SKIN)
        if (!free) b.at(hx, hy, turn = 0.1f) {
            b.card(-1f, -2f, 7f, 2f, 1.4f, hex(0xC4CCD8))
            b.box(7f, -2.8f, 8.8f, 2.8f, hex(0xFFF0BE))
        }
    }

    /** Com a cabeça para cima: o escafandro pendurado e o astronauta solto. */
    private fun upright(suit: Int, w: Float, boots: Boolean) = with(sea) {
        val sway = sin(clock * 1.3f) * 0.16f
        for (s in SIDES) {
            val a = sway * s + if (boots) sin(now.beat * PI * 0.5f + if (s > 0) PI else 0f) * 0.34f else 0f
            val kx = s * 4 + sin(a) * 11
            val fx = kx + sin(a - 0.12f) * 11
            limb(if (s < 0) dim(suit, 0.75f) else suit, w, s * 3.4f, 9f, kx, 20f, fx, 31f)
            b.at(fx, 32f, turn = -a) {
                if (boots) b.card(-5f, -2f, 7f, 4f, 2f, hex(0x60482A)) else {
                    b.go(-3f, -2f)
                    b.to(3f, -2f)
                    b.to(7f, 14f)
                    b.to(-7f, 14f)
                    b.fill(mix(accent, WHITE, 0.1f))
                }
            }
        }
        b.card(-8.5f, -11f, 8.5f, 12f, 7f, suit)
    }

    fun draw() = with(sea) {
        // a virada é um giro de corpo: começa e termina devagar
        val f = way * max(0.2f, abs(sin(face * PI / 2)))
        val grow = here * (1 + 0.25f * sin(here * PI))
        val v = lean
        val size = when (ride) {
            Ride.Void -> 1f
            Ride.Sink -> lerp(1.14f, 0.8f, smooth(0.05f, 0.7f, told))
            Ride.Brass -> 1.22f
            else -> lerp(1.3f, 1.02f, this[Pace.Slowed] * smooth(0.05f, 0.6f, told))
        }
        // no ápice, quem está com pressa dá uma cambalhota
        val spin = if (now.since < 2.2f && now.drop >= 0) smooth(0f, 1f, now.since / 2.2f) * TAU else 0f
        b.light { b.lamp(x, y, 86f, mix(above, WHITE, 0.25f), 0.3f - 0.18f * abyss) }
        if (ride == Ride.Dolphins) dolphins(f, grow)
        if (ride == Ride.Swim && this[Pace.Slowed] < 0.5f && told < 0.93f) turtle(here * (1 - this[Pace.Slowed] * 2))
        b.at(x, y, f * grow * size, grow * size, 0f) {
            when (ride) {
                Ride.Swim -> turned(swimTurn) {
                    b.at(26f, 6f, turn = 0.25f) { torch(190f) }
                    body(0.75f + 0.5f * now.force)
                }
                Ride.Sink -> {
                    // ele não nada mais: afunda de costas, e a lanterna pendurada vai falhando
                    val q = sin(clock * 0.45f) * 0.16f - v * 0.12f
                    turned(-0.5f + sin(clock * 0.45f) * 0.16f + v * 0.12f) {
                        b.at(20f, 12f, turn = swing + 0.5f - q) { torch(150f, lamp) }
                        body(0.22f, 14f, 8f, 19f, 12f)
                    }
                }
                Ride.Scooter -> turned(0.16f + sin(clock * 2) * 0.04f - spin) { scooter() }
                Ride.Dolphins -> turned(0.5f + sin(clock * 1.8f) * 0.07f - spin) { body(1.3f, 17f, -2f, 29f, -1f, free = true) }
                Ride.Shark -> turned(0.2f + v * f * 0.1f + sin(clock * 2.2f) * 0.05f) {
                    shark()
                    b.at(-2f, -17f, 0.9f, -0.12f) { body(0.25f, 14f, 9f, 16f, 12f, free = true) }
                }
                Ride.Brass -> turned(v * f * 0.22f) { brass(f) }
                Ride.Void -> turned(clock * 0.16f + sin(clock * 0.3f) * 0.4f + roll) { astronaut() }
            }
        }
    }

    private inline fun turned(by: Float, draw: () -> Unit) = b.at(0f, 0f, turn = by) { draw() }

    // ---- os jeitos de descer ----

    private fun scooter() = with(sea) {
        b.at(48f, 5f) { torch(120f, 0.8f) }
        body(0.5f, 18f, 6f, 33f, 5f, free = true)
        b.at(41f, 5f) {
            b.go(-15f, -7f)
            b.curve(6f, -10f, 14f, 0f)
            b.curve(6f, 10f, -15f, 7f)
            b.fill(mix(accent, WHITE, 0.12f))
            b.card(-13f, -2f, 4f, 1.4f, 1.6f, mix(second, WHITE, 0.3f))
            b.line(-8f, -7f, -11f, -12f, 2.4f, hex(0x28303E))
            b.dot(11f, 0f, 3f, hex(0xFFF6CE))
            b.oval(-17f, 0f, 1.8f, 7 * abs(sin(clock * 30)) + 1, hex(0xD2DCE8), 0.8f)
        }
    }

    private fun brass(f: Float) = with(sea) {
        // a mangueira sobe até o barco e guarda a curva dos lugares por onde ele passou
        b.path()
        b.to(-4f, -31f)
        var i = 4
        while (i < 96) {
            b.to((past(i) - x) * (if (f < 0) -1 else 1) * (i / 90f) - 4 + sin(clock * 1.2f + i * 0.09f) * i * 0.09f, -31 - i * 3.6f)
            i += 4
        }
        b.wire(hex(0x785C3C), 0.95f, 3f)
        val metal = hex(0xB07C3A)
        val gold = hex(0xEABE6E)
        val cloth = mix(hex(0x967854), below, 0.18f)
        upright(cloth, 8.4f, boots = true)
        for (s in SIDES) limb(cloth, 6f, s * 8, -5f, s * 13, 4f, if (s > 0) 18f else -11f, if (s > 0) 4f else 13f)
        b.at(19f, 5f, turn = 0.35f) {
            b.card(-3f, -5f, 4f, 5f, 2f, metal)
            b.box(-1.4f, -3f, 2.6f, 3f, hex(0xFFE8A0))
            torch(150f, 0.9f)
        }
        b.oval(0f, -9.5f, 11f, 4.4f, dim(metal, 0.8f))
        b.dot(0f, -20f, 12.4f, metal)
        b.lamp(-4f, -25f, 12f, hex(0xFFDC96), 0.5f)
        for (k in 0 until 6) b.dot(-9 + k * 3.6f, -10f, 1f, hex(0xF0C878))
        b.dot(4f, -20f, 6.6f, hex(0x222830))
        b.dot(4f, -20f, 5.2f, mix(hex(0x6EBEBE), WHITE, 0.25f * now.pulse))
        b.ring(4f, -20f, 6.4f, 6.4f, 1.8f, gold)
        b.line(4f, -26f, 4f, -14f, 1f, fade(gold, 0.9f))
        b.line(-2f, -20f, 10f, -20f, 1f, fade(gold, 0.9f))
    }

    private fun astronaut() = with(sea) {
        val white = hex(0xD6DCEC)
        b.lamp(0f, -16f, 38f, accent, 0.25f + 0.3f * now.pulse)
        b.card(-13f, -9f, -5f, 10f, 3f, hex(0x788096))
        upright(white, 7f, boots = false)
        for (s in SIDES) limb(white, 5.4f, s * 7, -5f, s * 15, -1 + sin(clock * 0.6f + s) * 4, s * 21, -8 + sin(clock * 0.6f + s) * 5)
        b.dot(0f, -18f, 10f, white)
        b.oval(2f, -18f, 7.4f, 6.6f, hex(0x12162C))
        b.lamp(4f, -20f, 8f, accent, 0.8f)
        b.dot(5f, -20.6f, 1.4f, WHITE)
    }

    private fun turtle(by: Float) = with(sea) {
        if (by < 0.02f) return@with
        val s = sin(clock * 2.1f)
        val shell = mix(hex(0x4A825C), second, 0.25f)
        val skin = mix(hex(0x8CB478), above, 0.2f)
        val d = if (abs(follow) < 0.25f) (if (follow < 0) -0.25f else 0.25f) else follow
        b.at(past(46) - d * 78 + sin(clock * 0.5f) * 10, y - 34 + sin(clock * 0.8f) * 8, d * 0.8f * by, 0.8f * by, 0.24f * (if (d < 0) -1 else 1)) {
            b.at(9f, 3f, turn = s * 0.6f) { b.oval(0f, 6f, 3f, 8f, dim(skin, 0.7f), 1f, 0.5f) }
            b.at(-9f, 3f, turn = -s * 0.4f) { b.oval(0f, 6f, 3f, 8f, dim(skin, 0.7f), 1f, 0.5f) }
            b.oval(17f, -2f, 5.6f, 4.2f, skin)
            b.dot(19f, -3f, 0.9f, Sea.DARK)
            b.go(-15f, 3f)
            b.bend(-13f, -14f, 12f, -14f, 14f, 3f)
            b.curve(0f, 7f, -15f, 3f)
            b.fill(shell)
            for (i in -7..7 step 7) {
                b.go(i - 3f, 1f)
                b.to(i - 1.4f, -6f)
                b.to(i + 3f, -6f)
                b.to(i + 4f, 1f)
                b.wire(mix(shell, WHITE, 0.35f), 0.7f, 1f)
            }
            b.at(9f, 4f, turn = -s * 0.8f + 0.4f) { b.oval(-2f, 8f, 3.6f, 10f, skin, 1f, 0.5f) }
        }
    }

    private fun dolphins(f: Float, grow: Float) = with(sea) {
        val side = if (f < 0) -1f else 1f
        val color = mix(mix(hex(0x6E96DC), accent, 0.35f), WHITE, 0.12f)
        for (k in 1 downTo 0) {
            val j = sin(clock * 5 + k * 1.4f)
            val px = x + f * (66 + k * 26) * grow
            val py = y + 58 - k * 36 + j * 5 + (1 - here) * 70
            b.go(x + f * 32, y + 17)
            b.curve(x + f * 52, y + 38 - k * 12, px - f * 20, py - 8)
            b.wire(hex(0xEBE1FF), 0.8f * here, 1.3f)
            b.lamp(px, py, 52f, if (k == 1) hex(0x46DCFF) else hex(0xFF5AC8), (0.4f + 0.4f * now.pulse) * here)
            b.at(px, py, f * 0.94f * grow, 0.94f * grow, (0.55f + j * 0.12f) * side) {
                b.go(-31f, 0f)
                b.to(-44f, -8 - j * 4)
                b.curve(-38f, 0f, -44f, 8 - j * 4)
                b.fill(dim(color, 0.75f))
                b.go(-34f, 0f)
                b.bend(-18f, -16f, 10f, -15f, 24f, -4f)
                b.to(37f, -1f)
                b.curve(36f, 3f, 24f, 4f)
                b.bend(6f, 12f, -18f, 10f, -34f, 0f)
                b.fill(color)
                b.go(-6f, -11f)
                b.curve(-13f, -23f, -20f, -22f)
                b.curve(-15f, -14f, -15f, -8f)
                b.fill(color)
                b.go(26f, 3f)
                b.bend(8f, 10f, -8f, 9f, -20f, 5f)
                b.curve(4f, 5f, 26f, 3f)
                b.fill(mix(color, WHITE, 0.6f))
                b.go(-32f, -1f)
                b.bend(-16f, -16f, 10f, -15f, 24f, -5f)
                b.wire(if (k == 1) hex(0x78F0FF) else hex(0xFF8CDC), 0.8f, 1.4f)
                b.dot(19f, -3f, 1.5f, Sea.DARK)
            }
        }
    }

    private fun shark() = with(sea) {
        val t = sin(clock * 5) * 6
        val color = mix(hex(0x3A2838), accent, 0.08f)
        b.lamp(10f, 0f, 80f, hex(0xFF1E46), 0.25f + 0.35f * now.pulse)
        b.go(-50f, 0f)
        b.to(-74f, -20 + t)
        b.curve(-62f, t * 0.5f, -70f, 14 + t)
        b.fill(dim(color, 0.8f))
        b.go(-54f, 0f)
        b.bend(-30f, -20f, 20f, -20f, 52f, -1f)
        b.curve(44f, 6f, 34f, 8f)
        b.bend(10f, 16f, -26f, 12f, -54f, 0f)
        b.fill(color)
        b.go(-14f, -13f)
        b.to(-24f, -32f)
        b.to(-30f, -10f)
        b.fill(color)
        b.go(6f, 8f)
        b.to(-10f, 27f)
        b.to(-10f, 9f)
        b.fill(dim(color, 0.7f))
        b.go(46f, 3f)
        b.bend(20f, 14f, -20f, 11f, -44f, 3f)
        b.curve(4f, 8f, 46f, 3f)
        b.fill(mix(color, WHITE, 0.4f))
        for (i in 0 until 4) b.line(12f - i * 4, -5f, 10f - i * 4, 3f, 1.2f, fade(Sea.DARK, 0.7f))
        b.go(-50f, -2f)
        b.bend(-28f, -20f, 20f, -20f, 50f, -2f)
        b.wire(hex(0xFF325A), 0.8f, 1.4f)
        b.lamp(34f, -5f, 14f, hex(0xFF2846), 0.9f)
        b.dot(34f, -5f, 2.4f, hex(0xFF3C50))
        for (i in 0 until 5) {
            b.go(30 + i * 3.6f, 6 - i * 1.1f)
            b.to(32 + i * 3.6f, 10 - i * 1.4f)
            b.to(33.4f + i * 3.6f, 5 - i * 1.1f)
            b.fill(hex(0xFAFAFA), 0.9f)
        }
    }

    private companion object {
        const val MOST = 110
        const val WORD = 13f
        val SIDES = floatArrayOf(-1f, 1f)
        val SKIN = hex(0xECBEA0)
    }
}
