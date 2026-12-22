package com.slowcore.nativo.online

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.slowcore.nativo.MainActivity
import com.slowcore.nativo.R
import com.slowcore.nativo.playback.PlaybackCommands
import com.slowcore.nativo.playback.RepeatButton
import com.slowcore.studio.MediaControlBridge

/**
 * N5.6b: a notificação e a tela de bloqueio do site, à parte do tocador do app (outro canal e outro
 * número de notificação). Começa quando o site toca e acaba quando a página é fechada.
 */
@OptIn(UnstableApi::class) // SimpleBasePlayer e a notificação do Media3 são marcados como instáveis
class SiteSessionService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: SitePlayer
    private var shownRepeating = false

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            RepeatButton.accept(session, controller, packageName) ?: super.onConnect(session, controller)

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != PlaybackCommands.TOGGLE_REPEAT) return super.onCustomCommand(session, controller, customCommand, args)
            OnlineWeb.command(MediaControlBridge.COMMAND_TOGGLE_REPEAT) // a página responde com o estado novo
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(CHANNEL_ID)
                .setChannelName(R.string.site_channel_name)
                .build(),
        )
        player = SitePlayer()
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setId(SESSION_ID)
            .setSessionActivity(openApp)
            .setCallback(callback)
            .setMediaButtonPreferences(RepeatButton.of(this, OnlineWeb.repeating))
            .build()
            .also(::addSession)
        shownRepeating = OnlineWeb.repeating
        OnlineWeb.onStateChanged = {
            player.refresh()
            if (shownRepeating != OnlineWeb.repeating) {
                shownRepeating = OnlineWeb.repeating
                session?.setMediaButtonPreferences(RepeatButton.of(this, shownRepeating))
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!OnlineWeb.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        OnlineWeb.onStateChanged = null
        session?.run {
            release()
            player.release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 2002
        private const val CHANNEL_ID = "slowcore_site"
        private const val SESSION_ID = "site"

        fun start(context: Context) {
            runCatching { context.startService(Intent(context, SiteSessionService::class.java)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SiteSessionService::class.java))
        }
    }
}
