package com.slowcore.studio

import android.content.Context
import android.content.Intent
import com.slowcore.studio.bubble.BubbleHost
import com.slowcore.studio.bubble.WebHandoff

/**
 * N3.2b: a Bolha ligada ao app antigo. Os comandos vão para a página no WebView
 * ([MediaControlBridge] + [MediaCommandScript]); tocador e timer vêm do [MediaPlaybackService];
 * a passagem de outro app abre a [MainActivity] na aba de ouvir na web.
 */
object LegacyBubbleHost : BubbleHost {
    override val effectState: EffectState get() = MediaControlBridge.effectState
    override fun addEffectStateListener(listener: (EffectState) -> Unit) = MediaControlBridge.addEffectStateListener(listener)
    override fun removeEffectStateListener(listener: (EffectState) -> Unit) = MediaControlBridge.removeEffectStateListener(listener)

    override fun setPreset(presetId: String): Boolean =
        MediaCommandScript.setPresetCommand(presetId)?.let { MediaControlBridge.dispatch(it) } ?: false

    override fun toggleAmbience(ambienceId: String): Boolean =
        MediaCommandScript.toggleAmbienceCommand(ambienceId)?.let { MediaControlBridge.dispatch(it) } ?: false

    override val hasAppSession: Boolean get() = MediaPlaybackService.hasAppSession
    override val isAppPlaying: Boolean get() = MediaPlaybackService.isAppPlaying
    override val currentTrackTitle: String get() = MediaPlaybackService.currentTrackTitle
    override fun addPlaybackStateListener(listener: () -> Unit) = MediaPlaybackService.addPlaybackStateListener(listener)
    override fun removePlaybackStateListener(listener: () -> Unit) = MediaPlaybackService.removePlaybackStateListener(listener)

    override fun getSleepTimerState(): SleepTimerSnapshot = MediaPlaybackService.getSleepTimerState()
    override fun addSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) = MediaPlaybackService.addSleepTimerListener(listener)
    override fun removeSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) = MediaPlaybackService.removeSleepTimerListener(listener)
    override fun startSleepTimerMinutes(minutes: Int): Boolean = MediaPlaybackService.startSleepTimerMinutes(minutes)
    override fun startSleepTimerEndOfTrack(): Boolean = MediaPlaybackService.startSleepTimerEndOfTrack()
    override fun cancelSleepTimer(): Boolean = MediaPlaybackService.cancelSleepTimer()

    override fun openWebHandoff(context: Context, handoff: WebHandoff, label: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_WEB_HANDOFF)
            putExtra(MainActivity.EXTRA_HANDOFF_URL, handoff.url)
            putExtra(MainActivity.EXTRA_HANDOFF_PRESET, handoff.presetId)
            putExtra(MainActivity.EXTRA_HANDOFF_LABEL, label)
            handoff.ambienceId?.let { putExtra(MainActivity.EXTRA_HANDOFF_AMBIENCE, it) }
            handoff.secondAmbienceId?.let { putExtra(MainActivity.EXTRA_HANDOFF_SECOND_AMBIENCE, it) }
            putExtra(MainActivity.EXTRA_HANDOFF_QUERY, handoff.query)
            putExtra(MainActivity.EXTRA_HANDOFF_AUTOPLAY, handoff.autoplayFirstResult)
            handoff.resumeAtMs?.let { putExtra(MainActivity.EXTRA_HANDOFF_RESUME_MS, it) }
            handoff.expectedDurationMs?.let { putExtra(MainActivity.EXTRA_HANDOFF_DURATION_MS, it) }
        }
        context.startActivity(intent)
    }
}
