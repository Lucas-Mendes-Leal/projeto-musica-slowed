package com.slowcore.studio.bubble

import com.slowcore.studio.audiofx.AmbienceMixRules
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Música tocando em outro app, como o Android informa (MediaSession). */
data class NowPlayingInfo(
    val packageName: String?,
    val title: String?,
    val artist: String?,
    val isPlaying: Boolean = true,
    /** Posição atual estimada (ms) e duração da faixa (ms), quando o app informa. */
    val positionMs: Long? = null,
    val durationMs: Long? = null,
)

/** Para onde a Bolha manda a música quando o usuário quer a velocidade de verdade. */
data class WebHandoff(
    val tab: Tab,
    val url: String,
    val presetId: String,
    /** Etapa 6.5: ambiente escolhido na Bolha (ex.: "underwater"), misturado com a velocidade. */
    val ambienceId: String? = null,
    /** Fase 8: segundo ambiente (ex.: "rain"), já validado e na ordem fixa dos grupos. */
    val secondAmbienceId: String? = null,
    /** Texto buscado (null = abriu a página inicial, o usuário escolhe a música). */
    val query: String?,
    /** Com busca, a página toca sozinha o primeiro resultado. */
    val autoplayFirstResult: Boolean = query != null,
    /** Continuar deste ponto (ms) se a duração do resultado bater com [expectedDurationMs]. */
    val resumeAtMs: Long? = null,
    val expectedDurationMs: Long? = null,
) {
    enum class Tab { YOUTUBE, YOUTUBE_MUSIC }
}

/** Pedido de "Rádio desta música" (Etapa 13.1): abre o YouTube Music já com o efeito ativo. */
data class RadioHandoff(
    val url: String,
    val videoId: String?,
    val query: String?,
    val presetId: String?,
    val ambienceId: String? = null,
    val secondAmbienceId: String? = null,
    val autoplayFirstResult: Boolean = videoId == null && query != null,
)

/**
 * Lógica pura (JUnit) da passagem "Bolha → aba Web do SlowCore" (Etapa 5C.1).
 * Sem root nenhum app deixa outro mudar a velocidade dele (docs/pesquisa-bolha-velocidade.md),
 * então Slowed/Nightcore/Sped Up completos tocam no player do próprio SlowCore.
 * Só busca pública no YouTube / YouTube Music: nada é baixado nem copiado.
 */
object WebHandoffPlanner {
    const val YOUTUBE_PACKAGE = "com.google.android.youtube"
    const val YOUTUBE_MUSIC_PACKAGE = "com.google.android.apps.youtube.music"

    /** Presets com velocidade oferecidos na Bolha (ids do catálogo oficial). */
    val HANDOFF_PRESETS: List<Pair<String, String>> = listOf(
        "slowed-reverb" to "Slowed",
        "nightcore" to "Nightcore",
        "sped-up" to "Sped Up",
    )

    private val ALLOWED_PRESETS: Set<String> = setOf(
        "slowed-reverb", "super-slowed", "ultra-slowed", "daycore", "nightcore", "sped-up",
        "lofi", "muffled", "underwater", "vintage-radio", "bass-boost", "8d-audio",
        "empty-mall", "concert-hall", "phonk-drive", "cassette", "rain", "storm",
    )

    /** Ambientes que podem ir junto com a velocidade (mesma lista de AMBIENCE_PRESET_IDS). */
    private val AMBIENCE_PRESETS: Set<String> = setOf(
        "lofi", "muffled", "underwater", "vintage-radio", "bass-boost", "8d-audio",
        "empty-mall", "concert-hall", "phonk-drive", "cassette", "rain", "storm",
    )

    private val SPEED_PRESETS: Set<String> = setOf(
        "slowed-reverb", "super-slowed", "ultra-slowed", "daycore", "nightcore", "sped-up",
    )

    private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    private const val MAX_QUERY_LENGTH = 120
    private const val MIN_RESUME_MS = 5_000L
    private const val END_MARGIN_MS = 10_000L

    fun isAllowedPreset(presetId: String?): Boolean = presetId != null && presetId in ALLOWED_PRESETS

    fun isAmbiencePreset(presetId: String?): Boolean = presetId != null && presetId in AMBIENCE_PRESETS

    fun isValidVideoId(videoId: String?): Boolean =
        videoId != null && YOUTUBE_VIDEO_ID_REGEX.matches(videoId.trim())

    /**
     * Ambientes que vão junto no "abrir no SlowCore": os chips de ambiente escolhidos na Bolha
     * (até 2, ex.: "bass-boost+rain"), só com a Bolha ligada. Reverb Sala/Normal não contam.
     */
    fun ambiencesFromBubble(selectedPresetId: String?, enabled: Boolean): List<String> {
        if (!enabled || selectedPresetId == null) return emptyList()
        val ids = selectedPresetId.split('+')
        return if (ids.size in 1..2 && ids.all { isAmbiencePreset(it) }) ids else emptyList()
    }

    /**
     * Fase 8: o segundo ambiente só vai junto do primeiro válido, de outro grupo e em par que
     * combina (mesma regra do pacote). Devolve os dois na ordem fixa.
     */
    fun validAmbiences(presetId: String?, ambienceId: String?, secondAmbienceId: String?): List<String> {
        val first = validAmbience(presetId, ambienceId) ?: return emptyList()
        val second = secondAmbienceId?.takeIf { isAmbiencePreset(it) } ?: return listOf(first)
        if (!AmbienceMixRules.canCombine(first, second) { it }.ok) return listOf(first)
        return AmbienceMixRules.order(first, second).toList()
    }

    /** Ambiente só combina com presets de velocidade. */
    fun validAmbience(presetId: String?, ambienceId: String?): String? =
        ambienceId?.takeIf { isAmbiencePreset(it) && presetId != null && presetId in SPEED_PRESETS }

    fun planRadio(
        videoId: String?,
        title: String?,
        artist: String?,
        presetId: String?,
        ambienceId: String? = null,
        secondAmbienceId: String? = null,
    ): RadioHandoff? {
        val cleanVideoId = videoId?.trim()?.takeIf(::isValidVideoId)
        val query = if (cleanVideoId == null) {
            buildQuery(NowPlayingInfo(YOUTUBE_MUSIC_PACKAGE, title, artist))
        } else {
            null
        }
        if (cleanVideoId == null && query == null) return null

        val url = if (cleanVideoId != null) {
            "https://music.youtube.com/watch?v=$cleanVideoId&list=RDAMVM$cleanVideoId"
        } else {
            "https://music.youtube.com/search?q=${encode(query!!)}"
        }

        val cleanPreset = presetId?.trim()?.takeIf(::isAllowedPreset)
        val ambiences = if (cleanPreset != null) {
            validAmbiences(cleanPreset, ambienceId, secondAmbienceId)
        } else {
            emptyList()
        }
        return RadioHandoff(
            url = url,
            videoId = cleanVideoId,
            query = query,
            presetId = cleanPreset,
            ambienceId = ambiences.getOrNull(0),
            secondAmbienceId = ambiences.getOrNull(1),
            autoplayFirstResult = cleanVideoId == null && query != null,
        )
    }

    /** Etapa 13.3: abre um lançamento específico no YouTube Music mantendo o efeito ativo. */
    fun planWatchVideo(
        videoId: String?,
        presetId: String?,
        ambienceId: String? = null,
        secondAmbienceId: String? = null,
    ): RadioHandoff? {
        val cleanVideoId = videoId?.trim()?.takeIf(::isValidVideoId) ?: return null
        val cleanPreset = presetId?.trim()?.takeIf(::isAllowedPreset)
        val ambiences = if (cleanPreset != null) {
            validAmbiences(cleanPreset, ambienceId, secondAmbienceId)
        } else {
            emptyList()
        }
        return RadioHandoff(
            url = "https://music.youtube.com/watch?v=$cleanVideoId",
            videoId = cleanVideoId,
            query = null,
            presetId = cleanPreset,
            ambienceId = ambiences.getOrNull(0),
            secondAmbienceId = ambiences.getOrNull(1),
            autoplayFirstResult = false,
        )
    }

    fun plan(
        nowPlaying: NowPlayingInfo?,
        presetId: String,
        ambienceId: String? = null,
        secondAmbienceId: String? = null,
    ): WebHandoff {
        require(isAllowedPreset(presetId)) { "Preset fora da lista da Bolha: $presetId" }
        val query = buildQuery(nowPlaying)
        // Vídeo do app YouTube continua no YouTube; o resto (YT Music, Spotify, outros) vai
        // para o YouTube Music, que é onde a mesma faixa costuma estar.
        val tab = if (nowPlaying?.packageName == YOUTUBE_PACKAGE) {
            WebHandoff.Tab.YOUTUBE
        } else {
            WebHandoff.Tab.YOUTUBE_MUSIC
        }
        val url = when (tab) {
            WebHandoff.Tab.YOUTUBE ->
                if (query == null) "https://m.youtube.com" else "https://m.youtube.com/results?search_query=${encode(query)}"
            WebHandoff.Tab.YOUTUBE_MUSIC ->
                if (query == null) "https://music.youtube.com" else "https://music.youtube.com/search?q=${encode(query)}"
        }
        val ambiences = validAmbiences(presetId, ambienceId, secondAmbienceId)
        val resumeAt = if (query != null) resumePoint(nowPlaying?.positionMs, nowPlaying?.durationMs) else null
        return WebHandoff(
            tab = tab,
            url = url,
            presetId = presetId,
            ambienceId = ambiences.getOrNull(0),
            secondAmbienceId = ambiences.getOrNull(1),
            query = query,
            resumeAtMs = resumeAt,
            expectedDurationMs = if (resumeAt != null) nowPlaying?.durationMs else null,
        )
    }

    /** Só retoma no meio da faixa: no começo ou no finalzinho, começar do zero é melhor. */
    fun resumePoint(positionMs: Long?, durationMs: Long?): Long? {
        if (positionMs == null || durationMs == null || durationMs <= 0) return null
        if (positionMs < MIN_RESUME_MS || positionMs > durationMs - END_MARGIN_MS) return null
        return positionMs
    }

    /** Posição atual a partir do último PlaybackState (que o app só atualiza de vez em quando). */
    fun estimatePositionMs(
        reportedPositionMs: Long,
        lastUpdateMs: Long,
        nowMs: Long,
        speed: Float,
        isPlaying: Boolean,
    ): Long? {
        if (reportedPositionMs < 0) return null
        if (!isPlaying || lastUpdateMs <= 0 || nowMs < lastUpdateMs) return reportedPositionMs
        return reportedPositionMs + ((nowMs - lastUpdateMs) * speed).toLong()
    }

    /** Mesma página (host + caminho) que a Bolha pediu? Ignora diferenças de codificação da busca. */
    fun isSamePage(expectedUrl: String, pageUrl: String?): Boolean {
        if (pageUrl.isNullOrBlank()) return false
        val expected = runCatching { java.net.URI(expectedUrl) }.getOrNull() ?: return false
        val actual = runCatching { java.net.URI(pageUrl) }.getOrNull() ?: return false
        fun path(uri: java.net.URI) = uri.rawPath.orEmpty().ifEmpty { "/" }
        return actual.scheme.equals("https", ignoreCase = true) &&
            actual.host.equals(expected.host, ignoreCase = true) &&
            path(actual) == path(expected)
    }

    /** "Título Artista", sem repetir o artista quando ele já está no título. */
    fun buildQuery(nowPlaying: NowPlayingInfo?): String? {
        val title = nowPlaying?.title?.let(::clean)?.takeIf { it.isNotEmpty() } ?: return null
        val artist = nowPlaying.artist?.let(::clean)?.takeIf { it.isNotEmpty() }
        val text = if (artist == null || title.contains(artist, ignoreCase = true)) title else "$title $artist"
        return text.take(MAX_QUERY_LENGTH).trim()
    }

    /**
     * Escolhe a sessão de mídia a usar: ignora o próprio SlowCore, prefere a que está tocando
     * e, entre as demais, a primeira da lista (o Android ordena da mais recente para a mais antiga).
     */
    fun <T> pickSession(
        candidates: List<T>,
        ownPackage: String,
        info: (T) -> NowPlayingInfo,
    ): T? {
        val others = candidates.filter { info(it).packageName != ownPackage }
        return others.firstOrNull { info(it).isPlaying } ?: others.firstOrNull()
    }

    private fun clean(value: String): String = value.replace(Regex("\\s+"), " ").trim()

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}
