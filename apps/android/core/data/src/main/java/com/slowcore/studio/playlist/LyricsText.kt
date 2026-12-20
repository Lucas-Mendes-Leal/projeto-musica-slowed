package com.slowcore.studio.playlist

import org.json.JSONObject

/**
 * Fase 18 (N5.4a): as regras da letra que só existiam na tela antiga (`lyrics.ts`): ler os tempos do LRC, achar a
 * linha que está tocando e o registro guardado pelo [LyricsStore]. `LyricsTextTest` confere com casos gerados pelo
 * código antigo.
 */
object LyricsText {
    data class Line(val timeSeconds: Double, val text: String)

    /** [synced]: as linhas têm tempo; senão, só [plainText]. */
    data class Parsed(val synced: Boolean, val lines: List<Line>, val plainText: String, val offsetTagSeconds: Double) {
        companion object {
            val EMPTY = Parsed(false, emptyList(), "", 0.0)
        }
    }

    // o `\s` e o `\d` daqui mudam entre o PC e o Android; estes são os do JavaScript
    internal const val WS = "\t\n\u000B\u000C\r \u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF"
    internal val SPACES = Regex("[$WS]+")
    private val TIMESTAMP = Regex("""\[([0-9]{1,3}):([0-9]{1,2})(?:[.,]([0-9]{1,3}))?]""")
    private val OFFSET_TAG = Regex("""\[offset:[$WS]*([+-]?[0-9]+)[$WS]*]""", RegexOption.IGNORE_CASE)
    private val WORD_TIME = Regex("""<[0-9]{1,3}:[0-9]{1,2}(?:[.,][0-9]{1,3})?>""")
    private val METADATA = Regex("""\[[a-z]{1,8}:.*]""", RegexOption.IGNORE_CASE)
    private val SUBTITLE_LINE = Regex("""\[([0-9]{1,3}):([0-9]{2})(?:[.:]([0-9]{1,3}))?](.*)""")
    private val ZERO_WIDTH = Regex("[\u200B-\u200D\u2060\uFEFF]")
    private val NOT_LETTER_OR_NUMBER = Regex("""[^\p{L}\p{N}]""")

    /** Linhas iguais com até isso de distância são quadros de karaokê, não um refrão. */
    private const val SUBTITLE_REPEAT_GAP_SECONDS = 1.5

    private fun isSpace(c: Char) = c in "\t\n\u000B\u000C\r \u00A0\u1680\u2028\u2029\u202F\u205F\u3000\uFEFF" || c in '\u2000'..'\u200A'

    internal fun trim(text: String) = text.trim(::isSpace)

    internal fun singleSpaces(text: String) = text.replace(SPACES, " ")

    private fun linesOf(text: String) = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')

    private fun seconds(minutes: String, seconds: String, fraction: String): Double? {
        val secs = seconds.toInt()
        if (secs >= 60) return null
        val part = when (fraction.length) {
            0 -> 0.0
            1 -> fraction.toInt() / 10.0
            2 -> fraction.toInt() / 100.0
            else -> fraction.toInt() / 1000.0
        }
        return minutes.toInt() * 60 + secs + part
    }

    /** `parseLrc`: serve também para letra sem tempo. */
    fun parse(raw: String?): Parsed {
        if (raw == null || trim(raw).isEmpty()) return Parsed.EMPTY
        val timed = mutableListOf<Line>()
        val plain = mutableListOf<String>()
        var offsetTag = 0.0
        for (line in linesOf(raw)) {
            val clean = trim(line)
            if (clean.isEmpty()) continue
            val offset = OFFSET_TAG.matchEntire(clean)
            if (offset != null) {
                offsetTag = offset.groupValues[1].toDouble() / 1000
                continue
            }
            val times = TIMESTAMP.findAll(clean).mapNotNull { m -> seconds(m.groupValues[1], m.groupValues[2], m.groupValues[3]) }.toList()
            if (times.isNotEmpty()) {
                val text = trim(singleSpaces(clean.replace(TIMESTAMP, "").replace(WORD_TIME, "")))
                times.mapTo(timed) { Line(it, text) }
                if (text.isNotEmpty()) plain += text
                continue
            }
            if (METADATA.matches(clean)) continue
            plain += clean
        }
        if (timed.isEmpty()) return Parsed(false, emptyList(), plain.joinToString("\n"), 0.0)
        timed.sortBy { it.timeSeconds }
        return Parsed(true, timed, timed.filter { it.text.isNotEmpty() }.joinToString("\n") { it.text }, offsetTag)
    }

    /** `findActiveLyricsLineIndex`: -1 antes da primeira linha. */
    fun activeLine(lines: List<Line>, lyricsSeconds: Double): Int {
        if (!lyricsSeconds.isFinite()) return -1
        val next = lines.indexOfFirst { it.timeSeconds > lyricsSeconds + 0.05 }
        return if (next < 0) lines.lastIndex else next - 1
    }

    /** `collapseRepeatedSubtitleLrc`: conserta legendas guardadas por versões antigas, com a mesma frase várias vezes. */
    internal fun collapseRepeatedSubtitles(lrc: String): String {
        class Entry(val tag: String, var text: String, val key: String, var lastSeconds: Double)
        val out = mutableListOf<Entry>()
        val others = mutableListOf<String>()
        var changed = false
        for (line in linesOf(lrc)) {
            val clean = trim(line)
            val match = SUBTITLE_LINE.matchEntire(clean)
            val at = match?.let { seconds(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
            if (match == null || at == null) {
                if (clean.isNotEmpty()) others += line
                continue
            }
            val text = trim(singleSpaces(match.groupValues[4].replace(ZERO_WIDTH, "")))
            val key = text.lowercase().replace(NOT_LETTER_OR_NUMBER, "").ifEmpty { text.replace(SPACES, "") }
            val last = out.lastOrNull()
            if (last != null && key.isNotEmpty() && last.key == key && at - last.lastSeconds <= SUBTITLE_REPEAT_GAP_SECONDS) {
                changed = true
                last.lastSeconds = at
                if (text.split(' ').size < last.text.split(' ').size) last.text = text
                continue
            }
            if (text != match.groupValues[4]) changed = true
            out += Entry(clean.substring(0, clean.indexOf(']') + 1), text, key, at)
        }
        return if (changed) (others + out.map { it.tag + it.text }).joinToString("\n") else lrc
    }
}

/** A letra guardada de uma música (`StoredLyricsRecord`), no formato do app antigo e do backup. */
data class StoredLyrics(
    val trackKey: String,
    val title: String,
    val artist: String,
    /** A duração da versão para a qual a letra foi feita; 0 = não se sabe. */
    val durationSeconds: Int,
    val syncedLyrics: String?,
    val plainLyrics: String?,
    val source: String,
    /** Positivo: a letra aparece mais cedo. */
    val offsetSeconds: Double = 0.0,
    /** O áudio já é uma versão lenta ou rápida: os tempos da letra esticam junto. */
    val useDurationRatio: Boolean = false,
    val savedAtMs: Long,
) {
    val parsed: LyricsText.Parsed get() = LyricsText.parse(syncedLyrics ?: plainLyrics)

    fun shifted(deltaSeconds: Double) = copy(offsetSeconds = cleanOffset(offsetSeconds + deltaSeconds))

    fun toJson(): String = JSONObject().apply {
        put("version", LyricsStore.SCHEMA_VERSION)
        put("trackKey", trackKey)
        put("title", title)
        put("artist", artist)
        put("durationSeconds", durationSeconds)
        put("syncedLyrics", syncedLyrics ?: JSONObject.NULL)
        put("plainLyrics", plainLyrics ?: JSONObject.NULL)
        put("source", source)
        put("offsetSeconds", offsetSeconds)
        put("useDurationRatio", useDurationRatio)
        put("savedAtMs", savedAtMs)
    }.toString()

    companion object {
        const val OFFSET_STEP_SECONDS = 0.5
        private const val MAX_OFFSET_SECONDS = 60.0

        private fun cleanOffset(seconds: Double) = Math.round(seconds.coerceIn(-MAX_OFFSET_SECONDS, MAX_OFFSET_SECONDS) * 10) / 10.0

        /** `parseStoredLyricsJson`; null = sem letra ou registro estragado. */
        fun fromJson(raw: String?): StoredLyrics? {
            val o = runCatching { JSONObject(raw.orEmpty()) }.getOrNull() ?: return null
            if (number(o, "version") != LyricsStore.SCHEMA_VERSION.toDouble()) return null
            val source = o.opt("source") as? String ?: "cache"
            val synced = text(o, "syncedLyrics")?.let { if (source == "youtube-subtitles") LyricsText.collapseRepeatedSubtitles(it) else it }
            val plain = text(o, "plainLyrics")
            if (synced == null && plain == null) return null
            return StoredLyrics(
                trackKey = o.opt("trackKey") as? String ?: "",
                title = o.opt("title") as? String ?: "",
                artist = o.opt("artist") as? String ?: "",
                durationSeconds = number(o, "durationSeconds")?.takeIf { it > 0 }?.let { Math.round(it).toInt() } ?: 0,
                syncedLyrics = synced,
                plainLyrics = plain,
                source = source,
                offsetSeconds = cleanOffset(number(o, "offsetSeconds") ?: 0.0),
                useDurationRatio = o.opt("useDurationRatio") == true,
                savedAtMs = number(o, "savedAtMs")?.let { Math.floor(it).toLong() } ?: 0,
            )
        }

        private fun number(o: JSONObject, name: String) = (o.opt(name) as? Number)?.toDouble()?.takeIf { it.isFinite() }

        private fun text(o: JSONObject, name: String) = (o.opt(name) as? String)?.takeIf { LyricsText.trim(it).isNotEmpty() }
    }
}

/** Do tempo da música para o da letra e de volta (`mapLyricsTime`, `mapLyricsLineToTrackTime`). */
class LyricsTiming(
    offsetSeconds: Double = 0.0,
    offsetTagSeconds: Double = 0.0,
    private val trackDurationSeconds: Double = 0.0,
    lyricsDurationSeconds: Double = 0.0,
    useDurationRatio: Boolean = false,
) {
    constructor(record: StoredLyrics, parsed: LyricsText.Parsed, trackDurationSeconds: Double) : this(
        record.offsetSeconds, parsed.offsetTagSeconds, trackDurationSeconds, record.durationSeconds.toDouble(), record.useDurationRatio,
    )

    private val offset = offsetSeconds + offsetTagSeconds
    private val ratio =
        if (useDurationRatio && trackDurationSeconds > 1 && lyricsDurationSeconds > 1) (lyricsDurationSeconds / trackDurationSeconds).coerceIn(0.5, 2.0)
        else 1.0

    fun toLyrics(trackSeconds: Double): Double = (trackSeconds.coerceAtLeast(0.0) * ratio + offset).coerceAtLeast(0.0)

    fun toTrack(lineSeconds: Double): Double {
        val time = ((lineSeconds.coerceAtLeast(0.0) - offset) / ratio).coerceAtLeast(0.0)
        return if (trackDurationSeconds > 0) time.coerceAtMost(trackDurationSeconds) else time
    }

    /** Quanto falta, em segundos da música, para a próxima linha; `null` quando não há outra. */
    fun untilNextLine(lines: List<LyricsText.Line>, trackSeconds: Double): Double? {
        val next = lines.getOrNull(LyricsText.activeLine(lines, toLyrics(trackSeconds)) + 1) ?: return null
        return toTrack(next.timeSeconds) - trackSeconds
    }
}
