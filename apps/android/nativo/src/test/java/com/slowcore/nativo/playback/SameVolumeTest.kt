package com.slowcore.nativo.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SameVolumeTest {
    @Test
    fun labelLikeTheOldApp() {
        assertEquals("Mesmo volume: Desligado", SameVolume.label(false, 3.0))
        assertEquals("Mesmo volume: Ligado", SameVolume.label(true, null))
        assertEquals("Mesmo volume: Ligado", SameVolume.label(true, Double.NaN))
        assertEquals("Mesmo volume: +2,1 dB", SameVolume.label(true, 2.06))
        assertEquals("Mesmo volume: -7,9 dB", SameVolume.label(true, -7.94))
    }

    @Test
    fun cacheKeepsMeasuresWhileTheFileIsTheSame() {
        val cache = SameVolume.Cache()
        cache.put("content://x/a", SameVolume.Entry(-9.5, 0.98, 1234, 10))
        val back = SameVolume.Cache.fromJson(cache.toJson())
        assertEquals(SameVolume.Entry(-9.5, 0.98, 1234, 10), back.get("content://x/a", 1234))
        assertNull("arquivo trocado (outro tamanho)", back.get("content://x/a", 999))
        assertNull(back.get("content://x/b", 1234))
        // −9,5 LUFS → −4,5 dB para chegar a −14
        assertEquals(-4.5, back.get("content://x/a", 1234)!!.gainDb, 1e-12)
    }

    @Test
    fun cacheDropsTheOldestWhenFull() {
        val cache = SameVolume.Cache()
        repeat(SameVolume.Cache.MAX_ENTRIES + 3) { cache.put("u$it", SameVolume.Entry(-14.0, 0.5, 1, it.toLong())) }
        assertEquals(SameVolume.Cache.MAX_ENTRIES, cache.size)
        assertNull(cache.get("u0", 1))
        assertNull(cache.get("u2", 1))
        assertEquals(-14.0, cache.get("u3", 1)!!.lufs, 0.0)
    }

    @Test
    fun anythingStrangeIsAnEmptyCache() {
        assertEquals(0, SameVolume.Cache.fromJson(null).size)
        assertEquals(0, SameVolume.Cache.fromJson("{não é json").size)
        assertEquals(0, SameVolume.Cache.fromJson("""{"version":99,"entries":{}}""").size)
        val bad = """{"version":1,"entries":{"a":{"lufs":"x","peak":1},"b":{"lufs":-10,"peak":-1},"c":{"lufs":-10,"peak":0.5,"size":7,"used":1}}}"""
        val cache = SameVolume.Cache.fromJson(bad)
        assertEquals(1, cache.size)
        assertEquals(-10.0, cache.get("c", 7)!!.lufs, 0.0)
    }
}
