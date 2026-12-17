package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject

/**
 * Etapa 15.2: busca a letra em várias fontes, em cadeia, até achar.
 *
 * Ordem (definida pelo teste da Etapa 15.1):
 * 1. LRCLIB com a busca de sempre (título do vídeo + canal);
 * 2. LRCLIB com nome e artista limpos do YouTube Music + duração, e depois busca livre;
 * 3. KuGou (Etapa 15.5), com tempo, quando o LRCLIB não trouxe letra com tempo;
 * 4. letra do YouTube Music (texto exato, sem tempo);
 * 5. legenda automática do YouTube (`*-orig`), com tempo mas aproximada.
 * A legenda enviada pelo autor do vídeo já é aproveitada no download.
 *
 * As fontes entram como funções, para testar a ordem sem internet.
 */
object LyricsSourceChain {

    const val SOURCE_YOUTUBE_MUSIC = "youtube-music"
    const val SOURCE_AUTO_CAPTIONS = "youtube-auto-captions"
    const val SOURCE_KUGOU = "kugou"
    private const val MAX_CANDIDATES = 15
    private val NOISE_IN_BRACKETS = Regex(
        """[(\[][^)\]]*(official|oficial|clipe|video|vídeo|lyric|letra|audio|áudio|visualizer|ao vivo|live)[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val FEAT_TAIL = Regex("""\s(?:ft|feat)\.?\s.*$""", RegexOption.IGNORE_CASE)
    private val YOUTUBE_TRACK_KEY = Regex("^yt-([A-Za-z0-9_-]{11})$")

    data class Query(
        val trackKey: String,
        val title: String,
        val artist: String,
        val durationSeconds: Int,
    )

    class Sources(
        val lrclibSearch: (title: String, artist: String) -> String,
        val lrclibExact: (title: String, artist: String, durationSeconds: Int) -> String,
        val lrclibFreeText: (query: String) -> String,
        val youtubeMusic: (videoId: String) -> YouTubeMusicLyricsFetcher.Result?,
        val autoCaptionsLrc: (videoId: String) -> String?,
        val kugouLrc: (title: String, artist: String, durationSeconds: Int) -> String? = { _, _, _ -> null },
    )

    fun videoIdFromTrackKey(trackKey: String): String? =
        YOUTUBE_TRACK_KEY.matchEntire(trackKey.trim())?.groupValues?.get(1)

    fun cleanVideoTitle(raw: String): String =
        raw.replace(NOISE_IN_BRACKETS, " ")
            .replace(FEAT_TAIL, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('-', '|', ' ')

    /** Devolve o mesmo formato de [LyricsOnlineFetcher.normalizeProviderResponse]. */
    fun search(query: Query, sources: Sources): String {
        val videoId = videoIdFromTrackKey(query.trackKey)
        val lrclib = mutableListOf<JSONObject>()
        val seenIds = HashSet<String>()
        fun addLrclib(json: String) {
            val arr = runCatching { JSONObject(json).optJSONArray("candidates") }.getOrNull() ?: return
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (seenIds.add(item.optString("id"))) lrclib.add(item)
            }
        }
        fun hasSynced() = lrclib.any { it.optString("syncedLyrics", "").isNotBlank() && !it.isNull("syncedLyrics") }

        if (query.title.isNotBlank()) {
            addLrclib(safe { sources.lrclibSearch(query.title, query.artist) })
        }

        val ytm = videoId?.let { id -> runCatching { sources.youtubeMusic(id) }.getOrNull() }
        val cleanTitle = ytm?.info?.title?.takeIf { it.isNotBlank() } ?: cleanVideoTitle(query.title)
        val cleanArtist = ytm?.info?.artist?.takeIf { it.isNotBlank() } ?: query.artist.trim()

        if (!hasSynced() && cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) {
            addLrclib(safe { sources.lrclibExact(cleanTitle, cleanArtist, query.durationSeconds) })
        }
        if (!hasSynced() && cleanTitle.isNotBlank()) {
            addLrclib(safe { sources.lrclibFreeText("$cleanArtist $cleanTitle".trim()) })
        }

        val kugouLrc = if (!hasSynced() && cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) {
            runCatching { sources.kugouLrc(cleanTitle, cleanArtist, query.durationSeconds) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val kugouCandidate = kugouLrc?.let { lrc ->
            candidate(
                id = "kugou-${videoId ?: query.trackKey}",
                title = cleanTitle,
                artist = cleanArtist,
                durationSeconds = query.durationSeconds,
                synced = lrc,
                plain = null,
                source = SOURCE_KUGOU,
            )
        }
        val kugouCensored = kugouLrc != null && KuGouLyricsFetcher.looksCensored(kugouLrc)

        val ytmCandidate = ytm?.lyrics?.let { lyrics ->
            candidate(
                id = "ytm-$videoId",
                title = cleanTitle.ifBlank { query.title },
                artist = cleanArtist,
                durationSeconds = query.durationSeconds,
                synced = null,
                plain = lyrics.text,
                source = SOURCE_YOUTUBE_MUSIC,
            )
        }

        val autoCandidate = if (videoId != null && !hasSynced() && kugouCandidate == null) {
            runCatching { sources.autoCaptionsLrc(videoId) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { lrc ->
                    candidate(
                        id = "auto-$videoId",
                        title = cleanTitle.ifBlank { query.title },
                        artist = cleanArtist,
                        durationSeconds = query.durationSeconds,
                        synced = lrc,
                        plain = null,
                        source = SOURCE_AUTO_CAPTIONS,
                    )
                }
        } else {
            null
        }

        // Letra exata com tempo > letra exata sem tempo > legenda automática (aproximada).
        // KuGou censurado (palavrões com `*`) fica abaixo da letra exata do YouTube Music.
        val ordered = buildList {
            addAll(lrclib.filter { !it.isNull("syncedLyrics") })
            if (!kugouCensored) kugouCandidate?.let(::add)
            ytmCandidate?.let(::add)
            if (kugouCensored) kugouCandidate?.let(::add)
            addAll(lrclib.filter { it.isNull("syncedLyrics") })
            autoCandidate?.let(::add)
        }.take(MAX_CANDIDATES)

        val candidates = JSONArray()
        ordered.forEach { candidates.put(it) }
        return JSONObject().apply {
            put("ok", true)
            put("candidates", candidates)
            if (ordered.isEmpty()) put("error", "Não achamos a letra desta música em nenhuma fonte.")
        }.toString()
    }

    private fun safe(block: () -> String): String = runCatching(block).getOrDefault("{}")

    private fun candidate(
        id: String,
        title: String,
        artist: String,
        durationSeconds: Int,
        synced: String?,
        plain: String?,
        source: String,
    ): JSONObject = JSONObject().apply {
        put("id", id)
        put("trackName", title.take(160))
        put("artistName", artist.take(160))
        put("albumName", "")
        put("durationSeconds", durationSeconds.coerceAtLeast(0))
        put("syncedLyrics", synced ?: JSONObject.NULL)
        put("plainLyrics", plain ?: JSONObject.NULL)
        put("source", source)
    }
}
