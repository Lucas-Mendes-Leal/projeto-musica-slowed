package com.slowcore.nativo.ui.backdrop.world

import com.slowcore.nativo.ui.backdrop.Mood
import com.slowcore.nativo.ui.backdrop.SongStory
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.random.Random

/**
 * N7.6: o Mundo da Música neste instante, na folha de 360 de largura do protótipo aprovado: a hora do dia, as cores do ar,
 * o relevo e o que o efeito, os ambientes e a batida fazem com tudo isso. Quem desenha são [Heaven], [Places], [Land],
 * [Traveller] e [Weather].
 */
internal class World(val story: SongStory, val accent: Int, val second: Int, val mood: Mood) {
    class Tree(val x: Float, val size: Float, val phase: Float, val id: Int)
    class Star(val x: Float, val y: Float, val size: Float, val phase: Float)

    val brush = Brush()
    val now = Moment()

    /** O comprimento do caminho da música inteira. */
    val long = story.seconds * PER_SECOND
    private val random = Random(story.seed + 1)
    val trees = buildList {
        var x = -200f
        while (x < long + 900) {
            if (random.nextFloat() > story.force(x / long) * 1.05f - 0.05f) add(Tree(x, 0.75f + random.nextFloat() * 0.95f, random.nextFloat(), size))
            x += 7 + random.nextFloat() * 26
        }
    }
    val front = buildList {
        var x = -300f
        while (x < long * NEAR + 1500) {
            add(Tree(x, 1.3f + random.nextFloat() * 0.8f, random.nextFloat(), size))
            x += 30 + random.nextFloat() * 120
        }
    }
    val stars = List(100) { Star(random.nextFloat(), random.nextFloat().pow(1.3f), 0.4f + random.nextFloat() * 1.1f, random.nextFloat() * 6.3f) }
    val clouds = List(7) { Star(random.nextFloat(), 70 + random.nextFloat() * 190, 0.6f + random.nextFloat() * 1.1f, random.nextFloat()) }
    val flies = List(16) { Star(random.nextFloat(), random.nextFloat(), 0.5f + random.nextFloat(), random.nextFloat() * 6.3f) }
    private val relief = FloatArray(((long + 1500) / 2).toInt()) { ridgeOf(it * 2f - 400) }
    private val farRelief = Array(2) { k -> FloatArray(((long * (if (k == 1) 0.5f else 0.24f) + 1500) / 3).toInt()) { farOf(k, it * 3f - 300) } }

    // ---- a folha ----

    var wide = 360f
    var top = 0f
    var bottom = 802f
    val landscape: Boolean get() = wide > 361

    /** A capa, que é a lua, e o tamanho dela contra o do protótipo. */
    var moonX = 180f
    var moonY = 156f
    var moonR = MOON
    val moonSize: Float get() = moonR / MOON

    /** O viajante fica parado neste lugar da tela, e o mundo anda. */
    var hero = 132f

    /** Uma altura do céu do protótipo (0 em cima, 404 no chão), no céu desta tela. */
    fun up(y: Float) = top + y * (404 - top) / 404

    // ---- o tempo ----

    var clock = 0f
        private set
    var drift = 0f
        private set
    var spin = 0f
        private set
    var rate = 1f
        private set
    var playing = false

    /** O quanto da história já passou e o começo da tela no caminho. */
    var told = 0f
    var from = 0f
        private set

    /** O passo do viajante, preso à batida. */
    var stride = 0f

    // ---- o efeito e os ambientes ----

    private val air = FloatArray(Air.entries.size)
    private val aims = FloatArray(Air.entries.size)
    operator fun get(a: Air): Float = air[a.ordinal]
    val slowed: Float get() = max(0f, mood.slowed - mood.deep)
    val deep: Float get() = mood.deep
    val sped: Float get() = mood.sped
    val night: Float get() = mood.nightcore

    /** As trocas de ambiente já terminaram. */
    val settled: Boolean get() = air.indices.all { air[it] == aims[it] }

    fun aim(ambiences: List<String>) {
        aims.fill(0f)
        for (a in Air.entries) if (a.id in ambiences) aims[a.ordinal] = 1f
        // dois lugares, ou duas roupas da lua, não cabem na mesma cena: vale o primeiro
        for (group in ALONE) {
            var taken = false
            for (a in group) if (taken) aims[a.ordinal] = 0f else taken = aims[a.ordinal] > 0
        }
        if (aims[Air.Water.ordinal] + aims[Air.Mall.ordinal] > 0) {
            aims[Air.Rain.ordinal] = 0f
            aims[Air.Storm.ordinal] = 0f
        }
    }

    fun snap() = aims.copyInto(air)

    // ---- o céu ----

    var above = 0
        private set
    var middle = 0
        private set
    var low = 0
        private set

    /** O quanto é noite. */
    var dark = 0f
        private set
    var halo = WHITE
        private set
    var ground = 0
        private set
    var ink = 0
        private set
    var wind = 0f
        private set
    var fog = 0f
        private set
    var lake = 0f
        private set

    // ---- o raio e a luz do 8D ----

    var bolt = 0f
    var boltX = 200f
    var boltSeed = 1
        private set
    private var lastBolt = -9f
    private var lastHit = -1
    var orbX = 0f
    var orbY = 0f
    var orbZ = 0f

    /** A volta do som no 8D Audio. */
    val pan: Float get() = clock * TAU * 0.14f

    // ---- a câmera ----

    val zoom: Float get() = 1 + 0.012f * now.kick * (1 + 2 * this[Air.Bass]) + 0.03f * now.burst * exp(-now.since / rate * 2) + 0.03f * this[Air.Round]
    val shakeX: Float get() = -this[Air.Round] * cos(pan) * 7 + this[Air.Bass] * now.kick * (chance(now.hit) - 0.5f) * 5 + bolt * (chance(boltSeed) - 0.5f) * 5
    val shakeY: Float get() = this[Air.Bass] * now.kick * 2

    /** [seconds] andam sempre; [passed] só com a música. */
    fun step(seconds: Float, passed: Float, rate: Float) {
        this.rate = rate.coerceAtLeast(0.25f)
        val k = 1 - exp(-seconds * 2.6f)
        for (i in air.indices) air[i] = if (abs(air[i] - aims[i]) < 0.004f) aims[i] else lerp(air[i], aims[i], k)
        clock += passed
        drift += passed * (lerp(lerp(lerp(5f, 3f, slowed), 1.6f, deep), 30f, sped) + night * 12 + this[Air.Storm] * 26)
        spin += passed * rate
        bolt *= exp(-seconds * 4.6f)
        if (bolt < 0.02f) bolt = 0f
        if (passed > 0 && this[Air.Storm] > 0.4f) thunder()
        lastHit = now.hit
        if (bolt in 0.45f..0.55f && chance(boltSeed + 3) > 0.4f) bolt = 0.9f * bolt + 0.12f
    }

    /** O raio cai numa pancada forte, no ápice ou, sem nada disso, de vez em quando. */
    private fun thunder() {
        val waited = clock - lastBolt
        val struck = now.hit != lastHit && now.hitAge < 0.12f
        if (waited > 2.4f && struck && (now.since < 0.5f || now.strengthOf(0) > 0.62f && waited > 3.4f || waited > 8) || waited > 11) {
            bolt = 1f
            lastBolt = clock
            boltSeed = (if (now.hit >= 0) now.hit else clock.toInt()) * 7 + 1
            boltX = wide * (0.17f + 0.7f * chance(boltSeed))
        }
    }

    /** Arruma o instante todo antes de desenhar. */
    fun compose() {
        from = told * long - hero
        val target = if (night > 0.5f) 2.7f else if (deep > 0.5f) 0.8f else if (slowed > 0.5f) 1.25f else 1.75f
        val times = if (sped > 0.5f && this[Air.Phonk] <= 0.5f) 1f else 2f.pow(round(log2(target / (now.perSecond * rate))))
        stride = now.beat * PI * times + PI / 2
        breathe()
        brush.grade = grade.set(this[Air.Vinyl], this[Air.Phonk], this[Air.Radio])
        rise()
    }

    private val grade = Grade()

    private fun put(above: Int, middle: Int, low: Int, by: Float) {
        this.above = mix(this.above, above, by)
        this.middle = mix(this.middle, middle, by)
        this.low = mix(this.low, low, by)
    }

    private fun sky(p: Float, by: Float) {
        var i = 0
        while (i < SKY.size - 2 && p > SKY[i + 1][0] / 100f) i++
        val a = SKY[i]
        val b = SKY[i + 1]
        val t = ((p - a[0] / 100f) / ((b[0] - a[0]) / 100f)).coerceIn(0f, 1f)
        put(
            mix(mix(hex(a[1]), hex(b[1]), t), dim(second, 0.3f), 0.32f),
            mix(mix(hex(a[2]), hex(b[2]), t), dim(accent, 0.6f), 0.32f),
            mix(mix(hex(a[3]), hex(b[3]), t), accent, 0.3f),
            by,
        )
    }

    /** O céu: a hora do dia, a capa e o que o efeito e o ambiente fazem com o ar. */
    private fun breathe() {
        var hour = lerp(told, 0.8f + 0.2f * told, slowed)
        hour = lerp(hour, 0.9f, deep)
        hour = lerp(hour, 0.74f + 0.26f * told, night).coerceIn(0f, 1f)
        sky(hour, 1f)
        dark = smooth(0.62f, 0.95f, hour)
        if (sped > 0.01f) {
            // no Sped Up o dia passa inteiro em 26 segundos
            val day = clock / 26 % 1
            if (day < DAWN) sky(day / DAWN, sped) else {
                val a = above
                val m = middle
                val l = low
                sky(1f, 1f)
                sky(0f, (day - DAWN) / (1 - DAWN))
                val fastAbove = above
                val fastMiddle = middle
                val fastLow = low
                above = a
                middle = m
                low = l
                put(fastAbove, fastMiddle, fastLow, sped)
            }
            dark = lerp(dark, if (day < DAWN) smooth(0.62f, 0.86f, day / DAWN) else 1 - smooth(DAWN, 1f, day), sped)
        }
        fun tones(t: IntArray, by: Float) {
            if (by > 0.004f) put(hex(t[0]), hex(t[1]), hex(t[2]), by)
        }
        tones(DEEP_AIR, 0.86f * deep)
        tones(NIGHT_AIR, 0.62f * night)
        tones(SLOW_AIR, 0.3f * slowed)
        for ((a, t, by) in AIRS) tones(t, by * this[a])
        // a capa continua mandando um pouco na cor, em qualquer ar
        put(dim(second, 0.22f), dim(accent, 0.42f), accent, 0.14f)
        val darkest = maxOf(maxOf(deep, night * 0.9f, this[Air.Storm] * 0.75f), maxOf(this[Air.Mall] * 0.8f, this[Air.Concert], this[Air.Phonk]), maxOf(this[Air.Round] * 0.9f, this[Air.Bass] * 0.7f, this[Air.Tape] * 0.4f))
        dark = lerp(dark, 1f, darkest) * (1 - this[Air.Water] * 0.8f) * (1 - this[Air.Rain] * 0.55f)
        // antes do ápice o mundo prende o ar; na hora, clareia
        val held = 0.3f * now.hold
        val lift = 0.16f * now.burst
        above = mix(mix(above, BLACK, held), WHITE, lift * 0.35f)
        middle = mix(mix(middle, BLACK, held), WHITE, lift * 0.35f)
        low = mix(mix(low, BLACK, held), WHITE, lift)
        if (bolt > 0.02f) {
            above = mix(above, FLASH, bolt * 0.55f)
            middle = mix(middle, FLASH, bolt * 0.55f)
            low = mix(low, FLASH, bolt * 0.8f)
        }
        ground = mix(hex(0x090B12), dim(second, 0.18f), 0.5f)
        ground = mix(ground, hex(0x041A2C), this[Air.Water] * 0.85f)
        ground = mix(ground, hex(0x12091E), this[Air.Mall] * 0.7f)
        ground = mix(ground, hex(0x1A0E10), this[Air.Vinyl] * 0.5f)
        ink = mix(ground, BLACK, 0.35f)
        halo = mix(hex(0xFFCE8C), mix(accent, hex(0xE1E8FF), 0.55f), dark)
        wind = lerp(lerp(lerp(lerp(0.25f, 0.1f, slowed), 0.05f, deep), 0.6f, sped), 1f, night)
        wind = lerp(lerp(wind, 1.5f, this[Air.Storm]), 0.12f, max(this[Air.Mall], this[Air.Room] * 0.5f))
        fog = lerp(lerp(0.25f, 1f, max(slowed, deep)), 0.12f, max(sped, night))
        fog = lerp(fog, 0.75f, max(this[Air.Rain], max(this[Air.Mall] * 0.6f, this[Air.Phonk] * 0.8f)))
        lake = max(slowed * (1 - this[Air.Concert]) * (1 - this[Air.Water]), this[Air.Mall] * 0.72f) * (1 - deep)
        wet = max(this[Air.Rain], this[Air.Storm])
    }

    var wet = 0f
        private set

    // ---- o relevo ----

    private fun ridgeOf(x: Float): Float {
        val edge = smooth(-140f, 60f, x) * (1 - smooth(long - 60, long + 120, x))
        return 397 - story.force(x / long) * 73 * lerp(0.2f, 1f, edge) - story.noise(x / 19) * 4 - story.noise(x / 7 + 90) * 1.6f
    }

    private fun farOf(k: Int, x: Float): Float {
        val near = k == 1
        val m = story.slow(wrap(x / (if (near) 0.5f else 0.24f) / long, 1f))
        val q = abs(story.noise(x / (if (near) 46 else 70) + k * 77) - 0.5f) * 2
        val q2 = abs(story.noise(x / (if (near) 17 else 25) + k * 31) - 0.5f) * 2
        return if (near) 372 - (m * 0.5f + 0.5f) * (1 - q) * 78 - (1 - q2) * 12 else 352 - (m * 0.45f + 0.55f) * (1 - q) * 104 - (1 - q2) * 14
    }

    private fun read(table: FloatArray, at: Float): Float {
        val u = at.coerceIn(0f, table.size - 1.01f)
        val i = u.toInt()
        return lerp(table[i], table[i + 1], u - i)
    }

    fun ridge(x: Float): Float = read(relief, (x + 400) / 2)

    fun far(k: Int, x: Float): Float = read(farRelief[k], (x + 300) / 3)

    /** No Super Slowed o chão se parte em ilhas: 0 a 1 dentro de cada uma. */
    fun islandAt(x: Float): Boolean = wrap(x, ISLAND) / ISLAND in 0.05f..0.93f

    private fun float(x: Float): Float {
        val i = floor(x / ISLAND).toInt()
        return sin(clock * 0.7f + i * 2.1f) * 4 - chance(i + 5) * 13
    }

    private var path = FloatArray(0)

    /** O chão deste instante: a onda da música, mais o que a batida faz com ele. */
    private fun rise() {
        val n = ((wide + 120) / 2).toInt() + 2
        if (path.size != n) path = FloatArray(n)
        val kicked = now.hitAge / rate
        val burst = now.since / rate
        val mall = this[Air.Mall]
        val water = this[Air.Water]
        val bass = this[Air.Bass]
        for (i in 0 until n) {
            val sx = i * 2 - 60f
            val x = sx + from
            var y = ridge(x)
            if (mall > 0.01f) y = lerp(y, min(397f, ridge(floor(x / STAIR) * STAIR + STAIR / 2) * 0.75f + 98), mall)
            if (water > 0.01f) y += water * (sin(x / 23) * 2 + 3)
            if (bass > 0.01f && kicked < 1.1f) {
                val d = abs(sx - hero) - kicked * 330
                y -= bass * now.kick * exp(kicked * 4) * (1 - kicked / 1.1f) * 13 * exp(-d * d / 900)
            }
            if (deep > 0.01f) y += deep * float(x)
            if (burst < 1.6f) {
                val d = abs(sx - hero) - burst * 300
                y -= 7 * (1 - burst / 1.6f) * exp(-d * d / 1400)
            }
            path[i] = y
        }
    }

    /** A altura do chão num lugar da tela. */
    fun land(x: Float): Float = read(path, (x + 60) / 2)

    /** O quanto a onda de luz do ápice está passando por aqui. */
    fun wave(x: Float): Float {
        val t = now.since / rate
        if (t > 1.6f) return 0f
        val d = abs(x - hero) - t * 300
        return (1 - t / 1.6f) * exp(-d * d / 1800)
    }

    companion object {
        const val WATER = 402f
        const val PER_SECOND = 12f
        const val NEAR = 1.7f
        const val ISLAND = 168f
        const val STAIR = 20f
        const val MOON = 62f
        const val DAWN = 0.86f
        const val BLACK = 0xFF shl 24
        val FLASH = hex(0xBECDFF)

        private val ALONE = listOf(listOf(Air.Water, Air.Mall, Air.Phonk, Air.Concert), listOf(Air.Vinyl, Air.Tape, Air.Bass, Air.Round))

        /** O céu do amanhecer à noite: o quanto do dia (em centésimos) e as cores em cima, no meio e perto do chão. */
        private val SKY = listOf(
            intArrayOf(0, 0x1C1C40, 0x5A3F70, 0xDD8F7C),
            intArrayOf(30, 0x285489, 0x5F97BD, 0xF0DCAE),
            intArrayOf(60, 0x33205A, 0xB04A5C, 0xFF9A4A),
            intArrayOf(78, 0x12132F, 0x352C60, 0x97507F),
            intArrayOf(100, 0x04060E, 0x0B1226, 0x2A3866),
        )
        private val DEEP_AIR = intArrayOf(0x03031A, 0x15134C, 0x6B55A8)
        private val NIGHT_AIR = intArrayOf(0x0A0530, 0x411470, 0xFF5DA6)
        private val SLOW_AIR = intArrayOf(0x080C24, 0x232452, 0x6F5A94)
        private val AIRS = listOf(
            Triple(Air.Rain, intArrayOf(0x1B2836, 0x3B5268, 0x8EA3AD), 0.74f),
            Triple(Air.Storm, intArrayOf(0x06080E, 0x141B27, 0x3D4A5A), 0.9f),
            Triple(Air.Mall, intArrayOf(0x120A2C, 0x3D1A63, 0xE0559F), 0.88f),
            Triple(Air.Water, intArrayOf(0x1583A8, 0x0B5480, 0x052A4B), 0.94f),
            Triple(Air.Vinyl, intArrayOf(0x35202F, 0x9C4D3C, 0xFFBF73), 0.74f),
            Triple(Air.Tape, intArrayOf(0x150A34, 0x5D1C6E, 0xFF7F4A), 0.78f),
            Triple(Air.Phonk, intArrayOf(0x07030C, 0x2B0826, 0xB81D4C), 0.84f),
            Triple(Air.Concert, intArrayOf(0x04050D, 0x110E2C, 0x33276E), 0.86f),
            Triple(Air.Round, intArrayOf(0x050716, 0x171B4C, 0x5648A4), 0.6f),
            Triple(Air.Bass, intArrayOf(0x08060F, 0x1D1233, 0x5C2C6C), 0.45f),
        )
    }
}
