package com.slowcore.studio.playlist

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** N5.4a: a letra lida igual ao app antigo. Os casos saem do `lyricsReference.test.ts` da extensão. */
class LyricsTextTest {
    private val reference = JSONObject(File("../../../../packages/audio-reference/reference/lyrics.json").readText())

    private fun each(name: String, check: (JSONObject) -> Unit): Int {
        val cases: JSONArray = reference.getJSONArray(name)
        for (i in 0 until cases.length()) check(cases.getJSONObject(i))
        return cases.length()
    }

    private fun checkParsed(message: String, expected: JSONObject, parsed: LyricsText.Parsed) {
        assertEquals(message, expected.getBoolean("synced"), parsed.synced)
        assertEquals(message, expected.getString("plainText"), parsed.plainText)
        assertEquals(message, expected.getDouble("offsetTagSeconds"), parsed.offsetTagSeconds, 1e-9)
        val lines = expected.getJSONArray("lines")
        assertEquals(message, (0 until lines.length()).map { lines.getJSONObject(it).run { getDouble("timeSeconds") to getString("text") } }, parsed.lines.map { it.timeSeconds to it.text })
    }

    @Test
    fun readsTheSameLines() {
        val total = each("texts") { c -> checkParsed(c.getString("name"), c.getJSONObject("parsed"), LyricsText.parse(c.getString("raw"))) }
        assertEquals(21, total)
        assertEquals(LyricsText.Parsed.EMPTY, LyricsText.parse(null))
    }

    @Test
    fun readsTheSameStoredRecords() {
        each("stored") { c ->
            val name = c.getString("name")
            val read = StoredLyrics.fromJson(c.getString("raw"))
            if (c.isNull("record")) {
                assertNull(name, read)
                return@each
            }
            val r = c.getJSONObject("record")
            assertEquals(
                name,
                StoredLyrics(
                    r.getString("trackKey"), r.getString("title"), r.getString("artist"), r.getInt("durationSeconds"),
                    r.optString("syncedLyrics").takeUnless { r.isNull("syncedLyrics") }, r.optString("plainLyrics").takeUnless { r.isNull("plainLyrics") },
                    r.getString("source"), r.getDouble("offsetSeconds"), r.getBoolean("useDurationRatio"), r.getLong("savedAtMs"),
                ),
                read,
            )
            assertEquals("$name: ida e volta", read, StoredLyrics.fromJson(read!!.toJson()))
        }
    }

    @Test
    fun followsTheSameTimes() {
        val lines = reference.getJSONArray("lineTimes").let { a -> (0 until a.length()).map { LyricsText.Line(a.getDouble(it), "") } }
        val total = each("times") { c ->
            val timing = LyricsTiming(c.getDouble("offset"), c.getDouble("tag"), c.getDouble("track"), c.getDouble("lyrics"), c.getBoolean("ratio"))
            val t = c.getDouble("t")
            assertEquals("$c", c.getDouble("mapped"), timing.toLyrics(t), 1e-9)
            assertEquals("$c", c.getDouble("back"), timing.toTrack(t), 1e-9)
            assertEquals("$c", c.getInt("active"), LyricsText.activeLine(lines, timing.toLyrics(t)))
        }
        assertEquals(432, total)
        assertEquals(-1, LyricsText.activeLine(emptyList(), 5.0))
    }

    @Test
    fun shiftsInHalfSecondsUpToAMinute() {
        val record = StoredLyrics("k", "", "", 0, "[00:01.00]a", null, "manual", savedAtMs = 1)
        assertEquals(0.5, record.shifted(0.5).offsetSeconds, 0.0)
        assertEquals(60.0, record.copy(offsetSeconds = 59.8).shifted(0.5).offsetSeconds, 0.0)
        assertEquals(-60.0, record.shifted(-90.0).offsetSeconds, 0.0)
        // positivo = mais cedo: a linha de 10 s aparece aos 9,5 s
        assertEquals(9.5, LyricsTiming(offsetSeconds = 0.5).toTrack(10.0), 1e-9)
    }

    @Test
    fun knowsHowLongUntilTheNextLine() {
        val lines = listOf(LyricsText.Line(4.0, "a"), LyricsText.Line(8.0, "b"))
        val timing = LyricsTiming(offsetSeconds = 0.5)
        assertEquals(2.5, timing.untilNextLine(lines, 1.0)!!, 1e-9)
        assertEquals(3.5, timing.untilNextLine(lines, 4.0)!!, 1e-9)
        assertNull(timing.untilNextLine(lines, 7.6))
        assertNull(timing.untilNextLine(emptyList(), 1.0))
    }
}
