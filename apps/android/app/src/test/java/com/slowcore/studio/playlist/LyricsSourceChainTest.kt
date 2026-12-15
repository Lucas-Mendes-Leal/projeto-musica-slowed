package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSourceChainTest {

    private val videoId = "abcDEF12345"
    private val query = LyricsSourceChain.Query("yt-$videoId", "Banda Falsa - Canção Inventada (Clipe Oficial)", "Canal Qualquer", 200)

    private fun lrclib(vararg items: Pair<String, Boolean>): String {
        val arr = JSONArray()
        for ((id, synced) in items) {
            arr.put(
                JSONObject().apply {
                    put("id", id)
                    put("trackName", "Canção Inventada")
                    put("artistName", "Banda Falsa")
                    put("syncedLyrics", if (synced) "[00:01.00]linha de teste" else JSONObject.NULL)
                    put("plainLyrics", "linha de teste")
                    put("source", "lrclib")
                },
            )
        }
        return JSONObject().put("ok", true).put("candidates", arr).toString()
    }

    private val ytm = YouTubeMusicLyricsFetcher.Result(
        YouTubeMusicLyricsFetcher.NextInfo("MPLYt_teste", "Canção Inventada", "Banda Falsa"),
        YouTubeMusicLyricsFetcher.Lyrics("texto exato da letra", "Fonte: teste"),
    )

    private fun ids(json: String): List<String> {
        val arr = JSONObject(json).getJSONArray("candidates")
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }
    }

    @Test
    fun usesCleanYouTubeMusicNamesForExactLrclibAndSkipsAutoCaptionsWhenSynced() {
        val calls = mutableListOf<String>()
        val result = LyricsSourceChain.search(
            query,
            LyricsSourceChain.Sources(
                lrclibSearch = { _, _ -> calls += "search"; lrclib() },
                lrclibExact = { title, artist, duration -> calls += "exact:$artist|$title|$duration"; lrclib("10" to true) },
                lrclibFreeText = { calls += "free"; lrclib() },
                youtubeMusic = { ytm },
                autoCaptionsLrc = { calls += "auto"; "[00:01.00]aproximada" },
            ),
        )
        assertEquals(listOf("search", "exact:Banda Falsa|Canção Inventada|200"), calls)
        assertEquals(listOf("10", "ytm-$videoId"), ids(result))
    }

    @Test
    fun fallsBackToYouTubeMusicTextAndThenAutoCaptions() {
        val result = LyricsSourceChain.search(
            query,
            LyricsSourceChain.Sources(
                lrclibSearch = { _, _ -> lrclib("plain-1" to false) },
                lrclibExact = { _, _, _ -> lrclib() },
                lrclibFreeText = { lrclib() },
                youtubeMusic = { ytm },
                autoCaptionsLrc = { "[00:01.00]aproximada" },
            ),
        )
        assertEquals(listOf("ytm-$videoId", "plain-1", "auto-$videoId"), ids(result))
        val auto = JSONObject(result).getJSONArray("candidates").getJSONObject(2)
        assertEquals(LyricsSourceChain.SOURCE_AUTO_CAPTIONS, auto.getString("source"))
        assertTrue(auto.isNull("plainLyrics"))
    }

    @Test
    fun localFilesOnlyUseLrclibAndReportWhenNothingWasFound() {
        var touchedYouTube = false
        val result = LyricsSourceChain.search(
            query.copy(trackKey = "local:arquivo.mp3"),
            LyricsSourceChain.Sources(
                lrclibSearch = { _, _ -> lrclib() },
                lrclibExact = { _, _, _ -> lrclib() },
                lrclibFreeText = { lrclib() },
                youtubeMusic = { touchedYouTube = true; null },
                autoCaptionsLrc = { touchedYouTube = true; null },
            ),
        )
        assertFalse(touchedYouTube)
        assertTrue(ids(result).isEmpty())
        assertTrue(JSONObject(result).has("error"))
    }

    @Test
    fun sourceFailuresDoNotBreakTheChain() {
        val result = LyricsSourceChain.search(
            query,
            LyricsSourceChain.Sources(
                lrclibSearch = { _, _ -> error("sem internet") },
                lrclibExact = { _, _, _ -> error("sem internet") },
                lrclibFreeText = { error("sem internet") },
                youtubeMusic = { error("sem internet") },
                autoCaptionsLrc = { "[00:02.00]só a legenda" },
            ),
        )
        assertEquals(listOf("auto-$videoId"), ids(result))
    }

    @Test
    fun kuGouComesWithTimeBeforeYouTubeMusicAndSkipsAutoCaptions() {
        val calls = mutableListOf<String>()
        val result = LyricsSourceChain.search(
            query,
            LyricsSourceChain.Sources(
                lrclibSearch = { _, _ -> lrclib("20" to false) },
                lrclibExact = { _, _, _ -> lrclib() },
                lrclibFreeText = { lrclib() },
                youtubeMusic = { ytm },
                autoCaptionsLrc = { calls += "auto"; "[00:01.00]aproximada" },
                kugouLrc = { title, artist, duration -> calls += "kugou:$artist|$title|$duration"; "[00:10.00]linha com tempo" },
            ),
        )
        assertEquals(listOf("kugou:Banda Falsa|Canção Inventada|200"), calls)
        assertEquals(listOf("kugou-$videoId", "ytm-$videoId", "20"), ids(result))
        val first = JSONObject(result).getJSONArray("candidates").getJSONObject(0)
        assertEquals(LyricsSourceChain.SOURCE_KUGOU, first.getString("source"))
    }

    @Test
    fun censoredKuGouGoesBelowExactYouTubeMusicText() {
        val result = LyricsSourceChain.search(
            query,
            LyricsSourceChain.Sources(
                lrclibSearch = { _, _ -> lrclib() },
                lrclibExact = { _, _, _ -> lrclib() },
                lrclibFreeText = { lrclib() },
                youtubeMusic = { ytm },
                autoCaptionsLrc = { null },
                kugouLrc = { _, _, _ -> "[00:10.00]que p***a" },
            ),
        )
        assertEquals(listOf("ytm-$videoId", "kugou-$videoId"), ids(result))
    }

    @Test
    fun kuGouIsNotCalledWhenLrclibAlreadyHasTime() {
        var kugouCalled = false
        LyricsSourceChain.search(
            query,
            LyricsSourceChain.Sources(
                lrclibSearch = { _, _ -> lrclib("30" to true) },
                lrclibExact = { _, _, _ -> lrclib() },
                lrclibFreeText = { lrclib() },
                youtubeMusic = { ytm },
                autoCaptionsLrc = { null },
                kugouLrc = { _, _, _ -> kugouCalled = true; null },
            ),
        )
        assertFalse(kugouCalled)
    }

    @Test
    fun parsesTrackKeyAndCleansVideoTitle() {
        assertEquals(videoId, LyricsSourceChain.videoIdFromTrackKey("yt-$videoId"))
        assertNull(LyricsSourceChain.videoIdFromTrackKey("local:abc"))
        assertEquals(
            "Banda Falsa - Canção Inventada",
            LyricsSourceChain.cleanVideoTitle("Banda Falsa - Canção Inventada (Clipe Oficial) ft. Outro Nome"),
        )
    }
}
