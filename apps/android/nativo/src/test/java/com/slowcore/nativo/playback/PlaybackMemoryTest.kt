package com.slowcore.nativo.playback

import com.slowcore.core.presets.CustomPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackMemoryTest {
    private val a = PlaybackMemory.Item("content://x/a", "Faixa A")
    private val b = PlaybackMemory.Item("content://x/b", "Faixa B")
    private val c = PlaybackMemory.Item("content://x/c", "Faixa C")

    @Test
    fun roundTrip() {
        val m = PlaybackMemory(listOf(a, b, c), index = 1, positionMs = 61_500, repeatTrack = true, speedPresetId = "slowed-reverb")
        assertEquals(m, PlaybackMemory.fromJson(m.toJson()))
    }

    @Test
    fun speedIsRememberedEvenWithoutQueue() {
        val empty = PlaybackMemory(speedPresetId = "nightcore")
        assertEquals("nightcore", PlaybackMemory.fromJson(empty.toJson()).speedPresetId)
        val gone = PlaybackMemory(listOf(a), speedPresetId = "slowed-reverb").keepOnly { false }
        assertTrue(gone.isEmpty)
        assertEquals("slowed-reverb", gone.speedPresetId)
        // memória antiga (N4.1c), sem velocidade: Normal
        assertEquals(SpeedChoice.NORMAL, PlaybackMemory.fromJson("""{"version":1,"items":[{"uri":"content://x/a"}]}""").speedPresetId)
    }

    @Test
    fun ambiencesAreRemembered() {
        val m = PlaybackMemory(listOf(PlaybackMemory.Item("content://x/a", "A")), speedPresetId = "slowed-reverb", ambienceIds = listOf("cassette", "rain"))
        assertEquals(m, PlaybackMemory.fromJson(m.toJson()))
        val gone = m.keepOnly { false }
        assertEquals(listOf("cassette", "rain"), gone.ambienceIds)
        assertEquals(listOf("cassette", "rain"), PlaybackMemory.fromJson(gone.toJson()).ambienceIds)
        // guardado antes da N4.6d: sem ambientes
        assertEquals(emptyList<String>(), PlaybackMemory.fromJson("""{"version":1,"speedPresetId":"nightcore","items":[{"uri":"content://x/a"}]}""").ambienceIds)
    }

    @Test
    fun theCustomEffectIsRemembered() {
        val custom = EffectChoice("slowed-reverb").withCustom(PlayerUiState().settings.copy(speed = 0.9, bassBoostDb = 4.0)).custom
        val m = PlaybackMemory(listOf(a), speedPresetId = "slowed-reverb", auto = false, custom = custom)
        assertEquals(m, PlaybackMemory.fromJson(m.toJson()))
        assertEquals("sem fila também", custom, PlaybackMemory.fromJson(m.keepOnly { false }.toJson()).custom)
        assertEquals("guardado antes da N5.3b", null, PlaybackMemory.fromJson("""{"version":1,"items":[{"uri":"content://x/a"}]}""").custom)
        assertEquals("estragado: vale o preset", null, PlaybackMemory.fromJson("""{"version":1,"custom":"???","items":[{"uri":"content://x/a"}]}""").custom)
    }

    @Test
    fun theSavedPresetIsRememberedWithItsMix() {
        val preset = CustomPreset("custom-1", "Meu", CustomPreset.SLOWED, "2026-07-01T10:20:30.400Z", CustomPreset.pure(PlayerUiState().settings.copy(speed = 0.8)))
        val m = PlaybackMemory(listOf(a), ambienceIds = listOf("rain"), auto = false, saved = preset)
        assertEquals(m, PlaybackMemory.fromJson(m.toJson()))
        assertEquals("sem fila também", preset, PlaybackMemory.fromJson(m.keepOnly { false }.toJson()).saved)
        assertEquals("estragado: vale o preset do catálogo", null, PlaybackMemory.fromJson("""{"version":1,"saved":"???","items":[{"uri":"content://x/a"}]}""").saved)
    }

    @Test
    fun crossfadeIsRememberedAndOffByDefault() {
        val on = PlaybackMemory(listOf(a), crossfade = CrossfadeSetting(true, 9))
        assertEquals(CrossfadeSetting(true, 9), PlaybackMemory.fromJson(on.toJson()).crossfade)
        assertEquals(CrossfadeSetting(true, 9), PlaybackMemory.fromJson(on.keepOnly { false }.toJson()).crossfade)
        assertEquals(CrossfadeSetting(), PlaybackMemory.fromJson("""{"version":1,"items":[{"uri":"content://x/a"}]}""").crossfade)
        assertEquals(12, PlaybackMemory.fromJson("""{"version":1,"crossfade":true,"crossfadeSeconds":50}""").crossfade.seconds)
    }

    @Test
    fun sameVolumeIsRememberedAndOnByDefault() {
        val off = PlaybackMemory(listOf(a), sameVolume = false)
        assertEquals(off, PlaybackMemory.fromJson(off.toJson()))
        assertEquals(false, PlaybackMemory.fromJson(off.keepOnly { false }.toJson()).sameVolume)
        assertTrue(PlaybackMemory().sameVolume)
        // guardado antes da N4.7b: ligado, como no app antigo
        assertTrue(PlaybackMemory.fromJson("""{"version":1,"items":[{"uri":"content://x/a"}]}""").sameVolume)
    }

    @Test
    fun anythingStrangeIsNothingSaved() {
        assertTrue(PlaybackMemory.fromJson(null).isEmpty)
        assertTrue(PlaybackMemory.fromJson("").isEmpty)
        assertTrue(PlaybackMemory.fromJson("{não é json").isEmpty)
        assertTrue(PlaybackMemory.fromJson("""{"version":99,"items":[{"uri":"content://x/a"}]}""").isEmpty)
        assertTrue(PlaybackMemory.fromJson("""{"version":1,"items":[]}""").isEmpty)
        // índice e posição fora do lugar são arrumados; título vazio ganha nome
        val fixed = PlaybackMemory.fromJson("""{"version":1,"index":9,"positionMs":-5,"items":[{"uri":"content://x/a","title":""},{"uri":" "}]}""")
        assertEquals(listOf(PlaybackMemory.Item("content://x/a", "Música sem nome")), fixed.items)
        assertEquals(0, fixed.index)
        assertEquals(0L, fixed.positionMs)
    }

    @Test
    fun dropsSongsThatCanNoLongerBeOpened() {
        val m = PlaybackMemory(listOf(a, b, c), index = 1, positionMs = 30_000)
        // a música atual continua: mantém a posição
        val keepCurrent = m.keepOnly { it != a.uri }
        assertEquals(listOf(b, c), keepCurrent.items)
        assertEquals(0, keepCurrent.index)
        assertEquals(30_000L, keepCurrent.positionMs)
        // a música atual sumiu: vai para a seguinte, do começo
        val skipCurrent = m.keepOnly { it != b.uri }
        assertEquals(listOf(a, c), skipCurrent.items)
        assertEquals(1, skipCurrent.index)
        assertEquals(0L, skipCurrent.positionMs)
        // sumiu a última: volta para a primeira
        assertEquals(0, PlaybackMemory(listOf(a, b, c), index = 2).keepOnly { it != c.uri }.index)
        assertTrue(m.keepOnly { false }.isEmpty)
    }

    @Test
    fun automaticIsRememberedAndOnByDefault() {
        assertTrue(PlaybackMemory.fromJson("""{"version":1,"items":[{"uri":"content://x/a"}]}""").auto)
        val off = PlaybackMemory(listOf(PlaybackMemory.Item("content://x/a", "A")), auto = false)
        assertEquals(false, PlaybackMemory.fromJson(off.toJson()).auto)
        assertEquals(false, off.keepOnly { false }.auto)
        assertEquals(false, PlaybackMemory.fromJson(PlaybackMemory(auto = false).toJson()).auto)
    }

    @Test
    fun shuffleOrderIsRemembered() {
        val items = listOf("c", "a", "d", "b").map { PlaybackMemory.Item("content://x/$it", it) }
        val m = PlaybackMemory(items = items, index = 0, originalOrder = listOf(1, 3, 0, 2))
        assertEquals(m, PlaybackMemory.fromJson(m.toJson()))
        // sem a "a", a ordem de antes fica b, c, d
        val kept = m.keepOnly { !it.endsWith("/a") }
        assertEquals(listOf("b", "c", "d"), kept.originalOrder!!.map { kept.items[it].title })
        // uma ordem que não bate com a fila é ignorada
        assertEquals(null, PlaybackMemory.fromJson(m.copy(originalOrder = listOf(1, 1, 0, 2)).toJson()).originalOrder)
        assertEquals(null, PlaybackMemory.fromJson(m.copy(originalOrder = null).toJson()).originalOrder)
    }
}
