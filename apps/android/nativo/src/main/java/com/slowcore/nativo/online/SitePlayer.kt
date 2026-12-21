package com.slowcore.nativo.online

import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.slowcore.studio.MediaCommandScript
import com.slowcore.studio.MediaControlBridge

/**
 * N5.6b: o site visto pela notificação e pela tela de bloqueio. Não toca nada: mostra o que a página
 * contou ([OnlineWeb]) e manda os botões para ela, pelos mesmos comandos do app antigo.
 */
@OptIn(UnstableApi::class) // SimpleBasePlayer e a notificação do Media3 são marcados como instáveis
class SitePlayer : SimpleBasePlayer(Looper.getMainLooper()) {

    fun refresh() = invalidateState()

    override fun getState(): State {
        val details = OnlineWeb.details
        val playing = OnlineWeb.isPlaying
        val title = OnlineWeb.title.ifBlank { "Online" }
        val commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_STOP,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_METADATA,
            Player.COMMAND_GET_TIMELINE,
        )
        if (details.canSeek) commands.add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        if (details.canNext) commands.addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        if (details.canPrevious) commands.addAll(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        val builder = State.Builder()
            .setAvailableCommands(commands.build())
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        if (!OnlineWeb.hasPage) return builder.setPlaybackState(Player.STATE_IDLE).build()
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(details.artist.ifBlank { null })
            .setArtworkUri(safeArtwork(details.artworkUrl))
            .build()
        val item = MediaItemData.Builder(ITEM_ID)
            .setMediaItem(MediaItem.Builder().setMediaId(ITEM_ID).setMediaMetadata(metadata).build())
            .setDurationUs(if (details.canSeek) details.durationMs * 1000 else C.TIME_UNSET)
            .setIsSeekable(details.canSeek)
            .build()
        return builder
            .setPlaybackState(Player.STATE_READY)
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs { OnlineWeb.details.positionAt(SystemClock.elapsedRealtime()) }
            .setPlaybackParameters(PlaybackParameters(details.speed))
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        OnlineWeb.command(if (playWhenReady) MediaControlBridge.COMMAND_PLAY else MediaControlBridge.COMMAND_PAUSE)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        OnlineWeb.command(
            when (seekCommand) {
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> MediaControlBridge.COMMAND_NEXT
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> MediaControlBridge.COMMAND_PREVIOUS
                else -> MediaCommandScript.seekCommand(positionMs)
            },
        )
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        OnlineWeb.command(MediaControlBridge.COMMAND_PAUSE)
        return Futures.immediateVoidFuture()
    }

    private companion object {
        const val ITEM_ID = "site"
        val ARTWORK_HOSTS = listOf("ytimg.com", "ggpht.com", "googleusercontent.com", "sndcdn.com", "bcbits.com")

        /** Só capas https dos sites conhecidos vão para a notificação. */
        fun safeArtwork(url: String): Uri? {
            val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
            val host = uri.host?.lowercase() ?: return null
            if (uri.scheme != "https" || ARTWORK_HOSTS.none { host == it || host.endsWith(".$it") }) return null
            return uri
        }
    }
}
