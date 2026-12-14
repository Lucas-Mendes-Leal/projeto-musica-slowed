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

    fun vttOrSrtToLrc(raw: String): String {
        if (raw.isBlank()) return ""
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').lines()
        val output = mutableListOf<String>()
        var lastText = ""
        var i = 0

        while (i < lines.size) {
            val line = lines[i].trim()
            val match = TIMESTAMP_LINE_REGEX.matchEntire(line)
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
            i += 1
            val textLines = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank()) {
                val clean = cleanCueLine(lines[i])
                if (clean.isNotEmpty() && !clean.startsWith("NOTE", ignoreCase = true)) {
                    textLines.add(clean)
                }
                i += 1
            }

            val joined = textLines.joinToString(" ").trim()
            if (joined.isNotEmpty() && joined != lastText) {
                output.add("${formatLrcTimestamp(startMs)}$joined")
                lastText = joined
            }
        }
        return output.joinToString("\n")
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
        val noTags = raw.replace(TAG_REGEX, " ")
        val decoded = noTags
            .replace("&amp;", "&")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        return decoded.replace(MULTI_SPACE_REGEX, " ").trim()
    }

    private fun formatLrcTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalMinutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1000L
        val centis = (safe % 1000L) / 10L
        return "[%02d:%02d.%02d]".format(totalMinutes, seconds, centis)
    }
}
