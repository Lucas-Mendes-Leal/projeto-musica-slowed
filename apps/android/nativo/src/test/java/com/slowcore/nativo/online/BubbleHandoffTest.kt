package com.slowcore.nativo.online

import com.slowcore.studio.OnlineSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleHandoffTest {
    private fun plan(
        presetId: String? = "slowed-reverb",
        ambienceId: String? = null,
        second: String? = null,
        query: String? = "Artista - Música",
        url: String? = "https://m.youtube.com/results?search_query=Artista+-+M%C3%BAsica",
        resumeMs: Long = -1,
        durationMs: Long = -1,
    ) = BubbleHandoff.plan(presetId, "Slowed + Reverb", ambienceId, second, query, url, autoplay = query != null, resumeMs, durationMs)

    @Test
    fun aSearchOpensOnYouTubeWithTheEffectAndPlaysTheFirstResult() {
        val p = plan(ambienceId = "rain")!!
        assertEquals(OnlineSource.YOUTUBE, p.source)
        val json = JSONObject(p.json)
        assertEquals("slowed-reverb", json.getString("presetId"))
        assertEquals("rain", json.getString("ambienceId"))
        assertTrue(json.getBoolean("autoplayFirstResult"))
        assertFalse(json.has("resumeAtMs"))
        assertEquals("Abrindo “Artista - Música” em Slowed + Reverb no SlowCore. Toque no resultado certo.", p.message)
    }

    @Test
    fun youTubeMusicKeepsThePointWhenTheLengthIsKnown() {
        val p = plan(url = "https://music.youtube.com/search?q=x", resumeMs = 42_000, durationMs = 180_000)!!
        assertEquals(OnlineSource.YT_MUSIC, p.source)
        assertEquals(42_000L, JSONObject(p.json).getLong("resumeAtMs"))
        assertEquals(180_000L, JSONObject(p.json).getLong("expectedDurationMs"))
    }

    @Test
    fun withoutTheSongNameItOpensTheHomePage() {
        val p = plan(query = null, url = "https://m.youtube.com")!!
        assertFalse(JSONObject(p.json).getBoolean("autoplayFirstResult"))
        assertTrue(p.message.startsWith("Slowed + Reverb pronto no SlowCore: escolha a música."))
    }

    @Test
    fun onlyTheBubblesPresetsYouTubeAndAmbiencesWithASpeedGetThrough() {
        assertNull(plan(presetId = "custom"))
        assertNull(plan(presetId = null))
        assertNull(plan(url = "https://open.spotify.com/track/abc"))
        assertNull(plan(url = "https://exemplo.com/video"))
        // o ambiente só vai com uma velocidade
        assertFalse(JSONObject(plan(presetId = "normal", ambienceId = "rain")?.json ?: "{}").has("ambienceId"))
    }
}
