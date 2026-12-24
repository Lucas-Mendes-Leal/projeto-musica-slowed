package com.slowcore.nativo.ui.backdrop.dive

import android.graphics.Paint
import android.graphics.Typeface
import com.slowcore.nativo.ui.backdrop.SongStory
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.Brush
import com.slowcore.nativo.ui.backdrop.world.Grade
import com.slowcore.nativo.ui.backdrop.world.Moment
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.World.Companion.BLACK
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sign
import kotlin.random.Random

/** As 7 velocidades: cada uma é um jeito de descer. */
internal enum class Pace(val id: String) {
    Normal("normal"), Slowed("slowed-reverb"), Super("super-slowed"), Ultra("ultra-slowed"), Day("daycore"), Sped("sped-up"), Night("nightcore");

    companion object {
        /** A escolhida; nas velocidades feitas à mão ou no automático, a mais parecida com [rate]. */
        fun of(preset: String?, rate: Double): Pace = entries.firstOrNull { it.id == preset } ?: when {
            rate <= 0.72 -> Ultra
            rate <= 0.785 -> Super
            rate <= 0.93 -> Slowed
            rate >= 1.22 -> Night
            rate >= 1.05 -> Sped
            else -> Normal
        }
    }
}

/**
 * N7.7: o mar de uma música neste instante, na folha de 360 de largura do protótipo aprovado: a profundidade, a cor da
 * água, o escuro que fecha em volta do mergulhador nas músicas lentas e para onde a inclinação do celular o leva. Quem
 * desenha são [Water], [Abyss], [Towns], [Climate] e [Swimmer].
 */
internal class Sea(val story: SongStory, val accent: Int, val second: Int) {
    class Jelly(val y: Float, val x: Float, val size: Float, val phase: Float, val color: Int, val rare: Float)
    class Shoal(val y: Float, val way: Float, val speed: Float, val x: Float, val count: Int, val phase: Float, val size: Float, val rare: Float)
    class Coral(val y: Float, val left: Boolean, val kind: Int, val size: Float, val phase: Float, val tone: Float, val rare: Float)

    val brush = Brush()

    /** A letra das bolhas e dos letreiros. */
    val letters by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }
    val now = Moment()

    val deep = min(5200f, story.seconds * 20)
    val whaleAt: Float
    val anglerAt: Float
    val jellies: List<Jelly>
    val shoals: List<Shoal>
    val corals: List<Coral>

    init {
        val r = Random(story.seed + 21)
        fun every(from: Float, to: Float, gap: Float, more: Float) = generateSequence(from) { it + gap + r.nextFloat() * more }.takeWhile { it < to }.toList()
        jellies = every(deep * 0.14f, deep - 190, 100f, 130f).map { Jelly(it, 0.11f + r.nextFloat() * 0.78f, 0.5f + r.nextFloat() * 0.85f, r.nextFloat() * 6, r.nextFloat().let { c -> if (c < 0.5f) accent else if (c < 0.85f) second else hex(0x96DCFF) }, r.nextFloat()) }
        shoals = every(120f, deep * 0.74f, 190f, 240f).map { Shoal(it, if (r.nextBoolean()) 1f else -1f, 16 + r.nextFloat() * 22, r.nextFloat(), 9 + r.nextInt(12), r.nextFloat() * 6, 0.7f + r.nextFloat() * 0.7f, r.nextFloat()) }
        corals = every(170f, deep + 80, 17f, 32f).map { Coral(it, r.nextBoolean(), r.nextInt(3), 0.6f + r.nextFloat() * 0.9f, r.nextFloat() * 6, r.nextFloat(), r.nextFloat()) }
        whaleAt = deep * (0.42f + r.nextFloat() * 0.1f)
        anglerAt = deep * (0.77f + r.nextFloat() * 0.06f)
    }

    // ---- a tela ----

    var wide = 360f
    var top = 0f
    var bottom = 802f
    val landscape: Boolean get() = wide > 361
    val middle: Float get() = wide / 2

    /** Uma altura do protótipo (0 em cima, 404 na onda), na parte livre desta tela. */
    fun up(y: Float) = top + y * (404 - top) / 404

    /** Onde o mergulhador fica, sem contar o balanço. */
    val level: Float get() = up(if (landscape) 236f else 272f)

    /** O quanto o chão do mar fica abaixo do mergulhador no fim. */
    val bed: Float get() = if (landscape) 44f else 92f

    /** Uma altura do mar, na tela. */
    fun screen(y: Float) = y - down + level

    // ---- o tempo ----

    var clock = 0f
        private set
    var spin = 0f
        private set
    var rate = 1f
        private set
    var playing = false

    /** O quanto da história já passou e a quantas unidades da superfície ele está. */
    var told = 0f
    val down: Float get() = told * deep

    // ---- a velocidade e os ambientes ----

    private val paces = FloatArray(Pace.entries.size).also { it[0] = 1f }
    var pace = Pace.Normal
        private set
    private val air = FloatArray(Air.entries.size)
    private val aims = FloatArray(Air.entries.size)
    operator fun get(a: Air): Float = air[a.ordinal]
    operator fun get(p: Pace): Float = paces[p.ordinal]

    val settled: Boolean get() = air.indices.all { air[it] == aims[it] } && paces[pace.ordinal] == 1f

    fun aim(pace: Pace) {
        this.pace = pace
    }

    fun aim(ambiences: List<String>) {
        aims.fill(0f)
        for (a in Air.entries) if (a.id in ambiences) aims[a.ordinal] = 1f
        // dois lugares não cabem na mesma cena: vale o primeiro
        for (group in ALONE) {
            var taken = false
            for (a in group) if (taken) aims[a.ordinal] = 0f else taken = aims[a.ordinal] > 0
        }
        if (aims[Air.Water.ordinal] + aims[Air.Mall.ordinal] > 0) {
            aims[Air.Rain.ordinal] = 0f
            aims[Air.Storm.ordinal] = 0f
        }
    }

    fun snap() {
        aims.copyInto(air)
        for (i in paces.indices) paces[i] = if (i == pace.ordinal) 1f else 0f
    }

    // ---- a cor da água e o escuro ----

    var above = 0
        private set
    var below = 0
        private set

    /** O quanto as luzes do mar estão acesas pela música. */
    var lit = 0f
        private set

    /** O quanto esta música fecha o mar, e o quanto ele já fechou nesta profundidade. */
    var gloom = 0f
        private set
    var abyss = 0f
        private set

    /** O sol que ainda chega. */
    var sun = 0f
        private set

    // ---- o raio ----

    var bolt = 0f
    var boltX = 200f
        private set
    var boltSeed = 1
        private set
    private var lastBolt = -9f
    private var lastHit = -1

    /** A volta do som no 8D Audio. */
    val pan: Float get() = clock * TAU * 0.14f

    val zoom: Float get() = 1.02f + 0.014f * now.kick * (1 + 2.4f * this[Air.Bass]) + 0.035f * now.burst * exp(-now.since * 2)
    val shakeX: Float get() = this[Air.Bass] * now.kick * (chance(now.hit) - 0.5f) * 6 + bolt * (chance(boltSeed) - 0.5f) * 6 + this[Air.Storm] * sin(clock * 1.3f) * 4
    val shakeY: Float get() = this[Air.Bass] * now.kick * 2.4f
    val sway: Float get() = this[Air.Storm] * sin(clock * 0.9f) * 0.022f

    // ---- o mergulhador ----

    var x = 180f
        private set
    var y = 272f
        private set
    var speed = 0f
        private set

    /** Para que lado olha, de -1 a 1. */
    var face = 1f
        private set
    val way: Float get() = if (face < 0) -1f else 1f

    /** O quanto ele se inclina para o lado em que nada. */
    val lean: Float get() = going.coerceIn(-1f, 1f)
    private var going = 0f
    private var roam = 0f
    private var arrived = false
    private var side = 1f
    private var placed = false

    /** A inclinação do celular contra o jeito de segurar, a linha da água e a sacudida. */
    var tilt = 0f
        private set
    var roll = 0f
        private set
    var shake = 0f
        private set
    private var rest = Float.NaN
    private var felt = 0f
    private var quiet = 9f

    /** As pernas. */
    var kick = 0f
        private set

    /** Por onde ele passou, 60 vezes por segundo. */
    private val trail = FloatArray(128)
    private var trailAt = 0
    private var trailTime = 0f
    fun past(steps: Int): Float = trail[(trailAt - steps.coerceIn(0, 127)) and 127]

    /** O tempo do lado: longe anda menos quando ele muda de lugar. */
    fun drift(depth: Float) = -(x - middle) * depth

    /** No fim da música ele fica ao lado do tesouro. */
    private val found: Boolean get() = told > 0.9f

    /** Volta ao meio da tela, ou ao lado do tesouro, sem animação. */
    fun center() {
        placed = true
        x = if (found) wide * 0.3f else middle
        y = level
        speed = 0f
        going = 0f
        trail.fill(x)
    }

    /** [leaning] = a inclinação lida do sensor (1 = uns 25 graus para a direita); sem sensor, NaN. */
    fun step(seconds: Float, passed: Float, rate: Float, leaning: Float) {
        this.rate = rate.coerceAtLeast(0.25f)
        val k = 1 - exp(-seconds * 2.6f)
        for (i in air.indices) air[i] = if (abs(air[i] - aims[i]) < 0.004f) aims[i] else lerp(air[i], aims[i], k)
        for (i in paces.indices) {
            val to = if (i == pace.ordinal) 1f else 0f
            paces[i] = if (abs(paces[i] - to) < 0.004f) to else lerp(paces[i], to, k)
        }
        clock += passed * lerp(1f, 0.62f, this[Pace.Ultra])
        spin += passed * rate
        bolt *= exp(-seconds * 4.6f)
        if (bolt < 0.02f) bolt = 0f
        if (passed > 0 && this[Air.Storm] > 0.4f) thunder()
        lastHit = now.hit
        if (bolt in 0.45f..0.55f && chance(boltSeed + 3) > 0.4f) bolt = 0.9f * bolt + 0.12f
        feel(seconds, leaning)
        if (passed > 0) swim(passed)
    }

    private fun thunder() {
        val waited = clock - lastBolt
        val struck = now.hit != lastHit && now.hitAge < 0.12f
        if (waited > 2.4f && struck && (now.since < 0.5f || now.strengthOf(0) > 0.62f && waited > 3.4f || waited > 8) || waited > 11) {
            bolt = 1f
            lastBolt = clock
            boltSeed = (if (now.hit >= 0) now.hit else clock.toInt()) * 7 + 1
            boltX = wide * (0.17f + 0.66f * chance(boltSeed))
        }
    }

    private fun feel(seconds: Float, leaning: Float) {
        shake *= exp(-seconds * 1.5f)
        if (!leaning.isNaN()) {
            if (rest.isNaN()) {
                rest = leaning
                felt = leaning
            }
            val before = felt
            felt = lerp(felt, leaning, 1 - exp(-seconds * 14))
            if (abs(felt - before) > SHAKEN * seconds) shake = min(1f, shake + seconds * 9)
            // o jeito de segurar vira o centro aos poucos, mas só depois que ele teve tempo de chegar à parede;
            // ao voltar para o meio, depressa: ele fica no lado para onde foi
            rest += (felt - rest) * (1 - exp(-seconds / if (abs(felt) < abs(rest)) 0.9f else if (arrived) 7f else 30f))
            tilt = (felt - rest).coerceIn(-1f, 1f)
        }
        roll = lerp(roll, tilt * 0.42f, 1 - exp(-seconds * 5))
        quiet = if (abs(tilt) > 0.1f) 0f else quiet + seconds
    }

    /** O quanto ele pode chegar perto da parede. */
    private fun margin(left: Boolean) = 26 * this[Pace.Night] + 22 * this[Air.Radio] + 10 * this[Air.Room] + max(54f, wall(down, left, near = true) * 0.55f + 34)

    /**
     * O quanto a água o deixa andar: a velocidade da música, menos o peso do fundo. Do raso ao fundo, tudo o que ele
     * faz (nadar, virar, parar, bater as pernas) fica [HEAVIER] mais demorado.
     */
    val ease: Float get() = rate / (1 + HEAVIER * told)

    /** A maior velocidade dele: de uma parede à outra em [CROSSING] segundos, no raso e na velocidade normal. */
    private fun cruise(span: Float) = (span + min(span, NARROW)) / 2 / CROSSING * ease

    private fun swim(seconds: Float) {
        if (!placed) center()
        val from = margin(true)
        val to = wide - margin(false)
        val most = cruise(to - from)
        // parado na mesa, ele explora sozinho de uma parede à outra; no fim, para ao lado do tesouro
        // um vai e vem lento, nunca igual, que não fica encostado em nenhuma
        roam += seconds * ease / ROUND
        val goal = if (found) wide * 0.3f else lerp(from, to, 0.5f + 0.44f * sin(roam * TAU + (story.noise(roam * 0.8f + 31) - 0.5f) * 5))
        val alone = ((goal - x) * 0.5f * ease).coerceIn(-most, most) * smooth(if (found) 0f else 2.5f, if (found) 1f else 6f, quiet)
        // inclinar escolhe o lado e a força da braçada, nunca passa da velocidade da água
        val asked = sign(tilt) * smooth(0.06f, 0.4f, abs(tilt)) * most
        var want = (asked + alone * (1 - abs(asked) / most)).coerceIn(-most, most)
        // perto da parede ele vai parando; se ela avança, empurra de leve
        want = want.coerceIn(min(most, (from - x) * 1.4f), max(-most, (to - x) * 1.4f))
        // a água segura: demora a embalar e demora a parar
        speed += (want - speed) * (1 - exp(-seconds * 1.3f * ease))
        x += speed * seconds
        if (abs(want) > most * 0.2f) side = sign(want)
        face += (side - face).coerceIn(-seconds * 1.5f * ease, seconds * 1.5f * ease)
        going = lerp(going, speed / most, 1 - exp(-seconds * 3))
        kick += seconds * (1.2f + 1.2f * abs(want) / most + 1.2f * now.force + this[Pace.Night] * 0.6f + this[Pace.Sped] * 0.3f) * ease
        arrived = if (tilt > 0) x > to - 12 else x < from + 12
        trailTime += seconds
        while (trailTime > 1 / 60f) {
            trailTime -= 1 / 60f
            trailAt = (trailAt + 1) and 127
            trail[trailAt] = x
        }
    }

    // ---- as paredes ----

    fun wall(y: Float, left: Boolean, near: Boolean): Float {
        val k = if (near) 0 else 1
        val n = story.noise(y / 58 + k * 40 + (if (left) 0 else 90)) * 0.62f + story.noise(y / 19 + k * 17 + (if (left) 5 else 70)) * 0.28f
        return ((if (near) 16 else 6) + n * (if (near) 70 else 46) * smooth(20f, 360f, y)) * (1 - abyss * (0.5f * this[Pace.Slowed] + 0.96f * this[Pace.Super]))
    }

    // ---- quem está perto foge ----

    var shyX = 0f
        private set
    var shyY = 0f
        private set

    fun shy(px: Float, py: Float, reach: Float, by: Float = 1f) {
        val dx = px - x
        val dy = py - y
        val far = hypot(dx, dy).coerceAtLeast(1f)
        val q = max(0f, 1 - far / reach) * reach * 0.62f * by + shake * 46 * by * max(0f, 1 - far / 260)
        shyX = px + dx / far * q
        shyY = py + dy / far * q * 0.8f
    }

    /** O quanto a onda de luz do ápice está passando por aqui. */
    fun wave(px: Float, py: Float): Float = if (now.since > 3) 0f else max(0f, 1 - abs(hypot(px - x, py - y) - now.since * 150) / 55)

    // ---- o instante ----

    private val grade = Grade()

    private fun put(a: Int, b: Int, by: Float) {
        if (by <= 0.004f) return
        above = mix(above, a, by)
        below = mix(below, b, by)
    }

    fun compose() {
        if (!placed || x > wide) center()
        y = level + sin(clock * 0.9f) * 5 - now.burst * 10 + now.hold * 7
        val fast = this[Pace.Sped]
        val night = this[Pace.Night]
        val far = this[Pace.Super]
        val soft = 1 - 0.55f * this[Air.Mall] - 0.5f * this[Air.Concert] - 0.4f * this[Air.Vinyl] - 0.3f * this[Air.Phonk] - 0.35f * this[Air.Room] - 0.4f * this[Air.Radio] - 0.5f * this[Air.Water] - 0.35f * this[Air.Tape] - 0.15f * this[Air.Round] - 0.15f * this[Air.Bass]
        gloom = (this[Pace.Slowed] + 1.12f * far + 0.88f * this[Pace.Day] + 0.4f * this[Pace.Normal]) * soft.coerceAtLeast(0.25f)
        abyss = min(1f, gloom * (smooth(0.02f, 0.62f - 0.24f * far, told) * (1 - 0.3f * far) + 0.3f * far))
        var i = 0
        while (i < DEPTHS.size - 2 && told > DEPTHS[i + 1][0] / 100f) i++
        val a = DEPTHS[i]
        val b = DEPTHS[i + 1]
        val t = ((told - a[0] / 100f) / ((b[0] - a[0]) / 100f)).coerceIn(0f, 1f)
        above = mix(hex(a[1]), hex(b[1]), t)
        below = mix(hex(a[2]), hex(b[2]), t)
        val deepen = 1 - smooth(0.04f, 0.8f, told) * (0.42f + 0.42f * gloom - 0.4f * fast - 0.36f * night).coerceIn(0f, 1f)
        for ((p, tones, by) in PACE_SEAS) put(dim(hex(tones[0]), deepen), dim(hex(tones[1]), deepen), by * this[p])
        for ((p, tones, by) in AIR_SEAS) put(dim(hex(tones[0]), deepen), dim(hex(tones[1]), deepen), by * this[p])
        put(dim(second, 0.55f), dim(accent, 0.16f), 0.15f)
        // antes do ápice o mar prende o ar; na hora, clareia
        above = mix(mix(above, BLACK, 0.42f * now.hold), mix(accent, WHITE, 0.5f), 0.17f * now.burst)
        below = mix(mix(below, BLACK, 0.42f * now.hold), accent, 0.13f * now.burst)
        if (bolt > 0.02f) {
            above = mix(above, hex(0xB0C8FF), bolt * 0.75f)
            below = mix(below, hex(0x5A78BE), bolt * 0.5f)
        }
        lit = (0.18f + 0.75f * now.force + 0.5f * now.burst - 0.5f * now.hold + 0.35f * now.pulse).coerceIn(0f, 1f)
        sun = ((1 - smooth(0.02f, 0.5f, told)) * 0.85f * (1 - 0.35f * gloom) + 0.85f * fast + 0.3f * this[Air.Water]) *
            (1 - this[Pace.Ultra]) * (1 - far * 0.7f) * (1 - night * 0.8f) * (1 - this[Air.Storm]) * (1 - this[Air.Phonk]) * (1 - this[Air.Concert]) * (1 - this[Air.Mall] * 0.8f)
        thick = min(0.965f + 0.02f * far, abyss * 1.05f) * (1 - 0.8f * now.burst * exp(-now.since * 0.35f)) * (1 - 0.85f * bolt)
        brush.grade = grade.set(this[Air.Vinyl], this[Air.Phonk], this[Air.Radio])
    }

    /** O raio de luz em volta dele: fecha com a profundidade e abre com a música. */
    val sight: Float get() = (lerp(430f, 118 - 30 * this[Pace.Super], abyss) + 46 * now.force * abyss + 22 * now.pulse) * (1 + 0.3f * this[Pace.Day]) * (1 - 0.25f * now.hold)

    /** Os bichos e corais que restam: nas lentas, quase nenhum. */
    fun lonely(slowed: Float, far: Float, day: Float) = slowed * this[Pace.Slowed] + far * this[Pace.Super] + day * this[Pace.Day]

    /** A lanterna pendurada do Super Slowed: o balanço e as falhas. */
    val swing: Float get() = 1.15f + sin(clock * 0.6f) * 0.3f
    val lamp: Float get() = (if (chance((clock * 9).toInt()) > 0.93f - 0.1f * smooth(0.3f, 0.9f, told)) 0.25f else 1f) * (1 - 0.45f * smooth(0.2f, 0.9f, told) + 0.3f * now.pulse)

    /** De onde sai e para onde aponta a lanterna, para o escuro abrir no mesmo lugar. */
    var beamX = 0f
        private set
    var beamY = 0f
        private set
    private var beamCos = 1f
    private var beamSin = 0f
    var beamOn = 0f
        private set

    fun aimBeam(turn: Float, dx: Float, dy: Float, on: Float) {
        val f = way
        beamCos = f * cos(turn)
        beamSin = sin(turn)
        beamX = x + f * dx
        beamY = y + dy
        beamOn = min(1f, on) * smooth(0.05f, 0.3f, abyss)
    }

    /** O quanto o escuro tapa: o ápice e o raio o abrem por um instante. */
    private var thick = 0f

    /** O escuro num lugar da tela, de 0 a 1. */
    fun darkAt(px: Float, py: Float): Float {
        val r = hypot(px - x, py - y)
        var a = smooth(0.16f, 1.15f, r / sight)
        if (beamOn > 0.02f && a > 0) {
            val dx = px - beamX
            val dy = py - beamY
            val ahead = dx * beamCos + dy * beamSin
            if (ahead > 0) a *= 1 - 0.92f * beamOn * (1 - smooth(0.16f, 0.42f, abs(dy * beamCos - dx * beamSin) / (ahead + 14))) * (1 - smooth(120f, 290f, ahead))
        }
        // o tesouro ilumina o fundo
        val treasure = smooth(0.95f, 0.985f, told)
        if (treasure > 0) a *= 1 - treasure * (1 - smooth(50f, 190f, hypot(px - wide * 0.661f, py - screen(deep + bed - 52))))
        return a * thick
    }

    companion object {
        /** A inclinação muda mais depressa que isto por segundo: foi uma sacudida. */
        private const val SHAKEN = 5.5f

        /** Uma travessia, em segundos: no raso, em 1x. Slowed (0,85x) leva 1/0,85 disto, e assim por diante. */
        private const val CROSSING = 8f

        /** Um passeio inteiro dele sozinho, ida e volta, em segundos: no raso, em 1x. */
        private const val ROUND = 28f

        /** O quanto o fundo do mar demora mais que a superfície. */
        private const val HEAVIER = 0.6f

        /** O vão entre as paredes com o celular em pé; deitado há mais mar, e ele demora um pouco mais. */
        private const val NARROW = 250f
        val DARK = hex(0x060A12)

        private val ALONE = listOf(listOf(Air.Water, Air.Mall, Air.Phonk, Air.Concert), listOf(Air.Vinyl, Air.Tape, Air.Bass, Air.Round), listOf(Air.Radio, Air.Room), listOf(Air.Storm, Air.Rain))

        /** A cor da água em cima e embaixo, da superfície ao fundo: a profundidade em centésimos. */
        private val DEPTHS = listOf(
            intArrayOf(0, 0x4ABECC, 0x1E78A8),
            intArrayOf(22, 0x1870A0, 0x0C467A),
            intArrayOf(55, 0x093060, 0x051A40),
            intArrayOf(100, 0x04112A, 0x020714),
        )
        private val PACE_SEAS = listOf(
            Triple(Pace.Slowed, intArrayOf(0x1A5F8C, 0x07203F), 0.72f),
            Triple(Pace.Super, intArrayOf(0x16315F, 0x050A20), 0.86f),
            Triple(Pace.Ultra, intArrayOf(0x0D0A2C, 0x02020C), 0.96f),
            Triple(Pace.Day, intArrayOf(0x2F6A66, 0x0A2229), 0.8f),
            Triple(Pace.Sped, intArrayOf(0x46DBE0, 0x0F7DB4), 0.78f),
            Triple(Pace.Night, intArrayOf(0x3A0F80, 0x0A0338), 0.84f),
        )
        private val AIR_SEAS = listOf(
            Triple(Air.Rain, intArrayOf(0x4D7F8C, 0x17394A), 0.66f),
            Triple(Air.Storm, intArrayOf(0x101D2A, 0x04080F), 0.88f),
            Triple(Air.Mall, intArrayOf(0x5A2590, 0x150A3C), 0.86f),
            Triple(Air.Water, intArrayOf(0x29BCCB, 0x0A5F93), 0.72f),
            Triple(Air.Vinyl, intArrayOf(0xB8713F, 0x3C1F2A), 0.82f),
            Triple(Air.Tape, intArrayOf(0x8A2F80, 0x1C0B40), 0.82f),
            Triple(Air.Radio, intArrayOf(0x9AA8A0, 0x3C4A46), 0.85f),
            Triple(Air.Phonk, intArrayOf(0x560A26, 0x0C0208), 0.92f),
            Triple(Air.Concert, intArrayOf(0x17123F, 0x05040F), 0.86f),
            Triple(Air.Round, intArrayOf(0x22348C, 0x070A2E), 0.62f),
            Triple(Air.Bass, intArrayOf(0x331A5E, 0x0A0620), 0.52f),
            Triple(Air.Room, intArrayOf(0x1F5F78, 0x0A2436), 0.3f),
        )
    }
}
