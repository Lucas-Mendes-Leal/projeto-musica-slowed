package com.slowcore.nativo.ui.backdrop.performer

import com.slowcore.core.audio.SongMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** O jeito de interpretar: um só por música. Só a força muda entre a parte calma e o refrão. */
enum class PerformerStyle(val id: String, val label: String) {
    Fight("fight", "Luta"),
    Dance("dance", "Dança"),
    Rock("rock", "Rock"),
    Lyric("lyric", "Lírico"),
    ;

    companion object {
        fun of(id: String?): PerformerStyle? = entries.firstOrNull { it.id == id }
    }
}

/** Uma pose marcada num instante. */
internal class Key(val at: Double, val pose: DoubleArray, val move: Move, val name: String, val peak: Boolean = false) {
    /** Como se chega nela: [Hit] acelera até bater; as outras só dizem o que não pode sumir. */
    enum class Move { Flow, Hit, Drop }
}

/** Algo que bateu: solta respingos na cena e pode virar uma marca do quadro. */
internal class Mark(val at: Double, val kind: Kind, val strength: Double, val joint: Int, val boom: Double = 0.0, val slam: Boolean = false, val quiet: Boolean = false) {
    enum class Kind { Fight, Dance, Rock, Lyric, Verse, Calm }

    /** O número do verso escrito no quadro. */
    var line = 0
}

/** Uma sombra que vem de um lado (-1 ou 1) e leva os golpes de [blows]. */
internal class Rival(val side: Int, var blows: List<Blow>) {
    class Blow(val at: Double, val strength: Double, val joint: Int, val dodge: Boolean = false, val far: Double = 0.0) {
        /** Onde ele está nesse instante, visto uma vez só. */
        var x = Double.NaN
    }
}

internal class Bar(val first: Int, val part: Choreographer.Section, val number: Int, val at: Double, val short: Int = 0) {
    var level = 0
}

/**
 * N7.5: o coreógrafo. Escolhe um jeito para a música e monta as sequências de quatro compassos, que se repetem nas partes
 * parecidas e caem em cima das batidas ouvidas. A mesma música tem sempre a mesma coreografia. É a do protótipo aprovado,
 * conferida contra ele número por número.
 */
internal class Choreographer(private val map: SongMap, private val words: DoubleArray, wanted: PerformerStyle?, finish: Double = map.seconds) {
    class Section(val from: Double, val to: Double, val map: SongMap.Part) {
        /** 0 = contida, 1 = no ritmo, 2 = com tudo. */
        var level = 0
        var kind = 0
        lateinit var accents: List<Accents>
    }

    class Accents(val split: Int, val places: List<Pair<Int, Double>>)

    /** Onde a apresentação acaba: com a passagem suave ligada, antes do fim da música, que a próxima cobre. */
    val seconds = min(finish, map.seconds)
    val beat = 60 / map.bpm
    val hits get() = map.hits
    val feel = SongFeel(map)
    val sections = map.parts.map { Section(it.from, it.to, it) }

    /** O pulso firme: cada batida na reta das vizinhas, com os buracos preenchidos. */
    val grid: DoubleArray = steady()
    val style: PerformerStyle = wanted ?: identity()
    val seed: Long

    val keys = ArrayList<Key>()
    val marks = ArrayList<Mark>()
    val bars = ArrayList<Bar>()
    val rivals = ArrayList<Rival>()
    val peaks: List<Peak>

    /** Daqui em diante ele agradece. */
    val end = max(seconds - 4.2, seconds * 0.9)

    /** As marcas que ficam no quadro: só as que valem, espalhadas pela música toda. */
    val kept: List<Mark>

    private val dice: Dice
    private var last = -9.0
    private var spot = 0.0
    private var face: Int
    private var turn = 0.0

    init {
        var sum = 9
        map.hits.forEachIndexed { i, h -> sum = sum * 33 + (floor(h.at * 97 + h.strength * 31 + 0.5).toLong() * (i % 13 + 1)).toInt() }
        seed = (sum xor floor(map.seconds * 100 + 0.5).toInt()).toLong() and 0xFFFFFFFFL
        dice = Dice(seed.toInt())
        val first = firstBar()
        levels()
        face = if (dice.next() < 0.5) 1 else -1
        val phrases = Phrases()
        put(0.0, if (style == PerformerStyle.Fight || style == PerformerStyle.Rock) "rest" else "still")
        layBars(first)
        peaks = feel.peaks(map, grid, first, end, ::near)
        for (bar in bars) fill(bar, phrases)
        for (p in peaks) summit(p)
        rivals.sortBy { it.blows[0].at }
        while (keys.last().at > end + 0.4) keys.removeAt(keys.size - 1)
        last = keys.last().at
        face = 1
        put(end + 1.2, "open", grow = 0.95)
        mark(end + 1.2, Mark.Kind.Lyric, 0.8, Body.RIGHT_HAND)
        put(end + 2.2, "bow")
        put(seconds, "bow")
        for (i in words.indices step 9) marks += Mark(words[i], Mark.Kind.Verse, 0.3 + 0.4 * dice.next(), Body.RIGHT_HAND, quiet = true)
        val all = marks.filter { it.at <= seconds }.sortedBy { it.at }
        marks.clear()
        marks += all
        kept = keep()
    }

    private fun steady(): DoubleArray {
        val gap = 60 / map.bpm
        val o = ArrayList<Double>()
        var p = map.beats.firstOrNull() ?: 0.0
        while (p > gap) p -= gap
        o += p
        for (b in map.beats) {
            val l = o.last()
            val n = floor((b - l) / gap + 0.5).toInt()
            for (k in 1..n) o += l + (b - l) * k / n
        }
        while (o.last() < seconds) o += o.last() + gap
        return DoubleArray(o.size) { i ->
            var sx = 0.0
            var sy = 0.0
            var xx = 0.0
            var xy = 0.0
            var n = 0
            for (k in max(0, i - 4)..min(o.size - 1, i + 4)) {
                val x = (k - i).toDouble()
                sx += x
                sy += o[k]
                xx += x * x
                xy += x * o[k]
                n++
            }
            val m = (n * xy - sx * sy) / (n * xx - sx * sx).let { if (it == 0.0) 1.0 else it }
            (sy - m * sx) / n
        }
    }

    /** Quantas sílabas por segundo, no meio da parte. */
    private fun verses(part: SongMap.Part): Double {
        if (words.isEmpty()) return 0.0
        val steps = floor(seconds / 0.5).toInt()
        val from = ceil(part.from / 0.5).toInt()
        val to = min(steps, max(from + 1, ceil(part.to / 0.5).toInt()))
        val rates = (from until to).map { i -> words.count { it >= i * 0.5 - 1 && it < i * 0.5 + 1.5 } / 2.5 }.sorted()
        return if (rates.isEmpty()) 0.0 else rates[min(rates.size - 1, rates.size / 2)]
    }

    /** Ouvido nas partes fortes. O grave fora do pulso puxa para a luta; em cima dele, para a dança. */
    private fun identity(): PerformerStyle {
        fun ramp(x: Double, a: Double, b: Double) = ((x - a) / (b - a)).limit()
        val loudest = map.parts.maxOf { it.loud }
        val strong = map.parts.filter { it.loud > loudest * 0.72 }
        val long = strong.sumOf { it.to - it.from }
        fun average(of: (SongMap.Part) -> Double) = strong.sumOf { of(it) * (it.to - it.from) } / long
        val rough = average { it.rough }
        val density = average { it.density }
        val bass = average { it.bass }
        val verses = average { verses(it) }
        var on = 0.0
        var all = 0.001
        for (h in map.hits) if (h.kind != 1) {
            val i = map.beats.lower(h.at)
            val off = min(abs((map.beats.getOrNull(i) ?: 9e9) - h.at), abs((map.beats.getOrNull(i - 1) ?: 9e9) - h.at))
            all += h.strength
            if (off < 0.05) on += h.strength
        }
        on /= all
        val f = ramp(rough, 0.09, 0.17)
        val scores = mapOf(
            PerformerStyle.Fight to f * 0.45 + (1 - ramp(on, 0.36, 0.6)) * 0.45 + f * ramp(bass, 0.44, 0.55) * 0.5 + ramp(verses, 1.0, 2.0) * 0.5,
            PerformerStyle.Dance to 0.66,
            PerformerStyle.Rock to 1.5 * ramp(rough, 0.1, 0.2) * (1 - ramp(bass, 0.44, 0.53)) * (0.6 + 0.4 * (1 - ramp(density, 1.4, 2.4))),
            PerformerStyle.Lyric to if (rough < 0.035) 2.0 else 0.0,
        )
        return PerformerStyle.entries.maxBy { scores.getValue(it) }
    }

    /** A batida ouvida mais perto de [t], até [reach] segundos dele. */
    private fun near(t: Double, reach: Double): SongMap.Hit? {
        var best: SongMap.Hit? = null
        var d = reach
        var i = map.hits.lower(t - reach) { it.at }
        while (i < map.hits.size && map.hits[i].at < t + reach) {
            val z = abs(map.hits[i].at - t)
            if (z < d) {
                d = z
                best = map.hits[i]
            }
            i++
        }
        return best
    }

    /** Qual das quatro primeiras batidas começa o compasso. */
    private fun firstBar(): Int {
        var first = 0
        var best = -1.0
        for (k in 0..3) {
            var v = 0.0
            for (i in k until grid.size step 4) near(grid[i], 0.06)?.let { if (it.kind != 1) v += it.strength }
            for (s in sections) if (s.from > 1 && (grid.lower(s.from - 0.12) - k) % 4 == 0) v += 1.5
            if (v > best) {
                best = v
                first = k
            }
        }
        return first
    }

    /** A força de cada parte, e quais são irmãs (refrão com refrão). */
    private fun levels() {
        val loudest = sections.maxOf { it.map.loud }
        val kinds = ArrayList<Section>()
        for (s in sections) {
            val drop = map.drops.firstOrNull { abs(it.at - s.from) < 1 }
            val loud = s.map.loud
            s.level = if (loud < loudest * 0.55) 0 else if (loud > loudest * 0.95 || (drop != null && drop.strength > 0.5 && loud > loudest * 0.75)) 2 else 1
            var k = kinds.indexOfFirst { it.level == s.level && abs(it.map.rough - s.map.rough) < 0.09 && abs(it.map.density - s.map.density) < 0.9 }
            if (k < 0) {
                k = kinds.size
                kinds += s
            }
            s.kind = k
        }
    }

    private fun put(at: Double, name: String, move: Key.Move = Key.Move.Flow, step: Double = 0.0, go: Double = 0.0, sway: Double = 0.0, grow: Double = 1.0, lean: Double = 0.0) {
        val t = if (at <= last + 0.015) last + 0.016 else at
        last = t
        val v = Poses[name].copyOf()
        spot = (spot + step * face + go).limit(-72.0, 72.0)
        v[Poses.X] = spot + sway * face
        v[Poses.SCALE] *= grow
        v[Poses.LEAN] += lean
        val y = v[Poses.YAW]
        v[Poses.YAW] = turn + if (face > 0) y else 180 - y
        keys += Key(t, v, move, name)
    }

    private fun mark(at: Double, kind: Mark.Kind, strength: Double, joint: Int, slam: Boolean = false) {
        marks += Mark(at, kind, strength.limit(), joint, slam = slam)
    }

    /** As frases que esta música escolhe para si, sempre as mesmas. */
    private inner class Phrases {
        val combo = take(COMBOS, 3)
        val finish = take(listOf("round", "upper", "over", "front", "spin", "axe", "knee", "sweep"), 5)
        val step = take(STEPS, 2)
        val big = take(BIG_STEPS, 2)
        val lyric = take(listOf("heart", "offer", "open", "low", "reach"), 3)
        val soaring = take(listOf("vee", "open", "offer", "ara", "arch"), 3)

        /** O sorteio do lírico anda mesmo nos outros jeitos, para trocar de jeito não mudar o resto. */
        private val hands = take(listOf("palm", "hug", "sky", "heart"), 2)
        val still = when (style) {
            PerformerStyle.Fight -> listOf("rest", "sky")
            PerformerStyle.Dance -> listOf("sway", "sway2")
            PerformerStyle.Rock -> listOf("still", "rest")
            PerformerStyle.Lyric -> hands
        }
        var flank = 1
        var beat = -9.0
        var rear = (seed % 3).toInt()
        var before = ""

        private fun <T> take(from: List<T>, n: Int): List<T> {
            val left = from.toMutableList()
            return List(n) { left.removeAt(floor(dice.next() * left.size).toInt()) }
        }
    }

    private fun layBars(first: Int) {
        var g = 0
        var i = first
        while (i + 4 < grid.size) {
            val middle = (grid[i] + grid[i + 2]) / 2
            val s = sections.firstOrNull { middle < it.to } ?: sections.last()
            if (s !== bars.lastOrNull()?.part) g = 0
            bars += Bar(i, s, g++, grid[i])
            i += 4
        }
        if (first > 0) bars.add(0, Bar(0, sections[0], 0, grid[0], short = first))
        for (s in sections) {
            val mine = bars.filter { it.part === s && it.short == 0 }.map { it.first }
            s.accents = List(3) { accents(mine, it) }
        }
        for (s in sections) {
            val sister = sections.first { it.kind == s.kind }
            if (sister !== s && bars.any { it.part === sister }) s.accents = sister.accents
        }
        // cada compasso tem a sua força: a parte dá a base e o som do momento decide
        for (b in bars) {
            var e = 0.0
            for (k in 0 until 8) e += feel.energy(b.at + k * beat / 2) / 8
            b.level = floor(0.35 * b.part.level + 0.65 * (if (e < 0.2) 0 else if (e < 0.62) 1 else 2) + 0.5).toInt().coerceIn(0, 2)
        }
    }

    /** Onde bater dentro do compasso: os lugares em que esta parte costuma bater. */
    private fun accents(starts: List<Int>, level: Int): Accents {
        val split = if (beat > 0.56) 4 else 2
        val sums = DoubleArray(4 * split)
        for (i in starts) for (k in sums.indices) {
            val b = i + k / split
            near(grid[b] + (grid[b + 1] - grid[b]) * (k % split) / split, 0.05)?.let { sums[k] += it.strength }
        }
        val gap = (if (level > 1) 0.33 else 0.5) / (beat / split)
        val most = if (level > 1) 6 else 4
        val ranked = sums.mapIndexed { k, v ->
            k to v / max(1, starts.size) * (if (k % split == 0) 1.25 else if (k % (split / 2) == 0) 1.0 else 0.8) + (if (k == 0) 0.5 else if (k == 2 * split) 0.2 else 0.0)
        }.sortedByDescending { it.second }
        val chosen = ArrayList<Pair<Int, Double>>()
        for (w in ranked) {
            if (chosen.size < most && (w.second > 0.22 || chosen.size < 2) && chosen.all { min(abs(it.first - w.first), 4 * split - abs(it.first - w.first)) >= gap - 0.01 }) chosen += w
        }
        return Accents(split, chosen.sortedBy { it.first })
    }

    private fun fill(bar: Bar, say: Phrases) {
        val i = bar.first
        if (grid[i] > end - 0.6) return
        val until = grid[i + if (bar.short > 0) bar.short else 4]
        val n = bar.number
        val part = "AABF"[n % 4]
        val dice = Dice((seed + bar.part.kind * 7919L + (when (part) { 'A' -> 1; 'B' -> 2; else -> 3 }) * 131).toInt()).apply { next(); next() }
        fun at(b: Int, share: Double = 0.0) = grid[i + b] + (grid[i + b + 1] - grid[i + b]) * share
        fun ok(t: Double) = t < end && t < until - 0.02
        fun hit(b: Int, share: Double = 0.0): Pair<Double, Double> = at(b, share).let { t -> near(t, 0.06)?.let { it.at to it.strength } ?: (t to 0.25) }
        if (n % 4 == 0 && n > 0 && abs(spot) > 24 && spot * face > 0) face = -face
        if (bar.level == 0) {
            val hits = listOf(hit(0), hit(2))
            if (n % 2 == 0 && ok(at(0))) put(at(1, 0.6), say.still[(n shr 1) % say.still.size])
            for ((t, v) in hits) if (ok(t)) mark(t, Mark.Kind.Calm, v * 0.8, if (n % 2 == 1) Body.RIGHT_HAND else Body.HIP)
            return
        }
        when (style) {
            PerformerStyle.Fight -> fight(bar, say, dice, part, until, ::ok, ::hit)
            PerformerStyle.Dance -> dance(bar, say, part, ::ok) { hit(it) }
            PerformerStyle.Rock -> rock(bar, part, ::ok) { hit(it) }
            PerformerStyle.Lyric -> lyric(bar, say, part, ::ok) { at(it) }
        }
    }

    private fun fight(bar: Bar, say: Phrases, dice: Dice, part: Char, until: Double, ok: (Double) -> Boolean, hit: (Int, Double) -> Pair<Double, Double>) {
        val hard = bar.level > 1
        val n = bar.number
        val places = bar.part.accents[bar.level]
        val blows = places.places.map { (k, _) -> hit(k / places.split, (k % places.split) / places.split.toDouble()) }.filter { ok(it.first) }
        if (blows.isEmpty()) return
        val combo = say.combo[if (part == 'A') 0 else if (part == 'B') 1 else 2]
        // cada grupo de golpes é de um rival; os rivais se revezam: um de cada lado
        val groups = blows.chunked(if (hard) 2 else if (part == 'F') (blows.size + 1) / 2 else blows.size).map { it.toMutableList() }.toMutableList()
        if (groups.size > 1 && groups.last().size == 1 && !hard) {
            val alone = groups.removeAt(groups.size - 1)
            groups.last() += alone
        }
        var z = 0
        groups.forEachIndexed { gi, group ->
            say.flank = -say.flank
            val side = say.flank
            val taken = ArrayList<Rival.Blow>()
            group.forEachIndexed { k, (t, v) ->
                val room = t - last
                val ending = k == group.size - 1
                var m = if (ending && (hard || gi == groups.size - 1)) say.finish[(n * 2 + gi + (dice.next() * 2).toInt()) % say.finish.size] else combo[z++ % combo.size]
                if (face != side) {
                    if (t - say.beat > 0.4) {
                        face = side
                        while (keys.size > 1 && keys.last().name.startsWith("guard") && last > t - 0.42) {
                            keys.removeAt(keys.size - 1)
                            last = keys.last().at
                        }
                    } else {
                        m = BEHIND[say.rear++ % 3]
                    }
                } else if (m == say.before) {
                    val from = if (ending) say.finish else combo
                    m = from[(from.indexOf(m) + 1) % from.size]
                    if (m == say.before) m = if (m == "cross") "hook" else "cross"
                }
                say.beat = t
                val spin = m == "spin" && room > 0.42
                if (m == "spin") m = "round"
                say.before = m
                if (ending && (m == "slip" || m == "slip2")) m = "cross"
                val next = group.getOrNull(k + 1)?.first ?: groups.getOrNull(gi + 1)?.firstOrNull()?.first ?: until
                if (m == "slip" || m == "slip2") {
                    taken += Rival.Blow(t, 0.0, Body.HIP, dodge = true)
                    put(t, if (dice.next() < 0.5) "duck" else m, step = -6.0)
                    return@forEachIndexed
                }
                val away = face != side
                val joint = STRIKES.getValue(m)
                if (room > 0.14) put(t - min(0.18, room * 0.5), if (m == "axe") "frontW" else m + "W", sway = if (away) 0.0 else -5.0, go = if (k == 0) side * (if (hard) 20 else 14) - spot * 0.35 else 0.0)
                if (spin) turn += 360.0 * face
                val w = if (ending) (if (hard) 0.72 + 0.28 * v else 0.56 + 0.2 * v) else 0.3 + 0.25 * v
                put(t, m, Key.Move.Hit, step = if (away) 0.0 else if (hard) 7.0 else 4.0)
                mark(t, Mark.Kind.Fight, w, joint)
                taken += Rival.Blow(t, w, joint)
                put(t + min(0.08, (next - t) * 0.3), m, sway = if (away) 0.0 else 3.0, lean = 2.0)
                if (next - t > 0.32) put(t + min(0.26, (next - t) * 0.6), if (k % 2 == 1) "guard" else "guard2", step = -4.0)
            }
            if (taken.lastOrNull()?.dodge == true) taken.removeAt(taken.size - 1)
            if (taken.isNotEmpty()) rivals += Rival(side, taken)
        }
    }

    private fun dance(bar: Bar, say: Phrases, part: Char, ok: (Double) -> Boolean, hit: (Int) -> Pair<Double, Double>) {
        val hard = bar.level > 1
        val way = if (bar.number % 2 == 1) -1 else 1
        face = way
        val steps = if (part == 'B') (if (hard) say.big[1] else say.step[1]) else if (hard) say.big[0] else say.step[0]
        val half = if (beat < 0.36) 2 else 1
        for (b in 0 until 4 step half) {
            val (t, v) = hit(b)
            if (!ok(t)) continue
            var m = steps[(b / half) % steps.size]
            if (part == 'F' && b >= 2) {
                if (b == 2) {
                    turn += 360.0 * face
                    m = "passe"
                } else {
                    m = if (hard) "lunge" else "reach"
                }
            }
            put(t, m, go = if (part == 'F') -spot * 0.5 else way * (if (hard) 46 else 36) * ((b + half) / 2.0 - 1) - spot)
            if (beat > 0.5) put(t + beat * 0.24, m, lean = 3.0, sway = 3.0)
            mark(t, Mark.Kind.Dance, 0.25 + v * 0.5 + if (hard) 0.2 else 0.0, if (b % 2 == 1) Body.RIGHT_HAND else Body.LEFT_HAND)
        }
    }

    private fun rock(bar: Bar, part: Char, ok: (Double) -> Boolean, hit: (Int) -> Pair<Double, Double>) {
        val hard = bar.level > 1
        val n = bar.number
        val mode = when (part) {
            'F' -> "fist"
            'B' -> if (hard) "mill" else "guitar"
            else -> if (hard) "bang" else "guitar"
        }
        for (b in 0..3) {
            val (t, v) = hit(b)
            if (!ok(t)) continue
            val up = t - min(0.2, (t - last) * 0.5)
            if (part == 'F' && b == 3 && hard && t - last > 0.3) {
                put(t - min(0.42, (t - last) * 0.8), "crouch")
                put(t - 0.17, "jump")
                put(t, "land", Key.Move.Drop)
                mark(t, Mark.Kind.Rock, 1.0, Body.HIP, slam = true)
                continue
            }
            if (part == 'F' && b == 2 && hard) {
                mark(t, Mark.Kind.Rock, 0.3 + v * 0.4, Body.HEAD)
                put(t, "bang", Key.Move.Drop)
                continue
            }
            val (high, down) = when (mode) {
                "bang" -> "bangU" to "bang"
                "fist" -> "fistD" to "fist"
                "mill" -> if (b % 2 == 1) "guitar" to "guitarD" else "millW" to "mill"
                else -> "guitar" to "guitarD"
            }
            put(up, high, go = if (part == 'B') (if (n % 8 < 4) 9.0 else -9.0) else -spot * 0.12)
            put(t, down, if (mode == "fist") Key.Move.Flow else Key.Move.Drop)
            mark(t, Mark.Kind.Rock, (if (hard) 0.4 else 0.2) + v * 0.45, if (mode == "bang") Body.HEAD else Body.RIGHT_HAND)
        }
    }

    private fun lyric(bar: Bar, say: Phrases, part: Char, ok: (Double) -> Boolean, at: (Int) -> Double) {
        val hard = bar.level > 1
        val n = bar.number
        val poses = if (hard) say.soaring else say.lyric
        val step = if (beat < 0.5) 4 else 2
        for (b in 0 until 4 step step) {
            val t = at(b)
            val e = t + beat * step * 0.72
            if (!ok(t) || e <= last) continue
            if (part == 'F' && hard && b == 4 - step) turn += 360.0 * face
            val m = poses[((n % 4) * (4 / step) + b / step) % poses.size]
            put(e, m, go = ((if (n % 2 == 1) 1 else -1) * (if (hard) 30 else 18) * (if (b > 0 || step == 4) 1.0 else 0.4) - spot) * 0.7, grow = if (hard) 1.04 else 0.96)
            mark(e, Mark.Kind.Lyric, if (hard) 0.9 else 0.5, if (b > 0) Body.RIGHT_HAND else Body.LEFT_HAND)
        }
    }

    /** O ápice: encolhe, explode no ar, cai com peso e comemora. Cada jeito tem o seu. */
    private fun summit(p: Peak) {
        val soft = style == PerformerStyle.Lyric
        val before = if (soft) max(1.1, beat * 2) else min(1.05, max(0.62, beat * 2))
        val fall = max(0.46, floor(0.62 / beat + 0.5) * beat)
        val long = if (soft) max(3.4, beat * 8) else fall + max(0.95, beat * 2)
        val a = p.at - before
        val b = p.at + long
        p.end = b
        var from = keys.indexOfFirst { it.at > a }
        if (from < 1) from = keys.size
        val to = keys.indexOfFirst { it.at > b }.let { if (it < 0) keys.size else it }
        val start = keys[from - 1]
        val y0 = start.pose[Poses.YAW]
        val x0 = start.pose[Poses.X]
        val right = cos(y0 * DEG) >= 0
        val way = if (right) 1 else -1
        val put = ArrayList<Key>()
        fun add(at: Double, name: String, move: Key.Move = Key.Move.Flow, dx: Double = 0.0, air: Double? = null, grow: Double? = null, spin: Double = 0.0) {
            val v = Poses[name].copyOf()
            val q = if (right) v[Poses.YAW] else 180 - v[Poses.YAW]
            v[Poses.YAW] = q + 360 * floor((y0 - q) / 360 + 0.5) + spin
            v[Poses.X] = (x0 * 0.5 + way * dx).limit(-52.0, 52.0)
            if (air != null) v[Poses.AIR] = air
            if (grow != null) v[Poses.SCALE] = grow
            put += Key(at, v, move, name, peak = true)
        }
        val high = ((p.strength - 0.5) * 1.6 + 0.24).limit(0.4, 1.04)
        val spin = way * 360.0
        marks.removeAll { it.at > a && it.at < b && !it.quiet }
        for (r in rivals) r.blows = r.blows.filter { it.at < a || it.at > b }
        rivals.removeAll { it.blows.isEmpty() }
        val kind = when (style) {
            PerformerStyle.Fight -> Mark.Kind.Fight
            PerformerStyle.Dance -> Mark.Kind.Dance
            PerformerStyle.Rock -> Mark.Kind.Rock
            PerformerStyle.Lyric -> Mark.Kind.Lyric
        }
        if (soft) {
            add(p.at - before * 0.35, "low")
            add(p.at - 0.06, "low")
            add(p.at + 0.75, "soar", air = 20 * high, grow = 1.1)
            add(p.at + long * 0.55, "soar", air = 28 * high, grow = 1.13, spin = spin)
            add(p.at + long * 0.85, "open", air = 10.0, spin = spin)
            marks += Mark(p.at, kind, 1.0, Body.HIP, boom = p.strength)
        } else {
            val dance = style == PerformerStyle.Dance
            val jump = if (dance) "leap" else if (style == PerformerStyle.Rock) "shred" else "flyK"
            val squat = if (dance) "curl" else if (style == PerformerStyle.Rock) "crouch" else "coil"
            val land = if (style == PerformerStyle.Fight) "slam" else "land"
            val win = if (dance) "vee" else if (style == PerformerStyle.Rock) "fist" else "roar"
            val air = Poses[jump][Poses.AIR] * high
            val turned = if (dance) spin else 0.0
            add(p.at - before * 0.42, squat, dx = -10.0)
            add(p.at - 0.05, squat, dx = -12.0)
            add(p.at + 0.17, jump, air = air * 0.9, dx = 8.0)
            add(p.at + fall * 0.55, jump, air = air, dx = 20.0)
            add(p.at + fall, land, Key.Move.Drop, dx = 26.0)
            add(p.at + fall + 0.13, land, dx = 27.0)
            add(p.at + fall + 0.48, win, dx = 20.0, grow = 1.05, spin = turned)
            add(b - 0.04, if (dance) "arch" else win, dx = 16.0, spin = turned)
            marks += Mark(p.at, kind, 1.0, Body.HIP, boom = p.strength)
            marks += Mark(p.at + fall, kind, 0.95 * p.strength, if (style == PerformerStyle.Fight) Body.RIGHT_HAND else Body.HIP, slam = true)
        }
        if (to < keys.size) {
            val w = floor((put.last().pose[Poses.YAW] - keys[to].pose[Poses.YAW]) / 360 + 0.5) * 360
            if (w != 0.0) for (k in to until keys.size) keys[k].pose[Poses.YAW] += w
        }
        val tail = keys.subList(to, keys.size).toList()
        while (keys.size > from) keys.removeAt(keys.size - 1)
        keys += put
        keys += tail
        if (style == PerformerStyle.Fight) for (s in intArrayOf(-1, 1)) rivals += Rival(s, listOf(Rival.Blow(p.at + 0.03, 0.7 + 0.3 * p.strength, Body.HIP, far = 50.0)))
    }

    private fun keep(): List<Mark> {
        fun worth(m: Mark) = if (m.boom > 0) 9.0 else m.strength + if (m.slam) 0.4 else 0.0
        val out = ArrayList<Mark>()
        val room = seconds / 92
        var t = 0.0
        while (t < seconds) {
            out += marks.filter { it.at >= t && it.at < t + room * 4 }.sortedByDescending(::worth).take(4).sortedBy { it.at }
            t += room * 4
        }
        var line = 0
        for (m in out) if (m.kind == Mark.Kind.Verse) m.line = line++
        return out
    }

    companion object {
        private val COMBOS = listOf(listOf("jab", "cross"), listOf("jab", "jab", "cross"), listOf("jab", "cross", "hook"), listOf("slip", "cross"), listOf("jab", "slip2", "cross"), listOf("jab", "hook"))
        private val STEPS = listOf(listOf("sway", "sway2"), listOf("glide", "glide2"), listOf("sway", "reach", "sway2", "reach"), listOf("glide", "lunge"))
        private val BIG_STEPS = listOf(listOf("lunge", "reach"), listOf("ara", "sway"), listOf("arch", "lunge"), listOf("reach", "curl"), listOf("sway", "arch", "sway2", "lunge"))
        private val BEHIND = listOf("back", "elbow", "fistB")

        /** O que bate em cada golpe. */
        private val STRIKES = mapOf(
            "jab" to Body.LEFT_HAND, "cross" to Body.RIGHT_HAND, "hook" to Body.RIGHT_HAND, "upper" to Body.RIGHT_HAND, "over" to Body.RIGHT_HAND,
            "front" to Body.RIGHT_TOE, "round" to Body.RIGHT_TOE, "axe" to Body.RIGHT_TOE, "back" to Body.RIGHT_TOE, "elbow" to Body.RIGHT_ELBOW,
            "fistB" to Body.RIGHT_HAND, "knee" to Body.RIGHT_KNEE, "sweep" to Body.RIGHT_TOE,
        )
    }
}

/** Um sorteio que é sempre o mesmo para a mesma semente. */
internal class Dice(private var s: Int) {
    fun next(): Double {
        s = (s xor (s ushr 15)) * (1 or s)
        s = (s + (s xor (s ushr 7)) * (61 or s)) xor s
        return ((s xor (s ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0
    }
}

/** O primeiro lugar de uma lista em ordem que não é menor que [t]. */
internal fun DoubleArray.lower(t: Double): Int {
    var l = 0
    var h = size
    while (l < h) {
        val m = (l + h) ushr 1
        if (this[m] < t) l = m + 1 else h = m
    }
    return l
}

internal inline fun <T> List<T>.lower(t: Double, of: (T) -> Double): Int {
    var l = 0
    var h = size
    while (l < h) {
        val m = (l + h) ushr 1
        if (of(this[m]) < t) l = m + 1 else h = m
    }
    return l
}
