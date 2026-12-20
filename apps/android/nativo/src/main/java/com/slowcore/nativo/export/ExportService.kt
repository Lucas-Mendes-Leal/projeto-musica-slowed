package com.slowcore.nativo.export

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.net.toUri
import com.slowcore.core.audio.RainTextures
import com.slowcore.core.audio.TrackAnalyzer
import com.slowcore.core.audio.TrackExporter
import com.slowcore.core.audio.WavFormat
import com.slowcore.core.presets.AutoBpm
import com.slowcore.nativo.MainActivity
import com.slowcore.nativo.R
import java.io.File

/**
 * N4.10c: gera o WAV fora da tela. É um serviço com notificação para terminar mesmo se a pessoa trocar de
 * app ou apagar a tela.
 */
class ExportService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    @Volatile private var cancelled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelled = true
            if (worker == null) stopSelf()
            return START_NOT_STICKY
        }
        val job = Exports.pending
        Exports.pending = null
        showNotification(job?.title.orEmpty(), 0) // o Android exige logo depois de começar
        if (worker != null) return START_NOT_STICKY
        if (job == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        cancelled = false
        worker = Thread({ work(job) }, "slowcore-export").apply { start() }
        return START_NOT_STICKY
    }

    /** O Android 15 limita o tempo deste tipo de serviço (horas). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelled = true
    }

    override fun onDestroy() {
        cancelled = true
        super.onDestroy()
    }

    private fun work(job: ExportJob) {
        // abaixo da linha do áudio, para a música que estiver tocando não falhar
        Process.setThreadPriority(BELOW_PLAYBACK)
        val awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "slowcore:export")
        awake.acquire(MAX_WORK_MS)
        val started = System.nanoTime()
        val result = try {
            export(job)
        } catch (_: TrackExporter.NoSpaceException) {
            ExportStatus.Failed(job.title, "Não há espaço livre suficiente no celular.")
        } catch (e: Exception) {
            Log.w(TAG, "não deu para exportar", e)
            ExportStatus.Failed(job.title, "Não deu para exportar esta música.")
        } finally {
            if (awake.isHeld) awake.release()
        }
        Log.i(TAG, "exportação: ${result?.javaClass?.simpleName ?: "cancelada"} em ${(System.nanoTime() - started) / 1_000_000} ms")
        main.post {
            worker = null
            Exports.status = result
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun export(job: ExportJob): ExportStatus? {
        var rhythm = job.rhythm
        var lufs = job.lufs
        if (job.needsAnalysis()) {
            report(job, analyzing = true, percent = 0)
            val got = TrackAnalyzer.analyze(this, job.uri.toUri(), isCancelled = { cancelled })
            if (cancelled) return null
            rhythm = got?.rhythm ?: rhythm
            lufs = got?.loudness?.lufs ?: lufs
        }
        val timbre = rhythm?.timbre?.let { AutoBpm.SpectralProfile(it.subBassPct, it.muddinessPct, it.sibilancePct, it.brightnessHz) }
        val settings = job.effect.engineFor(job.manualBpm ?: rhythm?.rhythm?.bpm, timbre)
        var last = -1
        fun progress(part: Float, from: Int, to: Int) {
            val percent = from + (part * (to - from)).toInt()
            if (percent == last) return
            last = percent
            report(job, analyzing = false, percent = percent)
        }
        val temp = File(cacheDir, TEMP_NAME)
        try {
            val rendered = TrackExporter.render(
                this, job.uri.toUri(), settings, temp, RainTextures.shared(this), lufs,
                onProgress = { progress(it, 0, RENDER_PERCENT) },
                isCancelled = { cancelled },
            ) ?: return null
            val name = WavFormat.fileName(job.title, job.effect.presetIds.first(), job.effect.presetIds.drop(1))
            val saved = MusicFolder.saveWav(this, name) { out ->
                TrackExporter.writeWav(rendered, out, { progress(it, RENDER_PERCENT, 100) }) { cancelled }
            } ?: return null
            return ExportStatus.Done(job.title, saved.fileName, saved.folder)
        } finally {
            temp.delete()
        }
    }

    private fun report(job: ExportJob, analyzing: Boolean, percent: Int) {
        main.post {
            if (worker == null) return@post
            Exports.status = ExportStatus.Running(job.title, analyzing, percent)
            showNotification(job.title, percent)
        }
    }

    private fun showNotification(title: String, percent: Int) {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Exportar música", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, ExportService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_export)
            .setContentTitle("Exportando para WAV")
            .setContentText(title)
            .setProgress(100, percent, percent == 0)
            .setContentIntent(open)
            .addAction(0, "Cancelar", cancel)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        const val ACTION_CANCEL = "slowcore.export.cancel"
        private const val TAG = "SlowCoreExport"
        private const val CHANNEL = "export"
        private const val NOTIFICATION_ID = 41
        private const val TEMP_NAME = "export.tmp"
        private const val RENDER_PERCENT = 90
        private const val MAX_WORK_MS = 60 * 60_000L
        private const val BELOW_PLAYBACK = 4
    }
}
