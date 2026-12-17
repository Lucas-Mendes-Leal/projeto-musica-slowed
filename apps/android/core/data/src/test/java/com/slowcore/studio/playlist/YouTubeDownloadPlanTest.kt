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
    fun fastClientDoesNotNeedJavaScriptChallenge() {
        assertEquals("youtube:player_client=visionos", YouTubeDownloadPlan.FAST_CLIENT_EXTRACTOR_ARGS)
    }
}
