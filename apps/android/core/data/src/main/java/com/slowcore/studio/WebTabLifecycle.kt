package com.slowcore.studio

enum class OnlineSource(val key: String) {
    YOUTUBE("youtube"),
    YT_MUSIC("ytmusic"),
    LINKS("links"),
    ;

    companion object {
        fun fromKey(raw: String?): OnlineSource = when (raw?.trim()?.lowercase()) {
            YT_MUSIC.key, "youtube-music" -> YT_MUSIC
            LINKS.key, "web" -> LINKS
            else -> YOUTUBE
        }
    }
}

/**
 * Políticas puras de ciclo de vida do WebView web (`youtubeWebView`) e guarda anti-corrida
 * da sondagem de injeção no YouTube / YT Music / SoundCloud / Bandcamp (Etapa P2).
 */
object WebTabLifecycle {

    const val TRIM_LEVEL_RUNNING_MODERATE = 5
    const val TRIM_LEVEL_RUNNING_LOW = 10
    const val TRIM_LEVEL_RUNNING_CRITICAL = 15
    const val TRIM_LEVEL_UI_HIDDEN = 20
    const val TRIM_LEVEL_BACKGROUND = 40

    fun isWebTab(tabId: Int, onlineTabId: Int): Boolean {
        return tabId == onlineTabId
    }

    /**
     * Suspende o WebView web com `onPause()` quando está oculto e sem áudio web tocando
     * (ex.: após voltar do YouTube para Playlists). Nunca suspende se o SoundCloud estiver
     * tocando em segundo plano.
     */
    fun shouldSuspendWebView(
        webTabVisible: Boolean,
        webAudioPlaying: Boolean,
        hasWebView: Boolean,
    ): Boolean {
        return hasWebView && !webTabVisible && !webAudioPlaying
    }

    /**
     * Sob pressão real de memória do Android (RUNNING_LOW / RUNNING_CRITICAL / BACKGROUND+),
     * descarta o WebView web oculto para proteger o player offline de ser morto pelo sistema.
     * Nunca descarta quando a aba web está visível nem enquanto há áudio web tocando.
     */
    fun shouldReleaseHiddenWebViewOnTrim(
        trimLevel: Int,
        webTabVisible: Boolean,
        webAudioPlaying: Boolean,
        hasWebView: Boolean,
    ): Boolean {
        if (!hasWebView || webTabVisible || webAudioPlaying) {
            return false
        }
        return trimLevel == TRIM_LEVEL_RUNNING_LOW ||
            trimLevel == TRIM_LEVEL_RUNNING_CRITICAL ||
            trimLevel >= TRIM_LEVEL_BACKGROUND
    }

    fun shouldDispatchJsToWebView(
        hasWebView: Boolean,
        hasLoadedPage: Boolean,
    ): Boolean {
        return hasWebView && hasLoadedPage
    }
}

/**
 * Evita sondagens/injeções concorrentes para a mesma URL quando `onPageFinished` e
 * `doUpdateVisitedHistory` disparam em sequência sob CPU sobrecarregada.
 */
class WebInjectionProbeGuard(
    private val inFlightTimeoutMs: Long = DEFAULT_IN_FLIGHT_TIMEOUT_MS,
) {
    private var inFlightUrl: String? = null
    private var inFlightStartedAtMs: Long = 0L

    fun tryBeginProbe(url: String, nowElapsedMs: Long): Boolean {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return false
        val current = inFlightUrl
        if (current == cleanUrl) {
            val elapsed = nowElapsedMs - inFlightStartedAtMs
            if (elapsed in 0 until inFlightTimeoutMs) {
                return false
            }
        }
        inFlightUrl = cleanUrl
        inFlightStartedAtMs = nowElapsedMs
        return true
    }

    fun finishProbe(url: String) {
        if (inFlightUrl == url.trim()) {
            inFlightUrl = null
            inFlightStartedAtMs = 0L
        }
    }

    fun reset() {
        inFlightUrl = null
        inFlightStartedAtMs = 0L
    }

    companion object {
        const val DEFAULT_IN_FLIGHT_TIMEOUT_MS = 4_000L
    }
}
