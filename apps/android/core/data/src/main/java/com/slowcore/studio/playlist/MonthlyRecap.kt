package com.slowcore.studio.playlist

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** Uma linha da retrospectiva: o nome (ou o dia) e quanto se ouviu. */
data class RecapItem(val name: String, val seconds: Long)

data class RecapEffect(val label: String, val seconds: Long, val percent: Int)

/**
 * N5.5b: o que foi ouvido num mês, com as contas do app antigo (`monthlyRecap.ts`). `MonthlyRecapTest` confere com casos
 * gerados pelo código antigo.
 */
data class MonthlyRecap(
    val month: YearMonth,
    /** O dia em que o histórico começou, já escrito; null = ainda não começou. */
    val since: String?,
    val seconds: Long,
    val plays: Int,
    val tracks: Int,
    val artists: Int,
    val days: Int,
    val topTracks: List<RecapItem>,
    val topArtists: List<RecapItem>,
    val effect: RecapEffect?,
    val peakDay: RecapItem?,
) {
    val hasData: Boolean get() = days > 0
    val label: String get() = "${MONTHS[month.monthValue - 1]} de ${month.year}"

    /** Soma de uma música, artista, efeito ou dia. */
    private class Sum(var name: String) {
        var seconds = 0L
        var plays = 0

        fun add(bucket: ListeningBucket) {
            seconds += bucket.listenedSeconds
            plays += bucket.playCount
        }
    }

    companion object {
        private const val TOP = 5
        private const val NO_ARTIST = "Artista local"
        private val MONTHS = listOf(
            "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
            "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro",
        )
        private val ACCENTS = Regex("[\u0300-\u036F]")
        private val NOT_NAME = Regex("""[^\p{L}\p{N}]+""")

        /**
         * A ordem alfabética do `localeCompare` do app antigo, para os empates: sem acento e sem maiúscula primeiro, e o
         * espaço antes das letras. O `Collator` do Java põe "BandaAurora" antes de "Banda da", e o do Android não.
         */
        private val BY_NAME: Comparator<String> = compareBy<String> { plain(it) }
            .thenBy { Normalizer.normalize(it.lowercase(Locale.ROOT), Normalizer.Form.NFD) }
            .thenBy { name -> name.map { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }.joinToString("") }

        private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase(Locale.ROOT)

        /** Do mês mais novo para o mais antigo, sem buracos. Nunca vazia: pelo menos o mês de agora. */
        fun months(history: MonthlyHistorySnapshot, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<YearMonth> {
            val now = YearMonth.from(dayOf(nowMs, zone))
            val heard = history.buckets.map { YearMonth.parse(it.monthKey) }
            val first = if (history.startedAtMs > 0) YearMonth.from(dayOf(history.startedAtMs, zone)) else heard.minOrNull() ?: now
            val last = maxOf(first, now, heard.maxOrNull() ?: now)
            return generateSequence(last) { it.minusMonths(1) }.takeWhile { it >= first }.toList()
        }

        /** [library]: de onde sai o nome quando o histórico não tem. Música excluída continua contando. */
        fun of(
            history: MonthlyHistorySnapshot,
            month: YearMonth,
            library: List<PersonalPlaylistTrack> = emptyList(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): MonthlyRecap {
            val start = if (history.startedAtMs > 0) dayOf(history.startedAtMs, zone).toString() else null
            val byId = library.associateBy { it.id }
            val names = HashMap<Pair<String, String>, LyricsSearch.Name>() // limpar um nome é caro, e eles se repetem todo dia
            val tracks = LinkedHashMap<String, Sum>()
            val artists = LinkedHashMap<String, Sum>()
            val effects = LinkedHashMap<String, Sum>()
            val days = LinkedHashMap<String, Sum>()
            for (bucket in history.buckets) {
                if (bucket.monthKey != month.toString() || (start != null && bucket.dateKey < start)) continue
                if (bucket.listenedSeconds <= 0 && bucket.playCount <= 0) continue
                val stored = byId[bucket.trackId]
                val rawTitle = LyricsText.trim(bucket.trackTitle).ifEmpty { LyricsText.trim(stored?.title.orEmpty()) }
                val rawArtist = LyricsText.trim(bucket.trackAuthor).ifEmpty { LyricsText.trim(stored?.author.orEmpty()) }
                val clean = names.getOrPut(rawTitle to rawArtist) {
                    val name = LyricsSearch.cleanTitle(rawTitle)
                    LyricsSearch.Name(name.title.ifEmpty { rawTitle }, name.artist ?: LyricsSearch.cleanArtist(rawArtist).ifEmpty { NO_ARTIST })
                }
                val title = clean.title.ifEmpty { bucket.trackId }
                val artist = clean.artist ?: NO_ARTIST

                tracks.getOrPut(bucket.trackId) { Sum(title) }.apply {
                    if (name == bucket.trackId) name = title
                    add(bucket)
                }
                val key = fold(artist).ifEmpty { fold(NO_ARTIST) }
                artists.getOrPut(key) { Sum(artist) }.apply {
                    if (artist.length > name.length) name = artist
                    add(bucket)
                }
                effects.getOrPut(bucket.effectId) { Sum(bucket.effectLabel) }.apply {
                    name = bucket.effectLabel
                    add(bucket)
                }
                days.getOrPut(bucket.dateKey) { Sum(bucket.dateKey) }.add(bucket)
            }
            val total = days.values.sumOf { it.seconds }
            val mostHeard = compareByDescending<Sum> { it.seconds }.thenByDescending { it.plays }
            val ranked = mostHeard.thenComparator { a, b -> BY_NAME.compare(a.name, b.name) }
            return MonthlyRecap(
                month = month,
                since = start?.let(::dateText),
                seconds = total,
                plays = days.values.sumOf { it.plays },
                tracks = tracks.size,
                artists = artists.size,
                days = days.size,
                topTracks = tracks.values.sortedWith(ranked).take(TOP).map { RecapItem(it.name, it.seconds) },
                topArtists = artists.values.sortedWith(ranked).take(TOP).map { RecapItem(it.name, it.seconds) },
                effect = effects.values.minWithOrNull(ranked)?.let {
                    RecapEffect(it.name, it.seconds, if (total > 0) (it.seconds * 100.0 / total).roundToInt() else 0)
                },
                peakDay = days.values.minWithOrNull(mostHeard.thenByDescending { it.name })?.let { RecapItem(dateText(it.name), it.seconds) },
            )
        }

        /** "45 s", "12 min", "2 h", "2 h 10 min". */
        fun duration(seconds: Long): String {
            if (seconds < 60) return "${seconds.coerceAtLeast(0)} s"
            val hours = seconds / 3600
            val minutes = seconds / 60 % 60
            return listOfNotNull("$hours h".takeIf { hours > 0 }, "$minutes min".takeIf { minutes > 0 }).joinToString(" ")
        }

        private fun dayOf(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

        /** "2026-12-03" vira "03/12/2026". */
        private fun dateText(day: String) = day.split('-').reversed().joinToString("/")

        private fun fold(text: String) =
            Normalizer.normalize(text, Normalizer.Form.NFKD).replace(ACCENTS, "").lowercase(Locale.ROOT).replace(NOT_NAME, " ").trim()
    }
}
