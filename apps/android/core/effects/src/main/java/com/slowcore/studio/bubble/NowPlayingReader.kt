package com.slowcore.studio.bubble

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import com.slowcore.studio.studio.StudioModePlanner

/**
 * Componente exigido pelo Android para um app ler as sessões de mídia de outros apps
 * (MediaSessionManager.getActiveSessions). O SlowCore não lê nem guarda notificações:
 * a permissão é opcional e serve só para saber o nome da música tocando.
 */
class MediaAccessListener : NotificationListenerService()

/** Lê a música tocando em outro app e pausa esse app (Etapa 5C.1). */
object NowPlayingReader {
    private const val TAG = "NowPlayingReader"

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun listenerComponent(context: Context): ComponentName =
        ComponentName(context, MediaAccessListener::class.java)

    /** Sessão escolhida + dados dela; null sem a permissão opcional ou sem música. */
    fun read(context: Context): Pair<MediaController, NowPlayingInfo>? {
        if (!hasAccess(context)) return null
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return null
        val controllers = try {
            manager.getActiveSessions(listenerComponent(context))
        } catch (e: SecurityException) {
            Log.w(TAG, "Sem acesso às sessões de mídia", e)
            return null
        }
        val pairs = controllers.map { it to describe(it) }
        return WebHandoffPlanner.pickSession(pairs, context.packageName) { it.second }
    }

    /**
     * Etapa 5C.4.2: velocidade escolhida no app [packageName] (ex.: 0,75× no YouTube), lida do
     * PlaybackState. null sem a permissão opcional, sem a sessão ou com o app pausado.
     */
    fun readSpeed(context: Context, packageName: String?): Float? {
        if (!hasAccess(context)) return null
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return null
        val controllers = try {
            manager.getActiveSessions(listenerComponent(context))
        } catch (e: SecurityException) {
            return null
        }
        val controller = controllers.firstOrNull { packageName != null && it.packageName == packageName }
            ?: controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING && it.packageName != context.packageName }
            ?: return null
        val state = controller.playbackState ?: return null
        return StudioModePlanner.usableAppSpeed(state.state == PlaybackState.STATE_PLAYING, state.playbackSpeed)
    }

    /**
     * Pausa o app de música antes de abrir a versão do SlowCore, para os dois não tocarem juntos.
     * Com a sessão em mãos usa o controle dela; sem a permissão, manda a tecla de mídia "pausar".
     */
    fun pause(context: Context, controller: MediaController?) {
        if (controller != null) {
            runCatching { controller.transportControls.pause() }
                .onFailure { Log.w(TAG, "Falha ao pausar ${controller.packageName}", it) }
            return
        }
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (!audio.isMusicActive) return
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
    }

    private fun describe(controller: MediaController): NowPlayingInfo {
        val metadata = controller.metadata
        val state = controller.playbackState
        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        return NowPlayingInfo(
            packageName = controller.packageName,
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
            isPlaying = isPlaying,
            positionMs = state?.let {
                WebHandoffPlanner.estimatePositionMs(
                    reportedPositionMs = it.position,
                    lastUpdateMs = it.lastPositionUpdateTime,
                    nowMs = SystemClock.elapsedRealtime(),
                    speed = it.playbackSpeed,
                    isPlaying = isPlaying,
                )
            },
            durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 },
        )
    }
}
