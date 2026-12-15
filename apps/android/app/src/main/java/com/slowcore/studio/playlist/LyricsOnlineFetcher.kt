package com.slowcore.studio.playlist

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

/**
 * Etapa 14.5 (Camada 3): cliente HTTP plugável para busca de letras (padrão: LRCLIB gratuito).
 * Envia apenas nome da música e artista, com limite de 1 pedido/segundo e identificação do app.
 */
object LyricsOnlineFetcher {

    const val DEFAULT_BASE_URL = "https://lrclib.net"
    const val USER_AGENT = "SlowCoreStudio/1.0 (local-personal-audio-player)"
    const val MIN_REQUEST_INTERVAL_MS = 1_000L
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 8_000
    internal const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    private const val MAX_CANDIDATES = 15

    private val lock = Any()
    private var lastRequestElapsedMs: Long = -MIN_REQUEST_INTERVAL_MS

    fun sanitizeBaseUrl(raw: String?): String {
        val candidate = raw?.trim().orEmpty().trimEnd('/')
        if (candidate.isEmpty() || candidate.length > 256) return DEFAULT_BASE_URL
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return DEFAULT_BASE_URL
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty()) return DEFAULT_BASE_URL
        val isAllowedScheme = scheme == "https" ||
            (scheme == "http" && (host == "localhost" || host == "127.0.0.1"))
        if (!isAllowedScheme) return DEFAULT_BASE_URL
        return candidate
    }

    fun buildSearchUrl(
        baseUrl: String,
        trackName: String,
        artistName: String,
    ): String {
        val safeBase = sanitizeBaseUrl(baseUrl)
        val encodedTrack = URLEncoder.encode(trackName.trim().take(160), "UTF-8")
        val cleanArtist = artistName.trim().take(120)
        return if (cleanArtist.isEmpty()) {
            "$safeBase/api/search?track_name=$encodedTrack"
        } else {
            val encodedArtist = URLEncoder.encode(cleanArtist, "UTF-8")
            "$safeBase/api/search?track_name=$encodedTrack&artist_name=$encodedArtist"
        }
    }

    fun normalizeProviderResponse(
        rawJson: String,
        sourceLabel: String = "lrclib",
    ): String {
        val root = JSONObject()
        val arr = runCatching { JSONArray(rawJson) }.getOrNull()
        if (arr == null) {
            root.put("ok", false)
            root.put("candidates", JSONArray())
            root.put("error", "Resposta inválida do serviço de letras.")
            return root.toString()
        }

        val candidates = JSONArray()
        for (i in 0 until arr.length()) {
            if (candidates.length() >= MAX_CANDIDATES) break
            val item = arr.optJSONObject(i) ?: continue
            val synced = if (item.isNull("syncedLyrics")) "" else item.optString("syncedLyrics", "").trim()
            val plain = if (item.isNull("plainLyrics")) "" else item.optString("plainLyrics", "").trim()
            if (synced.isEmpty() && plain.isEmpty()) continue

            val trackName = item.optString("trackName", "").ifBlank {
                item.optString("name", "")
            }.trim().take(160)
            val artistName = item.optString("artistName", "").trim().take(160)
            if (trackName.isEmpty()) continue

            candidates.put(
                JSONObject().apply {
                    put("id", item.opt("id")?.toString() ?: "cand-$i")
                    put("trackName", trackName)
                    put("artistName", artistName)
                    put("albumName", if (item.isNull("albumName")) "" else item.optString("albumName", "").trim().take(160))
                    val rawDuration = item.optDouble("duration", 0.0)
                    put(
                        "durationSeconds",
                        if (!rawDuration.isNaN() && rawDuration > 0.0) rawDuration.toInt() else 0,
                    )
                    put("syncedLyrics", if (synced.isEmpty()) JSONObject.NULL else synced)
                    put("plainLyrics", if (plain.isEmpty()) JSONObject.NULL else plain)
                    put("source", sourceLabel)
                },
            )
        }

        root.put("ok", true)
        root.put("candidates", candidates)
        return root.toString()
    }

    fun errorJson(message: String): String {
        return JSONObject().apply {
            put("ok", false)
            put("candidates", JSONArray())
            put("error", message)
        }.toString()
    }

    fun enforceRateLimit(
        nowElapsedMs: () -> Long = { SystemClock.elapsedRealtime() },
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
    ) {
        synchronized(lock) {
            val now = nowElapsedMs()
            val elapsed = now - lastRequestElapsedMs
            if (elapsed in 0 until MIN_REQUEST_INTERVAL_MS) {
                runCatching { sleepFn(MIN_REQUEST_INTERVAL_MS - elapsed) }
            }
            lastRequestElapsedMs = nowElapsedMs()
        }
    }

    internal fun readBoundedUtf8(
        input: InputStream,
        maxBytes: Int = MAX_RESPONSE_BYTES,
    ): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun search(
        baseUrl: String,
        trackName: String,
        artistName: String,
        nowElapsedMs: () -> Long = { SystemClock.elapsedRealtime() },
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
    ): String {
        val cleanTrack = trackName.trim()
        if (cleanTrack.isEmpty()) {
            return errorJson("Digite o nome da música para buscar a letra.")
        }
        val safeBase = sanitizeBaseUrl(baseUrl)
        return request(buildSearchUrl(safeBase, cleanTrack, artistName), safeBase, nowElapsedMs, sleepFn)
    }

    /**
     * Etapa 15.2: pedido exato (`/api/get`) com nome, artista e duração. Acerta quando o nome
     * e o artista vêm limpos (ex.: dos metadados do YouTube Music), mesmo se o título do
     * vídeo tiver "(Clipe Oficial)" ou o canal não for o nome do artista.
     */
    fun getExact(
        baseUrl: String,
        trackName: String,
        artistName: String,
        durationSeconds: Int,
        nowElapsedMs: () -> Long = { SystemClock.elapsedRealtime() },
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
    ): String {
        val cleanTrack = trackName.trim().take(160)
        val cleanArtist = artistName.trim().take(120)
        if (cleanTrack.isEmpty() || cleanArtist.isEmpty()) return errorJson("Faltou nome ou artista.")
        val safeBase = sanitizeBaseUrl(baseUrl)
        val url = buildString {
            append(safeBase).append("/api/get?track_name=").append(URLEncoder.encode(cleanTrack, "UTF-8"))
            append("&artist_name=").append(URLEncoder.encode(cleanArtist, "UTF-8"))
            if (durationSeconds > 0) append("&duration=").append(durationSeconds)
        }
        return request(url, safeBase, nowElapsedMs, sleepFn, singleObject = true)
    }

    /** Etapa 15.2: busca livre (`/api/search?q=`), que tolera artista e nome misturados. */
    fun searchFreeText(
        baseUrl: String,
        query: String,
        nowElapsedMs: () -> Long = { SystemClock.elapsedRealtime() },
        sleepFn: (Long) -> Unit = { Thread.sleep(it) },
    ): String {
        val clean = query.trim().take(200)
        if (clean.isEmpty()) return errorJson("Busca vazia.")
        val safeBase = sanitizeBaseUrl(baseUrl)
        return request("$safeBase/api/search?q=${URLEncoder.encode(clean, "UTF-8")}", safeBase, nowElapsedMs, sleepFn)
    }

    private fun request(
        urlString: String,
        safeBase: String,
        nowElapsedMs: () -> Long,
        sleepFn: (Long) -> Unit,
        singleObject: Boolean = false,
    ): String {
        val sourceLabel = if (safeBase == DEFAULT_BASE_URL) "lrclib" else "custom-provider"

        enforceRateLimit(nowElapsedMs, sleepFn)

        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            if (singleObject && code == 404) {
                return normalizeProviderResponse("[]", sourceLabel)
            }
            if (code !in 200..299) {
                return errorJson("O serviço de letras não respondeu. Tente mais tarde.")
            }
            val body = conn.inputStream.use { input ->
                readBoundedUtf8(input, MAX_RESPONSE_BYTES)
            }
            val asArray = if (singleObject) "[$body]" else body
            normalizeProviderResponse(asArray, sourceLabel)
        } catch (_: Exception) {
            errorJson("Sem resposta do serviço de letras agora. Você pode importar .lrc ou colar manualmente.")
        } finally {
            conn.disconnect()
        }
    }

    internal fun resetRateLimitForTests() {
        synchronized(lock) {
            lastRequestElapsedMs = -MIN_REQUEST_INTERVAL_MS
        }
    }
}
