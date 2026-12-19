package com.slowcore.nativo.playback

import com.slowcore.core.audio.TrackRhythm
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
    fun cacheKeepsTheRhythmAndReadsOldFiles() {
        val full = TrackRhythm.Result(TrackRhythm.Rhythm(96, 0.53), TrackRhythm.Timbre(31.7, 16.1, 0.11, 3393.3))
        val silent = TrackRhythm.Result(TrackRhythm.Rhythm(null, 0.0), null)
        val cache = SameVolume.Cache()
        cache.put("a", SameVolume.Entry(-9.5, 0.98, 1, 1, full))
        cache.put("b", SameVolume.Entry(-40.0, 0.0, 1, 1, silent))
        val back = SameVolume.Cache.fromJson(cache.toJson())
        assertEquals(full, back.get("a", 1)!!.rhythm)
        assertEquals("não detectado é diferente de não analisado", silent, back.get("b", 1)!!.rhythm)
        // medidas guardadas antes da N4.10: o volume continua valendo e o ritmo falta
        val old = SameVolume.Cache.fromJson("""{"version":1,"entries":{"c":{"lufs":-10,"peak":0.5,"size":7,"used":1},
            "d":{"lufs":-10,"peak":0.5,"size":7,"used":1,"rhythm2":{"bpm":120,"confidence":1,"subBass":"x"}}}}""")
        assertEquals(-10.0, old.get("c", 7)!!.lufs, 0.0)
        assertNull(old.get("c", 7)!!.rhythm)
        assertNull("ritmo estranho: analisa de novo", old.get("d", 7)!!.rhythm)
    }

    @Test
    fun rhythmLabelSaysWhatIsKnown() {
        assertEquals("Ritmo: analisando…", PlayerUiState().rhythmLabel)
        assertEquals("Ritmo: não detectado", PlayerUiState(bpm = 0).rhythmLabel)
        assertEquals("Ritmo: ~96 BPM", PlayerUiState(bpm = 96).rhythmLabel)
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

    @Test
    fun waveIsKept() {
        val wave = com.slowcore.core.audio.TrackWaveform.encode(IntArray(120) { it })
        val cache = SameVolume.Cache()
        cache.put("a", SameVolume.Entry(-9.5, 0.98, 1, 1, wave = wave))
        cache.put("b", SameVolume.Entry(-9.5, 0.98, 1, 1, wave = "estragada"))
        val back = SameVolume.Cache.fromJson(cache.toJson())
        assertEquals(wave, back.get("a", 1)!!.wave)
        // uma onda estranha some, e a música é medida de novo com o volume já valendo
        assertEquals(SameVolume.Entry(-9.5, 0.98, 1, 1), back.get("b", 1))
    }
}
