package com.slowcore.studio.dsp

import com.slowcore.studio.audiofx.NativePresetSettings
import com.slowcore.studio.audiofx.PresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class StudioPitchTest {
    private val catalog by lazy {
        PresetCatalog.parse(File("src/main/assets/${PresetCatalog.ASSET_NAME}").readText())
    }

    private fun preset(id: String) = catalog.first { it.id == id }

    @Test
    fun `formula do disco`() {
        assertEquals(12.0, StudioPitch.semitonesForSpeed(2.0), 1e-9)
        assertEquals(-12.0, StudioPitch.semitonesForSpeed(0.5), 1e-9)
        assertEquals(4.274, StudioPitch.semitonesForSpeed(1.28), 0.001)
    }

    @Test
    fun `tom sai do catalogo oficial`() {
        // Nightcore 1,28x sem preservar o tom: "Nightcore leve" sobe ~4,3 semitons
        assertEquals(4.274f, StudioPitch.semitonesFor(preset("nightcore")), 0.01f)
        assertEquals(-2.81f, StudioPitch.semitonesFor(preset("slowed-reverb")), 0.01f)
        assertEquals(2.42f, StudioPitch.semitonesFor(preset("sped-up")), 0.01f)
        // presets que não mexem na velocidade ou preservam o tom: sem mudança de tom
        assertEquals(0f, StudioPitch.semitonesFor(preset("normal")), 0f)
        assertEquals(0f, StudioPitch.semitonesFor(preset("bass-boost")), 0f)
    }

    @Test
    fun `soma o tom proprio, respeita limites e o preset desligado`() {
        val base = preset("nightcore")
        assertEquals(6.274f, StudioPitch.semitonesFor(base.copy(pitchSemitones = 2f)), 0.01f)
        assertEquals(2f, StudioPitch.semitonesFor(base.copy(preservePitch = true, pitchSemitones = 2f)), 0f)
        assertEquals(12f, StudioPitch.semitonesFor(base.copy(speed = 4f, pitchSemitones = 5f)), 0f)
        assertEquals(0f, StudioPitch.semitonesFor(base.copy(enabled = false)), 0f)
    }

    @Test
    fun `catalogo traz os campos de tom`() {
        val nightcore: NativePresetSettings = preset("nightcore")
        assertEquals(false, nightcore.preservePitch)
        assertEquals(0f, nightcore.pitchSemitones, 0f)
        assertEquals(true, preset("normal").preservePitch)
    }
}
