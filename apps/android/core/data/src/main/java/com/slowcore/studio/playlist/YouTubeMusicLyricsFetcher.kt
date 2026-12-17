package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Etapa 15.2: letra do YouTube Music pela mesma API pública que o site usa (InnerTube),
 * sem login. Primeiro pede a "próxima" (`next`) do vídeo, que traz o nome limpo da música,
 * o artista e o código da aba Letra; depois abre essa aba (`browse`).
 *
 * Medido em 2026-12 (Etapa 15.1): acha a letra de cerca de metade das músicas brasileiras de
 * uma amostra variada, mas só o texto, sem o tempo de cada linha.
 */
object YouTubeMusicLyricsFetcher {

    private const val BASE_URL = "https://music.youtube.com/youtubei/v1"
    private const val CLIENT_NAME = "WEB_REMIX"
    private const val CLIENT_VERSION = "1.20251201.01.00"
    private const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 10_000
    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    data class NextInfo(
        val lyricsBrowseId: String?,
        val title: String,
        val artist: String,
    )

    data class Lyrics(val text: String, val sourceNote: String)

    data class Result(val info: NextInfo, val lyrics: Lyrics?)

    /** Busca nome limpo, artista e letra (se houver). Nunca lança erro: devolve null. */
    fun fetch(videoId: String): Result? {
        if (!VIDEO_ID_REGEX.matches(videoId)) return null
        val nextJson = post("next", JSONObject().put("videoId", videoId).put("isAudioOnly", true))
            ?: return null
        val info = parseNext(nextJson, videoId)
        val browseId = info.lyricsBrowseId ?: return Result(info, null)
        val browseJson = post("browse", JSONObject().put("browseId", browseId))
        val lyrics = browseJson?.let(::parseLyricsBrowse)
        return Result(info, lyrics)
    }

    internal fun parseNext(json: JSONObject, videoId: String): NextInfo {
        var browseId: String? = null
        walk(json) { key, value ->
            if (browseId == null && key == "browseId" && value is String && value.startsWith("MPLYt")) {
                browseId = value
            }
        }
        var title = ""
        var artist = ""
        walk(json) { key, value ->
            if (title.isEmpty() && key == "playlistPanelVideoRenderer" && value is JSONObject &&
                value.optString("videoId") == videoId
            ) {
                title = firstRunText(value.optJSONObject("title"))
                artist = firstRunText(value.optJSONObject("longBylineText"))
            }
        }
        return NextInfo(browseId, title.trim().take(160), artist.trim().take(160))
    }

    internal fun parseLyricsBrowse(json: JSONObject): Lyrics? {
        var found: Lyrics? = null
        walk(json) { key, value ->
            if (found == null && key == "musicDescriptionShelfRenderer" && value is JSONObject) {
                val text = joinRuns(value.optJSONObject("description")).trim()
                if (text.isNotEmpty()) {
                    found = Lyrics(text, joinRuns(value.optJSONObject("footer")).trim().take(80))
                }
            }
        }
        return found
    }

    private fun firstRunText(obj: JSONObject?): String =
        obj?.optJSONArray("runs")?.optJSONObject(0)?.optString("text", "").orEmpty()

    private fun joinRuns(obj: JSONObject?): String {
        val runs = obj?.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
        }
    }

    /** Percorre o JSON inteiro chamando [visit] para cada chave (a estrutura muda com frequência). */
    private fun walk(node: Any?, visit: (String, Any?) -> Unit) {
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = node.opt(key)
                    visit(key, child)
                    walk(child, visit)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), visit)
        }
    }

    private fun post(endpoint: String, body: JSONObject): JSONObject? {
        body.put(
            "context",
            JSONObject().put(
                "client",
                JSONObject()
                    .put("clientName", CLIENT_NAME)
                    .put("clientVersion", CLIENT_VERSION)
                    .put("hl", "pt")
                    .put("gl", "BR"),
            ),
        )
        val conn = runCatching {
            URL("$BASE_URL/$endpoint?prettyPrint=false").openConnection() as HttpURLConnection
        }.getOrNull() ?: return null
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("User-Agent", WEB_USER_AGENT)
            conn.setRequestProperty("Origin", "https://music.youtube.com")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.use { LyricsOnlineFetcher.readBoundedUtf8(it, 4 * 1024 * 1024) }
            JSONObject(text)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
