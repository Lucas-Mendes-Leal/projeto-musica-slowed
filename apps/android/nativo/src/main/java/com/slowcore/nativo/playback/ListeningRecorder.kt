package com.slowcore.nativo.playback

import android.content.Context
import android.util.Log
import com.slowcore.nativo.library.LibraryFiles
import com.slowcore.studio.playlist.ListeningChunk
import com.slowcore.studio.playlist.ListeningTracker
import com.slowcore.studio.playlist.PersonalPlaylistManager
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * N5.5a: guarda no histórico o que o tocador toca, no formato do app antigo, só no aparelho. As músicas abertas direto
 * do celular, fora da biblioteca, não entram. As contas são na linha do tocador; o disco, numa linha só dela.
 */
class ListeningRecorder(private val context: Context) {
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-history") }
    private val tracker = ListeningTracker(FLUSH_SECONDS) { chunk -> writer.execute { write(chunk) } }
    private var rate = 1.0
    private var durationSeconds = 0.0

    fun track(uri: String?) = tracker.track(uri)

    /** O efeito e a velocidade de agora em diante. */
    fun effect(choice: EffectChoice, comparing: Boolean, rate: Double) {
        if (comparing || choice.isOriginal) {
            tracker.effect(ListeningTracker.ORIGINAL_ID, ListeningTracker.ORIGINAL_LABEL)
        } else {
            tracker.effect(choice.historyId, choice.title)
        }
        this.rate = rate
    }

    fun at(isPlaying: Boolean, positionMs: Long, durationSeconds: Double?) {
        if (durationSeconds != null) this.durationSeconds = durationSeconds
        tracker.at(isPlaying, positionMs / 1000.0, this.durationSeconds, rate)
    }

    /** Pulou, voltou no trecho ou acabou: vale até [fromMs]. */
    fun jump(isPlaying: Boolean, fromMs: Long, toMs: Long) {
        at(isPlaying, fromMs, null)
        tracker.jump(toMs / 1000.0)
    }

    /** O que falta ainda é guardado, mesmo com o tocador fechando. */
    fun release() {
        tracker.flush()
        writer.shutdown()
    }

    private fun write(chunk: ListeningChunk) {
        runCatching {
            val file = LibraryFiles.fileOf(chunk.trackId, PersonalPlaylistManager.playlistDir(context)) ?: return
            val track = PersonalPlaylistManager.getStore(context).list().firstOrNull { it.fileName == file.name } ?: return
            if (chunk.counted) PersonalPlaylistManager.recordTrackPlay(context, track.id)
            PersonalPlaylistManager.recordListeningSession(
                context,
                JSONObject()
                    .put("trackId", track.id)
                    .put("effectId", chunk.effectId)
                    .put("effectLabel", chunk.effectLabel)
                    .put("listenedSeconds", chunk.seconds)
                    .put("incrementPlayCount", chunk.counted)
                    .toString(),
            )
        }.onFailure { Log.w("SlowCoreHistory", "não deu para guardar: ${it.javaClass.simpleName}") }
    }

    private companion object {
        /** Menos idas ao disco que no app antigo (15 s); ao pausar, trocar e fechar também guarda. */
        const val FLUSH_SECONDS = 60.0
    }
}
