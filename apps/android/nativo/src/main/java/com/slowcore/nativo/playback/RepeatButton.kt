package com.slowcore.nativo.playback

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import com.slowcore.nativo.R

/**
 * N7.1b: "Repetir" na notificação e na tela de bloqueio, no tocador do app e no site da aba Online, como no
 * app antigo. É um comando próprio porque o painel de mídia do Android só mostra botões extras desse tipo.
 */
@OptIn(UnstableApi::class) // os botões da notificação do Media3 são marcados como instáveis
object RepeatButton {
    private val command = SessionCommand(PlaybackCommands.TOGGLE_REPEAT, Bundle.EMPTY)

    fun of(context: Context, on: Boolean): List<CommandButton> = listOf(
        CommandButton.Builder(if (on) CommandButton.ICON_REPEAT_ONE else CommandButton.ICON_REPEAT_OFF)
            .setDisplayName(context.getString(if (on) R.string.notif_repeat_on else R.string.notif_repeat_off))
            .setSessionCommand(command)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build(),
    )

    /** Para o site: os comandos de sempre e o de repetir, só para o próprio app (a notificação é dele). */
    fun accept(session: MediaSession, controller: MediaSession.ControllerInfo, packageName: String): MediaSession.ConnectionResult? {
        if (controller.packageName != packageName) return null
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(command).build())
            .build()
    }
}
