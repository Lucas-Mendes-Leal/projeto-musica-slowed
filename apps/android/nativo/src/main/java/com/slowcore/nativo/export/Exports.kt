package com.slowcore.nativo.export

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.slowcore.core.audio.TrackRhythm
import com.slowcore.nativo.playback.EffectChoice

/** A música a exportar e o que já se sabe dela (o que faltar, a exportação mede antes). */
data class ExportJob(
    val uri: String,
    val title: String,
    val effect: EffectChoice,
    val manualBpm: Int? = null,
    val rhythm: TrackRhythm.Result? = null,
    val lufs: Double? = null,
) {
    /** Falta medir a música: o ritmo para o Automático, ou o volume para a chuva. */
    fun needsAnalysis(): Boolean =
        effect.autoActive && rhythm == null || lufs == null && effect.engine.let { it.rainLevel > 0 || it.stormLevel > 0 }
}

sealed interface ExportStatus {
    val title: String

    data class Running(override val title: String, val analyzing: Boolean, val percent: Int) : ExportStatus
    data class Done(override val title: String, val fileName: String, val folder: String) : ExportStatus
    data class Failed(override val title: String, val message: String) : ExportStatus
}

/** Uma exportação por vez: a tela lê [status], o [ExportService] trabalha (o estado muda só na linha principal). */
object Exports {
    var status by mutableStateOf<ExportStatus?>(null)
        internal set

    internal var pending: ExportJob? = null

    val running: Boolean get() = status is ExportStatus.Running

    /** False se já há uma exportação em andamento. */
    fun start(context: Context, job: ExportJob): Boolean {
        if (running) return false
        pending = job
        status = ExportStatus.Running(job.title, analyzing = job.needsAnalysis(), percent = 0)
        return try {
            ContextCompat.startForegroundService(context, Intent(context, ExportService::class.java))
            true
        } catch (_: IllegalStateException) { // o app não está à vista: o Android não deixa começar
            pending = null
            status = null
            false
        }
    }

    fun cancel(context: Context) {
        if (running) context.startService(Intent(context, ExportService::class.java).setAction(ExportService.ACTION_CANCEL))
    }

    /** A pessoa já viu o resultado. */
    fun clear() {
        if (!running) status = null
    }
}
