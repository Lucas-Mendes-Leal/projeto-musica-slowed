package com.slowcore.studio

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFocusPolicyTest {

    @Test
    fun managesSystemAudioFocusOnlyForLocalSourceToProtectChromiumWebVideo() {
        assertTrue(AudioFocusPolicy.shouldManageSystemAudioFocus(isLocalSource = true))
        assertFalse(AudioFocusPolicy.shouldManageSystemAudioFocus(isLocalSource = false))
    }

    @Test
    fun becomingNoisyPausesWhenPlayingAndNeverAutoResumes() {
        val initial = AudioFocusState(hasFocus = true, pausedByTransientLoss = false, isDucked = false)

        val decision = AudioFocusPolicy.onBecomingNoisy(initial, isPlaying = true)
        assertEquals(listOf(AudioFocusAction.PAUSE), decision.actions)
        assertFalse(decision.state.pausedByTransientLoss)

        // Mesmo que chegue novo AUDIOFOCUS_GAIN depois, não deve retomar sozinho após tirar o fone
        val gainAfterNoisy = AudioFocusPolicy.onAudioFocusChange(
            decision.state,
            AudioManager.AUDIOFOCUS_GAIN,
            isPlaying = false,
        )
        assertTrue(gainAfterNoisy.actions.isEmpty())
    }

    @Test
    fun becomingNoisyDoesNothingWhenAlreadyPausedAndStillRestoresDuckIfNeeded() {
        val paused = AudioFocusState(hasFocus = true, pausedByTransientLoss = false, isDucked = false)
        val silent = AudioFocusPolicy.onBecomingNoisy(paused, isPlaying = false)
        assertTrue(silent.actions.isEmpty())

        val duckedPlaying = AudioFocusState(hasFocus = true, isDucked = true)
        val noisyWhileDucked = AudioFocusPolicy.onBecomingNoisy(duckedPlaying, isPlaying = true)
        assertEquals(listOf(AudioFocusAction.UNDUCK, AudioFocusAction.PAUSE), noisyWhileDucked.actions)
        assertFalse(noisyWhileDucked.state.isDucked)
    }

    @Test
    fun transientLossPausesAndAutoResumesOnlyWhenUserDidNotPauseManually() {
        val playing = AudioFocusPolicy.onFocusGranted(AudioFocusState())
        val loss = AudioFocusPolicy.onAudioFocusChange(
            playing,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            isPlaying = true,
        )
        assertEquals(listOf(AudioFocusAction.PAUSE), loss.actions)
        assertTrue(loss.state.pausedByTransientLoss)
        assertFalse(loss.state.hasFocus)

        val gain = AudioFocusPolicy.onAudioFocusChange(
            loss.state,
            AudioManager.AUDIOFOCUS_GAIN,
            isPlaying = false,
        )
        assertEquals(listOf(AudioFocusAction.RESUME), gain.actions)
        assertTrue(gain.state.hasFocus)
        assertFalse(gain.state.pausedByTransientLoss)
    }

    @Test
    fun manualPauseDuringTransientLossCancelsAutoResume() {
        val afterTransient = AudioFocusPolicy.onAudioFocusChange(
            AudioFocusPolicy.onFocusGranted(AudioFocusState()),
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            isPlaying = true,
        ).state

        val afterManualPause = AudioFocusPolicy.onUserManualPause(afterTransient).state
        assertFalse(afterManualPause.pausedByTransientLoss)

        val gain = AudioFocusPolicy.onAudioFocusChange(
            afterManualPause,
            AudioManager.AUDIOFOCUS_GAIN,
            isPlaying = false,
        )
        assertTrue(gain.actions.isEmpty())
    }

    @Test
    fun permanentLossPausesAndDoesNotAutoResumeOnSubsequentGain() {
        val playing = AudioFocusPolicy.onFocusGranted(AudioFocusState())
        val loss = AudioFocusPolicy.onAudioFocusChange(
            playing,
            AudioManager.AUDIOFOCUS_LOSS,
            isPlaying = true,
        )
        assertEquals(listOf(AudioFocusAction.PAUSE), loss.actions)
        assertFalse(loss.state.pausedByTransientLoss)
        assertFalse(loss.state.hasFocus)

        val laterGain = AudioFocusPolicy.onAudioFocusChange(
            loss.state,
            AudioManager.AUDIOFOCUS_GAIN,
            isPlaying = false,
        )
        assertTrue(laterGain.actions.isEmpty())
    }

    @Test
    fun canDuckLowersVolumeWithoutPausingAndRestoresOnGain() {
        val playing = AudioFocusPolicy.onFocusGranted(AudioFocusState())
        val duck = AudioFocusPolicy.onAudioFocusChange(
            playing,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            isPlaying = true,
        )
        assertEquals(listOf(AudioFocusAction.DUCK), duck.actions)
        assertTrue(duck.state.isDucked)
        assertFalse(duck.state.pausedByTransientLoss)

        val gain = AudioFocusPolicy.onAudioFocusChange(
            duck.state,
            AudioManager.AUDIOFOCUS_GAIN,
            isPlaying = true,
        )
        assertEquals(listOf(AudioFocusAction.UNDUCK), gain.actions)
        assertFalse(gain.state.isDucked)
    }

    @Test
    fun duckFollowedByTransientLossUnducksBeforePausingAndResumesFullVolumeOnGain() {
        val ducked = AudioFocusPolicy.onAudioFocusChange(
            AudioFocusPolicy.onFocusGranted(AudioFocusState()),
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            isPlaying = true,
        ).state

        val transient = AudioFocusPolicy.onAudioFocusChange(
            ducked,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            isPlaying = true,
        )
        assertEquals(listOf(AudioFocusAction.UNDUCK, AudioFocusAction.PAUSE), transient.actions)
        assertFalse(transient.state.isDucked)
        assertTrue(transient.state.pausedByTransientLoss)

        val gain = AudioFocusPolicy.onAudioFocusChange(
            transient.state,
            AudioManager.AUDIOFOCUS_GAIN,
            isPlaying = false,
        )
        assertEquals(listOf(AudioFocusAction.RESUME), gain.actions)
    }
}
