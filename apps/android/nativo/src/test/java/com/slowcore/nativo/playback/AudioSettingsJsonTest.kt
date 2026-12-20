package com.slowcore.nativo.playback

import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.PresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioSettingsJsonTest {
    @Test
    fun everyPresetAndMixComesBackTheSame() {
        for (p in PresetCatalog.presets) assertEquals(p.settings, AudioSettingsJson.read(AudioSettingsJson.write(p.settings)))
        val mix = AmbienceMix.combine("slowed-reverb", "cassette", "rain")
        assertEquals(mix, AudioSettingsJson.read(AudioSettingsJson.write(mix)))
    }

    @Test
    fun strangeTextIsCleanedUp() {
        assertNull(AudioSettingsJson.read(null))
        assertNull(AudioSettingsJson.read(""))
        assertNull(AudioSettingsJson.read("não é um ajuste"))
        val s = AudioSettingsJson.read("""{"presetId":"custom","enabled":true,"speed":9,"bassBoostDb":"alto","reverbRoom":"hall","reverbWet":0.3}""")!!
        assertEquals("no limite do catálogo", PresetCatalog.limit("speed").max, s.speed, 0.0)
        assertEquals(0.0, s.bassBoostDb, 0.0)
        assertEquals(20_000.0, s.lowPassHz, 0.0)
        assertEquals(0.3, s.reverbWet, 0.0)
    }
}
