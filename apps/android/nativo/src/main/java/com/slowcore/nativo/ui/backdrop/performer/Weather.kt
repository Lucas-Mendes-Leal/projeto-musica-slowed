package com.slowcore.nativo.ui.backdrop.performer

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** N7.5: o que cada ambiente e cada velocidade do efeito mudam no palco: chuva, corredor de shopping, disco no chão, fita... */
internal class Weather(private val stage: Stage) {
    private val mesh get() = stage.mesh
    private val inks get() = stage.inks
    private val clock get() = stage.clock
    private val floor = Stage.FLOOR
    private val body = Body()
    private val frame = DoubleArray(Motion.FRAME)
    private val look = Look()

    private fun arch(u: Float) = sin(u * PI.toFloat())

    /** O chão e o fundo, atrás dele. */
    fun behind() {
        val x0 = stage.middle
        mall(x0)
        val bass = stage[Air.Bass]
        if (bass > 0.02f) for (k in 5 downTo 0) {
            val r = (30 + k * 24) * (1 + 0.16f * stage.low * (1 - k * 0.12f))
            val c = fade(if (k % 2 == 1) inks.accent else inks.second, bass * (0.3f + 0.55f * stage.low) * (1 - k * 0.13f))
            mesh.ring(x0, floor + 4 + stage.low * 9 * (1 - k / 6f), r, r * 0.17f, 2 + stage.low * 3.5f, c)
        }
        val vinyl = stage[Air.Vinyl]
        if (vinyl > 0.02f) {
            val r = 138f
            val y = floor + 6
            mesh.ellipse(x0, y, r, r * FLAT, fade(0xFF0B0A0D.toInt(), vinyl))
            for (k in 0 until 9) mesh.ring(x0, y, r * (0.42f + k * 0.063f), r * (0.42f + k * 0.063f) * FLAT, 0.8f, fade(inks.accent, (0.1f + 0.05f * (k % 3)) * vinyl))
            for (o in 0..1) {
                val q = clock * 2.1f + o * PI.toFloat()
                val c = fade(WHITE, 0.13f * vinyl)
                mesh.patch(x0, y, x0 + cos(q) * r, y + sin(q) * r * FLAT, x0 + cos(q + 0.34f) * r, y + sin(q + 0.34f) * r * FLAT, x0 + cos(q + 0.17f) * r, y + sin(q + 0.17f) * r * FLAT, c, c, c, c)
            }
            mesh.ellipse(x0, y, r * 0.32f, r * 0.32f * FLAT, fade(inks.accent, vinyl))
        }
        val round = stage[Air.Round]
        if (round > 0.02f) {
            val c = fade(inks.second, 0.3f * round)
            for (k in 0 until 36) {
                val a = k * InkMesh.TAU / 36
                val b = a + 0.06f
                mesh.line(x0 - stage.orbitX + cos(a) * 86, floor + 4 - stage.orbitY + sin(a) * 15, x0 - stage.orbitX + cos(b) * 86, floor + 4 - stage.orbitY + sin(b) * 15, 1.6f, c)
            }
        }
        val phonk = stage[Air.Phonk]
        if (phonk > 0.02f) {
            val smoke = tone(inks.accent, 0xFFFF3C78.toInt(), 0.4f)
            for (k in 0 until 12) {
                val u = wrap(k / 12f + clock * 0.2f, 1f)
                mesh.glow(x0 + InkMesh.noise(k * 3f) * 150 + (if (k % 2 == 1) 1 else -1) * u * 70, floor - u * 26, 18 + 46 * u, smoke, 0.24f * phonk * arch(u))
            }
            for (s in intArrayOf(-1, 1)) { // faróis
                val e = 0.5f + 0.5f * stage.pulse(3f)
                mesh.glow(x0 + s * 122, floor - 34, 44f, 0xFFFFD6BE.toInt(), 0.4f * phonk * e)
                mesh.ellipse(x0 + s * 122, floor - 34, 11f, 4.6f, fade(0xFFFFF0E6.toInt(), phonk * (0.6f + 0.4f * e)))
            }
        }
        val water = stage[Air.Water]
        if (water > 0.02f) for (k in 0 until 5) {
            val x = x0 - 150 + k * 76 + sin(clock * 0.35f + k) * 20
            val c = fade(0xFF96DCFF.toInt(), 0.2f * water)
            val none = c and 0xFFFFFF
            mesh.patch(x - 9, -60f, x + 12, -60f, x + 4, floor + 20, x + 58, floor + 20, c, c, none, none)
        }
    }

    /** O corredor vazio, com o eco dele lá no fundo. */
    private fun mall(x0: Float) {
        val a = stage[Air.Mall]
        if (a <= 0.02f) return
        val c = fade(tone(inks.second, WHITE, 0.3f), 0.42f * a)
        for (k in 0 until 6) {
            val s = 0.72f.pow(k) * 1.02f
            val w = 190 * s
            val y = lerp(196f, floor + 12, s)
            val up = y - 250 * s
            mesh.line(x0 - w, y, x0 + w, y, 1.3f, c)
            mesh.line(x0 - w, up, x0 + w, up, 1.3f, c)
            mesh.line(x0 - w, y, x0 - w, up, 1.3f, c)
            mesh.line(x0 + w, y, x0 + w, up, 1.3f, c)
        }
        for (x in floatArrayOf(-190f, 190f)) for (y in floatArrayOf(floor + 12, floor - 244)) mesh.line(x0 + x, y, x0 + x * 0.12f, lerp(196f, y, 0.12f), 1.3f, c)
        val show = stage.show ?: return
        for (k in 3 downTo 1) {
            val s = 0.7f.pow(k)
            show.pose(max(0.0, stage.t - 0.42 * k), frame)
            frame[Poses.X] *= s.toDouble()
            body.place(frame, x0.toDouble(), lerp(196f, floor, s).toDouble(), Motion.BODY * s)
            val ink = 0.5f - 0.09f * k
            look.set(tone(inks.ground, inks.accent, ink), tone(inks.ground, inks.accent, ink * 0.35f), inks.ground, inks.ground, 0.35f, 0f)
            stage.ghost(body, look, a * (0.85f - 0.18f * k))
        }
    }

    // em quem a chuva bate: cabeça, ombros e mãos
    private val shelters = intArrayOf(Body.HEAD, Body.SHOULDER, Body.SHOULDER + Body.SIDE, Body.LEFT_HAND, Body.RIGHT_HAND)
    private val shelterSize = floatArrayOf(11f, 6f, 6f, 4f, 4f)

    /** O que passa na frente dele: chuva que respinga nos ombros, bolhas, poeira, vento. */
    fun inFront() {
        val x0 = stage.middle
        val storm = stage[Air.Storm]
        val wet = max(stage[Air.Rain], storm)
        if (wet > 0.02f) rain(wet, storm)
        val water = stage[Air.Water]
        if (water > 0.02f) for (i in 0 until 20) {
            val u = wrap(i * 0.618f + clock * (0.09f + 0.05f * abs(InkMesh.noise(i.toFloat()))), 1f)
            val r = 2 + 4 * abs(InkMesh.noise(i * 2f))
            mesh.ring(x0 + InkMesh.noise(i * 5f) * 175 + sin(clock * 1.4f + i) * 7, floor + 10 - u * 330, r, r, 1.2f, fade(0xFFC8EEFF.toInt(), 0.6f * water * arch(u)))
        }
        val slow = stage.mood.slowed
        if (slow > 0.05f) {
            val dust = tone(inks.accent, 0xFFAABEFF.toInt(), 0.6f)
            for (i in 0 until 22) {
                val u = wrap(i * 0.618f + clock * 0.045f, 1f)
                val x = x0 + InkMesh.noise(i * 9f) * 170 + sin(clock * 0.5f + i) * 12
                val r = 1.1f + abs(InkMesh.noise(i.toFloat())) * 1.5f
                mesh.dot(x, floor - u * 300, r, fade(dust, slow * 0.7f * arch(u)))
            }
        }
        val wind = stage.mood.sped + stage.mood.nightcore * 0.55f
        if (wind > 0.05f) {
            val c = tone(inks.accent, WHITE, 0.6f)
            for (i in 0 until 16) {
                val u = wrap(i * 0.618f + clock * (1.3f + abs(InkMesh.noise(i.toFloat()))), 1f)
                val y = 80 + wrap(i * 47f, 250f)
                val x = stage.wide + 60 - u * (stage.wide + 160)
                mesh.line(x, y, x + 26 + 50 * abs(InkMesh.noise(i * 2f)), y, 1.3f, fade(c, 0.34f * wind * arch(u)))
            }
        }
    }

    private fun rain(wet: Float, storm: Float) {
        val n = if (storm > stage[Air.Rain]) 64 else 44
        val wind = storm * 95
        val drop = fade(0xFFBED7F5.toInt(), 0.42f * wet)
        val b = stage.body
        for (i in 0 until n) {
            val long = 430 / (560 + InkMesh.noise(i * 3f) * 140)
            val k = clock / long * (1 - 0.35f * stage.mood.slowed) + i * 0.618f
            val u = wrap(k, 1f)
            val id = floor(k) * 7 + i
            val x = wrap(InkMesh.noise(wrap(id * 1.31f, 1000f)) * 400 + i * 37, stage.wide + 70) - 30 + wind * u
            val y = -30 + u * 430
            var end = floor + 8 + InkMesh.noise(i.toFloat()) * 8
            for (j in shelters.indices) {
                val r = shelterSize[j] * Motion.BODY.toFloat()
                val top = b.y[shelters[j]].toFloat() - r
                if (abs(x - b.x[shelters[j]].toFloat()) < r && top < end) end = top + r * 0.3f
            }
            if (y < end) {
                mesh.line(x, y, x - wind * 0.03f, y - 15, 1.1f, drop)
            } else {
                val e = (y - end) / 70
                if (e < 1) {
                    val c = fade(0xFFD7E8FF.toInt(), (1 - e) * 0.75f * wet)
                    for (s in intArrayOf(-1, 1)) mesh.line(x + s * 2, end - 1, x + s * (3 + 7 * e), end - 2 - 7 * sin(e * 3), 1.1f, c)
                }
            }
        }
    }

    /** O raio da tempestade: por um instante, tudo clareia e ele vira sombra. */
    fun bolt(top: Float, bottom: Float) {
        val a = stage.bolt
        mesh.box(-12f, top, stage.wide + 12, bottom, fade(tone(inks.accent, WHITE, 0.72f), a * 0.5f))
        val c = fade(WHITE, a)
        var x = stage.boltX
        var y = -20f
        for (i in 0 until 9) {
            val nx = x + InkMesh.noise(stage.boltSeed + i * 3) * 34
            mesh.line(x, y, nx, y + 44, 5 * a + 1, c)
            x = nx
            y += 44
            if (i == 3) {
                mesh.line(x, y, x + 30, y + 34, 1.6f, c)
                mesh.line(x + 30, y + 34, x + 22, y + 70, 1.6f, c)
            }
        }
    }

    /** Por cima de tudo: a cor do ambiente, a fita, o rádio, a porta entreaberta. */
    fun over(top: Float, bottom: Float, cameraX: Float) {
        val left = -12f
        val right = stage.wide + 12
        fun tint(color: Int, a: Float) {
            if (a > 0.004f) mesh.box(left, top, right, bottom, fade(color, a))
        }
        tint(0xFF1E6EDC.toInt(), 0.16f * stage[Air.Water])
        tint(0xFFC81450.toInt(), 0.1f * stage[Air.Phonk])
        val vinyl = stage[Air.Vinyl]
        if (vinyl > 0.02f) {
            tint(0xFFFFAA5A.toInt(), 0.08f * vinyl)
            for (i in 0 until 12) {
                val s = floor(clock * 9) + i * 17
                mesh.dot(wrap(s * 83, stage.wide), top + wrap(s * 131, bottom - top), 0.8f, fade(WHITE, 0.4f * vinyl))
            }
        }
        val radio = stage[Air.Radio]
        if (radio > 0.02f) {
            tint(0xFF000000.toInt(), radio * (0.12f + max(0f, InkMesh.noise(clock * 11) * 0.07f)))
            val s = floor(clock * 7)
            for (i in 0..1) if (InkMesh.noise(s + i * 9) > 0.1f) {
                val x = wrap(s * 97 + i * 140, stage.wide)
                mesh.line(x, top, x + InkMesh.noise(s) * 8, bottom, 0.8f, fade(0xFFF0E1C3.toInt(), 0.25f * radio))
            }
            mesh.vignette(stage.middle, 260f, 130f, 430f, fade(0xFF0A0602.toInt(), 0.85f * radio))
        }
        val tape = stage[Air.Tape]
        if (tape > 0.02f) {
            var y = top
            while (y < bottom) {
                mesh.box(left, y, right, y + 1.4f, fade(0, 0.14f * tape))
                y += 4
            }
            val band = top + wrap(clock * 95, bottom - top + 80) - 40
            mesh.box(left, band - 22, right, band, fade(WHITE, 0f), fade(WHITE, 0.1f * tape))
            mesh.box(left, band, right, band + 22, fade(WHITE, 0.1f * tape), fade(WHITE, 0f))
        }
        val room = stage[Air.Room]
        if (room > 0.02f) {
            val half = 66 + 5 * sin(clock * 0.6f) + stage.low * 7
            val x = stage.middle + cameraX * 0.75f
            val dark = fade(0xFF0C090E.toInt(), 0.93f * room)
            val none = dark and 0xFFFFFF
            for (s in intArrayOf(-1, 1)) {
                val a = x + s * half
                val b = a + s * 30
                val end = if (s < 0) left else right
                mesh.patch(a, top, b, top, a, bottom, b, bottom, none, dark, none, dark)
                mesh.patch(b, top, end, top, b, bottom, end, bottom, dark, dark, dark, dark)
            }
            val warm = 0xFFFFCE96.toInt()
            mesh.box(x - half, top, x + half, bottom, fade(warm, 0.07f * room))
            mesh.patch(x - half, floor + 10, x + half, floor + 10, x - half * 1.7f, floor + 92, x + half * 1.7f, floor + 92, fade(warm, 0.2f * room), fade(warm, 0.2f * room), fade(warm, 0f), fade(warm, 0f))
        }
    }

    private companion object {
        /** O disco deitado no chão. */
        const val FLAT = 0.19f
    }
}
