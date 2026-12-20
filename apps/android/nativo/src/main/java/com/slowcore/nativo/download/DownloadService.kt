package com.slowcore.nativo.download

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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.slowcore.nativo.MainActivity
import com.slowcore.nativo.R
import com.slowcore.studio.playlist.DownloadProgressState
import com.slowcore.studio.playlist.DownloadStage
import com.slowcore.studio.playlist.PersonalPlaylistManager

/**
 * N5.2f: enquanto o `PersonalPlaylistManager` baixa, mantém o app vivo com o andamento na barra, para o Android não
 * encerrar o download quando a pessoa troca de app ou apaga a tela.
 */
class DownloadService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val listener: () -> Unit = { main.post(::follow) }
    private var awake: PowerManager.WakeLock? = null
    private var lastStart = 0
    private var shown: Pair<DownloadStage, Int>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "slowcore:download")
            .apply { acquire(MAX_WORK_MS) }
        PersonalPlaylistManager.addListener(listener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        if (intent?.action == ACTION_CANCEL) Downloads.cancel()
        else showNotification(PersonalPlaylistManager.getState()) // o Android exige logo depois de começar
        follow()
        return START_NOT_STICKY
    }

    /** O Android 15 limita o tempo deste tipo de serviço (horas). */
    override fun onTimeout(startId: Int, fgsType: Int) = Downloads.cancel()

    override fun onDestroy() {
        PersonalPlaylistManager.removeListener(listener)
        awake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun follow() {
        val state = PersonalPlaylistManager.getState()
        if (state.busy) {
            if (shown != state.stage to state.progressPercent) showNotification(state)
            return
        }
        shown = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStart) // se outro download acabou de ser pedido, o serviço continua para ele
    }

    private fun showNotification(state: DownloadProgressState) {
        shown = state.stage to state.progressPercent
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Baixar música", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val updating = state.stage == DownloadStage.UPDATING_ENGINE
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(if (updating) "SlowCore" else "Baixando do YouTube")
            .setContentText(state.message)
            .setProgress(100, state.progressPercent, state.progressPercent == 0)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply {
                if (updating) return@apply // a atualização não para no meio
                val cancel = Intent(this@DownloadService, DownloadService::class.java).setAction(ACTION_CANCEL)
                addAction(0, "Cancelar", PendingIntent.getService(this@DownloadService, 1, cancel, PendingIntent.FLAG_IMMUTABLE))
            }
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private companion object {
        const val ACTION_CANCEL = "slowcore.download.cancel"
        const val CHANNEL = "download"
        const val NOTIFICATION_ID = 42
        const val MAX_WORK_MS = 60 * 60_000L
    }
}
