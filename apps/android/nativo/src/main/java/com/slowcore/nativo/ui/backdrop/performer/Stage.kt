package com.slowcore.nativo.ui.backdrop.performer

import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.slowcore.nativo.ui.backdrop.Mood
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.smooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** O que o ambiente do efeito muda na cena. */
internal enum class Air(val id: String) {
    Rain("rain"), Storm("storm"), Round("8d-audio"), Bass("bass-boost"), Concert("concert-hall"), Mall("empty-mall"), Water("underwater"),
    Vinyl("lofi"), Tape("cassette"), Radio("vintage-radio"), Phonk("phonk-drive"), Room("muffled"),
}

/**
 * N7.5: o palco do Intérprete, na folha de 360 de largura do protótipo aprovado, com o chão em [FLOOR]. Guarda o que está
 * no ar (respingos, rastros, tremor) e desenha o momento [t] da música. A companhia dele está em [Company] e os ambientes,
 * em [Weather].
 */
internal class Stage(val inks: StageInks, val mood: Mood) {
    val mesh = InkMesh()
    private val figure = Figure(mesh)
    val body = Body()
    private val company = Company(this)
    private val weather = Weather(this)
    lateinit var canvas: Canvas
        private set

    var show: Show? = null
    var t = 0.0
        private set
    var clock = 0f
        private set
    private var passed = 0f

    /** O meio do palco e a largura da folha. */
    var middle = 180f
    var wide = 360f

    // o som de agora
    var low = 0f
        private set
    var energy = 0f
        private set
    var level = 0f
        private set

    /** A música prendendo o ar antes do ápice (0 a 1). */
    var held = 0f
        private set

    /** O quanto cada ambiente está na cena, trocando aos poucos. */
    val air = FloatArray(Air.entries.size)
    operator fun get(a: Air): Float = air[a.ordinal]

    // o que está no ar
    private var power = 0f
    private var blast = 0f
    var bolt = 0f
        private set
    var boltX = 0f
        private set
    var boltSeed = 0f
        private set
    private var lastBolt = -9f
    private var fill = 0f
    private var shake = 0f
    private var flash = 0f
    private var zoom = 0f
    var lift = 0f
        private set
    var open = 0f
        private set
    var orbitX = 0f
        private set
    var orbitY = 0f
        private set
    private var last = -1.0
    private var warm = 0
    private val drops = ArrayList<Drop>()
    private val rings = ArrayList<Ring>()
    private val trail = Trail()
    private val frame = DoubleArray(Motion.FRAME)
    private val dice = Random(7)
    private val look = Look()

    private class Drop(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float, val color: Int, val life: Float, val kind: Int = SPLASH, var age: Float = 0f) {
        var landed = false
        var long = life
    }

    private class Ring(val x: Float, val y: Float, val color: Int, val size: Float = 1f, val flat: Boolean = false) {
        var age = 0f
    }

    /** A música pulou, ou é outra: nada do que estava no ar vale mais. */
    private fun clear(show: Show) {
        drops.clear()
        rings.clear()
        trail.clear()
        shake = 0f
        flash = 0f
        zoom = 0f
        fill = 0f
        bolt = 0f
        blast = 0f
        last = t
        val before = show.dance.peaks.lastOrNull { it.at <= t }
        power = if (before == null) 0f else (before.strength * exp(-(t - before.at) * 0.28)).toFloat()
    }

    /** O efeito mudou: um clarão no corpo. */
    fun touched() {
        fill = 1f
        rings += Ring(body.x[Body.HIP].toFloat(), FLOOR - 110, inks.accent)
    }

    private fun air(seconds: Float, wanted: List<String>) {
        val by = 1 - exp(-seconds * 2.4f)
        for (a in Air.entries) air[a.ordinal] = lerp(air[a.ordinal], if (a.id in wanted) 1f else 0f, by)
    }

    /**
     * Desenha o segundo [t]. [seconds] é o tempo desde o último desenho (0 com a música parada) e [real], o tempo que passou
     * mesmo assim. [rise] vai de 0 (só a poça) a 1. A folha vai de [top] até [bottom].
     */
    fun draw(canvas: Canvas, show: Show, page: android.graphics.Bitmap?, t: Double, seconds: Float, real: Float, ambiences: List<String>, rise: Float, top: Float, bottom: Float) {
        this.canvas = canvas
        mesh.canvas = canvas
        val jumped = show !== this.show || t < this.t - 0.12 || t > this.t + 1.2
        this.show = show
        this.t = t
        if (jumped) clear(show)
        passed = seconds
        clock += seconds
        air(real, ambiences)
        val radio = this[Air.Radio]
        inks.sepia(radio)
        paperPaint.colorFilter = if (radio > 0.02f) OLD else null
        val dance = show.dance
        val end = show.seconds
        val slow = mood.slowed
        val fast = mood.nightcore + mood.sped * 0.5f
        val loud = show.force(t)
        low = show.low(t)
        level = show.level(t)
        energy = show.energy(t).toFloat()
        val lyric = show.style == PerformerStyle.Lyric
        val soft = lyric || show.style == PerformerStyle.Dance

        // ---- o corpo ----
        val v = frame
        show.pose(t, v)
        val cameraX = v[Poses.X].toFloat()
        val awake = ease(0.0, 3.0, t) * ease(end - 3, end - 4.5, t)
        show.groove(t, v, show.groove(t) * awake * (1 - held) * (1 + 0.7 * mood.nightcore + 0.9 * this[Air.Bass] * low - 0.25 * slow))
        val breath = sin(clock * 1.7f)
        v[Poses.LEAN] += breath * (1.2 - level.coerceIn(0f, 1f))
        v[Poses.LEFT_ARM + 1] += breath * 1.6
        v[Poses.RIGHT_ARM + 1] += breath * 1.6
        v[Poses.SCALE] *= 1 - 0.05 * mood.nightcore + 0.02 * slow + 0.05 * mood.nightcore * pulse(5f)
        lift = (if (lyric) smooth(1.1f, 1.9f, level) * (15 + 6 * sin(clock * 1.3f)) * (1 - held) else 0f) +
            this[Air.Water] * (12 + 6 * sin(clock * 1.1f)) + this[Air.Bass] * low * 13 + slow * if (soft) 6 else 3
        v[Poses.AIR] += lift * (1 - ease(4.0, 34.0, v[Poses.AIR])) * ease(1.0, 3.0, t) * ease(end - 3, end - 4.6, t)
        val melt = max(ease(end - 1.7, end - 0.25, t), 1.0 - rise).toFloat()
        body.place(v, middle.toDouble(), FLOOR.toDouble(), Motion.BODY)
        val x = middle + v[Poses.X].toFloat()
        body.melt(melt.toDouble(), x.toDouble(), FLOOR.toDouble(), 1.9)
        val next = dance.peaks.firstOrNull { it.at > t && it.at - t < 1.5 }
        held = if (next == null) 0f else (ease(1.2, 0.3, next.at - t) * ease(0.5, 0.95, next.strength)).toFloat()
        if (seconds > 0) strike(show, x)
        last = max(last, t)
        power *= exp(-seconds * 0.28f)
        blast *= exp(-seconds * 2.1f)
        bolt *= exp(-seconds * 7)
        fill *= exp(-seconds * 3)
        shake *= exp(-seconds * 7)
        flash *= exp(-seconds * 4)
        zoom *= exp(-seconds * 3.2f)
        val shakeX = shake * 9 * InkMesh.noise(clock * 38)
        val shakeY = shake * 9 * InkMesh.noise(clock * 41 + 80)
        val tape = this[Air.Tape].let { a -> if (a > 0.02f && InkMesh.noise((clock * 14).toInt() * 0.31f) > 0.45f) InkMesh.noise((clock * 14).toInt() * 2f) * 9 * a else 0f }

        // ---- o papel ----
        val ground = inks.ground
        canvas.save()
        if (tape != 0f) canvas.translate(tape, 0f)
        mesh.box(-12f, top, wide + 12, bottom, ground)
        mesh.glow(middle, 220f, 330f, tone(ground, inks.accent, 0.5f), (0.2f + 0.26f * loud) * (1 - held * 0.75f) * (1 - (1 - level.coerceIn(0f, 1f)) * 0.35f))
        mesh.flush()
        val finished = ease(end - 2.6, end - 0.4, t).toFloat()
        if (page != null) paper(page, top, bottom, 1 + 0.02f * zoom + 0.012f * low + 0.035f * energy * pulse(4f), shakeX * 0.4f, shakeY * 0.4f, lerp(0.26f + 0.34f * energy.coerceIn(0f, 1f), 1f, finished) * (1 - held * 0.45f))
        if (finished < 1) {
            val a = 1 - finished
            mesh.box(-12f, 330f, wide + 12, 470f, fade(ground, 0f), fade(ground, 0.5f * a))
            mesh.box(-12f, 470f, wide + 12, bottom, fade(ground, 0.5f * a))
            shadeStops[1] = 0.6f
            shadeTones[0] = fade(ground, 0.62f * a)
            shadeTones[1] = fade(ground, 0.34f * a)
            shadeTones[2] = fade(ground, 0f)
            mesh.halo(middle + cameraX * 0.7f, 235f, shadeStops, shadeTones, 170f, 1f, 3)
        }
        if (flash > 0.02f) mesh.box(-12f, top, wide + 12, bottom, fade(inks.accent, flash * 0.22f))
        if (bolt > 0.02f) weather.bolt(top, bottom)
        val rock = show.style == PerformerStyle.Rock
        company.beams(max(if (rock) 0.35f + 0.65f * (level - 1).coerceIn(0f, 1f) else 0f, this[Air.Concert]) * (1 - held))
        mesh.flush()

        // ---- a câmera chega perto quando a música cresce, sem deixar nada sair da tela ----
        val alive = if (t > 5) 1 - smooth(0.75f, 1f, melt) else 1f
        val round = this[Air.Round]
        val phase = clock * 0.8f
        val highest = min(body.y[Body.HEAD].toFloat() - 18, min(body.y[Body.LEFT_HAND], body.y[Body.RIGHT_HAND]).toFloat())
        val near = min(
            1 + 0.06f * zoom + 0.06f * held + 0.1f * (energy - 0.5f) * ease(2.0, 5.0, t).toFloat() + 0.05f * power * energy,
            max(1f, (FLOOR - 52) / max(60f, FLOOR - highest)),
        ) * (1 + round * 0.17f * sin(phase))
        orbitX = round * cos(phase) * 86
        orbitY = round * sin(phase) * 12
        canvas.save()
        canvas.translate(middle + shakeX + orbitX, FLOOR + shakeY + orbitY)
        canvas.scale(near, near)
        canvas.translate(-middle - cameraX * 0.22f * (1 - round), -FLOOR)
        weather.behind()
        val present = (ease(end - 3.4, end - 4.6, t) * ease(0.5, 1.5, t)).toFloat() * rise
        if (present > 0.02f) when (show.style) {
            PerformerStyle.Dance -> company.crew(level * present)
            PerformerStyle.Fight -> company.rivals()
            PerformerStyle.Lyric -> {
                company.petals((0.35f + 0.65f * (level - 0.4f).coerceIn(0f, 1f)) * present, front = false)
                company.partner(present * (1 - held), front = false)
            }
            PerformerStyle.Rock -> Unit
        }
        // a poça de onde ele nasce e para onde volta
        val pool = 62 + low * 16 + melt * 46 - min(30f, v[Poses.AIR].toFloat() * 0.35f)
        mesh.ellipse(x, FLOOR + 3, pool, 6.5f + melt * 3, fade(tone(ground, inks.accent, 0.4f), 0.5f))
        mesh.ellipse(x + 4, FLOOR + 2.5f, pool * 0.6f, 3.2f, fade(tone(ground, inks.accent, 0.75f), 0.35f))
        for (r in rings) {
            r.age += seconds
            val k = r.age / 0.5f
            if (k >= 1) continue
            val far = (14 + (if (r.flat) 190 else 150) * out(k)) * r.size
            mesh.ring(r.x, r.y, far, if (r.flat) far * 0.15f else far, (1 - k) * 9 * r.size, fade(r.color, (1 - k) * 0.8f))
        }
        rings.removeAll { it.age >= 0.5f }
        if (held > 0) inhale()
        trails(show.style, soft, melt, slow, fast)
        if (warm < 3) { // prepara a placa de vídeo antes do primeiro ápice
            warm++
            company.rays(0.025f)
        }
        company.rays(blast * alive)
        company.aura(min(1f, power * 1.25f) * smooth(0.15f, 0.55f, energy) * alive * (1 - melt))
        open = lerp(open, if (soft || (level < 0.4f && show.style != PerformerStyle.Fight)) 1f else 0f, 1 - exp(-real * 6))
        if (alive > 0.5f && melt < 0.05f) company.echoes()
        mesh.glow(body.x[Body.MID].toFloat(), body.y[Body.MID].toFloat(), 120 * Motion.BODY.toFloat(), inks.accent, (0.05f + 0.1f * (level - 0.6f).coerceIn(0f, 1f) * low + 0.3f * fill) * alive)
        if (alive > 0.01f) {
            val dark = (bolt * 1.6f).coerceIn(0f, 1f)
            look.set(
                ink = tone(tone(PAPER, inks.accent, 0.5f * fill), NIGHT, dark), low = tone(tone(inks.accent, WHITE, 0.16f), NIGHT, dark),
                back = tone(ground, inks.accent, 0.3f), shade = tone(ground, inks.accent, 0.18f), far = 0.5f, open = open, deep = tone(inks.accent, inks.second, 0.55f),
                rise = (0.12f + 0.28f * level + 0.3f * low * level.coerceIn(0f, 1f) + 0.5f * fill).coerceIn(0f, 1f),
            )
            ghost(body, look, alive)
        }
        splashes(seconds * (1 - 0.45f * slow))
        if (lyric) {
            company.partner(present * (1 - held), front = true)
            company.petals((0.35f + 0.65f * (level - 0.4f).coerceIn(0f, 1f)) * present, front = true)
        }
        if (rock) company.guitar(present)
        weather.inFront()
        mesh.flush()
        canvas.restore()
        company.crowd(max(if (rock) (level * 0.5f).coerceIn(0f, 1f) else 0f, this[Air.Concert] * 0.9f) * present * (1 - held * 0.7f), bottom)
        mesh.flush()
        weather.over(top, bottom, cameraX)
        if (held > 0) mesh.vignette(middle, 250f, 90f, 330f, fade(0, held * 0.75f))
        mesh.flush()
        canvas.restore()
    }

    private val shadeStops = floatArrayOf(0f, 0.6f, 1f)
    private val shadeTones = IntArray(3)
    private val paperPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val paperPlace = android.graphics.RectF()

    private fun paper(page: android.graphics.Bitmap, top: Float, bottom: Float, size: Float, dx: Float, dy: Float, alpha: Float) {
        val k = max(wide / StagePainting.WIDE, (bottom - top) / StagePainting.HIGH) * size
        val cx = wide / 2 + dx
        val cy = (top + bottom) / 2 + dy
        paperPlace.set(cx - StagePainting.WIDE / 2 * k, cy - StagePainting.HIGH / 2 * k, cx + StagePainting.WIDE / 2 * k, cy + StagePainting.HIGH / 2 * k)
        paperPaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        canvas.drawBitmap(page, null, paperPlace, paperPaint)
    }

    /** De 1, na batida, caindo até a próxima. */
    fun pulse(fall: Float): Float = show?.let { exp(-it.beatShare(t) * fall) } ?: 0f

    /** Desenha um corpo inteiro com transparência: as partes dele não aparecem umas através das outras. */
    fun ghost(b: Body, look: Look, alpha: Float) {
        if (alpha <= 0.02f) return
        if (alpha >= 0.98f) {
            figure.draw(b, look)
            return
        }
        mesh.flush()
        var x0 = 1e9f
        var y0 = 1e9f
        var x1 = -1e9f
        var y1 = -1e9f
        for (j in 0 until Body.JOINTS) {
            x0 = min(x0, b.x[j].toFloat())
            x1 = max(x1, b.x[j].toFloat())
            y0 = min(y0, b.y[j].toFloat())
            y1 = max(y1, b.y[j].toFloat())
        }
        val saved = canvas.saveLayerAlpha(x0 - 30, y0 - 30, x1 + 30, y1 + 30, (alpha * 255).toInt())
        figure.draw(b, look)
        mesh.flush()
        canvas.restoreToCount(saved)
    }

    /** O que acabou de bater: respingos, tremor e luz. */
    private fun strike(show: Show, x: Float) {
        val marks = show.dance.marks
        var i = marks.lower(last + 1e-4) { it.at }
        while (i < marks.size && marks[i].at <= t) {
            val m = marks[i++]
            val v = m.strength.toFloat()
            val c = inks.at(show, t, 0.4f)
            val jx = body.x[m.joint].toFloat()
            val jy = body.y[m.joint].toFloat()
            if (m.quiet) {
                val f = if (cos(frame[Poses.YAW] * DEG) >= 0) 1 else -1
                add(Drop(body.x[Body.RIGHT_HAND].toFloat(), body.y[Body.RIGHT_HAND].toFloat(), f * (330 + dice.nextFloat() * 160), -150 + dice.nextFloat() * 190, 9 + v * 9, c, 0.75f, BLADE))
                continue
            }
            when {
                m.slam && m.kind != Mark.Kind.Rock || m.slam && v < 1f -> {
                    shake = 1.25f * v
                    zoom = max(zoom, 0.7f * v)
                    rings += Ring(x, FLOOR + 2, c, 1.1f, flat = true)
                    splash(x, FLOOR, 24, 330 * v, c, -HALF, 2.7f, 1.15f)
                }
                m.boom > 0 -> {
                    val b = m.boom.toFloat()
                    power = max(power, b)
                    blast = b
                    shake = 1.3f * b + 0.3f
                    flash = 1f
                    zoom = 1f
                    for (k in 0 until 20) {
                        val a = k * InkMesh.TAU / 20
                        splash(jx + cos(a) * (34 + dice.nextFloat() * 22), jy + sin(a) * (44 + dice.nextFloat() * 30), 3, 430 * b, if (k % 3 > 0) c else inks.second, a, 0.5f, 1.05f)
                    }
                    rings += Ring(jx, jy, c)
                }
                m.kind == Mark.Kind.Fight -> {
                    val big = smooth(0.5f, 0.9f, v)
                    shake = max(shake, big * 0.8f)
                    zoom = max(zoom, big * 0.4f)
                    splash(jx, jy, (2 + big * 16).toInt(), 130 + 260 * v, c, atan2(jy - body.y[Body.HIP].toFloat(), jx - body.x[Body.HIP].toFloat()), 1.5f)
                    if (big > 0.5f) rings += Ring(jx, jy, c, 0.45f)
                }
                m.kind == Mark.Kind.Rock -> {
                    shake = max(shake, if (m.slam) 1f else smooth(0.5f, 0.9f, v) * 0.4f)
                    if (m.slam) splash(x, FLOOR, 26, 330f, c, -HALF, 2.6f, 1.2f) else splash(jx, jy, (1 + v * 7).toInt(), 190f, c, -HALF, InkMesh.TAU)
                }
                m.kind == Mark.Kind.Calm -> add(Drop(jx, jy, 0f, 10f, 2 + v * 3, c, 2.4f, TEAR))
                else -> splash(jx, jy, 3, 40f, c, -HALF, InkMesh.TAU, 0.7f, 1.4f)
            }
            if (m.kind == Mark.Kind.Calm) continue
            fill = max(fill, if (m.boom > 0) 1f else smooth(0.35f, 0.95f, v))
            if (this[Air.Storm] > 0.5f && (v > 0.7f || m.boom > 0) && clock - lastBolt > 2.2f) {
                bolt = 1f
                lastBolt = clock
                boltX = middle - 120 + dice.nextFloat() * 240
                boltSeed = dice.nextFloat() * 900
            }
            if (mood.nightcore > 0.4f && v > 0.3f) for (k in 0 until 4) {
                add(Drop(jx + (dice.nextFloat() - 0.5f) * 44, jy + (dice.nextFloat() - 0.5f) * 44, 0f, -14f, 4 + dice.nextFloat() * 6, if (k % 2 == 1) PINK else CYAN, 0.5f, STAR, age = -k * 0.05f))
            }
        }
    }

    private fun add(drop: Drop) {
        if (drops.size < MOST_DROPS) drops += drop
    }

    private fun splash(x: Float, y: Float, n: Int, speed: Float, color: Int, toward: Float, spread: Float, size: Float = 1f, life: Float? = null) {
        for (i in 0 until n) {
            val a = toward + (dice.nextFloat() - 0.5f) * spread
            val s = speed * (0.25f + dice.nextFloat() * 0.9f)
            add(Drop(x, y, cos(a) * s, sin(a) * s - 20, (1 + dice.nextFloat() * 3.2f) * size, color, life ?: (0.5f + dice.nextFloat() * 0.7f)))
        }
    }

    private fun splashes(dt: Float) {
        for (d in drops) {
            d.age += dt
            val k = d.age / d.long
            when (d.kind) {
                TEAR -> {
                    d.vy += 170 * dt
                    d.y += d.vy * dt
                    if (d.y > FLOOR && !d.landed) {
                        d.landed = true
                        d.age = 0f
                        d.long = 1.5f
                    }
                    if (!d.landed) {
                        mesh.dot(d.x, d.y, d.r, fade(d.color, 0.95f))
                    } else {
                        d.y = FLOOR + 2
                        for (q in 0..2) {
                            val z = d.age / d.long * 1.4f - q * 0.18f
                            if (z > 0 && z < 1) mesh.ring(d.x, d.y, (8 + d.r * 13) * out(z), (8 + d.r * 13) * 0.16f * out(z) + 0.5f, 1.6f, fade(d.color, (1 - z) * 0.7f))
                        }
                    }
                }
                STAR -> if (k > 0) {
                    d.y += d.vy * dt
                    val r = d.r * sin(min(1f, k) * PI.toFloat())
                    val c = tone(d.color, WHITE, 0.4f)
                    mesh.line(d.x - r * 1.5f, d.y, d.x + r * 1.5f, d.y, r * 0.5f, c)
                    mesh.line(d.x, d.y - r * 1.5f, d.x, d.y + r * 1.5f, r * 0.5f, c)
                }
                BLADE -> {
                    d.x += d.vx * dt
                    d.y += d.vy * dt
                    d.vx *= exp(-dt * 1.6f)
                    val a = atan2(d.vy, d.vx)
                    val long = d.r * 2.1f
                    mesh.path()
                    for (u in BLADE_AT) mesh.to(d.x + cos(a) * long * u, d.y + sin(a) * long * u - 3 * (1 - u * u))
                    val r = d.r
                    mesh.stroke(fade(tone(d.color, WHITE, 0.35f), 1 - k * k), 0.3f, d.life * 100) { InkMesh.taper(it, 0.5f, r * 0.62f, 0.4f, 0.65f) }
                }
                else -> {
                    d.vy += 520 * dt
                    d.x += d.vx * dt
                    d.y += d.vy * dt
                    val speed = hypot(d.vx, d.vy)
                    if (d.y > FLOOR + 4) {
                        d.y = FLOOR + 4
                        d.vx = 0f
                        d.vy = 0f
                    }
                    val s = min(3.2f, 1 + speed / 170)
                    mesh.ellipse(d.x, d.y, d.r * s, d.r * if (d.vy != 0f) 1f else 0.4f, fade(d.color, 1 - k * k), if (d.vy != 0f) atan2(d.vy, d.vx) else 0f)
                }
            }
        }
        drops.removeAll { it.age >= it.long }
    }

    /** Antes do ápice, a tinta volta para o corpo. */
    private fun inhale() {
        val x = body.x[Body.MID].toFloat()
        val y = body.y[Body.MID].toFloat()
        for (i in 0 until 22) {
            val u = com.slowcore.nativo.ui.backdrop.wrap(InkMesh.noise(i * 7f) * 0.5f + 0.5f + clock * (0.7f + 0.4f * InkMesh.noise(i.toFloat())), 1f)
            val a = i * InkMesh.TAU / 22 + InkMesh.noise(i * 3f)
            val d = (1 - u) * 170 + 12
            val px = x + cos(a) * d
            val py = y + sin(a) * d * 0.8f
            mesh.path()
            mesh.to(px, py)
            mesh.to(px - cos(a) * 12, py - sin(a) * 10)
            mesh.to(px - cos(a) * 24, py - sin(a) * 19)
            mesh.stroke(fade(inks.accent, held * u * 0.8f)) { InkMesh.taper(it, 0.4f, 3.4f, 0.5f) }
        }
    }

    /** Por onde as mãos, os pés e (no rock) a cabeça passaram. */
    private class Trail {
        val x = Array(5) { FloatArray(MOST) }
        val y = Array(5) { FloatArray(MOST) }
        val at = FloatArray(MOST)
        var size = 0

        fun clear() {
            size = 0
        }

        fun add(b: Body, now: Float) {
            if (size == MOST) drop(1)
            for (k in 0 until 5) {
                x[k][size] = b.x[JOINTS[k]].toFloat()
                y[k][size] = b.y[JOINTS[k]].toFloat()
            }
            at[size++] = now
        }

        fun until(oldest: Float) {
            var n = 0
            while (n < size && at[n] < oldest) n++
            if (n > 0) drop(n)
        }

        private fun drop(n: Int) {
            for (k in 0 until 5) {
                System.arraycopy(x[k], n, x[k], 0, size - n)
                System.arraycopy(y[k], n, y[k], 0, size - n)
            }
            System.arraycopy(at, n, at, 0, size - n)
            size -= n
        }

        companion object {
            const val MOST = 40
            val JOINTS = intArrayOf(Body.LEFT_TOE, Body.RIGHT_TOE, Body.LEFT_HAND, Body.RIGHT_HAND, Body.HEAD)
        }
    }

    private fun trails(style: PerformerStyle, soft: Boolean, melt: Float, slow: Float, fast: Float) {
        if (passed > 0) trail.add(body, clock)
        val long = TRAIL[style.ordinal] * (0.55f + 0.3f * level.coerceIn(0f, 1f) + 0.15f * (level - 1).coerceIn(0f, 1f)) + 0.2f * slow - 0.03f * fast
        trail.until(clock - long)
        val n = trail.size
        if (n < 3 || melt >= 0.6f) return
        for (k in 0 until 5) {
            val share = if (k < 2) 0.7f else if (k < 4) 1f else if (style == PerformerStyle.Rock) 1f else continue
            val x = trail.x[k]
            val y = trail.y[k]
            var far = 0f
            for (i in 1 until n) far += hypot(x[i] - x[i - 1], y[i] - y[i - 1])
            val a = smooth(60f, 420f, far / max(0.05f, clock - trail.at[0]))
            if (a < 0.05f || far < 8) continue
            val color = tone(if (k == 1 || k == 3) inks.accent else inks.second, WHITE, 0.12f)
            val width = (5 + 11 * a) * share * Motion.BODY.toFloat()
            mesh.path()
            val split = if (n < 12) 3 else 2
            for (i in 0 until n - 1) for (q in 0 until split) {
                val u = q / split.toFloat()
                mesh.to(InkMesh.spline(x[max(0, i - 1)], x[i], x[i + 1], x[min(n - 1, i + 2)], u), InkMesh.spline(y[max(0, i - 1)], y[i], y[i + 1], y[min(n - 1, i + 2)], u))
            }
            mesh.to(x[n - 1], y[n - 1])
            mesh.stroke(fade(color, (0.3f + 0.42f * a) * (1 - melt)), if (soft) 0.12f else 0.4f, k * 31f, 0.7f, fade(inks.ground, 0.6f)) { it * it * width + 0.4f }
            if (soft) {
                for (i in 0 until mesh.length) {
                    mesh.px[i] += 7 * sin(i * 0.3f + clock)
                    mesh.py[i] += 9 + 4 * cos(i * 0.25f)
                }
                mesh.stroke(fade(color, 0.4f * a)) { it * 2.6f + 0.4f }
            }
        }
    }

    // ---- enquanto a música ainda está sendo ouvida ----

    private val waiting = DoubleArray(Poses.SIZE)

    /** De pé, respirando, de cabeça baixa: ele escuta. [rise] de 0 (poça) a 1; [listening] mostra que ele ainda ouve. */
    fun wait(canvas: Canvas, real: Float, rise: Float, listening: Float, top: Float, bottom: Float, still: Boolean = false) {
        this.canvas = canvas
        mesh.canvas = canvas
        clock += real
        mesh.box(-12f, top, wide + 12, bottom, inks.ground)
        mesh.glow(middle, 220f, 330f, tone(inks.ground, inks.accent, 0.5f), 0.26f)
        val breath = sin(clock * 1.3f) * 0.5 + 0.5
        val a = Poses[if (still) "roar" else "rest"]
        val b = Poses[if (still) "roar" else "sky"]
        for (i in waiting.indices) waiting[i] = mix(a[i], b[i], breath * 0.35)
        if (still) waiting[Poses.YAW] = 48.0
        body.place(waiting, middle.toDouble(), FLOOR.toDouble(), Motion.BODY)
        if (still) {
            company.rays(0.9f)
            company.aura(0.9f)
        }
        body.melt(1.0 - rise, middle.toDouble(), FLOOR.toDouble(), 1.9)
        val pool = 62 + (1 - rise) * 46
        mesh.ellipse(middle, FLOOR + 3, pool, 6.5f + (1 - rise) * 3, fade(tone(inks.ground, inks.accent, 0.4f), 0.5f))
        if (listening > 0.02f) for (k in 0..2) { // o som chegando
            val u = com.slowcore.nativo.ui.backdrop.wrap(clock * 0.45f + k / 3f, 1f)
            mesh.ring(middle, FLOOR + 3, 150 - 90 * u, (150 - 90 * u) * 0.12f, 1.4f, fade(inks.accent, listening * 0.55f * sin(u * PI.toFloat())))
        }
        mesh.glow(middle, FLOOR - 120, 150f, inks.accent, 0.08f)
        look.set(
            ink = PAPER, low = tone(inks.accent, WHITE, 0.16f), back = tone(inks.ground, inks.accent, 0.3f), shade = tone(inks.ground, inks.accent, 0.18f),
            far = 0.5f, open = if (still) 0f else 1f, deep = tone(inks.accent, inks.second, 0.55f), rise = if (still) 0.6f else 0.2f,
        )
        figure.draw(body, look)
        mesh.flush()
    }

    companion object {
        const val FLOOR = 344f

        private val OLD = ColorMatrixColorFilter(
            floatArrayOf(0.36f, 0.71f, 0.13f, 0f, 0f, 0.32f, 0.63f, 0.12f, 0f, 0f, 0.25f, 0.49f, 0.09f, 0f, 0f, 0f, 0f, 0f, 1f, 0f),
        )
        const val HALF = (PI / 2).toFloat()
        private const val MOST_DROPS = 150
        private const val SPLASH = 0
        private const val TEAR = 1
        private const val BLADE = 2
        private const val STAR = 3
        private val BLADE_AT = floatArrayOf(-1f, -0.3f, 0.4f, 1f)

        /** Quantos segundos dura o rastro em cada jeito. */
        private val TRAIL = floatArrayOf(0.14f, 0.5f, 0.2f, 0.7f)
        const val PAPER = 0xFFF7F6F3.toInt()
        const val NIGHT = 0xFF0E0A18.toInt()
        const val PINK = 0xFFFF96E1.toInt()
        const val CYAN = 0xFFA0F0FF.toInt()

        fun out(t: Float): Float = 1 - (1 - t) * (1 - t) * (1 - t)
    }
}
