package com.slowcore.studio.playlist

import java.io.File

/**
 * Etapa 14.5 (Camada 2): converte legendas WebVTT ou SRT baixadas junto pelo `yt-dlp`
 * em linhas LRC sincronizadas (`[mm:ss.xx]texto`).
 */
object YouTubeSubtitleParser {

    private val TIMESTAMP_LINE_REGEX = Regex(
        """^\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3}).*$""",
    )
    private val TAG_REGEX = Regex("""<[^>]+>|\{\\[^}]+\}""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val ZERO_WIDTH_REGEX = Regex("[\u200B-\u200D\u2060\uFEFF]")
    /** O comentário das legendas; uma frase que começa com "Notei" não é um. */
    private val NOTE_REGEX = Regex("^NOTE(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE)
    private val SRT_INDEX_REGEX = Regex("""^\d+$""")

    /** Pedaços de legenda separados por até isso contam como a mesma frase ainda na tela. */
    private const val CONTINUITY_GAP_MS = 400L

    fun pickBestSubtitleFile(dir: File): File? {
        val candidates = dir.listFiles()?.filter { file ->
            file.isFile && (file.extension.equals("vtt", ignoreCase = true) ||
                file.extension.equals("srt", ignoreCase = true)) && file.length() > 0L
        } ?: return null
        if (candidates.isEmpty()) return null

        val priority = listOf(".pt-br.", ".pt.", ".en.", ".es.")
        for (langToken in priority) {
            val match = candidates.firstOrNull { file ->
                file.name.lowercase().contains(langToken)
            }
            if (match != null) return match
        }
        return candidates.firstOrNull { it.extension.equals("vtt", ignoreCase = true) }
            ?: candidates.first()
    }

    /**
     * Converte a legenda em LRC sem repetir frases. Três formatos do YouTube geram cópias:
     * - legenda "rolante" (cada pedaço repete a linha anterior antes da nova);
     * - legenda "karaokê" (um pedaço por palavra acesa, todos com a mesma frase);
     * - pedaços de transição de poucos milissegundos com o mesmo texto.
     * Refrões que voltam mais tarde (com intervalo) continuam aparecendo de novo.
     */
    fun vttOrSrtToLrc(raw: String): String {
        if (raw.isBlank()) return ""
        val output = mutableListOf<String>()
        var previousKeys: List<String> = emptyList()
        val lastShownUntilMs = HashMap<String, Long>()

        for (cue in parseCues(raw)) {
            val keys = cue.lines.map(::comparisonKey)
            val overlap = rollingOverlap(previousKeys, keys)
            previousKeys = keys

            for (key in keys.take(overlap)) {
                extendShown(lastShownUntilMs, key, cue.endMs)
            }
            if (overlap > 0) {
                extendShown(lastShownUntilMs, keys.joinToString(""), cue.endMs)
            }

            val freshLines = cue.lines.drop(overlap)
            if (freshLines.isEmpty()) continue
            val text = freshLines.joinToString(" ").trim()
            val key = comparisonKey(text)

            // Mesma frase em pedaços colados no tempo = a mesma frase na tela (karaokê).
            val shownUntil = lastShownUntilMs[key]
            if (overlap == 0 && shownUntil != null && cue.startMs <= shownUntil + CONTINUITY_GAP_MS) {
                extendShown(lastShownUntilMs, key, cue.endMs)
                continue
            }

            output.add("${formatLrcTimestamp(cue.startMs)}$text")
            lastShownUntilMs[key] = cue.endMs
        }
        return output.joinToString("\n")
    }

    private data class Cue(val startMs: Long, val endMs: Long, val lines: List<String>)

    private fun parseCues(raw: String): List<Cue> {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').lines()
        val cues = mutableListOf<Cue>()
        var i = 0
        while (i < lines.size) {
            val match = TIMESTAMP_LINE_REGEX.matchEntire(lines[i].trim())
            if (match == null) {
                i += 1
                continue
            }
            val startMs = parseTimestampMs(
                hoursRaw = match.groupValues[1],
                minutesRaw = match.groupValues[2],
                secondsRaw = match.groupValues[3],
                millisRaw = match.groupValues[4],
            )
            val endMs = parseTimestampMs(
                hoursRaw = match.groupValues[5],
                minutesRaw = match.groupValues[6],
                secondsRaw = match.groupValues[7],
                millisRaw = match.groupValues[8],
            ).coerceAtLeast(startMs)
            i += 1

            // O texto termina numa linha vazia de verdade. Linhas só com espaço fazem parte
            // do pedaço (o YouTube usa isso nas legendas automáticas).
            val payload = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotEmpty() &&
                TIMESTAMP_LINE_REGEX.matchEntire(lines[i].trim()) == null
            ) {
                payload.add(lines[i])
                i += 1
            }
            // Número de bloco SRT colado no próximo tempo (separador com espaços).
            val stoppedAtTimestamp = i < lines.size && lines[i].isNotEmpty()
            if (stoppedAtTimestamp && payload.isNotEmpty() && SRT_INDEX_REGEX.matches(payload.last().trim())) {
                payload.removeAt(payload.lastIndex)
            }

            val textLines = payload.map(::cleanCueLine).filter { clean ->
                clean.isNotEmpty() && !NOTE_REGEX.containsMatchIn(clean)
            }
            if (textLines.isNotEmpty()) {
                cues.add(Cue(startMs, endMs, textLines))
            }
        }
        return cues
    }

    /** Quantas linhas do começo do pedaço atual repetem o fim do pedaço anterior. */
    private fun rollingOverlap(previous: List<String>, current: List<String>): Int {
        val max = minOf(previous.size, current.size)
        for (size in max downTo 1) {
            if (previous.subList(previous.size - size, previous.size) == current.subList(0, size)) {
                return size
            }
        }
        return 0
    }

    private fun extendShown(map: HashMap<String, Long>, key: String, endMs: Long) {
        val current = map[key]
        if (current == null || endMs > current) map[key] = endMs
    }

    /** Chave de comparação: só letras e números, sem maiúsculas, espaços ou pontuação. */
    internal fun comparisonKey(text: String): String {
        val key = buildString {
            for (ch in text.lowercase()) {
                if (ch.isLetterOrDigit()) append(ch)
            }
        }
        return key.ifEmpty { text.replace(MULTI_SPACE_REGEX, "") }
    }

    private fun parseTimestampMs(
        hoursRaw: String,
        minutesRaw: String,
        secondsRaw: String,
        millisRaw: String,
    ): Long {
        val hours = hoursRaw.toLongOrNull() ?: 0L
        val minutes = minutesRaw.toLongOrNull() ?: 0L
        val seconds = secondsRaw.toLongOrNull() ?: 0L
        val millis = when (millisRaw.length) {
            1 -> (millisRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (millisRaw.toLongOrNull() ?: 0L) * 10L
            else -> millisRaw.take(3).toLongOrNull() ?: 0L
        }
        return ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
    }

    private fun cleanCueLine(raw: String): String {
        // Tags somem sem virar espaço: o karaokê do YouTube corta palavras no meio com elas.
        val noTags = raw.replace(TAG_REGEX, "").replace(ZERO_WIDTH_REGEX, "")
        val decoded = noTags
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        return decoded.replace(MULTI_SPACE_REGEX, " ").trim()
    }

    internal fun formatLrcTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalMinutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1000L
        val centis = (safe % 1000L) / 10L
        return "[%02d:%02d.%02d]".format(totalMinutes, seconds, centis)
    }
}
