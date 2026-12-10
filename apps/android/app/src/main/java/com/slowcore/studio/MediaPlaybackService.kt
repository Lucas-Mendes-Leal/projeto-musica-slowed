package com.slowcore.studio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle

class MediaPlaybackService : Service() {

    private var mediaSession: MediaSessionCompat? = null
    private var currentTitle: String = "SlowCore Studio"
    private var currentIsPlaying: Boolean = true
    private var isInForeground: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        ensureNotificationChannel()
        val session = MediaSessionCompat(this, "SlowCoreMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    currentIsPlaying = true
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PLAY)
                    refreshSessionAndNotification()
                }

                override fun onPause() {
                    currentIsPlaying = false
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PAUSE)
                    refreshSessionAndNotification()
                }

                override fun onStop() {
                    handleStopRequested()
                }

                // Fase 10: tela de bloqueio, fone ou relógio pedindo repetir
                override fun onSetRepeatMode(repeatMode: Int) {
                    if (RepeatModeMapper.needsToggle(repeatMode, repeatOn)) {
                        MediaControlBridge.dispatch(MediaControlBridge.COMMAND_TOGGLE_REPEAT)
                    }
                }
            })
            isActive = true
        }
        mediaSession = session
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                handleStopRequested()
                return START_NOT_STICKY
            }
            ACTION_PLAY -> {
                currentIsPlaying = true
                MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PLAY)
                refreshSessionAndNotification()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                currentIsPlaying = false
                MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PAUSE)
                refreshSessionAndNotification()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_REPEAT -> {
                // a página troca e devolve o estado novo por notifyRepeatState
                MediaControlBridge.dispatch(MediaControlBridge.COMMAND_TOGGLE_REPEAT)
                return START_NOT_STICKY
            }
            else -> {
                applyUpdate(
                    intent?.getStringExtra(EXTRA_TITLE).orEmpty(),
                    intent?.getBooleanExtra(EXTRA_IS_PLAYING, true) ?: true,
                )
                return START_NOT_STICKY
            }
        }
    }

    /** Atualiza título/estado e a notificação do serviço já em execução. */
    private fun applyUpdate(title: String, isPlaying: Boolean) {
        val rawTitle = title.trim()
        if (rawTitle.isNotEmpty()) {
            currentTitle = rawTitle
        } else if (currentTitle.isBlank()) {
            currentTitle = getString(R.string.app_name)
        }
        currentIsPlaying = isPlaying
        refreshSessionAndNotification()
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        isInForeground = false
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private fun handleStopRequested() {
        MediaControlBridge.dispatch(MediaControlBridge.COMMAND_STOP)
        mediaSession?.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        isInForeground = false
        stopSelf()
    }

    private fun refreshSessionAndNotification() {
        updateMediaSessionState()
        val notification = buildNotification(currentTitle, currentIsPlaying)

        // Já em primeiro plano: só troca a notificação. Chamar startForeground de novo
        // com o app em segundo plano (tela desligada) é bloqueado no Android 12+.
        if (isInForeground) {
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
            return
        }
        isInForeground = true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateMediaSessionState() {
        val session = mediaSession ?: return
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, currentTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, getString(R.string.app_name))
                .build(),
        )

        val state = if (currentIsPlaying) {
            PlaybackStateCompat.STATE_PLAYING
        } else {
            PlaybackStateCompat.STATE_PAUSED
        }
        val actions =
            PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_STOP or
                PlaybackStateCompat.ACTION_SET_REPEAT_MODE

        session.setRepeatMode(RepeatModeMapper.toSessionMode(repeatOn))

        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                .build(),
        )
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildServicePendingIntent(requestCode: Int, action: String): PendingIntent {
        val intent = Intent(this, MediaPlaybackService::class.java).apply {
            this.action = action
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, requestCode, intent, flags)
        } else {
            PendingIntent.getService(this, requestCode, intent, flags)
        }
    }

    private fun buildNotification(trackTitle: String, isPlaying: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleAction = if (isPlaying) ACTION_PAUSE else ACTION_PLAY
        val toggleIcon = if (isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play
        val toggleLabel = if (isPlaying) {
            getString(R.string.notif_pause)
        } else {
            getString(R.string.notif_play)
        }
        val togglePending = buildServicePendingIntent(1, toggleAction)
        val stopPending = buildServicePendingIntent(2, ACTION_STOP)
        val repeatPending = buildServicePendingIntent(3, ACTION_TOGGLE_REPEAT)
        val repeatIcon = if (repeatOn) R.drawable.ic_media_repeat_on else R.drawable.ic_media_repeat
        val repeatLabel = getString(if (repeatOn) R.string.notif_repeat_on else R.string.notif_repeat_off)

        val statusText = if (isPlaying) {
            getString(R.string.notif_playing_prefix, trackTitle)
        } else {
            getString(R.string.notif_paused_prefix, trackTitle)
        }

        val style = MediaStyle().setShowActionsInCompactView(0, 1, 2)
        mediaSession?.sessionToken?.let { token ->
            style.setMediaSession(token)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_local)
            .setContentTitle(trackTitle)
            .setContentText(statusText)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(toggleIcon, toggleLabel, togglePending)
            .addAction(R.drawable.ic_media_stop, getString(R.string.notif_stop), stopPending)
            .addAction(repeatIcon, repeatLabel, repeatPending)
            .setStyle(style)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "slowcore_playback"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_START_OR_UPDATE = "com.slowcore.studio.action.START_OR_UPDATE"
        private const val ACTION_PLAY = "com.slowcore.studio.action.PLAY"
        private const val ACTION_PAUSE = "com.slowcore.studio.action.PAUSE"
        private const val ACTION_STOP = "com.slowcore.studio.action.STOP"
        private const val ACTION_TOGGLE_REPEAT = "com.slowcore.studio.action.TOGGLE_REPEAT"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_IS_PLAYING = "extra_is_playing"

        private const val TAG = "SlowCoreMedia"

        /** Serviço em execução (acessado só na thread principal). */
        private var activeInstance: MediaPlaybackService? = null

        /**
         * Fase 10: repetição ligada na página que está tocando (música inteira ou trecho).
         * Fica aqui para a notificação nascer certa mesmo se o aviso chegar antes do serviço.
         */
        @Volatile
        private var repeatOn: Boolean = false

        /** Fase 10: a página avisou que a repetição mudou; atualiza botão e tela de bloqueio. */
        fun updateRepeatState(on: Boolean) {
            if (repeatOn == on) return
            repeatOn = on
            activeInstance?.let { service ->
                if (service.isInForeground) service.refreshSessionAndNotification()
            }
        }

        /** Etapa 8.2: o player do próprio SlowCore está tocando? (a Bolha não chove por cima). */
        val isAppPlaying: Boolean
            get() = activeInstance?.currentIsPlaying == true

        /**
         * Inicia o serviço de mídia ou atualiza o que já está rodando.
         * Com o serviço ativo (ex.: troca de faixa da fila com a tela desligada),
         * atualiza direto, sem novo startForegroundService — que o Android 12+
         * proíbe em segundo plano e derrubava o app.
         * Retorna false quando o sistema não permitiu iniciar (o áudio segue tocando).
         */
        fun startOrUpdate(context: Context, title: String, isPlaying: Boolean = true): Boolean {
            activeInstance?.let { service ->
                service.applyUpdate(title, isPlaying)
                return true
            }
            val intent = Intent(context, MediaPlaybackService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_IS_PLAYING, isPlaying)
            }
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (error: IllegalStateException) {
                // Android 8+ bloqueia iniciar serviço em segundo plano
                // (no 12+ vem como ForegroundServiceStartNotAllowedException).
                Log.w(TAG, "Android bloqueou o serviço de mídia em segundo plano", error)
                false
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MediaPlaybackService::class.java)
            context.stopService(intent)
        }
    }
}
