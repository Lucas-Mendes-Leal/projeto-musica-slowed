package com.slowcore.nativo.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

/**
 * A ponte entre as telas em Compose e o [PlaybackService]: um MediaController, que é o mesmo
 * caminho da notificação e da tela bloqueada. As telas leem [state] e chamam os comandos.
 */
@OptIn(UnstableApi::class) // o PlaybackService usa a cadeia de áudio própria (API marcada como instável)
class PlayerConnection(context: Context) {
    private val appContext = context.applicationContext
    private val future = MediaController.Builder(
        appContext,
        SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java)),
    ).buildAsync()
    private var controller: MediaController? = null

    var state by mutableStateOf(PlayerUiState())
        private set

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    init {
        future.addListener(
            {
                val c = runCatching { future.get() }.getOrNull() ?: return@addListener
                controller = c
                c.addListener(listener)
                refresh()
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun refresh() {
        val c = controller ?: return
        state = PlayerUiState(
            connected = true,
            title = c.mediaMetadata.title?.toString().orEmpty(),
            isPlaying = c.isPlaying,
            positionMs = c.currentPosition,
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            index = c.currentMediaItemIndex,
            queueTitles = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaMetadata.title?.toString().orEmpty() },
        )
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() = controller?.seekToNextMediaItem()

    fun previous() = controller?.seekToPrevious()

    fun seekTo(positionMs: Long) = controller?.seekTo(positionMs)

    fun jumpTo(index: Int) {
        val c = controller ?: return
        c.seekTo(index, 0)
        c.play()
    }

    /** Troca a fila pelas músicas escolhidas no seletor do Android e começa a tocar. */
    fun playUris(uris: List<Uri>) {
        val c = controller ?: return
        if (uris.isEmpty()) return
        val items = uris.map { uri ->
            // guarda o acesso ao arquivo para a retomada (N4.1c)
            runCatching { appContext.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            MediaItem.Builder()
                .setUri(uri)
                .setMediaId(uri.toString())
                .setMediaMetadata(MediaMetadata.Builder().setTitle(PlayerFormat.titleFromFileName(displayName(uri))).build())
                .build()
        }
        c.setMediaItems(items)
        c.prepare()
        c.play()
    }

    private fun displayName(uri: Uri): String? =
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()

    fun release() {
        controller?.removeListener(listener)
        MediaController.releaseFuture(future)
        controller = null
    }
}
