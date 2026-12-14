package com.slowcore.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTabLifecycleTest {

    @Test
    fun suspendsHiddenIdleWebViewWithoutInterruptingSoundCloudBackgroundPlayback() {
        // Sem WebView criado -> nada a suspender
        assertFalse(
            WebTabLifecycle.shouldSuspendWebView(
                webTabVisible = false,
                webAudioPlaying = false,
                hasWebView = false,
            ),
        )

        // Voltou do YouTube para Playlists (aba oculta, nada tocando na web) -> suspende
        assertTrue(
            WebTabLifecycle.shouldSuspendWebView(
                webTabVisible = false,
                webAudioPlaying = false,
                hasWebView = true,
            ),
        )

        // SoundCloud tocando enquanto o usuário navega em Playlists -> NÃO pode suspender!
        assertFalse(
            WebTabLifecycle.shouldSuspendWebView(
                webTabVisible = false,
                webAudioPlaying = true,
                hasWebView = true,
            ),
        )

        // Aba web aberta na tela -> nunca suspende
        assertFalse(
            WebTabLifecycle.shouldSuspendWebView(
                webTabVisible = true,
                webAudioPlaying = false,
                hasWebView = true,
            ),
        )
    }

    @Test
    fun releasesHiddenWebViewOnlyUnderRealMemoryPressureWhileProtectingActivePlayback() {
        // RUNNING_LOW (10), RUNNING_CRITICAL (15), BACKGROUND (40), COMPLETE (80) descartam WebView oculto e ocioso
        for (level in listOf(
            WebTabLifecycle.TRIM_LEVEL_RUNNING_LOW,
            WebTabLifecycle.TRIM_LEVEL_RUNNING_CRITICAL,
            WebTabLifecycle.TRIM_LEVEL_BACKGROUND,
            80,
        )) {
            assertTrue(
                "Esperava liberar WebView oculto no nível $level",
                WebTabLifecycle.shouldReleaseHiddenWebViewOnTrim(
                    trimLevel = level,
                    webTabVisible = false,
                    webAudioPlaying = false,
                    hasWebView = true,
                ),
            )
        }

        // UI_HIDDEN (20) e RUNNING_MODERATE (5) não descartam página à toa em alternância normal
        assertFalse(
            WebTabLifecycle.shouldReleaseHiddenWebViewOnTrim(
                trimLevel = WebTabLifecycle.TRIM_LEVEL_UI_HIDDEN,
                webTabVisible = false,
                webAudioPlaying = false,
                hasWebView = true,
            ),
        )
        assertFalse(
            WebTabLifecycle.shouldReleaseHiddenWebViewOnTrim(
                trimLevel = WebTabLifecycle.TRIM_LEVEL_RUNNING_MODERATE,
                webTabVisible = false,
                webAudioPlaying = false,
                hasWebView = true,
            ),
        )

        // Nunca descarta se SoundCloud estiver tocando em segundo plano ou aba visível
        assertFalse(
            WebTabLifecycle.shouldReleaseHiddenWebViewOnTrim(
                trimLevel = WebTabLifecycle.TRIM_LEVEL_RUNNING_CRITICAL,
                webTabVisible = false,
                webAudioPlaying = true,
                hasWebView = true,
            ),
        )
        assertFalse(
            WebTabLifecycle.shouldReleaseHiddenWebViewOnTrim(
                trimLevel = WebTabLifecycle.TRIM_LEVEL_RUNNING_CRITICAL,
                webTabVisible = true,
                webAudioPlaying = false,
                hasWebView = true,
            ),
        )
    }

    @Test
    fun debouncesConcurrentInjectionProbesUnderLoadAndRecoversAfterTimeoutOrReset() {
        val guard = WebInjectionProbeGuard(inFlightTimeoutMs = 4_000L)
        val urlA = "https://m.youtube.com/watch?v=demo1"
        val urlB = "https://m.youtube.com/watch?v=demo2"

        assertFalse(guard.tryBeginProbe("   ", 1_000L))
        assertTrue(guard.tryBeginProbe(urlA, 1_000L))
        // Evento concorrente para mesma URL dentro da janela -> bloqueado (evita 2x 143 KB)
        assertFalse(guard.tryBeginProbe(urlA, 1_150L))

        // Outra URL durante navegação rápida entra sem esperar
        assertTrue(guard.tryBeginProbe(urlB, 1_200L))
        assertFalse(guard.tryBeginProbe(urlB, 2_000L))

        // Finalizar libera nova checagem
        guard.finishProbe(urlB)
        assertTrue(guard.tryBeginProbe(urlB, 2_100L))

        // Se uma callback prender, o timeout de segurança destrava
        assertFalse(guard.tryBeginProbe(urlB, 5_900L))
        assertTrue(guard.tryBeginProbe(urlB, 6_200L))

        // Reset pós-recriação de WebView limpa qualquer estado pendente
        guard.reset()
        assertTrue(guard.tryBeginProbe(urlB, 6_250L))
    }

    @Test
    fun blocksJsDispatchBeforeLoadOrWithoutWebView() {
        assertFalse(WebTabLifecycle.shouldDispatchJsToWebView(hasWebView = false, hasLoadedPage = false))
        assertFalse(WebTabLifecycle.shouldDispatchJsToWebView(hasWebView = true, hasLoadedPage = false))
        assertTrue(WebTabLifecycle.shouldDispatchJsToWebView(hasWebView = true, hasLoadedPage = true))
    }

    @Test
    fun recognizesOnlyOnlineTabAsWebTabAndParsesOnlineSources() {
        assertFalse(WebTabLifecycle.isWebTab(tabId = 1, onlineTabId = 4))
        assertFalse(WebTabLifecycle.isWebTab(tabId = 2, onlineTabId = 4))
        assertFalse(WebTabLifecycle.isWebTab(tabId = 3, onlineTabId = 4))
        assertTrue(WebTabLifecycle.isWebTab(tabId = 4, onlineTabId = 4))

        assertEquals(OnlineSource.YOUTUBE, OnlineSource.fromKey(null))
        assertEquals(OnlineSource.YOUTUBE, OnlineSource.fromKey("youtube"))
        assertEquals(OnlineSource.YT_MUSIC, OnlineSource.fromKey("ytmusic"))
        assertEquals(OnlineSource.YT_MUSIC, OnlineSource.fromKey("youtube-music"))
        assertEquals(OnlineSource.LINKS, OnlineSource.fromKey("links"))
        assertEquals(OnlineSource.LINKS, OnlineSource.fromKey("web"))
    }
}
