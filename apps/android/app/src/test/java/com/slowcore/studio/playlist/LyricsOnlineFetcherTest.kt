package com.slowcore.studio.playlist

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class LyricsOnlineFetcherTest {

    @Test
    fun sanitizesProviderUrlAndBuildsTrackArtistOnlyQuery() {
        assertEquals("https://lrclib.net", LyricsOnlineFetcher.sanitizeBaseUrl(""))
        assertEquals("https://lrclib.net", LyricsOnlineFetcher.sanitizeBaseUrl("http://site-inseguro.example"))
        assertEquals("http://127.0.0.1:8080", LyricsOnlineFetcher.sanitizeBaseUrl("http://127.0.0.1:8080/"))
        assertEquals("https://espelho.exemplo.org", LyricsOnlineFetcher.sanitizeBaseUrl("https://espelho.exemplo.org/"))

        val url = LyricsOnlineFetcher.buildSearchUrl(
            baseUrl = "https://lrclib.net",
            trackName = "Melodia Inventada",
            artistName = "Banda Demo",
        )
        assertTrue(url.startsWith("https://lrclib.net/api/search?"))
        assertTrue(url.contains("track_name=Melodia+Inventada"))
        assertTrue(url.contains("artist_name=Banda+Demo"))
        assertFalse(url.contains("playlist"))
    }

    @Test
    fun normalizesCandidatesAndEnforcesOneSecondRateLimit() {
        val raw = """
            [
              {
                "id": 101,
                "trackName": "Melodia Inventada",
                "artistName": "Banda Demo",
                "duration": 184,
                "syncedLyrics": "[00:10.00]Verso sintético um",
                "plainLyrics": "Verso sintético um"
              },
              {
                "id": 102,
                "trackName": "Vazia",
                "artistName": "Sem Letra",
                "duration": 90,
                "syncedLyrics": null,
                "plainLyrics": ""
              }
            ]
        """.trimIndent()

        val normalized = JSONObject(LyricsOnlineFetcher.normalizeProviderResponse(raw, "lrclib"))
        assertTrue(normalized.getBoolean("ok"))
        val candidates = normalized.getJSONArray("candidates")
        assertEquals(1, candidates.length())
        assertEquals("101", candidates.getJSONObject(0).getString("id"))
        assertEquals("lrclib", candidates.getJSONObject(0).getString("source"))

        // Garante intervalo mínimo de 1 s entre pedidos consecutivos
        LyricsOnlineFetcher.resetRateLimitForTests()
        var clock = 10_000L
        val sleeps = mutableListOf<Long>()
        LyricsOnlineFetcher.enforceRateLimit(
            nowElapsedMs = { clock },
            sleepFn = { ms ->
                sleeps.add(ms)
                clock += ms
            },
        )
        clock += 300L
        LyricsOnlineFetcher.enforceRateLimit(
            nowElapsedMs = { clock },
            sleepFn = { ms ->
                sleeps.add(ms)
                clock += ms
            },
        )
        assertEquals(listOf(700L), sleeps)
    }

    @Test
    fun readsResponsesLargerThan512KbWithoutTruncatingJson() {
        assertTrue(LyricsOnlineFetcher.MAX_RESPONSE_BYTES >= 2 * 1024 * 1024)
        val syntheticVerse = "[00:10.00]Verso sintético repetido para teste de carga em buffer.\n".repeat(450)
        val escapedVerse = JSONObject.quote(syntheticVerse)
        val entries = (1..25).joinToString(",") { idx ->
            """{"id":$idx,"trackName":"Melodia Sintética $idx","artistName":"Banda Demo","duration":200,"syncedLyrics":$escapedVerse,"plainLyrics":null}"""
        }
        val payload = "[$entries]"
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        assertTrue("Payload deve exceder 512 KB (atual=${payloadBytes.size})", payloadBytes.size > 512 * 1024)

        val readBack = LyricsOnlineFetcher.readBoundedUtf8(ByteArrayInputStream(payloadBytes))
        val normalized = JSONObject(LyricsOnlineFetcher.normalizeProviderResponse(readBack, "lrclib"))
        assertTrue(normalized.getBoolean("ok"))
        assertEquals(15, normalized.getJSONArray("candidates").length())
    }
}
