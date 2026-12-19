package com.slowcore.nativo.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackDetailsTest {
    private val cover = "0123456789abcdef0123456789abcdef.jpg"

    private fun entry(artist: String?, cover: String?, used: Long = 0) = TrackDetails.Entry(TrackDetails(artist, cover), 100, 200, used)

    @Test
    fun artistIsCleaned() {
        assertEquals("Banda Teste", TrackDetails.cleanArtist("  Banda\u0000 Teste\n"))
        listOf(null, "", "  ", "<unknown>", "Unknown Artist").forEach { assertEquals(null, TrackDetails.cleanArtist(it)) }
    }

    @Test
    fun bigCoversAreReducedAndAbsurdOnesRefused() {
        assertEquals(1, TrackDetails.sampleSize(640, 640))
        assertEquals(1, TrackDetails.sampleSize(1279, 900))
        assertEquals(2, TrackDetails.sampleSize(1280, 720))
        assertEquals(8, TrackDetails.sampleSize(6000, 6000))
        assertEquals(32, TrackDetails.sampleSize(6000, 6000, target = 176))
        assertEquals(null, TrackDetails.sampleSize(20_000, 20_000))
        assertEquals(null, TrackDetails.sampleSize(-1, -1))
        assertEquals(640 to 360, TrackDetails.fit(1280, 720))
        assertEquals(300 to 200, TrackDetails.fit(300, 200))
        assertEquals(640 to 1, TrackDetails.fit(1200, 1))
    }

    @Test
    fun cacheIsRememberedWhileTheFileIsTheSame() {
        val cache = TrackDetails.Cache()
        cache.put("a", entry("Banda", cover, 5))
        cache.put("b", entry(null, null))
        val read = TrackDetails.Cache.fromJson(cache.toJson())
        assertEquals(cache.entries(), read.entries())
        assertEquals(entry("Banda", cover, 5), read.get("a", 100, 200))
        assertEquals(null, read.get("a", 101, 200))
        assertEquals(null, read.get("a", 100, 201))
        assertEquals(setOf(cover), read.covers())
    }

    @Test
    fun strangeCacheIsIgnored() {
        listOf(null, "", "{", "{\"version\":9}", "[]").forEach { assertTrue(TrackDetails.Cache.fromJson(it).entries().isEmpty()) }
        // um nome que sairia da pasta das capas
        val bad = TrackDetails.Cache(mapOf("a" to entry("x", "../../segredo.jpg"))).toJson()
        assertTrue(TrackDetails.Cache.fromJson(bad).entries().isEmpty())
    }

    @Test
    fun oldestLeaveWhenFull() {
        val cache = TrackDetails.Cache()
        for (i in 0..TrackDetails.Cache.MAX_ENTRIES) cache.put("m$i", entry(null, null, used = if (i == 7) -1 else i.toLong()))
        assertEquals(TrackDetails.Cache.MAX_ENTRIES, cache.entries().size)
        assertTrue("m7" !in cache.entries() && "m0" in cache.entries())
    }
}
