package com.slowcore.studio.playlist

import java.io.File
import java.time.YearMonth
import java.time.ZoneOffset
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** N5.5b: retrospectivas iguais às do app antigo. Os casos saem do `monthlyRecapReference.test.ts`. */
class MonthlyRecapTest {
    private val reference = JSONObject(File("../../../../packages/audio-reference/reference/monthly-recap.json").readText())

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.arrays() = (0 until length()).map { getJSONArray(it) }
    private fun item(a: JSONArray) = RecapItem(a.getString(0), a.getLong(1))

    private val library = reference.getJSONArray("library").objects().map {
        PersonalPlaylistTrack(
            id = it.getString("id"), title = it.getString("title"), author = it.getString("author"), durationSeconds = 0, sourceUrl = "", videoId = "",
            fileName = "", mimeType = "", sizeBytes = 0, addedAtMs = 0, thumbnailFileName = "", contentHash = "",
        )
    }

    @Test
    fun sameNumbersAsTheOldApp() {
        var full = 0
        for (case in reference.getJSONArray("cases").objects()) {
            val name = case.getString("name")
            val history = PlayHistoryStore.parseMonthlyJson(case.getJSONObject("snapshot").toString())!!
            assertEquals(name, case.getJSONObject("snapshot").getJSONArray("buckets").length(), history.buckets.size)
            val months = MonthlyRecap.months(history, reference.getLong("now"), ZoneOffset.UTC)
            assertEquals(name, case.getJSONArray("months").let { a -> (0 until a.length()).map(a::getString) }, months.map(YearMonth::toString))
            for (r in case.getJSONArray("recaps").objects()) {
                val recap = MonthlyRecap.of(history, YearMonth.parse(r.getString("month")), library, ZoneOffset.UTC)
                val expected = MonthlyRecap(
                    month = YearMonth.parse(r.getString("month")),
                    since = r.optString("since").takeUnless { r.isNull("since") },
                    seconds = r.getLong("seconds"),
                    plays = r.getInt("plays"),
                    tracks = r.getInt("tracks"),
                    artists = r.getInt("artists"),
                    days = r.getInt("days"),
                    topTracks = r.getJSONArray("topTracks").arrays().map(::item),
                    topArtists = r.getJSONArray("topArtists").arrays().map(::item),
                    effect = r.optJSONArray("effect")?.let { RecapEffect(it.getString(0), it.getLong(1), it.getInt(2)) },
                    peakDay = r.optJSONArray("peakDay")?.let(::item),
                )
                assertEquals(name, expected, recap)
                assertEquals(name, r.getString("label"), recap.label)
                assertEquals(name, r.getBoolean("hasData"), recap.hasData)
                if (recap.hasData) full++
            }
        }
        assertTrue("$full", full >= 8)
    }

    @Test
    fun writesTheSameDurations() {
        for (d in reference.getJSONArray("durations").arrays()) assertEquals(d.getString(1), MonthlyRecap.duration(d.getLong(0)))
    }

    @Test
    fun artistsInOtherAlphabetsAreNotTheSame() {
        fun heard(id: String, artist: String) = ListeningBucket("2026-12-03", "2026-12", id, "Faixa $id", artist, "original", "Original", 60, 1, 1)
        val recap = MonthlyRecap.of(MonthlyHistorySnapshot(buckets = listOf(heard("a", "Артист"), heard("b", "だれか"), heard("c", ""))), YearMonth.of(2026, 12))
        assertEquals(3, recap.artists)
    }
}
