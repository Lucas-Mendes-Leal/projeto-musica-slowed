package com.slowcore.nativo.ui.backdrop.mural

import com.slowcore.nativo.ui.backdrop.Blends
import com.slowcore.nativo.ui.backdrop.Lean
import com.slowcore.nativo.ui.backdrop.SketchPlan
import com.slowcore.nativo.ui.backdrop.SongStory
import com.slowcore.nativo.ui.backdrop.Thunder
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.Brush
import com.slowcore.nativo.ui.backdrop.world.Moment
import com.slowcore.nativo.ui.backdrop.world.SongPulse
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** N7.8: o quanto da obra está pronto em cada momento: parte calma rende pouco, parte forte rende muito, e a tinta sai na batida. */
internal class Effort(private val pulse: SongPulse?, private val story: SongStory) {
    private val sums = FloatArray((story.seconds * 10).toInt() + 2)

    init {
        for (i in 1 until sums.size) sums[i] = sums[i - 1] + 0.3f + force((i - 1) / 10.0)
    }

    private fun force(t: Double) = pulse?.force(t) ?: story.force((t / story.seconds).toFloat())

    private fun sum(t: Float): Float {
        val x = (t * 10).coerceIn(0f, sums.size - 1.01f)
        val i = x.toInt()
        return lerp(sums[i], sums[i + 1], x - i)
    }

    /** No segundo [t]; [end] é o segundo em que a obra fica pronta. */
    fun done(t: Double, end: Float): Float {
        if (t >= end) return 1f
        var u = t
        if (pulse != null) {
            // dentro de cada batida, quase tudo sai logo no começo
            val beat = pulse.beat(t)
            val part = beat - floor(beat)
            val push = lerp(part, 1 - (1 - part) * (1 - part) * (1 - part), 0.25f + 0.7f * force(t))
            u = t + (push - part) / pulse.perSecond
        }
        return (sum(u.toFloat()) / sum(end)).coerceIn(0f, 1f)
    }
}

/**
 * N7.8: o ateliê neste instante, nas medidas do protótipo aprovado: a folha tem [SIDE] de lado e começa em [LEFT], [TOP];
 * o resto da tela se estende em volta dela ([left], [right], [ceiling], [floor]). Guarda a velocidade, os ambientes, a
 * inclinação e o corpo do artista, que é pesado: o pincel vai na frente e ele vem atrás, balançando.
 */
internal class Atelier(val story: SongStory, val accent: Int, val second: Int) {
    val brush = Brush()
    val now = Moment()

    // ---- a tela ----

    var left = 0f
        private set
    var right = 360f
        private set
    var ceiling = 0f
        private set
    var floor = 802f
        private set
    val span: Float get() = right - left

    /** Pontos da folha do app por ponto do ateliê. */
    var scale = 1f
        private set

    /** Onde a onda da música começa, e a faixa livre entre ela e o nome da música: ali fica o que tem de ser visto no chão. */
    var ground = 462f
        private set
    var shelf = 438f
        private set

    /** A folha está em [x], [y] com [side] de lado, numa tela de [wide] por [top] até [bottom]; a onda, em [wave]. */
    fun fit(x: Float, y: Float, side: Float, wide: Float, top: Float, bottom: Float, wave: Float) {
        scale = side / SIDE
        left = LEFT - x / scale
        right = left + wide / scale
        ceiling = TOP - (y - top) / scale
        floor = ceiling + (bottom - top) / scale
        ground = (ceiling + (wave - top) / scale).coerceIn(420f, 500f)
        shelf = ground - 26
    }

    /** Um lugar da tela de 0 a 1, da esquerda para a direita. */
    fun across(u: Float) = left + u * span

    /** Tantos quanto [n], se a tela tivesse a largura do celular em pé. */
    fun many(n: Int) = (n * span / 360).toInt().coerceIn(n / 2, n * 3)

    // ---- a velocidade, os ambientes e o raio ----

    private val blends = Blends()
    val pace: Pace get() = blends.pace
    operator fun get(a: Air): Float = blends[a]
    operator fun get(p: Pace): Float = blends[p]
    val settled: Boolean get() = blends.settled

    fun aim(pace: Pace) {
        blends.pace = pace
    }

    fun aim(ambiences: List<String>) = blends.aim(ambiences)

    fun snap() = blends.snap()

    private val thunder = Thunder()
    val bolt: Float get() = thunder.bolt
    val boltX: Float get() = across(thunder.place)
    val boltSeed: Int get() = thunder.seed

    /** A volta do som no 8D Audio. */
    val pan: Float get() = clock * TAU / 8

    var clock = 0f
        private set
    var spin = 0f
        private set
    var told = 0f
    var playing = false

    /** Há quanto tempo cada pancada faz a onda do ápice correr; muito, quando não há onda. */
    val ripple: Float get() = if (now.since < 2.4f) now.since * 150 else 999f

    /** No fim ele senta em cima da obra. */
    val ending: Float get() = smooth(0.982f, 0.992f, told)

    // ---- o material de agora ----

    var material = Material.Oil

    /** A cor na ponta da ferramenta. */
    var ink = WHITE

    fun hold(stroke: SketchPlan.Stroke?) {
        ink = when {
            stroke != null && stroke.kind == SketchPlan.Kind.Paint -> stroke.color
            material == Material.Spray || material == Material.Stars -> accent
            material == Material.Charcoal -> SketchBoard.CHALK
            else -> GRAPHITE
        }
        if (stroke == null || told <= 0f) {
            aimX = 180f
            aimY = 130f
        } else {
            aimX = LEFT + stroke.lastX / ZOOM
            aimY = TOP + stroke.lastY / ZOOM
        }
    }

    // ---- o artista ----

    private var aimX = 180f
    private var aimY = 130f
    var x = 140f
        private set
    var y = 200f
        private set
    var speed = 0f
        private set
    private var fall = 0f

    /** A ponta do pincel. */
    var tipX = 180f
        private set
    var tipY = 200f
        private set
    var side = -1f
        private set

    /** O balanço: o giro e a velocidade dele. */
    var swing = 0f
        private set
    private var swung = 0f
    var sit = 0f
        private set
    private val hold = Lean()
    val tilt: Float get() = hold.tilt

    /** Para que lado ele vai pintar primeiro; 0 = o celular está reto. */
    val lean: Float get() = if (abs(tilt) > 0.12f) tilt else 0f

    /** Uma sacudida acabou de derrubar tinta. */
    var spilled = false
        private set
    private var shaken = 0f

    private fun seat(tip: Float) = (tip + side * FAR).coerceIn(42f, 318f)

    /** Já no lugar certo, sem andar até lá: a música mudou ou o dedo a levou para outro ponto. */
    fun land() {
        side = if (aimX < 180) 1f else -1f
        val e = ending
        tipX = aimX
        tipY = aimY
        x = lerp(seat(aimX), 180f, e)
        y = lerp((aimY + 46).coerceIn(152f, 342f), TOP + 3, e)
        speed = 0f
        fall = 0f
        swing = 0f
        swung = 0f
        sit = sitting()
        bits.clear()
        seenDrop = now.drop
        seenHit = now.hit
    }

    private fun sitting() = max(ending, (this[Pace.Super] + this[Pace.Slowed]) * (1 - now.burst))

    /** [leaning] = a inclinação lida do sensor (1 = uns 25 graus para a direita); sem sensor, NaN. */
    fun step(seconds: Float, passed: Float, rate: Float, leaning: Float) {
        blends.step(seconds)
        thunder.step(seconds, clock, passed > 0 && this[Air.Storm] > 0.4f, now)
        clock += passed * lerp(1f, 0.62f, this[Pace.Ultra])
        spin += passed * rate
        hold.feel(seconds, leaning, 9f)
        spilled = passed > 0 && hold.shake > 0.35f && shaken <= 0.35f
        shaken = hold.shake
        if (passed > 0) {
            steer(passed, rate.coerceIn(0.5f, 2f).pow(1.5f))
            scatter(passed)
        }
    }

    /** [by] = o ritmo do efeito: tudo o que ele faz demora mais nas músicas lentas. */
    private fun steer(seconds: Float, by: Float) {
        val e = ending
        // antes do ápice ele recua o braço; no ápice, varre a folha
        val sweep = if (now.since < 1.1f) sin(now.since / 1.1f * PI.toFloat()) else 0f
        val turn = now.drop * 2.4f + now.since * 5.2f
        val tx = lerp(lerp(aimX, x - side * 8, now.hold * 0.75f), 180 + cos(turn) * 92, sweep * 0.85f)
        val ty = lerp(lerp(aimY, y - 66, now.hold * 0.75f), TOP + SIDE / 2 + sin(turn) * 86, sweep * 0.85f)
        val k = 1 - exp(-seconds * (4 + 9 * now.force + sweep * 8) * by)
        tipX = lerp(tipX, tx, k)
        tipY = lerp(tipY, ty, k)
        if (tx + side * FAR !in 40f..320f && now.since > 1.1f && now.hold < 0.1f) side = if (tx < 180) 1f else -1f
        val pulled = smooth(0.12f, 0.6f, abs(tilt))
        val gx = lerp((tx + side * (FAR + 8 * now.hold) * (1 - sweep * 0.6f) * (1 - 0.72f * pulled) + tilt * 42).coerceIn(42f, 318f), 180f, e)
        val gy = lerp((ty + 46 + 24 * pulled).coerceIn(152f, 342f), TOP + 3, e)
        val spring = 2.1f * by * by
        val brake = 2 * sqrt(spring) * 0.92f
        val push = (gx - x) * spring - speed * brake
        speed += push * seconds
        fall += ((gy - y) * spring - fall * brake) * seconds
        x += speed * seconds
        y += fall * seconds
        val force = -push * 0.0042f + (-tilt * 0.24f - swing) * (3.4f + 2 * by) + this[Air.Storm] * sin(clock * 1.9f) * 1.3f + now.kick * this[Air.Bass] * (chance(now.hit) - 0.5f) * 5
        swung = (swung + force * seconds) * exp(-seconds * 1.5f)
        swing = (swing + swung * seconds).coerceIn(-0.42f, 0.42f)
        sit = lerp(sit, sitting(), 1 - exp(-seconds * 3))
    }

    // ---- respingos, faíscas, giz e poeira de estrela ----

    class Bit(var x: Float, var y: Float, var vx: Float, var vy: Float, val color: Int, val size: Float, val life: Float, val weight: Float, val bright: Boolean) {
        var age = 0f
    }

    val bits = ArrayList<Bit>()
    private val random = Random(story.seed)
    private var seenHit = -1
    private var seenDrop = -1

    private fun any() = random.nextFloat() - 0.5f

    private fun add(bit: Bit) {
        if (bits.size < 150) bits += bit
    }

    private fun scatter(seconds: Float) {
        val m = material
        val star = m == Material.Stars
        val metal = m == Material.Copper
        val bright = star || metal || m == Material.Spray
        if (told < 0.985f && random.nextFloat() < CRUMBS[m.ordinal] * (0.4f + now.force) * seconds) repeat(if (metal) 3 else 1) {
            add(
                Bit(
                    tipX + any() * 6, tipY + any() * 6, any() * if (metal) 170 else if (star) 20 else 16, any() * (if (metal) 120 else 14) - if (metal) 40 else 0,
                    if (metal) mix(hex(0xFFA06E), hex(0xFFDC6E), random.nextFloat()) else if (star) mix(accent, WHITE, 0.2f + random.nextFloat() * 0.6f) else ink,
                    if (metal) 1.1f else 0.7f + random.nextFloat() * 1.1f, if (star) 2.4f else 1.1f, if (star) 0f else if (m == Material.Charcoal) 22f else if (m == Material.Spray) 26f else 130f, bright,
                ),
            )
        }
        if (now.hit != seenHit && now.hitAge < 0.12f) {
            seenHit = now.hit
            if (now.force > 0.35f) repeat(2 + (now.kick * 6).toInt()) { add(Bit(tipX, tipY, any() * 130 * (1 + this[Air.Bass]), any() * 110 - 40, ink, 1 + random.nextFloat() * 1.5f, 1f, 150f, bright)) }
        }
        if (now.drop != seenDrop && now.since < 0.3f) {
            seenDrop = now.drop
            repeat(70) {
                val a = random.nextFloat() * TAU
                val v = 60 + random.nextFloat() * 230
                add(Bit(180 + any() * 60, TOP + SIDE / 2 + any() * 60, cos(a) * v, sin(a) * v - 40, when (random.nextInt(3)) { 0 -> accent; 1 -> second; else -> mix(accent, WHITE, 0.6f) }, 1.4f + random.nextFloat() * 3, 2.2f, if (star) 0f else 120f, bright))
            }
        }
        if (spilled) repeat(26) { add(Bit(x, y - 8, any() * 220, -60 - random.nextFloat() * 150, ink, 1.4f + random.nextFloat() * 2, 1.6f, 240f, false)) }
        for (p in bits) {
            p.age += seconds
            p.vx = (p.vx + (tilt * p.weight + this[Air.Storm] * 130) * seconds) * exp(-seconds * 1.1f)
            p.vy = (p.vy + p.weight * seconds) * exp(-seconds * 0.7f)
            p.x += p.vx * seconds
            p.y += p.vy * seconds
        }
        bits.removeAll { it.age >= it.life }
    }

    // ---- o escuro ----

    /** O quanto o escuro tapa: nas lentas, só o lampião clareia; o ápice, o raio e o fim acendem tudo. */
    private var thick = 0f
    private var lampX = 0f
    private var lampY = 0f
    private var sight = 170f
    val dark: Float get() = thick

    fun compose() {
        thick = ((this[Pace.Slowed] * 0.56f + this[Pace.Super] * 0.84f) * (1 - 0.92f * now.burst) * (1 - 0.9f * ending) * (1 - bolt * 0.8f) *
            (1 - this[Air.Concert] * 0.4f) * (1 - this[Air.Radio] * 0.4f) * (1 - this[Air.Mall] * 0.25f)).coerceIn(0f, 1f)
        lampX = x + side * 17 + sin(swing) * 40
        lampY = y - 30
        sight = lerp(170f, 142f, this[Pace.Super]) * (1 + 0.07f * now.pulse + 0.18f * now.force)
    }

    private fun shine(px: Float, py: Float, x: Float, y: Float, reach: Float): Float {
        val r = hypot(px - x, py - y) / reach
        return if (r >= 1) 0f else if (r < 0.45f) lerp(0.9f, 0.66f, r / 0.45f) else lerp(0.66f, 0f, (r - 0.45f) / 0.55f)
    }

    /** O escuro num lugar da tela, de 0 a 1: o lampião abre um círculo, e a ponta do pincel, outro. */
    fun darkAt(px: Float, py: Float): Float = thick * (1 - shine(px, py, lampX, lampY, sight)) * (1 - shine(px, py, tipX, tipY, sight * 0.8f))

    /** A luz do lampião no ar. */
    fun lamplight() = brush.lamp(lampX, lampY, sight * 0.9f, hex(0xFFB060), 0.1f * (this[Pace.Slowed] + this[Pace.Super]) * if (thick > 0.01f) 1f else 0f)

    /** Um número de 0 a 1 que dá voltas com o relógio. */
    fun turn(i: Int, speed: Float) = wrap(chance(i) + clock * speed, 1f)

    companion object {
        const val LEFT = 44f
        const val TOP = 82f
        const val SIDE = 272f
        const val RIGHT = LEFT + SIDE
        const val LOW = TOP + SIDE

        /** Pontos da folha pintada por ponto do ateliê. */
        const val ZOOM = SketchPlan.PAGE / SIDE

        /** O corpo fica ao lado da ponta, para não tapar o que pinta. */
        private const val FAR = 56f
        private val GRAPHITE = hex(0x34323A)

        /** Quanto cada material solta no ar, por segundo. */
        private val CRUMBS = floatArrayOf(3f, 4f, 16f, 22f, 46f, 0f, 10f)
    }
}
