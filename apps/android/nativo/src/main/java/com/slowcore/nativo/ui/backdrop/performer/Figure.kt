package com.slowcore.nativo.ui.backdrop.performer

import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/** As cores de um corpo: a de cima, a de baixo, a do chão, e o quanto a de baixo sobe. */
internal class Look {
    var ink = 0
    var low = 0
    var deep = 0
    var rise = 0.25f

    /** Para onde o lado de trás escurece, e o quanto. */
    var back = 0
    var far = 0.42f
    var shade = 0

    /** A mão: 0 fechada nos golpes, 1 aberta nos gestos. */
    var open = 0f

    fun set(ink: Int, low: Int, back: Int, shade: Int, far: Float, open: Float, deep: Int = low, rise: Float = 0.25f): Look {
        this.ink = ink
        this.low = low
        this.deep = deep
        this.rise = rise
        this.back = back
        this.far = far
        this.shade = shade
        this.open = open
        return this
    }
}

/** N7.5: desenha o corpo de [Body] na tinta: uma silhueta neutra, com o lado de trás mais escuro. */
internal class Figure(private val mesh: InkMesh) {
    private val near = Ink()
    private val behind = Ink()
    private val x = FloatArray(Body.JOINTS)
    private val y = FloatArray(Body.JOINTS)
    private var s = 1f
    private var side = 1f
    private var dir = 1f
    private var open = 0f

    // o caminho de um membro, e um contorno
    private val cx = FloatArray(5)
    private val cy = FloatArray(5)
    private val px = FloatArray(17)
    private val py = FloatArray(17)
    private val bx = FloatArray(18)
    private val by = FloatArray(18)
    private var count = 0

    fun draw(b: Body, look: Look) {
        for (j in 0 until Body.JOINTS) {
            x[j] = b.x[j].toFloat()
            y[j] = b.y[j].toFloat()
        }
        s = b.scale.toFloat()
        side = cos(b.yaw).toFloat()
        dir = if (side >= 0) 1f else -1f
        open = look.open.coerceIn(0f, 1f)
        val fromSide = abs(side)
        val front = abs(sin(b.yaw)).toFloat()
        val chest = abs(sin(b.shoulders)).toFloat()
        val top = y[Body.HEAD] - 14 * s
        val bottom = max(y[Body.ANKLE], y[Body.ANKLE + Body.SIDE]) + 4 * s
        val second = (0.62f - 0.5f * look.rise).coerceIn(0.02f, 0.9f)
        val third = max(second + 0.02f, (1 - 0.42f * look.rise).coerceIn(0.3f, 0.98f))
        val upper = tone(look.ink, look.low, 0.1f)
        near.ramp(top, bottom, look.ink, upper, look.low, look.deep, second, third)
        val dark = look.far * lerp(0.3f, 1f, fromSide)
        behind.ramp(top, bottom, tone(look.ink, look.back, dark), tone(upper, look.back, dark), tone(look.low, look.back, dark), tone(look.deep, look.back, dark), second, third)

        val leftArm = b.z[Body.SHOULDER] >= b.z[Body.SHOULDER + Body.SIDE]
        val leftLeg = b.z[Body.THIGH] >= b.z[Body.THIGH + Body.SIDE]
        val nearArm = if (leftArm) 0 else Body.SIDE
        val nearLeg = if (leftLeg) 0 else Body.SIDE
        arm(Body.SIDE - nearArm, behind, 0)
        leg(Body.SIDE - nearLeg, behind, 0)
        leg(nearLeg, near, fade(look.shade, 0.32f))
        trunk(front, chest, fromSide)
        leg(nearLeg, near, 0)
        head(chest, fromSide)
        arm(nearArm, near, fade(look.shade, 0.4f))
    }

    /** Passa uma linha macia pelos [n] pontos de [cx] e [cy]. */
    private fun curve(n: Int) {
        count = 0
        for (i in 0 until n - 1) for (k in 0..3) {
            val t = k / 4f
            px[count] = InkMesh.spline(cx[max(0, i - 1)], cx[i], cx[i + 1], cx[min(n - 1, i + 2)], t)
            py[count++] = InkMesh.spline(cy[max(0, i - 1)], cy[i], cy[i + 1], cy[min(n - 1, i + 2)], t)
        }
        px[count] = cx[n - 1]
        py[count++] = cy[n - 1]
    }

    /**
     * Um osso com carne pelo caminho de [curve]: [widths] ao longo dele e [bulge], a barriga para um lado. Com [halo], só a
     * sombra em volta, que separa o membro do tronco atrás dele.
     */
    private fun flesh(widths: FloatArray, bulge: FloatArray?, turn: Float, ink: Ink, halo: Int, skip: Int = 0) {
        mesh.begin()
        for (i in skip until count) {
            val a = max(0, i - 1)
            val c = min(count - 1, i + 1)
            val dx = px[c] - px[a]
            val dy = py[c] - py[a]
            val far = hypot(dx, dy).let { if (it == 0f) 1f else it }
            val u = i / (count - 1f) * (widths.size - 1)
            val k = min(widths.size - 2, u.toInt())
            val q = u - k
            val e = q * q * (3 - 2 * q)
            val w = lerp(widths[k], widths[k + 1], e) / 2 * s
            val z = if (bulge == null) 0f else lerp(bulge[k], bulge[k + 1], e) * turn * s
            val nx = -dy / far
            val ny = dx / far
            val lx = px[i] + nx * (w + z)
            val ly = py[i] + ny * (w + z)
            val rx = px[i] - nx * (w - z)
            val ry = py[i] - ny * (w - z)
            if (halo != 0) mesh.row(lx, ly, rx, ry, halo, halo, outside = 3.5f * s, inside = 0f) else mesh.row(lx, ly, rx, ry, ink.at(ly), ink.at(ry))
        }
    }

    private fun arm(o: Int, ink: Ink, halo: Int) {
        val a = Body.SHOULDER + o
        val b = Body.ELBOW + o
        val h = Body.HAND + o
        cx[0] = x[a]
        cy[0] = y[a]
        cx[1] = (x[a] + x[b]) / 2
        cy[1] = (y[a] + y[b]) / 2
        cx[2] = x[b]
        cy[2] = y[b]
        cx[3] = (x[b] + x[h]) / 2
        cy[3] = (y[b] + y[h]) / 2
        cx[4] = x[h]
        cy[4] = y[h]
        curve(5)
        val bend = sign((x[b] - x[a]) * (y[h] - y[b]) - (y[b] - y[a]) * (x[h] - x[b])).let { if (it == 0f) 1f else it }
        if (halo != 0) flesh(ARM, ARM_BULGE, bend, ink, halo, skip = 5)
        flesh(ARM, ARM_BULGE, bend, ink, 0)
        mesh.ellipse(x[a], y[a], 5.1f * s, 5.1f * s, ink)
        // a mão: fechada nos golpes, aberta e comprida nos gestos
        val turn = atan2(y[h] - y[b], x[h] - x[b])
        val c = cos(turn)
        val n = sin(turn)
        fun at(i: Int, u: Float, v: Float) {
            bx[i] = x[h] + (c * u - n * v) * s
            by[i] = y[h] + (n * u + c * v) * s
        }
        at(0, -2.2f, -2.1f)
        at(1, 2f, -lerp(3.6f, 2.9f, open))
        at(2, lerp(5.6f, 7f, open), -lerp(3.5f, 2.3f, open))
        at(3, lerp(7.6f, 12.6f, open), -lerp(1.2f, 0.7f, open))
        at(4, lerp(7.4f, 12.4f, open), lerp(1.6f, 0.9f, open))
        at(5, lerp(5f, 6.6f, open), lerp(3.4f, 2.4f, open))
        at(6, 1.6f, lerp(3.4f, 2.7f, open))
        at(7, -2.2f, 2.1f)
        mesh.blob(bx, by, 8, ink)
        if (open > 0.4f) {
            at(0, 0.5f, 1.6f)
            at(1, 3.4f, 3.2f)
            at(2, 6.4f, 4.6f * open + 0.6f)
            at(3, 6.8f, 3.6f)
            at(4, 4.2f, 1.6f)
            mesh.blob(bx, by, 5, ink, split = 2)
        }
    }

    private fun leg(o: Int, ink: Ink, halo: Int) {
        val h = Body.THIGH + o
        val k = Body.KNEE + o
        val a = Body.ANKLE + o
        cx[0] = x[h]
        cy[0] = y[h]
        cx[1] = (x[h] + x[k]) / 2
        cy[1] = (y[h] + y[k]) / 2
        cx[2] = x[k]
        cy[2] = y[k]
        cx[3] = lerp(x[k], x[a], 0.5f)
        cy[3] = lerp(y[k], y[a], 0.5f)
        cx[4] = x[a]
        cy[4] = y[a]
        curve(5)
        val turn = dir * abs(side)
        if (halo != 0) {
            flesh(LEG, LEG_BULGE, turn, ink, halo)
            return
        }
        flesh(LEG, LEG_BULGE, turn, ink, 0)
        mesh.ellipse(x[h], y[h], 6.6f * s, 6.6f * s, ink)
        val t = Body.TOE + o
        val dx = x[t] - x[a]
        val dy = y[t] - y[a]
        val far = hypot(dx, dy).let { if (it == 0f) 1f else it }
        val long = max(far, 6.5f * s)
        val ux = dx / far
        val uy = dy / far
        val v = if (ux >= 0) 1f else -1f
        fun at(i: Int, u: Float, w: Float) {
            bx[i] = x[a] + ux * u - uy * w * v
            by[i] = y[a] + uy * u + ux * w * v
        }
        at(0, -4.4f * s, 0.6f * s)
        at(1, -2.4f * s, -3f * s)
        at(2, 1.8f * s, -3.2f * s)
        at(3, long * 0.55f, -0.6f * s)
        at(4, long * 0.95f, 1.2f * s)
        at(5, long + 2.2f * s, 3f * s)
        at(6, long + 0.6f * s, 4.2f * s)
        at(7, long * 0.45f, 3.7f * s)
        at(8, -2.6f * s, 4.2f * s)
        at(9, -4.6f * s, 3f * s)
        mesh.blob(bx, by, 10, ink)
    }

    private val lx = FloatArray(ROWS)
    private val ly = FloatArray(ROWS)
    private val rx = FloatArray(ROWS)
    private val ry = FloatArray(ROWS)

    /** Costelas, cintura e quadril: de lado tem peito e lombar, de frente tem ombros. */
    private fun trunk(front: Float, chest: Float, fromSide: Float) {
        val hip = lerp(8.4f, 12.6f, front)
        val waist = lerp(6.6f, 8.2f, front)
        val ribs = lerp(8.6f, 11.6f, chest)
        val wide = lerp(6.4f, 13.4f, chest)
        val right = dir > 0
        val f = fromSide
        fun row(i: Int, base: Int, from: Int, to: Int, l: Float, r: Float, up: Float) {
            val dx = x[to] - x[from]
            val dy = y[to] - y[from]
            val far = hypot(dx, dy).let { if (it == 0f) 1f else it }
            val ux = dx / far
            val uy = dy / far
            lx[i] = x[base] + (-uy * l + ux * up) * s
            ly[i] = y[base] + (ux * l + uy * up) * s
            rx[i] = x[base] + (-uy * r + ux * up) * s
            ry[i] = y[base] + (ux * r + uy * up) * s
        }
        row(0, Body.HIP, Body.HIP, Body.MID, -hip * 0.5f, hip * 0.5f, -8f)
        row(1, Body.HIP, Body.HIP, Body.MID, -hip + if (right) -1.4f * f else 0f, hip + if (right) 0f else 1.4f * f, -5f)
        row(2, Body.HIP, Body.HIP, Body.MID, -hip * 0.98f + (if (right) -1.2f else 0.4f) * f, hip * 0.98f + (if (right) -0.4f else 1.2f) * f, 3f)
        row(3, Body.MID, Body.HIP, Body.MID, -waist + (if (right) 1.1f else -0.2f) * f, waist + (if (right) 0.2f else -1.1f) * f, -3f)
        row(4, Body.MID, Body.MID, Body.CHEST, -ribs * 0.93f + (if (right) 0.2f else -0.7f) * f, ribs * 0.93f + (if (right) 0.7f else -0.2f) * f, 9f)
        row(5, Body.CHEST, Body.MID, Body.CHEST, -ribs + (if (right) -0.4f else -1.2f) * f, ribs + (if (right) 1.2f else 0.4f) * f, -7f)
        row(6, Body.CHEST, Body.MID, Body.CHEST, -wide * 0.96f, wide * 0.96f, -1.6f)
        row(7, Body.CHEST, Body.MID, Body.CHEST, -wide * 0.5f, wide * 0.5f, 3.6f)
        row(8, Body.NECK, Body.MID, Body.CHEST, -3.8f, 3.8f, -1f)
        mesh.begin()
        for (i in 0 until ROWS - 1) for (k in 0..2) {
            val t = k / 3f
            val a = max(0, i - 1)
            val d = min(ROWS - 1, i + 2)
            put(InkMesh.spline(lx[a], lx[i], lx[i + 1], lx[d], t), InkMesh.spline(ly[a], ly[i], ly[i + 1], ly[d], t), InkMesh.spline(rx[a], rx[i], rx[i + 1], rx[d], t), InkMesh.spline(ry[a], ry[i], ry[i + 1], ry[d], t))
        }
        put(lx[ROWS - 1], ly[ROWS - 1], rx[ROWS - 1], ry[ROWS - 1])
    }

    private fun put(lx: Float, ly: Float, rx: Float, ry: Float) = mesh.row(lx, ly, rx, ry, near.at(ly), near.at(ry))

    private fun head(chest: Float, fromSide: Float) {
        val n = Body.NECK
        val h = Body.HEAD
        val dx = x[h] - x[n]
        val dy = y[h] - y[n]
        val far = hypot(dx, dy).let { if (it == 0f) 1f else it }
        val ux = dx / far
        val uy = dy / far
        val m = fromSide * fromSide * (3 - 2 * fromSide)
        cx[0] = x[Body.CHEST]
        cy[0] = y[Body.CHEST] - s
        cx[1] = x[n]
        cy[1] = y[n]
        cx[2] = x[n] + ux * 7 * s + uy * dir * m * 1.2f * s
        cy[2] = y[n] + uy * 7 * s - ux * dir * m * 1.2f * s
        curve(3)
        neck[0] = lerp(8.4f, 11.5f, chest)
        flesh(neck, null, 1f, near, 0)
        val high = 23.4f * s
        val mx = x[h] - ux * 0.5f * s
        val my = y[h] - uy * 0.5f * s
        for (i in 0 until HEAD_FRONT.size / 2) {
            val u = lerp(HEAD_FRONT[i * 2], HEAD_SIDE[i * 2], m) * dir
            val v = lerp(HEAD_FRONT[i * 2 + 1], HEAD_SIDE[i * 2 + 1], m)
            bx[i] = mx + (-uy * u - ux * v) * high
            by[i] = my + (ux * u - uy * v) * high
        }
        mesh.blob(bx, by, HEAD_FRONT.size / 2, near)
    }

    private val neck = floatArrayOf(8.4f, 7.8f, 7f)

    private companion object {
        const val ROWS = 9
        val ARM = floatArrayOf(8.6f, 9.2f, 7.2f, 7.4f, 4.5f)
        val ARM_BULGE = floatArrayOf(0f, 0.3f, 0f, 0.5f, 0f)
        val LEG = floatArrayOf(14f, 14.4f, 9.4f, 10.4f, 7f, 5f)
        val LEG_BULGE = floatArrayOf(0f, -0.8f, -0.5f, 1.3f, 0.6f, 0f)

        /** O contorno da cabeça, com a altura valendo 1: de perfil para a direita e de frente. */
        val HEAD_SIDE = floatArrayOf(-0.02f, -0.5f, 0.2f, -0.44f, 0.33f, -0.27f, 0.345f, -0.1f, 0.4f, 0.04f, 0.335f, 0.1f, 0.33f, 0.2f, 0.3f, 0.33f, 0.17f, 0.42f, 0.02f, 0.33f, -0.12f, 0.3f, -0.3f, 0.17f, -0.41f, -0.06f, -0.36f, -0.32f, -0.2f, -0.46f)
        val HEAD_FRONT = floatArrayOf(0f, -0.5f, 0.2f, -0.46f, 0.32f, -0.31f, 0.355f, -0.1f, 0.34f, 0.05f, 0.32f, 0.15f, 0.27f, 0.28f, 0.15f, 0.42f, 0f, 0.46f, -0.15f, 0.42f, -0.27f, 0.28f, -0.335f, 0.1f, -0.355f, -0.1f, -0.32f, -0.31f, -0.2f, -0.46f)
    }
}
