package com.slowcore.nativo.online

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.webkit.JavascriptInterface
import android.widget.Toast
import com.slowcore.nativo.discover.Discover
import com.slowcore.nativo.download.Downloads
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.EffectState
import com.slowcore.studio.PlaybackDetails
import com.slowcore.studio.SharedPresetStore

/**
 * N5.6a: a ponte `SlowCoreAndroid` que o script do site chama (mesmos nomes do app antigo,
 * `SlowCoreJsBridge`). Os métodos rodam numa linha do WebView: o que mexe na tela vai para a principal.
 * O que o script trata como opcional e ainda não existe aqui (baixar, rádio, timer) chega na N5.6d e na N5.6e.
 * N5.6b: os detalhes da música vão para a notificação ([SitePlayer]).
 */
class SiteBridge(private val app: Context) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun notifyPlaybackState(isPlaying: Boolean, title: String) {
        main.post { OnlineWeb.playbackChanged(isPlaying, title) }
    }

    @JavascriptInterface
    fun notifyRepeatState(on: Boolean) {
        main.post { OnlineWeb.repeatChanged(on) }
    }

    @JavascriptInterface
    fun notifyPlaybackDetails(json: String) {
        val details = PlaybackDetails.parse(json, SystemClock.elapsedRealtime()) ?: return
        main.post { OnlineWeb.detailsChanged(details) }
    }

    @JavascriptInterface
    fun notifyEffectState(json: String) {
        val state = EffectState.parse(json) ?: return
        main.post { OnlineWeb.effectChanged(state) }
    }

    /** Os presets salvos no Estúdio valem no site; o site só lê. */
    @JavascriptInterface
    fun loadCustomPresetsJson(): String = SharedPresetStore.load(app)

    @JavascriptInterface
    fun saveCustomPresetsJson(json: String): Boolean = false

    @JavascriptInterface
    fun consumePendingHandoff(pageUrl: String?): String = OnlineWeb.consumeHandoff(pageUrl)

    /** N5.6d: o botão "Guardar rádio" da página manda a fila "A seguir" do YouTube Music. */
    @JavascriptInterface
    fun saveRadioQueue(payloadJson: String): Boolean {
        val saved = PersonalPlaylistManager.saveRadioQueueJson(app, payloadJson)
        main.post {
            val message = if (saved != null) "Rádio guardada (${saved.tracks.size} músicas) para ver sem internet." else "Abra a fila “A seguir” no YT Music para guardar a rádio."
            Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
            if (saved != null) Discover.get(app).reload()
        }
        return saved != null
    }

    /** O som da chuva para o ambiente do site. */
    // ---- N5.6e: baixar a música aberta, pôr numa playlist e o timer de sono ----

    @JavascriptInterface
    fun getYoutubeDownloadStatusJson(): String = PersonalPlaylistManager.getState().toJsonString()

    @JavascriptInterface
    fun isYoutubeVideoInPlaylist(url: String): Boolean = PersonalPlaylistManager.isVideoInPlaylist(app, url)

    @JavascriptInterface
    fun startYoutubeAudioDownload(url: String, preferredTitle: String): Boolean {
        val busy = PersonalPlaylistManager.getState().busy
        main.post {
            if (!busy) Downloads.start(app, url, preferredTitle)
            Toast.makeText(app, if (busy) "Já tem um download em andamento." else "Baixando música...", Toast.LENGTH_SHORT).show()
        }
        return !busy
    }

    @JavascriptInterface
    fun openAddToPlaylistDialog(trackRef: String): Boolean {
        val track = PersonalPlaylistManager.resolveDownloadedTrack(app, trackRef) ?: return false
        main.post { OnlineWeb.addToPlaylistTrackId = track.id }
        return true
    }

    @JavascriptInterface
    fun getSleepTimerJson(): String = SiteSleep.json()

    @JavascriptInterface
    fun startSleepTimerMinutes(minutes: Int): Boolean = SiteSleep.startMinutes(minutes)

    @JavascriptInterface
    fun startSleepTimerEndOfTrack(): Boolean {
        main.post { SiteSleep.startEndOfTrack() }
        return true
    }

    @JavascriptInterface
    fun cancelSleepTimer(): Boolean = SiteSleep.cancel()

    @JavascriptInterface
    fun notifyTrackEnded(): Boolean = SiteSleep.trackEnded()

    @JavascriptInterface
    fun readTextureBase64(fileName: String?): String {
        if (fileName == null || fileName !in RAIN_FILES) return ""
        return runCatching {
            app.assets.open("textures/$fileName").use { Base64.encodeToString(it.readBytes(), Base64.NO_WRAP) }
        }.getOrDefault("")
    }

    @JavascriptInterface
    fun switchTab(tab: String) {
        main.post { OnlineWeb.switchTab(tab) }
    }

    private companion object {
        val RAIN_FILES = setOf("rain-calm.ogg", "rain-storm.ogg")
    }
}
