package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeDownloadPlanTest {

    @Test
    fun triesFastClientFirstThenAccountThenPlainFallback() {
        assertEquals(
            listOf(
                YouTubeDownloadPlan.Attempt(fastClient = true, useCookies = false),
                YouTubeDownloadPlan.Attempt(fastClient = false, useCookies = true),
                YouTubeDownloadPlan.Attempt(fastClient = false, useCookies = false),
            ),
            YouTubeDownloadPlan.attempts(useAccount = true),
        )
    }

    @Test
    fun skipsAccountAttemptWhenAccountIsOff() {
        assertEquals(
            listOf(
                YouTubeDownloadPlan.Attempt(fastClient = true, useCookies = false),
                YouTubeDownloadPlan.Attempt(fastClient = false, useCookies = false),
            ),
            YouTubeDownloadPlan.attempts(useAccount = false),
        )
    }

    @Test
    fun failureMessageSaysWhatHelps() {
        // o apóstrofo do YouTube é o curvo
        val limited = YouTubeDownloadPlan.failureMessage("ERROR: [youtube] abc: Sign in to confirm you’re not a bot. Use --cookies")
        assertEquals("O YouTube está limitando os downloads nesta internet. Espere um pouco e tente de novo.", limited)
        val refused = "O YouTube recusou esta faixa agora. Tente tocar em \"Atualizar baixador\" e baixar novamente."
        assertEquals(refused, YouTubeDownloadPlan.failureMessage("ERROR: unable to download video data: HTTP Error 403: Forbidden"))
        assertEquals(refused, YouTubeDownloadPlan.failureMessage("ERROR: Sign in to confirm your age"))
        val other = YouTubeDownloadPlan.failureMessage("ERROR: timed out")
        assertEquals("Não foi possível baixar o áudio deste link. Verifique a conexão ou tente \"Atualizar baixador\".", other)
    }

    @Test
    fun fastClientDoesNotNeedJavaScriptChallenge() {
        assertEquals("youtube:player_client=visionos", YouTubeDownloadPlan.FAST_CLIENT_EXTRACTOR_ARGS)
    }
}
