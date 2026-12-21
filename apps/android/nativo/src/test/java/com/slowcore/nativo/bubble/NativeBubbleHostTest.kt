package com.slowcore.nativo.bubble

import com.slowcore.studio.bubble.BubbleAutoShow
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.studio.SleepTimerMode
import com.slowcore.studio.bubble.KnownPlayers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NativeBubbleHostTest {
    private val ambiences = PresetCatalog.ambienceGroups.values.flatten()
    private val rain = ambiences.first()

    private fun blockedFor(selected: List<String>) =
        ambiences.filter { AmbienceMix.chipStatus(selected, it).disabled }.toSet()

    @Test
    fun theOriginalSoundIsTheBubblesNormal() {
        val state = NativeBubbleHost.effectStateOf(PlayerUiState())
        assertEquals("normal", state.presetId)
        assertFalse(state.enabled)
        assertEquals(1f, state.speed)
        assertEquals(emptyList<String>(), state.ambiences)
        assertEquals(blockedFor(emptyList()), state.blockedAmbiences.keys)
    }

    @Test
    fun aSpeedWithAnAmbienceShowsBothAndTheSameBlockedChipsAsTheStudio() {
        val state = NativeBubbleHost.effectStateOf(PlayerUiState(speedPresetId = "nightcore", ambienceIds = listOf(rain), rate = 1.2799))
        assertEquals("nightcore", state.presetId)
        assertTrue(state.enabled)
        assertEquals(1.28f, state.speed)
        assertEquals(listOf(rain), state.ambiences)
        assertEquals(blockedFor(listOf(rain)), state.blockedAmbiences.keys)
        assertEquals("0.85x", NativeBubbleHost.effectStateOf(PlayerUiState(speedPresetId = "slowed-reverb", rate = 0.85)).speedLabel)
    }

    @Test
    fun anAmbienceAloneIsNormalPlusTheAmbience() {
        val state = NativeBubbleHost.effectStateOf(PlayerUiState(ambienceIds = listOf(rain)))
        assertEquals("normal", state.presetId)
        assertTrue(state.enabled)
        assertEquals(listOf(rain), state.ambiences)
    }

    @Test
    fun theFineTuneTakesNoAmbienceAndComparingIsTheOriginal() {
        val custom = NativeBubbleHost.effectStateOf(PlayerUiState(isCustom = true, rate = 0.9))
        assertEquals("custom", custom.presetId)
        assertEquals(ambiences.toSet(), custom.blockedAmbiences.keys)
        assertEquals(NativeBubbleHost.MIX_REQUIRES_SPEED_REASON, custom.blockedReason(rain))

        val comparing = NativeBubbleHost.effectStateOf(PlayerUiState(speedPresetId = "nightcore", rate = 1.28, comparing = true))
        assertFalse(comparing.enabled)
        assertEquals("normal", comparing.presetId)
        assertEquals(1f, comparing.speed)
    }

    @Test
    fun theTimerGoesToTheBubbleWithTheSongOfTheEndOfTrack() {
        val sleep = NativeBubbleHost.sleepOf(PlayerUiState(title = "Uma música", sleepMode = SleepTimerMode.END_OF_TRACK))
        assertEquals(SleepTimerMode.END_OF_TRACK, sleep.mode)
        assertEquals("Uma música", sleep.armedTrackTitle)
        val minutes = NativeBubbleHost.sleepOf(PlayerUiState(sleepMode = SleepTimerMode.DURATION, sleepEndElapsedMs = 90_000, sleepTotalMs = 60_000))
        assertEquals(30_000, minutes.remainingMs(60_000))
    }

    /** Sem o `<queries>`, o Android 11+ esconde o nome dos players e a Bolha não sabe quem toca (como no app antigo). */
    @Test
    fun theManifestListsTheKnownPlayers() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val queries = manifest.substringAfter("<queries>").substringBefore("</queries>")
        val declared = Regex("""<package android:name="([\w.]+)"""").findAll(queries).map { it.groupValues[1] }.toSet()
        assertEquals(KnownPlayers.packages, declared)
    }

    @Test
    fun theEndOfTheQueueClosesTheBubbleThatOpenedByItself() {
        val playing = PlayerUiState(queueTitles = listOf("a", "b"), isPlaying = true)
        assertTrue(playing.hasSession)
        // pausada continua com música: a Bolha fica
        assertTrue(playing.copy(isPlaying = false).hasSession)
        val ended = playing.copy(isPlaying = false, ended = true)
        assertFalse(ended.hasSession)
        assertTrue(BubbleAutoShow.shouldCloseOnPlaybackEnded(openedAutomatically = true, hasAppSession = ended.hasSession))
        assertFalse(BubbleAutoShow.shouldCloseOnPlaybackEnded(openedAutomatically = false, hasAppSession = ended.hasSession))
        assertFalse(PlayerUiState().hasSession)
    }
}
