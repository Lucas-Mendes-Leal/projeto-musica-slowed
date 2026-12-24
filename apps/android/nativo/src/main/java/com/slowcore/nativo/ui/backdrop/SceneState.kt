package com.slowcore.nativo.ui.backdrop

import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.world.Moment
import com.slowcore.nativo.ui.backdrop.world.chance
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/** O quanto de cada velocidade e de cada ambiente está na cena, de 0 a 1, trocando aos poucos (Mergulho e Desenhista). */
internal class Blends {
    private val paces = FloatArray(Pace.entries.size).also { it[0] = 1f }
    var pace = Pace.Normal
    private val air = FloatArray(Air.entries.size)
    private val aims = FloatArray(Air.entries.size)
    operator fun get(a: Air): Float = air[a.ordinal]
    operator fun get(p: Pace): Float = paces[p.ordinal]

    val settled: Boolean get() = air.indices.all { air[it] == aims[it] } && paces[pace.ordinal] == 1f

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

    fun step(seconds: Float) {
        val k = 1 - exp(-seconds * 2.6f)
        for (i in air.indices) air[i] = if (abs(air[i] - aims[i]) < 0.004f) aims[i] else lerp(air[i], aims[i], k)
        for (i in paces.indices) {
            val to = if (i == pace.ordinal) 1f else 0f
            paces[i] = if (abs(paces[i] - to) < 0.004f) to else lerp(paces[i], to, k)
        }
    }

    fun snap() {
        aims.copyInto(air)
        for (i in paces.indices) paces[i] = if (i == pace.ordinal) 1f else 0f
    }

    private companion object {
        val ALONE = listOf(listOf(Air.Water, Air.Mall, Air.Phonk, Air.Concert), listOf(Air.Vinyl, Air.Tape, Air.Bass, Air.Round), listOf(Air.Radio, Air.Room), listOf(Air.Storm, Air.Rain))
    }
}

/** A inclinação do celular contra o jeito de segurar, e a sacudida. */
internal class Lean {
    var tilt = 0f
        private set
    var shake = 0f
        private set

    /** Há quantos segundos ninguém inclina. */
    var quiet = 9f
        private set
    private var rest = Float.NaN
    private var felt = 0f

    /** [leaning] = a leitura do sensor (1 = uns 25 graus para a direita), NaN sem ele; o jeito de segurar vira o centro em uns [settle] segundos. */
    fun feel(seconds: Float, leaning: Float, settle: Float) {
        shake *= exp(-seconds * 1.5f)
        if (!leaning.isNaN()) {
            if (rest.isNaN()) {
                rest = leaning
                felt = leaning
            }
            val before = felt
            felt = lerp(felt, leaning, 1 - exp(-seconds * 14))
            if (abs(felt - before) > SHAKEN * seconds) shake = min(1f, shake + seconds * 9)
            // ao voltar para o meio, depressa: ele fica no lado para onde foi
            rest += (felt - rest) * (1 - exp(-seconds / if (abs(felt) < abs(rest)) 0.9f else settle))
            tilt = (felt - rest).coerceIn(-1f, 1f)
        }
        quiet = if (abs(tilt) > 0.1f) 0f else quiet + seconds
    }

    private companion object {
        /** A inclinação muda mais depressa que isto por segundo: foi uma sacudida. */
        const val SHAKEN = 5.5f
    }
}

/** Os raios da Tempestade, que caem nas pancadas fortes. */
internal class Thunder {
    /** O clarão que ainda resta. */
    var bolt = 0f
        private set

    /** Onde caiu, em partes da largura. */
    var place = 0.5f
        private set
    var seed = 1
        private set
    private var last = -9f
    private var lastHit = -1

    fun step(seconds: Float, clock: Float, storm: Boolean, now: Moment) {
        bolt *= exp(-seconds * 4.6f)
        if (bolt < 0.02f) bolt = 0f
        if (storm) {
            val waited = clock - last
            val struck = now.hit != lastHit && now.hitAge < 0.12f
            if (waited > 2.4f && struck && (now.since < 0.5f || now.strengthOf(0) > 0.62f && waited > 3.4f || waited > 8) || waited > 11) {
                bolt = 1f
                last = clock
                seed = (if (now.hit >= 0) now.hit else clock.toInt()) * 7 + 1
                place = 0.17f + 0.66f * chance(seed)
            }
        }
        lastHit = now.hit
        if (bolt in 0.45f..0.55f && chance(seed + 3) > 0.4f) bolt = 0.9f * bolt + 0.12f
    }
}
