package com.slowcore.nativo.ui.backdrop

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * 26 · O Morador: um bichinho que mora no Player. Aqui fica o que ele decide fazer; o desenho está em [PetArt]. Os lugares
 * são em unidades de 360 por tela, com os pés em y. Soma com qualquer fundo, como o vinil e a fita VHS.
 */
internal class Pet(private val random: Random = Random.Default) {
    enum class Act { Push, Jump, Sit, Wait, Dance, Read, Hang, Startle, Cross, Cheer, Poke, Grab, Yawn, Drink, Sleep }

    enum class Sign { Bang, Heart, Laugh, Hmph, Phew, Dots, Sleepy, Bolt, Confetti }

    class Bubble(val sign: Sign, var x: Float, var y: Float, val vx: Float, var vy: Float, val life: Float, val size: Float, val turn: Float) {
        var t = 0f
    }

    /** Onde ele sobe; null = fora da tela. [waveAt] é a altura do morro da onda em cada x e [ball] a bolinha do tempo. */
    class Places(val play: Place?, val cover: Place?, val lyric: Place?, val hang: Place?, val waveLeft: Float, val waveWidth: Float, val waveAt: (Float) -> Float)
    class Place(val x: Float, val y: Float)

    var act = Act.Sit
        private set
    var x = 120f
        private set
    var y = 430f
        private set
    var face = 1f
        private set

    /** Há quanto tempo está nisto e quanto vai durar. */
    var t = 0f
        private set
    var duration = 1f
        private set
    var ballSpeed = 0f
        private set

    /** O relógio dele, que anda também com a música parada. */
    var clock = 0f
        private set
    var dark = 0f
        private set
    var lookX = 0f
        private set
    var lookY = 0f
        private set

    /** Quanto dos olhos está fechado numa piscada. */
    var blinking = false
        private set
    val bubbles = ArrayList<Bubble>()

    /** O dedo na tela, em unidades. */
    var finger: Place? = null

    private var from = Place(0f, 0f)
    private var to = Place(0f, 0f)
    private var after: () -> Unit = {}

    /** Onde ele está sentado, ou null no morro da onda. */
    private var seat: ((Places) -> Place?)? = null
    private var blink = 2f
    private var ballBefore = 0f
    private var ballX = 0f
    private val skips = ArrayDeque<Float>()
    private var nextYawn = 0f
    private var places: Places? = null
    private var placed = false
    private var noTimer = 0f

    /** Sem timer, a tela volta a clarear, mesmo com a música parada. */
    private var clearing = false
    private var playing = false
    private var mood = Mood.Kind.Normal

    /** Com a música parada, ele ainda termina o que começou e depois fica quieto. */
    val restless: Boolean get() = bubbles.isNotEmpty() || (clearing && dark > 0.01f) || act == Act.Jump || (act != Act.Sleep && t < SETTLE_S && act != Act.Push) || act in SHORT

    val awake: Boolean get() = act != Act.Sleep

    private fun go(act: Act, seconds: Float) {
        this.act = act
        t = 0f
        duration = seconds
    }

    fun say(sign: Sign, count: Int = 1, life: Float = 1.3f) = repeat(count) {
        val many = count > 1
        bubbles += Bubble(
            sign, x + (random.nextFloat() - 0.5f) * (if (many) 34 else 4), y - 52,
            (random.nextFloat() - 0.5f) * (if (many) 46 else 6), -24 - random.nextFloat() * (if (many) 44 else 6),
            life * (0.8f + random.nextFloat() * 0.4f), 0.8f + random.nextFloat() * 0.5f, (random.nextFloat() - 0.5f) * 0.6f,
        )
    }

    /** [seat] = onde ele vai ficar; o lugar pode mudar com ele em cima (girar a tela, rolar a página). */
    private fun jump(seat: (Places) -> Place?, then: () -> Unit) {
        val place = places?.let(seat) ?: return toBall()
        this.seat = seat
        from = Place(x, y)
        to = place
        after = then
        face = if (place.x >= x) 1f else -1f
        go(Act.Jump, 0.62f * (hypot(place.x - x, place.y - y) / 150).coerceIn(0.7f, 1.35f))
    }

    private fun toBall() {
        if (places == null) return
        jump({ Place(ballX - 15, it.waveAt(ballX - 15)) }) { seat = null
            go(Act.Push, 7 + random.nextFloat() * 7)
        }
    }

    private fun hold() = jump({ it.play }) { go(Act.Wait, 99f) }

    private fun next() {
        val p = places ?: return
        if (!playing) return hold()
        val r = random.nextFloat()
        if (mood == Mood.Kind.Slowed) {
            return if (r < 0.6f || act == Act.Sit) jump({ if (r < 0.35f) it.cover ?: it.play else it.play }) { go(Act.Sit, 9 + random.nextFloat() * 5) } else toBall()
        }
        when {
            act != Act.Push && r < 0.62f -> toBall()
            mood == Mood.Kind.Nightcore && r < 0.8f -> jump({ if (r < 0.7f) it.play else it.cover ?: it.play }) { go(Act.Dance, 3.4f) }
            r < 0.72f -> jump({ it.play }) { go(Act.Sit, 4.5f) }
            r < 0.82f -> jump({ it.cover ?: it.play }) { go(Act.Dance, 4f) }
            r < 0.92f && p.lyric != null -> jump({ it.lyric }) { go(Act.Read, 4.5f) }
            else -> jump({ it.hang }) { go(Act.Hang, 4f) }
        }
    }

    // ---- o que acontece com ele ----

    fun songChanged(ended: Boolean) {
        if (act == Act.Sleep) return
        if (ended) {
            say(Sign.Confetti, 10)
            return go(Act.Cheer, 1.2f)
        }
        while (skips.isNotEmpty() && clock - skips.first() > SKIPS_S) skips.removeFirst()
        skips += clock
        if (skips.size >= 3) {
            say(Sign.Hmph, life = 1.8f)
            go(Act.Cross, 2.8f)
        } else {
            say(Sign.Bang)
            go(Act.Startle, 0.75f)
        }
    }

    fun effectChanged(kind: Mood.Kind) {
        mood = kind
        if (act == Act.Sleep || !placed) return
        if (kind == Mood.Kind.Nightcore) {
            say(Sign.Bolt, 3, 1.4f)
            go(Act.Drink, 1.5f)
        } else if (kind == Mood.Kind.Slowed) jump({ it.play }) { go(Act.Sit, 9f) }
    }

    fun favorited() {
        say(Sign.Heart, 7, 1.7f)
        say(Sign.Confetti, 18, 1.5f)
        go(Act.Cheer, 2.2f)
    }

    /** O toque foi nele? Em cima da onda, os pés não contam: ali o dedo quer levar a bolinha. */
    fun touches(x: Float, y: Float): Boolean {
        val low = if (act == Act.Hang) 66 else if (seat == null) -16 else 10
        return placed && act != Act.Grab && abs(x - this.x) < 30 && y > this.y - 72 && y < this.y + low
    }

    fun poke() {
        if (act == Act.Sleep) {
            say(Sign.Bang)
            nextYawn = clock + 25 // acordado à toa, volta a dormir depois
            return go(Act.Startle, 0.7f)
        }
        say(if (random.nextBoolean()) Sign.Heart else Sign.Laugh)
        go(Act.Poke, 0.8f)
    }

    /** Parado, sem animação. */
    fun rest(places: Places) {
        this.places = places
        val play = places.play ?: return
        placed = true
        bubbles.clear()
        seat = { it.play }
        x = play.x
        y = play.y
        blinking = false
        if (act != Act.Wait) go(Act.Wait, 99f)
    }

    /**
     * [progress] é onde a bolinha está e [dragging] se é o dedo que a leva; [sleepy] vai de 0 a 1 com o timer para dormir
     * chegando ao fim, ou é null sem ele.
     */
    fun step(seconds: Float, places: Places, progress: Float, playing: Boolean, dragging: Boolean, sleepy: Float?) {
        this.places = places
        clock += seconds
        t += seconds
        ballX = places.waveLeft + (places.waveWidth * progress).coerceIn(7f, places.waveWidth - 7)
        ballSpeed = lerp(ballSpeed, (ballX - ballBefore) / seconds.coerceAtLeast(0.001f), 0.2f)
        ballBefore = ballX
        if (!placed) {
            placed = true
            ballSpeed = 0f
            this.playing = playing
            x = ballX - 15
            y = places.waveAt(x)
            if (playing) go(Act.Push, 8f) else hold()
        }
        if (playing != this.playing) {
            this.playing = playing
            if (act != Act.Sleep) if (!playing) hold() else if (act == Act.Wait || act == Act.Jump) toBall()
        }
        if (dragging && act != Act.Grab) go(Act.Grab, 99f)
        val place = seat?.invoke(places)
        if (act == Act.Jump) to = place ?: to else if (place != null && act != Act.Grab && act != Act.Push) {
            x = place.x
            y = place.y
        }
        when (act) {
            Act.Jump -> {
                val k = (t / duration).coerceIn(0f, 1f)
                x = lerp(from.x, to.x, k)
                y = lerp(from.y, to.y, k) - sin(k * PI.toFloat()) * (38 + abs(to.y - from.y) * 0.22f)
                if (k >= 1) {
                    x = to.x
                    y = to.y
                    after()
                }
            }
            Act.Push -> {
                seat = null
                val behind = ballX - 15
                val room = behind >= places.waveLeft + 5 // no começo não cabe atrás da bolinha: ele puxa
                x = if (room) behind else lerp(x, ballX + 15, 0.3f)
                face = if (room) 1f else -1f
                y = places.waveAt(x)
                if (!playing || t > duration) next()
            }
            Act.Grab -> {
                seat = null
                x = ballX
                y = places.waveAt(ballX) - 4
                face = 1f
                if (!dragging) {
                    x = ballX - 15
                    y = places.waveAt(x)
                    say(Sign.Phew)
                    go(Act.Push, 6f)
                }
            }
            Act.Sleep -> {
                if (playing && random.nextFloat() < seconds * 0.75f) bubbles += Bubble(Sign.Sleepy, x + 16, y - 50, 7f, -15f, 2.6f, 0.7f + random.nextFloat() * 0.5f, 0.15f)
                // o timer acabou e a música parou: ele continua dormindo; cancelado, acorda. O aviso do
                // timer chega um instante antes da pausa: por isso a espera
                noTimer = if (sleepy == null && playing) noTimer + seconds else 0f
                if (noTimer > 1) {
                    noTimer = 0f
                    say(Sign.Bang)
                    go(Act.Startle, 0.7f)
                }
            }
            Act.Wait -> Unit
            else -> if (t > duration) {
                if (act == Act.Drink) say(Sign.Bolt, 5, 1.2f)
                next()
            }
        }
        if (sleepy != null && clock > nextYawn && act != Act.Sleep && act != Act.Jump && act != Act.Grab) {
            if (sleepy >= ASLEEP) jump({ it.play }) { go(Act.Sleep, 1e9f) } else {
                nextYawn = clock + lerp(26f, 9f, sleepy)
                if (act != Act.Push) say(Sign.Dots)
                go(Act.Yawn, 2f)
            }
        }
        if (mood == Mood.Kind.Nightcore && playing && act != Act.Sleep && random.nextFloat() < seconds * 1.1f) say(Sign.Bolt, life = 0.7f)
        clearing = sleepy == null
        dark = lerp(dark, if (sleepy != null) 0.12f + sleepy * 0.34f else 0f, 1 - exp(-seconds * 2))
        for (b in bubbles) {
            b.t += seconds
            b.x += b.vx * seconds
            b.y += b.vy * seconds
            b.vy *= 1 - seconds * 0.9f
        }
        bubbles.removeAll { it.t >= it.life }
        look(seconds)
    }

    private fun look(seconds: Float) {
        blink -= seconds * 0.5f
        blinking = blink < 0
        if (blink < -0.05f) blink = 0.8f + random.nextFloat() * 1.8f
        val f = finger
        val dx = if (f != null) f.x - x else if (act == Act.Push) 40f else sin(clock / 1.7f) * 30
        val dy = if (f != null) f.y - (y - 32) else if (act == Act.Read) 40f else 0f
        val far = hypot(dx, dy).coerceAtLeast(1f)
        val k = (far / 40).coerceAtMost(1f)
        lookX = lerp(lookX, dx / far * k, 0.2f)
        lookY = lerp(lookY, dy / far * k, 0.2f)
    }

    companion object {
        private const val SETTLE_S = 5f
        private const val SKIPS_S = 5f

        /** Falta pouco para o timer: ele dorme. */
        const val ASLEEP = 0.75f
        private val SHORT = setOf(Act.Startle, Act.Cross, Act.Cheer, Act.Poke, Act.Drink, Act.Yawn)
    }
}
