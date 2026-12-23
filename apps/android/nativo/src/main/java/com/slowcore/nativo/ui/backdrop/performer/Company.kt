package com.slowcore.nativo.ui.backdrop.performer

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * N7.5: quem divide o palco com o Intérprete: os rivais da Luta, o corpo de baile da Dança, a plateia e a guitarra do Rock,
 * as pétalas e o par do Lírico. E o que sai dele no ápice: os raios e as chamas.
 */
internal class Company(private val stage: Stage) {
    private val mesh get() = stage.mesh
    private val inks get() = stage.inks
    private val show get() = stage.show!!
    private val t get() = stage.t

    private val body = Body()
    private val frame = DoubleArray(Motion.FRAME)
    private val look = Look()

    /** Uma sombra de tinta, da cor da capa com a força [by]. */
    private fun shadow(by: Float, open: Float = 0f): Look =
        look.set(tone(inks.ground, inks.accent, by), tone(inks.ground, inks.accent, by * 0.35f), inks.ground, inks.ground, 0.35f, open)

    private fun other(v: DoubleArray, x: Float, y: Float, size: Float, alpha: Float, look: Look, melt: Float = 0f) {
        if (alpha <= 0.02f) return
        body.place(v, x.toDouble(), y.toDouble(), Motion.BODY * size)
        body.melt(melt.toDouble(), x.toDouble(), y.toDouble(), 1.7)
        stage.ghost(body, look, alpha)
    }

    // ---- Luta ----

    private val now = DoubleArray(Poses.SIZE)

    /** [now] = de [a] para [b]. */
    private fun between(a: DoubleArray, b: DoubleArray, by: Float) {
        for (i in now.indices) now[i] = mix(a[i], b[i], by.toDouble())
    }

    private fun toward(b: DoubleArray, by: Float) = between(now, b, by)

    private val block = Poses["block"]
    private val ready = Poses["crossW"]
    private val over = Poses["overW"]

    private fun before(blows: List<Rival.Blow>, k: Int) = if (blows[k].dodge) ready else if (k > 0) block else over

    /** Onde o rival precisa estar para apanhar: na ponta do golpe. */
    private fun place(r: Rival, h: Rival.Blow) {
        show.pose(h.at, frame)
        body.place(frame, stage.middle.toDouble(), Stage.FLOOR.toDouble(), Motion.BODY)
        val hip = body.x[Body.HIP] - stage.middle
        h.x = when {
            h.far > 0 -> hip + r.side * h.far
            h.dodge -> hip + r.side * 40
            else -> body.x[h.joint] - stage.middle + r.side * if (h.strength > 0.6) 15 else 19
        }
    }

    /** Sombras de tinta que vêm dos dois lados. Cada uma chega, apanha na batida e se desmancha. */
    fun rivals() {
        for (r in show.dance.rivals) {
            val blows = r.blows
            val first = blows.first()
            val last = blows.last()
            if (t < first.at - 0.95) break
            if (t > last.at + 0.6) continue
            for (h in blows) if (h.x.isNaN()) place(r, h)
            val k = blows.lower(t + 1e-9) { it.at }
            val x: Float
            var alpha = 1f
            var melt = 0f
            var air = 0.0
            if (k == 0) {
                val since = (t - (first.at - 0.95)).toFloat()
                val u = (since / 0.95f).coerceIn(0f, 1f)
                x = first.x.toFloat() + r.side * 205 * (1 - u).pow(1.6f)
                between(Poses["run1"], Poses["run2"], 0.5f + 0.5f * sin(since * 15 + r.side))
                toward(if (first.dodge) ready else over, smooth(0.62f, 0.86f, u))
                alpha = smooth(0f, 0.25f, u)
            } else if (k < blows.size) {
                val p = blows[k - 1]
                val n = blows[k]
                val since = (t - p.at).toFloat()
                val u = (since / (n.at - p.at).toFloat()).coerceIn(0f, 1f)
                x = lerp(p.x.toFloat(), n.x.toFloat(), smooth(0f, 1f, u)) + r.side * 9 * sin(min(1f, since / 0.34f) * PI.toFloat())
                between(before(blows, k - 1), Poses[if (p.dodge) "cross" else "recoil"], smooth(0f, 0.07f, since))
                toward(if (n.dodge) ready else block, smooth(0.25f, 0.85f, u))
            } else {
                val since = (t - last.at).toFloat()
                val u = (since / 0.58f).coerceIn(0f, 1f)
                x = last.x.toFloat() + r.side * (1 - (1 - u).pow(2.4f)) * (34 + 100 * last.strength.toFloat())
                between(before(blows, blows.size - 1), Poses["recoil"], smooth(0f, 0.06f, since))
                toward(Poses["fly"], smooth(0.05f, 0.6f, u))
                air = (8 + 34 * last.strength) * sin(min(1f, u * 1.15f) * PI)
                alpha = 1 - smooth(0.35f, 1f, u)
                melt = smooth(0.5f, 1f, u) * 0.7f
            }
            if (k == blows.size) now[Poses.AIR] = air
            if (r.side > 0) now[Poses.YAW] = 180 - now[Poses.YAW]
            now[Poses.X] = 0.0
            other(now, stage.middle + x, Stage.FLOOR, 0.97f, alpha * if (first.far > 0) 1f else 1 - stage.held, shadow(0.46f), melt)
        }
    }

    // ---- Dança ----

    /** Quando a música cresce, um corpo de baile nasce do chão e dança junto; às vezes em cânone, um depois do outro. */
    fun crew(level: Float) {
        val a = smooth(1.15f, 1.9f, level)
        if (a <= 0.01f) return
        val bars = show.dance.bars
        val canon = bars.isNotEmpty() && bars[(bars.lower(t) { it.at } - 1).coerceAtLeast(0)].number % 4 == 2
        val step = show.beatLong(t)
        for (i in 0 until 4) {
            val order = CREW_ORDER[i]
            val up = smooth((order - 1) * 0.12f, (order - 1) * 0.12f + 0.6f, a)
            val u = max(0.0, t - if (canon) step * ((order + 1) / 2) else 0.0)
            show.pose(u, frame)
            show.groove(u, frame, 0.8)
            if (CREW_X[i] < 0) Motion.mirror(frame)
            frame[Poses.X] *= CREW_SIZE[i] * 0.8
            other(frame, stage.middle + CREW_X[i], Stage.FLOOR + CREW_Y[i], CREW_SIZE[i], up * (1 - stage.held), shadow(CREW_INK[i], open = 1f), 1 - up)
        }
    }

    // ---- Rock ----

    /** Os canhões de luz, que mudam de lugar na batida. */
    fun beams(a: Float) {
        if (a <= 0.02f) return
        mesh.flush()
        val i = show.beat(t)
        val p = show.beatShare(t)
        for (k in 0 until 4) {
            val on = if ((i + k) % 4 == 0) 1f else if ((i + k) % 2 == 0) 0.45f else 0.2f
            val x = stage.middle - 144 + k * 96
            val q = sin(i * 1.7f + k * 2.1f) * 0.55f + sin(stage.clock * 0.9f + k) * 0.12f
            val far = x + sin(q) * 420
            val c = fade(if (k % 2 == 1) inks.accent else inks.second, 0.34f * a * on * (1 - 0.6f * p))
            val none = c and 0xFFFFFF
            mesh.patch(x - 3, -60f, x + 3, -60f, far - 46, Stage.FLOOR + 20, far + 46, Stage.FLOOR + 20, c, c, none, none)
        }
        mesh.flush(bright = true)
    }

    /** A plateia na beira do palco, pulando na batida. */
    fun crowd(b: Float, bottom: Float) {
        if (b <= 0.02f) return
        val a = smooth(0f, 0.3f, b)
        val p = show.beatShare(t)
        val dark = tone(inks.ground, 0xFF000000.toInt(), 0.45f)
        val rim = tone(inks.ground, inks.accent, 0.34f)
        val many = (stage.wide / 30).toInt() + 1
        for (row in 0..1) {
            val c = fade(if (row > 0) dark else rim, a)
            for (k in 0 until many) {
                val n = k * 7f + row * 31
                val x = k * 30f + row * 14 - 6 + InkMesh.noise(n) * 7
                val jump = exp(-wrap(p + InkMesh.noise(n + 3) * 0.09f + 1, 1f) * 4)
                val y = Stage.FLOOR + 30 + row * 13 + InkMesh.noise(n + 5) * 5 + (1 - b) * 40 - jump * (5 + 7 * b)
                val r = 6.4f + row * 0.9f
                mesh.ellipse(x, y, r * 0.86f, r, c)
                mesh.begin()
                for (j in 5 downTo 0) {
                    val q = j / 5f
                    val half = r * 2 * (1 - q * q)
                    val high = (1 - q) * (1 - q) * (y + 42) + 2 * q * (1 - q) * (y + r * 1.1f) + q * q * (y + r * 0.9f)
                    val d = if (j == 0) c and 0xFFFFFF else c // some embaixo, atrás da onda
                    mesh.row(x - half, high, x + half, high, d, d)
                }
                if (InkMesh.noise(n + 9) > -0.1f && b > 0.6f) {
                    val s = if (InkMesh.noise(n) > 0) 1 else -1
                    val hand = x + s * r * 1.5f + InkMesh.noise(n + 2) * 4
                    bend(x + s * r * 1.5f, y + r * 2, x + s * r * 2.2f, y - 4, hand, y - 17 - jump * 7, 5)
                    mesh.stroke(c) { 4.4f }
                    mesh.dot(hand, y - 20 - jump * 7, 3.4f, c)
                }
            }
        }
        // embaixo tudo escurece junto, atrás do tempo e dos botões
        val y = Stage.FLOOR + 72 + (1 - b) * 40
        mesh.box(-20f, y - 32, stage.wide + 20, y, fade(dark, 0f), fade(dark, a))
        mesh.box(-20f, y, stage.wide + 20, min(bottom, y + 60), fade(dark, a), fade(dark, 0f))
    }

    /** Uma curva de um ponto a outro, puxada por um terceiro. */
    private fun bend(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, n: Int) {
        mesh.path()
        for (i in 0 until n) {
            val u = i / (n - 1f)
            val a = (1 - u) * (1 - u)
            val b = 2 * u * (1 - u)
            mesh.to(a * x0 + b * cx + u * u * x1, a * y0 + b * cy + u * u * y1)
        }
    }

    private val wood = Ink()
    private val gx = FloatArray(GUITAR.size / 4 * 3)
    private val gy = FloatArray(GUITAR.size / 4 * 3)

    /** A guitarra de luz, que só existe enquanto ele toca. */
    fun guitar(a: Float) {
        if (a <= 0.02f) return
        val b = stage.body
        fun x(j: Int) = b.x[j].toFloat()
        fun y(j: Int) = b.y[j].toFloat()
        val hx = lerp(x(Body.HIP), x(Body.RIGHT_HAND), 0.55f)
        val hy = lerp(y(Body.HIP), y(Body.RIGHT_HAND), 0.6f) - 6
        val dx = x(Body.LEFT_HAND) - hx
        val dy = y(Body.LEFT_HAND) - hy
        val far = hypot(dx, dy).coerceAtLeast(1f)
        val s = Motion.BODY.toFloat()
        val ux = dx / far * s
        val uy = dy / far * s
        fun px(u: Float, k: Float) = hx + ux * u - uy * k
        fun py(u: Float, k: Float) = hy + uy * u + ux * k
        val neck = far / s
        val beat = stage.pulse(6f)
        val c = fade(tone(inks.second, WHITE, 0.25f), a)
        mesh.line(px(6f, 0f), py(6f, 0f), px(neck + 13, 0f), py(neck + 13, 0f), 4.2f * s, c)
        mesh.line(px(neck + 13, 0f), py(neck + 13, 0f), px(neck + 20, -2f), py(neck + 20, -2f), 7 * s, c)
        // o corpo da guitarra: curvas de quatro em quatro números (o puxão e o fim)
        var u0 = 15f
        var k0 = -5f
        var n = 0
        for (i in GUITAR.indices step 4) {
            for (q in 0..2) {
                val u = q / 3f
                val d = (1 - u) * (1 - u)
                val e = 2 * u * (1 - u)
                val f = u * u
                val along = d * u0 + e * GUITAR[i] + f * GUITAR[i + 2]
                val across = d * k0 + e * GUITAR[i + 1] + f * GUITAR[i + 3]
                gx[n] = px(along, across)
                gy[n++] = py(along, across)
            }
            u0 = GUITAR[i + 2]
            k0 = GUITAR[i + 3]
        }
        mesh.blob(gx, gy, n, wood.flat(fade(tone(inks.accent, WHITE, 0.3f), a)), split = 2)
        mesh.dot(px(-2f, 0f), py(-2f, 0f), 4.6f * s, fade(inks.ground, 0.75f * a))
        val string = fade(WHITE, (0.55f + 0.45f * beat) * a)
        for (k in -1..1) {
            val o = k * 1.3f
            val off = o + beat * 2.4f * sin(stage.clock * 90 + o)
            bend(px(-14f, o), py(-14f, o), px(neck * 0.4f, off), py(neck * 0.4f, off), px(neck + 16, o), py(neck + 16, o), 6)
            mesh.stroke(string) { 1f }
        }
        mesh.glow(hx, hy, 60 * s, inks.accent, 0.3f * beat * a)
    }

    // ---- Lírico ----

    /** Pétalas de luz que sobem em espiral à volta dele: umas atrás, outras na frente. */
    fun petals(a: Float, front: Boolean) {
        if (a <= 0.02f) return
        val x0 = stage.body.x[Body.HIP].toFloat()
        val n = 46
        for (i in 0 until n) {
            val u = wrap(i / n.toFloat() + stage.clock * 0.055f * (1 - 0.4f * stage.mood.slowed), 1f)
            val q = stage.clock * 0.8f + i * 2.399f
            val d = sin(q)
            if ((d > 0) != front) continue
            val up = sin(u * PI.toFloat())
            val r = (26 + 58 * up) * (0.7f + 0.3f * a)
            val x = x0 + cos(q) * r
            val y = Stage.FLOOR - u * 265 + d * 9
            val long = 7 + 5 * (d + 1)
            val k = cos(q) * 1.1f + u * 3
            bend(x - cos(k) * long, y - sin(k) * long, x, y - 4, x + cos(k) * long, y + sin(k) * long, 6)
            val alpha = up * a * (0.55f + 0.27f * abs(d) * if (front) 1 else -1)
            mesh.stroke(fade(tone(if (i % 3 > 0) inks.accent else inks.second, WHITE, if (front) 0.45f else 0.1f), alpha)) { sin(it * PI.toFloat()) * (4.6f + 1.9f * d) + 0.2f }
        }
    }

    /** A outra metade. Longe na parte contida, perto no verso, e no refrão os dois giram um em volta do outro. */
    fun partner(a: Float, front: Boolean) {
        if (a <= 0.02f) return
        val seed = (show.dance.seed.toLong() and 0xFFFFFFFFL) % 7
        val q = stage.clock * 0.75f + seed
        val near = smooth(0.3f, 1.2f, stage.level)
        val spin = smooth(1.2f, 1.9f, stage.level)
        val dx = lerp(lerp(128f, 84f, near) * if (seed % 2 == 1L) 1 else -1, cos(q) * 74, spin)
        val dz = spin * sin(q)
        if ((dz > 0) != front) return
        val u = max(0.0, t - 0.35)
        show.pose(u, frame)
        show.groove(u, frame, 0.6)
        Motion.mirror(frame)
        frame[Poses.X] *= 0.6
        frame[Poses.AIR] += stage.lift * 0.9 + spin * 10 * sin(q * 1.3f)
        mesh.glow(stage.middle + dx, Stage.FLOOR - 120 - frame[Poses.AIR].toFloat(), 90f, inks.second, 0.16f * a)
        look.set(tone(inks.second, WHITE, 0.3f), tone(inks.ground, inks.second, 0.7f), tone(inks.ground, inks.second, 0.4f), tone(inks.ground, inks.second, 0.4f), 0.4f, open = 1f)
        other(frame, stage.middle + dx, Stage.FLOOR, 0.95f + 0.07f * dz, a * (if (front) 0.62f else 0.5f) * (0.55f + 0.45f * near), look)
    }

    // ---- as cópias dele no ar ----

    /** O eco do Slowed, as cores separadas do Nightcore, o arrasto do acelerado. */
    fun echoes() {
        val slow = stage.mood.slowed
        if (slow > 0.03f) for (i in 3 downTo 1) {
            val u = max(0.0, t - 0.15 * i)
            show.pose(u, frame)
            show.groove(u, frame, 0.7)
            frame[Poses.AIR] += i * 3 * slow + stage.lift
            shadow(0.72f, stage.open).ink = tone(inks.accent, COLD, 0.2f + 0.2f * i)
            other(frame, stage.middle, Stage.FLOOR, 1 + 0.018f * i, slow * (0.4f - 0.09f * i), look)
        }
        val night = stage.mood.nightcore
        if (night > 0.03f) for (s in intArrayOf(-1, 1)) {
            val c = if (s < 0) MAGENTA else AQUA
            val far = s * (3 + 7 * stage.pulse(6f)) * night
            body.copyFrom(stage.body)
            for (j in 0 until Body.JOINTS) body.x[j] += far.toDouble()
            stage.ghost(body, look.set(c, c, c, c, 0.1f, stage.open), 0.62f * night)
        }
        val sped = stage.mood.sped
        if (sped > 0.03f) for (i in 2 downTo 1) {
            show.pose(max(0.0, t - 0.045 * i), frame)
            other(frame, stage.middle + i * 9 * sped, Stage.FLOOR, 1f, sped * (0.3f - 0.1f * i), shadow(0.7f))
        }
    }

    // ---- o ápice ----

    /** Depois do ápice, chamas de tinta sobem do corpo enquanto a música continua forte. */
    fun aura(a: Float) {
        if (a <= 0.03f) return
        val b = stage.body
        for (i in 0 until 30) {
            val j = FLAMES[i % FLAMES.size]
            val u = wrap(stage.clock * (1.5f + 0.5f * InkMesh.noise(i * 3f)) + i * 0.618f, 1f)
            val s = (stage.clock * 1.5f + i * 0.618f).toInt() * 7f + i
            val h = (40 + 54 * abs(InkMesh.noise(s + 3))) * (0.5f + 0.6f * a)
            val x = b.x[j].toFloat() + InkMesh.noise(s) * 27
            val y = b.y[j].toFloat() - u * h * 0.9f
            val long = h * (1 - u) * 0.8f
            val w = sin(stage.clock * 6 + i) * 7
            bend(x, y + 8, x + w * 0.1f, y - long * 0.45f, x + w, y - long, 7)
            val c = tone(if (i % 3 > 0) inks.accent else inks.second, WHITE, 0.25f + 0.4f * (1 - u))
            mesh.stroke(fade(c, a * 0.8f * (1 - u))) { sin(min(1f, it * 1.25f + 0.12f) * PI.toFloat()).coerceAtLeast(0f) * (8 * (1 - u) + 1.4f) + 0.2f }
        }
    }

    /** Raios que saem de trás dele no instante do ápice. */
    fun rays(a: Float) {
        if (a <= 0.02f) return
        mesh.flush()
        val x = stage.body.x[Body.MID].toFloat()
        val y = stage.body.y[Body.MID].toFloat()
        for (i in 0 until 14) {
            val q = i / 14f * InkMesh.TAU + stage.clock * 0.25f + InkMesh.noise(i.toFloat()) * 0.2f
            val r = 170 + 260 * abs(InkMesh.noise(i * 5f + 3))
            val d = 0.05f + 0.05f * abs(InkMesh.noise(i * 2f))
            mesh.beam(x, y, x + cos(q - d) * r, y + sin(q - d) * r, x + cos(q + d) * r, y + sin(q + d) * r, fade(if (i % 2 == 1) inks.accent else inks.second, 0.5f * a))
        }
        mesh.flush(bright = true)
    }

    private companion object {
        val CREW_ORDER = intArrayOf(3, 4, 1, 2)
        val CREW_X = floatArrayOf(-118f, 118f, -68f, 68f)
        val CREW_Y = floatArrayOf(-15f, -15f, -8f, -8f)
        val CREW_SIZE = floatArrayOf(0.7f, 0.7f, 0.86f, 0.86f)
        val CREW_INK = floatArrayOf(0.24f, 0.24f, 0.36f, 0.36f)
        const val COLD = 0xFF96AAFF.toInt()
        const val MAGENTA = 0xFFFF46BE.toInt()
        const val AQUA = 0xFF3CE1FF.toInt()
        val GUITAR = floatArrayOf(
            20f, -15f, 8f, -12f, 0f, -8f, -8f, -13f, -21f, -14f, -20f, 0f, -20f, 15f, -6f, 13f, 2f, 8f, 9f, 12f, 22f, 14f, 15f, 5f, 15f, 0f, 15f, -5f,
        )
        val FLAMES = intArrayOf(
            Body.HEAD, Body.SHOULDER, Body.SHOULDER + Body.SIDE, Body.ELBOW, Body.RIGHT_ELBOW, Body.LEFT_HAND, Body.RIGHT_HAND, Body.MID, Body.HIP, Body.KNEE, Body.RIGHT_KNEE,
        )
    }
}
