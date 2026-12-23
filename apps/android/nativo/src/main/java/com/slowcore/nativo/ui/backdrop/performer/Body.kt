package com.slowcore.nativo.ui.backdrop.performer

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal const val DEG = PI / 180

/**
 * N7.5: o esqueleto do Intérprete, em três dimensões. Recebe uma pose ([Poses]) ou um quadro do movimento gravado
 * ([Motion.FRAME] números, com o lugar das pontas dos pés) e diz onde fica cada junta. Um só serve para muitos quadros:
 * nada é criado ao desenhar.
 */
internal class Body {
    val x = DoubleArray(JOINTS)
    val y = DoubleArray(JOINTS)
    val z = DoubleArray(JOINTS)

    /** O giro do quadril e o dos ombros, em radianos, e o tamanho desenhado. */
    var yaw = 0.0
        private set
    var shoulders = 0.0
        private set
    var scale = 1.0
        private set

    /** As juntas em volta do quadril, com a altura para cima. Devolve o ponto mais baixo. */
    fun pose(v: DoubleArray): Double {
        yaw = v[Poses.YAW] * DEG
        shoulders = yaw + v[Poses.TWIST] * DEG
        val lean = v[Poses.LEAN] * DEG
        val side = v[Poses.SIDE] * DEG
        x[HIP] = 0.0
        y[HIP] = 0.0
        z[HIP] = 0.0
        go(HIP, MID, sin(lean * 0.55) * cos(side), cos(lean * 0.55) * cos(side), sin(side * 0.6), yaw, TORSO * 0.5)
        go(MID, CHEST, sin(lean * 1.3), cos(lean * 1.3) * cos(side * 1.3), sin(side * 1.3), shoulders, TORSO * 0.5)
        val head = v[Poses.HEAD] * DEG
        val roll = v[Poses.HEAD_ROLL] * DEG
        val neck = (lean * 1.2 + head) / 2
        go(CHEST, NECK, sin(neck), cos(neck), sin(side * 0.5), shoulders, 8.0)
        go(NECK, HEAD, sin(head), cos(head) * cos(roll), sin(roll), shoulders, 11.0)
        for (n in 0..1) {
            val s = if (n == 0) 1.0 else -1.0
            val arm = if (n == 0) Poses.LEFT_ARM else Poses.RIGHT_ARM
            val leg = if (n == 0) Poses.LEFT_LEG else Poses.RIGHT_LEG
            val o = n * SIDE
            go(CHEST, SHOULDER + o, 0.0, -0.2, s, shoulders, 14.5)
            limb(SHOULDER + o, ELBOW + o, v[arm], v[arm + 1], s, shoulders, 28.0)
            limb(ELBOW + o, HAND + o, v[arm + 2], v[arm + 3], s, shoulders, 25.0)
            go(HIP, THIGH + o, 0.0, -0.1, s, yaw, 6.8)
            limb(THIGH + o, KNEE + o, v[leg], v[leg + 1], s, yaw, THIGH_LONG)
            limb(KNEE + o, ANKLE + o, v[leg + 2], v[leg + 3], s, yaw, SHIN_LONG)
            foot(o, s, (v[leg + 2] + 82) * DEG)
            if (v.size > Poses.SIZE) reach(o, s, v, (v[leg + 2] + 82) * DEG)
        }
        var low = -7.0
        for (j in LOW) low = min(low, y[j])
        return low
    }

    /** O corpo no palco: [gx] e [gy] são o chão embaixo dele, e a altura passa a ser para baixo. */
    fun place(v: DoubleArray, gx: Double, gy: Double, size: Double) {
        var low = pose(v)
        if (v.size > Poses.SIZE) low = min(-v[Motion.HIP_HIGH], low + 1)
        val k = v[Poses.SCALE] * size
        val up = v[Poses.AIR] - low
        for (j in 0 until JOINTS) {
            val deep = 1 + z[j] * 0.0016
            x[j] = gx + v[Poses.X] + x[j] * k * deep
            y[j] = gy - (y[j] * k * deep + up * k)
        }
        scale = k
    }

    /** Nasce de uma poça de tinta e volta para ela: [by] 1 = só a poça. */
    fun melt(by: Double, around: Double, ground: Double, spread: Double) {
        if (by <= 0) return
        for (j in 0 until JOINTS) {
            y[j] = mix(y[j], ground - 1, by)
            x[j] = mix(x[j], around + (x[j] - around) * spread, by)
        }
    }

    private fun go(from: Int, to: Int, front: Double, up: Double, out: Double, turn: Double, long: Double) {
        val c = cos(turn)
        val s = sin(turn)
        x[to] = x[from] + (front * c + out * s) * long
        y[to] = y[from] + up * long
        z[to] = z[from] + (front * s - out * c) * long
    }

    private fun limb(from: Int, to: Int, swing: Double, open: Double, side: Double, turn: Double, long: Double) {
        val a = swing * DEG
        val b = open * DEG
        go(from, to, sin(a) * cos(b), -cos(a) * cos(b), sin(b) * side, turn, long)
    }

    private fun foot(o: Int, side: Double, tilt: Double) = go(ANKLE + o, TOE + o, sin(tilt), -cos(tilt), 0.12 * side, yaw, 12.0)

    /** A perna alcança a ponta do pé marcada no chão, dobrando o joelho para o lado em que a pose já dobrava. */
    private fun reach(o: Int, side: Double, v: DoubleArray, start: Double) {
        val toe = if (o == 0) Motion.LEFT_TOE else Motion.RIGHT_TOE
        val tx = v[toe]
        val ty = v[toe + 1] - v[Motion.HIP_HIGH]
        val tz = v[toe + 2]
        val floor = if (v[toe + 1] < 6) -v[Motion.HIP_HIGH] else Double.NEGATIVE_INFINITY
        val h = THIGH + o
        val k = KNEE + o
        val fx = cos(yaw)
        val fz = sin(yaw)
        val bendX = x[k] - x[h] + fx * 6
        val bendY = y[k] - y[h]
        val bendZ = z[k] - z[h] + fz * 6
        var tilt = start
        var ax = 0.0
        var ay = 0.0
        var az = 0.0
        var kx = 0.0
        var ky = 0.0
        var kz = 0.0
        repeat(4) {
            val s = sin(tilt)
            val out = 0.12 * side
            ax = tx - (s * fx + out * fz) * 12
            ay = max(floor, ty + cos(tilt) * 12)
            az = tz - (s * fz - out * fx) * 12
            var dx = ax - x[h]
            var dy = ay - y[h]
            var dz = az - z[h]
            val l = sqrt(dx * dx + dy * dy + dz * dz).let { if (it == 0.0) 1.0 else it }
            val m = min(l, THIGH_LONG + SHIN_LONG - 0.35)
            dx /= l
            dy /= l
            dz /= l
            if (l > m) {
                ax = x[h] + dx * m
                ay = y[h] + dy * m
                az = z[h] + dz * m
            }
            val along = (m * m + THIGH_LONG * THIGH_LONG - SHIN_LONG * SHIN_LONG) / (2 * m)
            val off = sqrt(max(0.0, THIGH_LONG * THIGH_LONG - along * along))
            val c = bendX * dx + bendY * dy + bendZ * dz
            val px = bendX - c * dx
            val py = bendY - c * dy
            val pz = bendZ - c * dz
            val w = sqrt(px * px + py * py + pz * pz).let { if (it == 0.0) 1.0 else it }
            kx = x[h] + dx * along + px / w * off
            ky = y[h] + dy * along + py / w * off
            kz = z[h] + dz * along + pz / w * off
            tilt = (atan2((ax - kx) * fx + (az - kz) * fz, -(ay - ky)) / DEG + 82) * DEG
        }
        x[k] = kx
        y[k] = ky
        z[k] = kz
        x[ANKLE + o] = ax
        y[ANKLE + o] = ay
        z[ANKLE + o] = az
        foot(o, side, tilt)
    }

    fun distance(a: Int, b: Int): Double = hypot(x[a] - x[b], y[a] - y[b])

    fun copyFrom(other: Body) {
        other.x.copyInto(x)
        other.y.copyInto(y)
        other.z.copyInto(z)
        yaw = other.yaw
        shoulders = other.shoulders
        scale = other.scale
    }

    companion object {
        const val HIP = 0
        const val MID = 1
        const val CHEST = 2
        const val NECK = 3
        const val HEAD = 4

        /** As juntas do lado esquerdo; as do direito ficam [SIDE] adiante. */
        const val SHOULDER = 5
        const val ELBOW = 6
        const val HAND = 7
        const val THIGH = 8
        const val KNEE = 9
        const val ANKLE = 10
        const val TOE = 11
        const val SIDE = 7
        const val JOINTS = 19

        const val LEFT_HAND = HAND
        const val RIGHT_HAND = HAND + SIDE
        const val RIGHT_ELBOW = ELBOW + SIDE
        const val RIGHT_KNEE = KNEE + SIDE
        const val LEFT_TOE = TOE
        const val RIGHT_TOE = TOE + SIDE

        private val LOW = intArrayOf(ANKLE, ANKLE + SIDE, TOE, TOE + SIDE, KNEE, KNEE + SIDE, HAND, HAND + SIDE)
        private const val TORSO = 50.0
        private const val THIGH_LONG = 43.0
        private const val SHIN_LONG = 41.0
    }
}

internal fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t

/** De 0 a 1 entre [from] e [to], sem quinas. */
internal fun ease(from: Double, to: Double, v: Double): Double {
    val t = ((v - from) / (to - from)).coerceIn(0.0, 1.0)
    return t * t * (3 - 2 * t)
}

internal fun Double.limit(from: Double = 0.0, to: Double = 1.0): Double = max(from, min(to, this))
