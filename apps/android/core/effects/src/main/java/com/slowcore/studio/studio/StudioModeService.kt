package com.slowcore.studio.studio

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.slowcore.core.effects.R

/**
 * Serviço do Modo Estúdio (Etapa 5C.4.1): mantém a captura viva em primeiro plano, com
 * notificação "Desligar". O Android também mostra o ícone de captura na barra de status.
 */
class StudioModeService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var engine: StudioEngine? = null
    private var watcher: SourceSessionWatcher? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val running = engine
            if (running == null) {
                StudioMode.update(StudioMode.State(StudioMode.Status.OFF, StudioMode.state.semitones))
                stopSelf()
            } else {
                running.stop(StudioEngine.StopReason.USER)
            }
            return START_NOT_STICKY
        }
        if (intent == null || engine != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (engine == null) stopSelf()
            return START_NOT_STICKY
        }
        start(intent)
        return START_NOT_STICKY
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun start(intent: Intent) {
        val semitones = intent.getFloatExtra(StudioMode.EXTRA_SEMITONES, 0f)
        startInForeground()
        val sessionId = intent.getIntExtra(StudioMode.EXTRA_SESSION, 0)
        val resultCode = intent.getIntExtra(StudioMode.EXTRA_RESULT_CODE, 0)
        val data = IntentCompat.getParcelableExtra(intent, StudioMode.EXTRA_RESULT_DATA, Intent::class.java)
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val granted = runCatching { data?.let { manager.getMediaProjection(resultCode, it) } }
            .onFailure { Log.w(TAG, "Captura recusada pelo sistema", it) }
            .getOrNull()
        val audioAllowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted == null || sessionId <= 0 || !audioAllowed) {
            finish(StudioMode.Status.ERROR)
            return
        }
        projection = granted
        granted.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                engine?.stop(StudioEngine.StopReason.CAPTURE_ENDED)
            }
        }, main)
        // Etapa 5C.4.3: controle do app (bomba de buffer) e avisos de pause/troca de faixa do usuário
        val studio = StudioMode.state
        val sourceEvents = object : SourceSessionWatcher.Events {
            override fun onUserPaused() {
                engine?.onUserPaused()
            }

            override fun onUserPlayed() {
                engine?.onUserPlayed()
            }

            override fun onTrackChanged(naturalEnd: Boolean) {
                engine?.onTrackChanged(naturalEnd)
            }
        }
        val sourceWatcher = SourceSessionWatcher(this, studio.targetPackage, main, sourceEvents)
            .takeIf { it.attach() }
        watcher = sourceWatcher
        val vinyl = studio.vinylSpeed?.takeIf { sourceWatcher != null }
        if (studio.vinylSpeed != null && vinyl == null) StudioMode.update(studio.copy(vinylSpeed = null))
        val lowLatency = StudioModePlanner.prefersLowLatency(studio.targetPackage)
        val listener = object : StudioEngine.Listener {
            override fun onStarted(outputSessionId: Int) {
                StudioMode.update(
                    StudioMode.state.copy(status = StudioMode.Status.ON, outputSessionId = outputSessionId),
                )
            }

            override fun onStopped(reason: StudioEngine.StopReason) {
                val status = when (reason) {
                    StudioEngine.StopReason.USER -> StudioMode.Status.OFF
                    StudioEngine.StopReason.COPY_BLOCKED -> StudioMode.Status.COPY_BLOCKED
                    StudioEngine.StopReason.CAPTURE_ENDED -> StudioMode.Status.CAPTURE_ENDED
                    StudioEngine.StopReason.ERROR -> StudioMode.Status.ERROR
                }
                main.post { finish(status) }
            }
        }
        val created = StudioEngine(
            projection = granted,
            targetSessionId = sessionId,
            initialSemitones = semitones,
            initialVinylSpeed = vinyl,
            source = sourceWatcher,
            lowLatency = lowLatency,
            antiHissHz = StudioMode.antiHissHz,
            listener = listener,
        )
        engine = created
        StudioMode.engine = created
        created.start()
    }

    private fun finish(status: StudioMode.Status) {
        StudioMode.engine = null
        engine = null
        watcher?.detach()
        watcher = null
        StudioMode.update(StudioMode.state.copy(status = status, outputSessionId = null))
        projection?.let { runCatching { it.stop() } }
        projection = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** `adb shell dumpsys activity service com.slowcore.studio/.studio.StudioModeService` (5C.4.4). */
    override fun dump(fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        writer.println("Modo Estúdio: ${StudioMode.state}")
        writer.println("Medidas: ${engine?.stats}")
    }

    override fun onDestroy() {
        engine?.stop(StudioEngine.StopReason.USER)
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.studio_notif_channel), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) },
            )
        }
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, StudioModeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_local)
            .setContentTitle(getString(R.string.studio_notif_title))
            .setContentText(getString(R.string.studio_notif_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(getString(R.string.studio_notif_text)))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_media_stop, getString(R.string.studio_notif_stop), stopIntent)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "SlowCoreStudio"
        private const val CHANNEL_ID = "slowcore_studio_mode"
        private const val NOTIFICATION_ID = 1003
        private const val REQUEST_STOP = 30
        const val ACTION_STOP = "com.slowcore.studio.studio.STOP"
    }
}
