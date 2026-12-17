package com.slowcore.studio.playlist

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Base64

/**
 * Etapa 15.5: letra com tempo do KuGou (grátis, sem login).
 *
 * A busca do KuGou só acha com "artista principal - título" limpos e filtra pela duração,
 * então tentamos poucas combinações e aceitamos só uma versão com duração parecida
 * (letra com tempo de outra versão ficaria fora de sincronia).
 */
object KuGouLyricsFetcher {

    private const val SEARCH_URL = "https://krcs.kugou.com/search"
    private const val DOWNLOAD_URL = "https://lyrics.kugou.com/download"
    private const val USER_AGENT = "SlowCoreStudio/1.0 (Android)"
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_DURATION_DIFF_MS = 8_000L
    private const val MAX_LRC_CHARS = 200_000

    private val BRACKETS = Regex("""\s*[(\[（【][^)\]）】]*[)\]）】]""")
    private val ARTIST_SEPARATORS = Regex("""\s*(?:,|&|/|\s+x\s+|\s+e\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""", RegexOption.IGNORE_CASE)
    private val LRC_LINE = Regex("""^\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?](.*)$""")
    private val LRC_TAG = Regex("""^\[[a-zA-Z]+:.*]$""")

    data class Candidate(
        val id: String,
        val accessKey: String,
        val song: String,
        val singer: String,
        val durationMs: Long,
    )

    /** Devolve a letra em LRC (uma linha por verso) ou null. Nunca lança erro. */
    fun fetch(title: String, artist: String, durationSeconds: Int): String? {
        for (keyword in searchKeywords(title, artist)) {
            val json = getJson(SEARCH_URL, searchParams(keyword, durationSeconds)) ?: continue
            val best = pickCandidate(json, title, durationSeconds) ?: continue
            val download = getJson(
                DOWNLOAD_URL,
                listOf(
                    "ver" to "1",
                    "client" to "pc",
                    "id" to best.id,
                    "accesskey" to best.accessKey,
                    "fmt" to "lrc",
                    "charset" to "utf8",
                ),
            ) ?: continue
            val lrc = decodeLrc(download.optString("content")) ?: continue
            return cleanLrc(lrc).takeIf { it.isNotBlank() }
        }
        return null
    }

    /** Combinações de busca, da mais completa à mais curta, sem repetir. */
    internal fun searchKeywords(title: String, artist: String): List<String> {
        val cleanTitle = stripBrackets(title)
        val fullArtist = artist.trim()
        val mainArtist = fullArtist.split(ARTIST_SEPARATORS).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (cleanTitle.isBlank() || mainArtist.isBlank()) return emptyList()
        return listOf("$mainArtist - $cleanTitle", "$fullArtist - $cleanTitle").distinct()
    }

    private fun searchParams(keyword: String, durationSeconds: Int) = listOf(
        "ver" to "1",
        "man" to "yes",
        "client" to "mobi",
        "keyword" to keyword,
        "hash" to "",
        "album_audio_id" to "",
        "duration" to (durationSeconds.coerceAtLeast(0) * 1000L).toString(),
    )

    /** Escolhe o candidato com o mesmo título e a duração mais próxima. */
    internal fun pickCandidate(json: JSONObject, title: String, durationSeconds: Int): Candidate? {
        val arr = json.optJSONArray("candidates") ?: return null
        val wantedTitle = comparable(stripBrackets(title))
        val wantedMs = durationSeconds * 1000L
        val matches = (0 until arr.length()).mapNotNull { i ->
            val item = arr.optJSONObject(i) ?: return@mapNotNull null
            // "ugc" = enviada por usuário, às vezes com a letra de outra música.
            if (item.optString("product_from") == "ugc") return@mapNotNull null
            val candidate = Candidate(
                id = item.optString("id"),
                accessKey = item.optString("accesskey"),
                song = item.optString("song"),
                singer = item.optString("singer"),
                durationMs = item.optLong("duration"),
            )
            if (candidate.id.isBlank() || candidate.accessKey.isBlank()) return@mapNotNull null
            val song = comparable(stripBrackets(candidate.song))
            if (song.isBlank() || !(song.contains(wantedTitle) || wantedTitle.contains(song))) return@mapNotNull null
            if (wantedMs > 0 && kotlin.math.abs(candidate.durationMs - wantedMs) > MAX_DURATION_DIFF_MS) {
                return@mapNotNull null
            }
            candidate
        }
        return matches.minByOrNull { if (wantedMs > 0) kotlin.math.abs(it.durationMs - wantedMs) else 0L }
    }

    internal fun decodeLrc(base64: String): String? {
        if (base64.isBlank()) return null
        return runCatching { String(Base64.getDecoder().decode(base64.trim()), Charsets.UTF_8) }
            .getOrNull()
            ?.take(MAX_LRC_CHARS)
            ?.removePrefix("\uFEFF")
    }

    /**
     * Tira as etiquetas ([ti:], [ar:]...), a linha de título no começo e os créditos
     * ("Letra por: ...", "Composed by：...") que o KuGou põe antes da letra.
     */
    internal fun cleanLrc(lrc: String): String {
        val lines = lrc.lines().map { it.trim() }.filter { it.isNotEmpty() && !LRC_TAG.matches(it) }
        val timed = lines.mapNotNull { line -> LRC_LINE.matchEntire(line)?.let { line to it.groupValues[4].trim() } }
        if (timed.isEmpty()) return ""
        var start = 0
        if (timed.first().second.contains(" - ")) start = 1
        // Créditos vêm juntos logo no começo; uma linha cantada com ":" mais adiante fica.
        while (start < minOf(timed.size, 12) && isCreditLine(timed[start].second)) start++
        return timed.drop(start).joinToString("\n") { it.first }
    }

    private fun isCreditLine(text: String): Boolean {
        val colon = text.indexOfFirst { it == ':' || it == '：' }
        return colon in 1..30
    }

    /** Letra censurada (palavrões trocados por `*`): fica abaixo da letra exata. */
    fun looksCensored(lrc: String): Boolean = Regex("""\p{L}\*|\*\*""").containsMatchIn(lrc)

    private fun stripBrackets(text: String): String =
        text.replace(BRACKETS, " ").replace(Regex("""\s+"""), " ").trim()

    private fun comparable(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .lowercase()
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()

    private fun getJson(base: String, params: List<Pair<String, String>>): JSONObject? {
        val query = params.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val conn = runCatching { URL("$base?$query").openConnection() as HttpURLConnection }.getOrNull()
            ?: return null
        return try {
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode !in 200..299) return null
            JSONObject(conn.inputStream.use { LyricsOnlineFetcher.readBoundedUtf8(it, 2 * 1024 * 1024) })
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
