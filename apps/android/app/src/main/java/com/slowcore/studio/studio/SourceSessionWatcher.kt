package com.slowcore.studio.studio

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.slowcore.studio.bubble.NowPlayingReader
import com.slowcore.studio.bubble.WebHandoffPlanner

/**
 * Etapa 5C.4.3: controla o app de música pela sessão de mídia dele (acesso opcional "ver a
 * música") para a bomba de buffer, e avisa quando o **usuário** pausa, dá play ou troca de faixa.
 * Os comandos do próprio SlowCore são reconhecidos por alguns segundos e não contam como do usuário.
 */
class SourceSessionWatcher(
    private val context: Context,
    private val packageName: String?,
    private val handler: Handler,
    private val events: Events,
) : StudioEngine.SourceControl {

    interface Events {
        fun onUserPaused()

        fun onUserPlayed()

        fun onTrackChanged(naturalEnd: Boolean)
    }

    private var controller: MediaController? = null
    private var lastTrackKey: String? = null
    private var lastState: PlaybackState? = null
    private var lastDurationMs: Long? = null

    @Volatile
    private var ourPauseUntil = 0L

    @Volatile
    private var ourPlayUntil = 0L

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val now = SystemClock.elapsedRealtime()
            when (state?.state) {
                PlaybackState.STATE_PAUSED, PlaybackState.STATE_STOPPED ->
                    if (now > ourPauseUntil && lastState?.state == PlaybackState.STATE_PLAYING) events.onUserPaused()
                PlaybackState.STATE_PLAYING ->
                    if (now > ourPlayUntil && lastState?.state != PlaybackState.STATE_PLAYING) events.onUserPlayed()
                else -> Unit // carregando, avançando etc.: não mexe na bomba
            }
            lastState = state
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            val key = trackKey(metadata)
            val previous = lastTrackKey
            if (key != null && previous != null && key != previous) {
                val position = lastState?.let { estimatePosition(it) }
                events.onTrackChanged(VinylPlan.isNaturalEnd(position, lastDurationMs))
            }
            if (key != null) lastTrackKey = key
            lastDurationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 } ?: lastDurationMs
        }
    }

    /** Liga ao app tocando. false = sem o acesso opcional ou sem sessão de mídia do app. */
    fun attach(): Boolean {
        if (!NowPlayingReader.hasAccess(context)) return false
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return false
        val sessions = try {
            manager.getActiveSessions(NowPlayingReader.listenerComponent(context))
        } catch (e: SecurityException) {
            return false
        }
        val found = sessions.firstOrNull { packageName != null && it.packageName == packageName }
            ?: sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING && it.packageName != context.packageName }
            ?: return false
        controller = found
        lastState = found.playbackState
        lastTrackKey = trackKey(found.metadata)
        lastDurationMs = found.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }
        found.registerCallback(callback, handler)
        return true
    }

    fun detach() {
        controller?.unregisterCallback(callback)
        controller = null
    }

    override fun pause() {
        ourPauseUntil = SystemClock.elapsedRealtime() + OWN_COMMAND_WINDOW_MS
        handler.post {
            runCatching { controller?.transportControls?.pause() }.onFailure { Log.w(TAG, "pausar falhou", it) }
        }
    }

    override fun play() {
        ourPlayUntil = SystemClock.elapsedRealtime() + OWN_COMMAND_WINDOW_MS
        handler.post {
            runCatching { controller?.transportControls?.play() }.onFailure { Log.w(TAG, "retomar falhou", it) }
        }
    }

    private fun estimatePosition(state: PlaybackState): Long = WebHandoffPlanner.estimatePositionMs(
        reportedPositionMs = state.position,
        lastUpdateMs = state.lastPositionUpdateTime,
        nowMs = SystemClock.elapsedRealtime(),
        speed = state.playbackSpeed,
        isPlaying = state.state == PlaybackState.STATE_PLAYING,
    ) ?: state.position

    private fun trackKey(metadata: MediaMetadata?): String? {
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return null
        return title + "\u0000" + (metadata.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "")
    }

    private companion object {
        const val TAG = "SlowCoreStudio"
        const val OWN_COMMAND_WINDOW_MS = 2_500L
    }
}
