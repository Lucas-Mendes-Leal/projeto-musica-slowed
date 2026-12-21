package com.slowcore.nativo.download

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.slowcore.studio.playlist.DownloadProgressState
import com.slowcore.studio.playlist.DownloadStage
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.YouTubeUrlValidator
import com.slowcore.studio.playlist.YouTubeValidationResult
import java.util.concurrent.Executors

/**
 * N5.2f: baixar do YouTube, um por vez. Quem baixa é o mesmo `PersonalPlaylistManager` do app antigo; aqui ficam o
 * estado para a tela e o [DownloadService], que segura o download com o app fora da tela.
 */
object Downloads {
    /** O que a tela mostra. Muda só na linha da tela. */
    var status by mutableStateOf(DownloadProgressState())
        private set

    /** A janela de baixar está aberta: o resultado aparece nela, sem aviso solto. */
    internal var watched = false

    private val main = Handler(Looper.getMainLooper())
    // conferir se a música já existe lê o disco; cancelar espera o programa do baixador fechar
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-download").apply { isDaemon = true } }
    private var appContext: Context? = null
    private val ticks = DownloadTicks(PersonalPlaylistManager::getState)

    init {
        PersonalPlaylistManager.addListener { if (ticks.changed()) main.post(::refresh) }
    }

    /** [title]: o nome que o site mostra, para a música não ficar com o nome cru do vídeo. */
    fun start(context: Context, link: String, title: String = "") = run(context) { app ->
        offlineMessage(
            YouTubeUrlValidator.validate(link),
            isOnline = { PersonalPlaylistManager.hasInternetConnection(app) },
            isSaved = { PersonalPlaylistManager.isVideoInPlaylist(app, link) },
        )?.let { return@run DownloadProgressState(DownloadStage.ERROR, message = it, errorMessage = it) }
        PersonalPlaylistManager.startDownload(app, link, title)
        null
    }

    /** O YouTube muda e o baixador fica velho: busca a versão nova dele. */
    fun updateEngine(context: Context) = run(context) { app ->
        PersonalPlaylistManager.updateEngine(app)
        null
    }

    fun cancel() = worker.execute { PersonalPlaylistManager.cancelDownload() }

    /** A pessoa já viu o resultado. */
    fun clear() {
        if (!status.busy) status = DownloadProgressState()
    }

    /** [action] devolve uma mensagem só desta tela, ou null se o estado é o do gerenciador. */
    private fun run(context: Context, action: (Context) -> DownloadProgressState?) {
        if (status.busy) return
        val app = context.applicationContext
        appContext = app
        status = DownloadProgressState(DownloadStage.INITIALIZING, message = "Preparando...", busy = true)
        worker.execute {
            val own = action(app)
            main.post {
                if (own != null) status = own else refresh()
                if (PersonalPlaylistManager.getState().busy) {
                    try {
                        ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
                    } catch (e: IllegalStateException) { // o app saiu da tela neste instante: baixa sem o aviso
                        Log.w(TAG, "sem o aviso na barra: ${e.javaClass.simpleName}")
                    }
                }
            }
        }
    }

    private fun refresh() {
        val next = PersonalPlaylistManager.getState()
        if (next == status) return
        if (next.stage != status.stage) Log.i(TAG, "${next.stage}: ${next.message.substringBefore(':')}")
        status = next
        val ended = next.stage == DownloadStage.DONE || next.stage == DownloadStage.ERROR
        if (ended && !watched) appContext?.let { Toast.makeText(it, next.message, Toast.LENGTH_LONG).show() }
    }

    private const val TAG = "SlowCoreDownload"
}

internal const val OFFLINE = "Sem internet. Conecte o celular e tente de novo."

/** Sem internet, o baixador só desiste depois de várias tentativas: avisa na hora. */
internal fun offlineMessage(link: YouTubeValidationResult, isOnline: () -> Boolean, isSaved: () -> Boolean): String? =
    if (link is YouTubeValidationResult.Valid && !isOnline() && !isSaved()) OFFLINE else null

/** Separa os avisos do andamento do download dos outros avisos do gerenciador, que chegam todos pelo mesmo lugar. */
internal class DownloadTicks(private val state: () -> DownloadProgressState) {
    private var last = state()

    /** O estado do download mudou desde a última pergunta? */
    @Synchronized
    fun changed(): Boolean {
        val now = state()
        return (now !== last).also { last = now }
    }

    /** As músicas podem ter mudado? O andamento, várias vezes por segundo, não mexe nelas; só o fim. */
    @Synchronized
    fun songsMayHaveChanged(): Boolean = !changed() || last.stage == DownloadStage.DONE
}
