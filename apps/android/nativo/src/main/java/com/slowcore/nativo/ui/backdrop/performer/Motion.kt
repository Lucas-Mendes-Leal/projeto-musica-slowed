package com.slowcore.nativo.ui.backdrop.performer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * N7.5: transforma as poses da coreografia num movimento contínuo, gravado uma vez por música: 60 quadros por segundo com
 * [FRAME] números cada, que são a pose, o lugar da ponta de cada pé (visto do quadril) e a altura do quadril. Ao tocar,
 * basta ler ([at]). O tronco passa pelas poses sem frear em cada uma, os braços são puxados por molas e cada pé fica firme
 * no chão até dar um passo de verdade.
 */
internal class Motion(private val dance: Choreographer) {
    private val frames = ceil(dance.seconds * HZ).toInt() + 2
    private val tape = FloatArray(frames * FRAME)

    init {
        Baker().run()
    }

    /** A pose no segundo [t], escrita em [out]. */
    fun at(t: Double, out: DoubleArray) {
        val u = (t * HZ).limit(0.0, frames - 1.001)
        val f = floor(u).toInt()
        val q = u - f
        val o = f * FRAME
        for (i in 0 until FRAME) out[i] = tape[o + i] + (tape[o + i + FRAME] - tape[o + i]) * q
    }

    /** O molejo: o quadril afunda na batida e balança por cima dos pés, que não saem do lugar. */
    fun groove(t: Double, v: DoubleArray, amount: Double) {
        val a = min(1.7, amount)
        val grid = dance.grid
        val i = (grid.lower(t) - 1).coerceIn(0, grid.size - 2)
        val gap = grid[i + 1] - grid[i]
        val f = ((t - grid[i]) / gap).limit()
        val p = if (dance.style == PerformerStyle.Fight && gap > 0.52) (f * 2) % 1 else f
        val q = dance.style.ordinal
        val dip = (0.5 + 0.5 * cos(p * TAU)).pow(1.35) * a
        val sway = sin((i + f) * PI) * a
        v[HIP_HIGH] -= DIP_HIP[q] * dip
        v[Poses.LEAN] += DIP_LEAN[q] * dip
        v[Poses.HEAD] += DIP_HEAD[q] * dip
        val shift = SWAY_HIP[q] * sway
        v[Poses.X] += shift
        v[LEFT_TOE] -= shift / BODY
        v[RIGHT_TOE] -= shift / BODY
        v[Poses.SIDE] -= SWAY_SIDE[q] * sway
        v[Poses.TWIST] += SWAY_TWIST[q] * sway
        if (dance.style == PerformerStyle.Fight) {
            v[Poses.LEFT_ARM + 2] += 4 * dip
            v[Poses.RIGHT_ARM + 2] -= 3 * dip
        } else {
            v[Poses.LEFT_ARM + 2] += 4 * sway
            v[Poses.RIGHT_ARM + 2] += 4 * sway
        }
    }

    /** O jeito de cada estilo se mexer. */
    private class Feel(val hip: Double, val trunk: Double, val head: Double, val arm: Double, val hand: Double, val soft: Double, val armPull: Double, val armHold: Double, val handPull: Double, val handHold: Double)

    private inner class Baker {
        private val style = dance.style
        private val q = style.ordinal
        private val n = frames
        private val beat = dance.beat
        private val feel = when (style) {
            PerformerStyle.Fight -> Feel(-0.035, -0.018, 0.02, 0.0, 0.006, 1.1, 8.5, 0.8, 9.0, 0.72)
            PerformerStyle.Dance -> Feel(-0.05, -0.01, 0.07, 0.02, 0.07, 3.0, (1.5 / beat).limit(2.7, 4.0), 0.72, (1.35 / beat).limit(2.4, 3.6), 0.62)
            PerformerStyle.Rock -> Feel(-0.02, 0.0, 0.02, 0.0, 0.02, 1.5, 6.0, 0.74, 6.0, 0.64)
            PerformerStyle.Lyric -> Feel(-0.1, -0.02, 0.14, 0.05, 0.17, 5.0, 1.7, 0.8, 1.5, 0.7)
        }
        private lateinit var t: Array<FloatArray>

        fun run() {
            scale()
            val keys = thin()
            t = Array(Poses.SIZE) { channel(keys, it) }
            idle()
            val dips = hits()
            feet(keys, dips)
        }

        /** A força do momento: o mesmo passo sai pequeno na calma e enorme no ápice. */
        private fun scale() {
            val rest = Poses[if (style == PerformerStyle.Fight || style == PerformerStyle.Rock) "rest" else "still"]
            for (k in dance.keys) {
                if (k.peak || k.name in HOLD || k.at > dance.end) continue
                val e = dance.feel.energy(k.at)
                val strike = k.move == Key.Move.Hit
                val g = 0.55 + 0.72 * e
                val arm = g.limit(if (strike) 0.9 else 0.62, if (k.name.startsWith("guitar") || k.name.startsWith("mill")) 1.0 else 1.14)
                val body = (g * g * 1.05).limit(0.4, 1.55)
                val leg = g.limit(if (strike) 0.86 else 0.6, 1.22)
                for (c in 0 until Poses.SIZE) when (c) {
                    Poses.YAW, Poses.SCALE -> Unit
                    Poses.X -> k.pose[c] *= (0.45 + 0.7 * e).limit(0.4, 1.2)
                    Poses.AIR -> k.pose[c] *= (0.35 + 1.1 * e).limit(0.3, 1.6)
                    else -> k.pose[c] = rest[c] + (k.pose[c] - rest[c]) * if (c >= Poses.LEFT_LEG) leg else if (c >= Poses.LEFT_ARM) arm else body
                }
            }
        }

        /** Poses coladas demais viram tranco: fica a que tem golpe. */
        private fun thin(): List<Key> {
            val out = ArrayList<Key>()
            for (k in dance.keys) {
                val before = out.lastOrNull()
                if (before != null && k.at - before.at < 0.075) {
                    if (k.move != Key.Move.Flow) out[out.size - 1] = k
                    continue
                }
                out += k
            }
            return out
        }

        private fun channel(keys: List<Key>, c: Int): FloatArray {
            val arm = c in Poses.LEFT_ARM until Poses.LEFT_LEG
            val hand = arm && (c - Poses.LEFT_ARM) % 4 > 1
            val leg = c >= Poses.LEFT_LEG
            val head = c == Poses.HEAD || c == Poses.HEAD_ROLL
            val late = when {
                c == Poses.AIR -> 0.0
                arm -> if (hand) feel.hand else feel.arm
                leg || c == Poses.YAW -> feel.hip
                head -> feel.head
                c == Poses.X -> feel.hip * 0.6
                else -> feel.trunk
            }
            val a = through(keys, c, -late)
            return when {
                c == Poses.AIR -> a.soft(0.8)
                arm -> if (hand) spring(a, feel.handPull, feel.handHold) else spring(a, feel.armPull, feel.armHold)
                head -> spring(a, feel.armPull, 0.75)
                else -> a.soft(feel.soft * when (c) { Poses.YAW -> 2.0; Poses.X -> 3.4; Poses.SCALE -> 6.0; else -> if (leg) 1.15 else 1.0 })
            }
        }

        /** Passa pelas poses sem frear em cada uma: só para onde o movimento muda de direção. */
        private fun through(keys: List<Key>, c: Int, shift: Double): FloatArray {
            val m = keys.size
            val air = c == Poses.AIR
            fun value(i: Int) = keys[i].pose[c]
            val h = DoubleArray(m - 1) { max(1e-3, keys[it + 1].at - keys[it].at) }
            val d = DoubleArray(m - 1) { (value(it + 1) - value(it)) / h[it] }
            val a = FloatArray(m)
            val b = FloatArray(m)
            for (i in 1 until m - 1) {
                if (d[i - 1] * d[i] > 0) {
                    val p = 2 * h[i] + h[i - 1]
                    val r = h[i] + 2 * h[i - 1]
                    a[i] = ((p + r) / (p / d[i - 1] + r / d[i])).toFloat()
                    b[i] = a[i]
                }
                if (air && value(i) < 2) {
                    if (d[i] > 0) b[i] = (2 * d[i]).toFloat()
                    if (d[i - 1] < 0) a[i] = (2 * d[i - 1]).toFloat()
                }
            }
            val out = FloatArray(n)
            var i = 0
            for (f in 0 until n) {
                val at = f / HZ.toDouble() + shift
                while (i < m - 2 && keys[i + 1].at <= at) i++
                var u = ((at - keys[i].at) / h[i]).limit()
                if (keys[i + 1].move == Key.Move.Hit && !air) u = u.pow(1.45)
                val u2 = u * u
                val u3 = u2 * u
                out[f] = ((2 * u3 - 3 * u2 + 1) * value(i) + (u3 - 2 * u2 + u) * h[i] * b[i] + (3 * u2 - 2 * u3) * value(i + 1) + (u3 - u2) * h[i] * a[i + 1]).toFloat()
            }
            return out
        }

        /** Mola: o braço é puxado, passa um tico do ponto e assenta. A entrada é adiantada para chegar na hora certa. */
        private fun spring(a: FloatArray, pull: Double, hold: Double): FloatArray {
            val w = TAU * pull
            val lead = 2 * hold / w * HZ
            val h = 1.0 / HZ / 6
            var p = a[0].toDouble()
            var v = 0.0
            return FloatArray(n) { i ->
                val u = min(n - 1.001, i + lead)
                val j = floor(u).toInt()
                val goal = a[j] + (a[j + 1] - a[j]).toDouble() * (u - j)
                repeat(6) {
                    v += ((goal - p) * w * w - 2 * hold * w * v) * h
                    p += v * h
                }
                p.toFloat()
            }
        }

        /** Vida nas partes contidas: o peso troca de perna, o olhar passeia. */
        private fun idle() {
            var e = FloatArray(n)
            for (s in dance.sections) {
                val amount = doubleArrayOf(1.0, 0.45, 0.12)[s.level] * if (style == PerformerStyle.Fight && s.level > 0) 0.3 else 1.0
                var f = floor(s.from * HZ).toInt()
                while (f < min(n.toDouble(), s.to * HZ)) e[f++] = amount.toFloat()
            }
            e = e.soft(30.0)
            val own = (dance.seed % 100).toDouble()
            for (f in 0 until n) {
                val at = f / HZ.toDouble()
                fun wave(r: Double, o: Double) = e[f] * (sin(at * r + own * o) * 0.65 + sin(at * r * 0.57 + own * o * 1.7) * 0.35)
                fun add(c: Int, v: Double) {
                    t[c][f] = (t[c][f] + v).toFloat()
                }
                add(Poses.X, 6.5 * wave(0.95, 1.0))
                add(Poses.SIDE, 3.2 * wave(0.95, 1.0))
                add(Poses.TWIST, 5 * wave(0.6, 2.0))
                add(Poses.HEAD_ROLL, 4 * wave(0.75, 3.0))
                add(Poses.HEAD, 4 * wave(0.5, 4.0))
                add(Poses.LEFT_ARM, 4 * wave(0.8, 5.0))
                add(Poses.LEFT_ARM + 2, 6 * wave(0.8, 5.4))
                add(Poses.RIGHT_ARM, 4 * wave(0.7, 6.0))
                add(Poses.RIGHT_ARM + 2, 6 * wave(0.7, 6.4))
            }
        }

        /** Cada batida ouvida passa pelo corpo, na medida da sua força; devolve o quanto o quadril afunda. */
        private fun hits(): FloatArray {
            val all = FloatArray(n)
            val deep = FloatArray(n)
            for (h in dance.hits) {
                if (dance.peaks.any { h.at > it.at - 1 && h.at < it.at + 0.9 }) continue
                val a = (0.25 + 0.75 * h.strength) * dance.feel.energy(h.at).pow(1.5)
                val start = floor(h.at * HZ + 0.5).toInt()
                for (f in max(0, start - 3) until min(n, start + 26)) {
                    val d = (f - start) / HZ.toDouble()
                    val s = if (d < 0) 1 + d / 0.05 else exp(-d / 0.1)
                    all[f] = max(all[f].toDouble(), a * s).toFloat()
                    if (h.kind != 1) deep[f] = max(deep[f].toDouble(), a * s).toFloat()
                }
            }
            val felt = all.soft(1.3)
            for (f in 0 until n) {
                val a = felt[f] * HIT[q]
                t[Poses.LEAN][f] = (t[Poses.LEAN][f] + 5 * a).toFloat()
                t[Poses.HEAD][f] = (t[Poses.HEAD][f] + 11 * a).toFloat()
                for (arm in intArrayOf(Poses.LEFT_ARM, Poses.RIGHT_ARM)) {
                    t[arm + 2][f] = (t[arm + 2][f] + 9 * a).toFloat()
                    t[arm + 1][f] = (t[arm + 1][f] + 5 * a).toFloat()
                }
            }
            return deep.soft(1.4)
        }

        /** Um pé: onde a pose o quer e onde ele está de verdade. */
        private inner class Foot(val right: Boolean) {
            val x = FloatArray(n)
            val y = FloatArray(n)
            val z = FloatArray(n)
            val sole = FloatArray(n)
            val out = Array(3) { FloatArray(n) }
            var state = 0 // 0 = no ar, 1 = dando um passo, 2 = firme
            val off = DoubleArray(3)
            val place = DoubleArray(3)
            val from = DoubleArray(3)
            val to = DoubleArray(3)
            var started = 0
            var long = 0.0
            var high = 0.0
        }

        private fun feet(keys: List<Key>, dips: FloatArray) {
            val body = Body()
            val v = DoubleArray(Poses.SIZE)
            val feet = arrayOf(Foot(false), Foot(true))
            val air = t[Poses.AIR]
            var hip = FloatArray(n)
            for (f in 0 until n) {
                for (c in v.indices) v[c] = t[c][f].toDouble()
                val low = body.pose(v)
                hip[f] = (-low - dips[f] * 5 * HIT[q]).toFloat()
                for (foot in feet) {
                    val o = if (foot.right) Body.SIDE else 0
                    foot.x[f] = (body.x[Body.TOE + o] + v[Poses.X] / BODY).toFloat()
                    foot.y[f] = (body.y[Body.TOE + o] - low).toFloat()
                    foot.z[f] = body.z[Body.TOE + o].toFloat()
                    foot.sole[f] = (min(body.y[Body.TOE + o], body.y[Body.ANKLE + o]) - low).toFloat()
                }
            }
            for (f in 0 until n) {
                val a = air[f].toDouble()
                val tip = min(a, 4.0) * (1 - ease(4.0, 12.0, a))
                air[f] = (a - tip).toFloat()
                hip[f] = (hip[f] + tip / BODY).toFloat()
            }
            hip = hip.soft(doubleArrayOf(1.6, 3.0, 1.8, 4.5)[q])
            val step = floor(doubleArrayOf(0.15, min(0.3, beat * 0.55), 0.19, 0.46)[q] * HZ + 0.5).toInt()
            val far = doubleArrayOf(8.0, 8.0, 7.0, 6.0)[q]
            val sweeping = BooleanArray(n)
            for (k in keys) if (k.name == "sweep") for (f in max(0, ((k.at - 0.12) * HZ).toInt()) until min(n - 1, ((k.at + 0.1) * HZ).toInt())) sweeping[f] = true

            fun up(foot: Foot, k: Int) = foot.sole[k] > 10 || air[k] > 2 || (foot.right && sweeping[k])
            fun still(foot: Foot, from: Double, to: Double): Int {
                var e = min(n - 2, floor(from + 0.5).toInt())
                val z = min(n - 2, floor(to + 0.5).toInt())
                while (e < z && !up(foot, e) && hypot((foot.x[e + 1] - foot.x[e]).toDouble(), (foot.z[e + 1] - foot.z[e]).toDouble()) > 0.22) e++
                return e
            }
            fun aim(foot: Foot, k: Int) {
                foot.to[0] = foot.x[k].toDouble()
                foot.to[1] = 0.0
                foot.to[2] = foot.z[k].toDouble()
            }
            val now = DoubleArray(3)
            val fall = exp(-1.0 / HZ / 0.055)
            for (f in 0 until n) for (turn in 0..1) {
                val foot = feet[if (f % 2 == 1) turn else 1 - turn]
                val other = feet[if (foot.right) 0 else 1]
                val j = min(n - 1, f + (step shr 1))
                if (foot.state != 0 && up(foot, f)) {
                    foot.off[0] = foot.place[0] - foot.x[f]
                    foot.off[1] = foot.place[1] - foot.y[f]
                    foot.off[2] = foot.place[2] - foot.z[f]
                    foot.state = 0
                }
                if (foot.state == 0) {
                    for (i in 0..2) foot.off[i] *= fall
                    now[0] = foot.x[f] + foot.off[0]
                    now[1] = max(0.0, foot.y[f] + foot.off[1])
                    now[2] = foot.z[f] + foot.off[2]
                    if (!up(foot, f) && foot.y[f] + foot.off[1] < 3.4) {
                        foot.state = 1
                        now.copyInto(foot.from)
                        val e = still(foot, f + 5.0, f + step * 1.5)
                        aim(foot, e)
                        val long = hypot(foot.to[0] - now[0], foot.to[2] - now[2])
                        foot.started = f
                        foot.long = max(6.0, min((e - f).toDouble(), 6 + long * 0.7))
                        foot.high = if (long > 5) 2 + 0.12 * long else 0.0
                        if (air[max(0, f - 5)] > 2) {
                            aim(foot, min(n - 1, f + 2))
                            foot.long = 4.0
                            foot.high = 0.0
                        }
                    }
                } else if (foot.state == 2) {
                    val d = hypot(foot.x[j] - foot.place[0], foot.z[j] - foot.place[2])
                    if (d > far && !up(foot, j) && (other.state == 2 || d > far * 5.5)) {
                        val e = still(foot, (f + step).toDouble(), f + step * 1.9)
                        foot.state = 1
                        foot.place.copyInto(foot.from)
                        aim(foot, if (up(foot, e)) j else e)
                        foot.started = f
                        foot.long = step.toDouble()
                        foot.high = 3.4 + 0.14 * hypot(foot.to[0] - foot.from[0], foot.to[2] - foot.from[2])
                    }
                    foot.place.copyInto(now)
                }
                if (foot.state == 1) {
                    val u = ((f - foot.started) / foot.long).limit()
                    val s = u * u * (3 - 2 * u)
                    now[0] = mix(foot.from[0], foot.to[0], s)
                    now[1] = mix(foot.from[1], 0.0, s) + foot.high * max(0.0, sin(u * PI)).pow(1.3)
                    now[2] = mix(foot.from[2], foot.to[2], s)
                    if (u >= 1) foot.state = 2
                }
                now.copyInto(foot.place)
                for (i in 0..2) foot.out[i][f] = now[i].toFloat()
            }
            for (foot in feet) for (i in 0..2) foot.out[i] = foot.out[i].soft(doubleArrayOf(1.7, 2.4, 1.9, 3.5)[q])
            // fora dos saltos, um dos pés está sempre no chão
            val yaw = t[Poses.YAW]
            val down = FloatArray(n) { f ->
                (min(feet[0].out[1][f], feet[1].out[1][f]) * (1 - ease(0.0, 5.0, air[f].toDouble())) * (1 - ease(120.0, 320.0, abs(yaw[min(n - 1, f + 3)] - yaw[max(0, f - 3)]) * 10.0))).toFloat()
            }.soft(1.4)
            for (f in 0 until n) {
                hip[f] -= down[f]
                for (foot in feet) foot.out[1][f] = max(0f, foot.out[1][f] - down[f])
            }
            // o quadril nunca fica mais alto do que as pernas alcançam
            for (f in 0 until n) for (foot in feet) {
                val (x, y, z) = foot.out
                if (y[f] > 4) continue
                val d = max(0.0, hypot(x[f] - t[Poses.X][f] / BODY, z[f].toDouble()) - 13)
                hip[f] = min(hip[f].toDouble(), sqrt(max(900.0, 83.0 * 83 - d * d)) + y[f] + 1.5).toFloat()
            }
            hip = hip.soft(2.6)
            for (f in 0 until n) {
                val o = f * FRAME
                for (c in 0 until Poses.SIZE) tape[o + c] = t[c][f]
                for (foot in feet) {
                    val k = o + if (foot.right) RIGHT_TOE else LEFT_TOE
                    tape[k] = (foot.out[0][f] - t[Poses.X][f] / BODY).toFloat()
                    tape[k + 1] = foot.out[1][f]
                    tape[k + 2] = foot.out[2][f]
                }
                tape[o + HIP_HIGH] = hip[f]
            }
        }
    }

    companion object {
        const val HZ = 60

        /** Os números de cada quadro: a pose, as pontas dos pés e a altura do quadril. */
        const val FRAME = 32
        const val LEFT_TOE = 25
        const val RIGHT_TOE = 28
        const val HIP_HIGH = 31

        /** O tamanho do corpo na cena. */
        const val BODY = 1.38
        const val TAU = 2 * PI

        private val HOLD = setOf("bow", "rest", "still", "open")

        // um número por jeito, na ordem de PerformerStyle
        private val HIT = doubleArrayOf(1.0, 1.15, 1.3, 0.45)
        private val DIP_HIP = doubleArrayOf(4.6, 4.4, 3.6, 1.4)
        private val DIP_LEAN = doubleArrayOf(2.4, 1.6, 2.6, 0.5)
        private val DIP_HEAD = doubleArrayOf(3.0, 3.0, 8.0, 1.0)
        private val SWAY_HIP = doubleArrayOf(1.6, 5.0, 2.2, 1.5)
        private val SWAY_SIDE = doubleArrayOf(0.5, 3.4, 1.2, 0.6)
        private val SWAY_TWIST = doubleArrayOf(1.5, 4.0, 1.0, 0.5)

        /** O mesmo movimento visto no espelho: troca os lados, em vez de só virar o corpo. */
        fun mirror(v: DoubleArray) {
            fun swap(a: Int, b: Int, n: Int) {
                for (i in 0 until n) v[a + i] = v[b + i].also { v[b + i] = v[a + i] }
            }
            v[Poses.YAW] = 180 - v[Poses.YAW]
            for (c in intArrayOf(Poses.SIDE, Poses.TWIST, Poses.HEAD_ROLL, Poses.X)) v[c] = -v[c]
            swap(Poses.LEFT_ARM, Poses.RIGHT_ARM, 4)
            swap(Poses.LEFT_LEG, Poses.RIGHT_LEG, 4)
            swap(LEFT_TOE, RIGHT_TOE, 3)
            v[LEFT_TOE] = -v[LEFT_TOE]
            v[RIGHT_TOE] = -v[RIGHT_TOE]
        }

        private fun FloatArray.soft(width: Double): FloatArray {
            if (width < 0.35) return this
            val r = ceil(width * 3).toInt()
            val w = DoubleArray(2 * r + 1) { exp(-(it - r).toDouble() * (it - r) / (2 * width * width)) }
            val sum = w.sum()
            return FloatArray(size) { i ->
                var s = 0.0
                for (k in -r..r) s += this[if (i + k < 0) 0 else if (i + k >= size) size - 1 else i + k] * w[k + r]
                (s / sum).toFloat()
            }
        }
    }
}
