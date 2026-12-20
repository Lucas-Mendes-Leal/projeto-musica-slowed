package com.slowcore.nativo.ui

import com.slowcore.core.presets.AudioClamp
import com.slowcore.core.presets.PresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FineTuneTest {
    private val normal = PresetCatalog.byId("normal")!!.settings

    @Test
    fun theKnobsStayInTheCatalogLimits() {
        for (knob in Knob.entries) {
            for (value in listOf(knob.min - 5, knob.min, (knob.min + knob.max) / 2, knob.max, knob.max * 2)) {
                val s = AudioClamp.clamp(knob.set(normal.copy(reverbRoom = "hall", reverbWet = 0.2), value))
                assertTrue("${knob.label}: $value", knob.read(s) in knob.min..knob.max)
                // o arredondamento do pacote não tira o controle do passo em que ele parou
                assertEquals("${knob.label}: $value", knob.snap(value), knob.read(s), 1e-9)
            }
        }
    }

    @Test
    fun theStepsAreThoseOfTheOldApp() {
        assertEquals(0.87, Knob.Speed.snap(0.8712), 1e-9)
        assertEquals(2.5, Knob.Bass.snap(2.4), 1e-9)
        assertEquals(15_500.0, Knob.LowPass.snap(15_512.0), 1e-9)
        assertEquals(30.0, Knob.HighPass.snap(33.0), 1e-9)
    }

    @Test
    fun theNumbersAreEasyToRead() {
        val s = normal.copy(speed = 0.87, reverbWet = 0.29, bassBoostDb = 4.5, midGainDb = -1.5, lowPassHz = 15_500.0, highPassHz = 120.0, pan8dRateHz = 0.14)
        assertEquals("0,87x", Knob.Speed.text(s))
        assertEquals("29%", Knob.Echo.text(s))
        assertEquals("+4,5 dB", Knob.Bass.text(s))
        assertEquals("−1,5 dB", Knob.Mid.text(s))
        assertEquals("0,0 dB", Knob.Treble.text(s))
        assertEquals("15,5 kHz", Knob.LowPass.text(s))
        assertEquals("120 Hz", Knob.HighPass.text(s))
        assertEquals("0,14 Hz", Knob.Spin.text(s))
    }

    @Test
    fun theEchoRoomFollowsTheOldApp() {
        assertEquals(listOf("Desligado", "Quarto", "Salão", "Catedral", "Etéreo"), FineTune.rooms.map(FineTune::roomLabel))
        val hall = FineTune.withRoom(normal, "hall")
        assertEquals("começa com um pouco de eco", 0.25, hall.reverbWet, 0.0)
        assertEquals("trocar de sala mantém a intensidade", 0.4, FineTune.withRoom(hall.copy(reverbWet = 0.4), "room").reverbWet, 0.0)
        assertEquals(0.0, FineTune.withRoom(hall, "none").reverbWet, 0.0)
        assertEquals("1x · Salão", FineTune.summary(hall.copy(enabled = true)))
        assertEquals("0,9x · Sem eco", FineTune.summary(normal.copy(enabled = true, speed = 0.9)))
    }
}
