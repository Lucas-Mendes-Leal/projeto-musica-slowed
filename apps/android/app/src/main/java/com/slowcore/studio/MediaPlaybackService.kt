package com.slowcore.studio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import java.util.concurrent.CopyOnWriteArraySet

class MediaPlaybackService : Service() {

    private var mediaSession: MediaSessionCompat? = null
    private var currentTitle: String = "SlowCore Studio"
    private var currentIsPlaying: Boolean = true
    private var currentIsLocalSource: Boolean = true
    private var isInForeground: Boolean = false
    private lateinit var artworkLoader: ArtworkLoader
    private var artworkUrl: String = ""
    private var artwork: Bitmap? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var audioFocusState: AudioFocusState = AudioFocusState()
    private var audioFocusRequest: AudioFocusRequest? = null
    private var noisyReceiverRegistered: Boolean = false

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                handleBecomingNoisy()
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        mainHandler.post {
            handleAudioFocusChange(focusChange)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        artworkLoader = ArtworkLoader(this)
        ContextCompat.registerReceiver(
            this,
            becomingNoisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyReceiverRegistered = true
        ensureNotificationChannel()
        val session = MediaSessionCompat(this, "SlowCoreMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    handlePlayRequested()
                }

                override fun onPause() {
                    handlePauseRequested()
                }

                override fun onStop() {
                    handleStopRequested()
                }

                // Etapa 10.8: barrinha de tempo e troca de música (notificação, bloqueio e fone)
                override fun onSeekTo(pos: Long) {
                    MediaControlBridge.dispatch(MediaCommandScript.seekCommand(pos))
                    // a barrinha já fica no ponto escolhido; a página confirma em seguida
                    updateDetails(details.copy(positionMs = pos, receivedAtMs = SystemClock.elapsedRealtime()))
                }

                override fun onSkipToNext() {
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_NEXT)
                }

                override fun onSkipToPrevious() {
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PREVIOUS)
                }

                // No Android 13+ os botões extras vêm da sessão, não da notificação
                override fun onCustomAction(action: String?, extras: Bundle?) {
                    when (action) {
                        ACTION_TOGGLE_REPEAT ->
                            MediaControlBridge.dispatch(MediaControlBridge.COMMAND_TOGGLE_REPEAT)
                        ACTION_STOP -> handleStopRequested()
                    }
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
        notifyPlaybackStateListeners()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                handleStopRequested()
                return START_NOT_STICKY
            }
            ACTION_PLAY -> {
                handlePlayRequested()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                handlePauseRequested()
                return START_NOT_STICKY
            }
            ACTION_NEXT -> {
                MediaControlBridge.dispatch(MediaControlBridge.COMMAND_NEXT)
                return START_NOT_STICKY
            }
            ACTION_PREVIOUS -> {
                MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PREVIOUS)
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_REPEAT -> {
                // a página troca e devolve o estado novo por notifyRepeatState
                MediaControlBridge.dispatch(MediaControlBridge.COMMAND_TOGGLE_REPEAT)
                return START_NOT_STICKY
            }
            else -> {
                val isLocal = intent?.getBooleanExtra(EXTRA_IS_LOCAL_SOURCE, currentIsLocalSource)
                    ?: currentIsLocalSource
                applyUpdate(
                    intent?.getStringExtra(EXTRA_TITLE).orEmpty(),
                    intent?.getBooleanExtra(EXTRA_IS_PLAYING, true) ?: true,
                    isLocal,
                )
                return START_NOT_STICKY
            }
        }
    }

    /** Atualiza título/estado e a notificação do serviço já em execução. */
    private fun applyUpdate(title: String, isPlaying: Boolean, isLocalSource: Boolean = currentIsLocalSource) {
        val rawTitle = title.trim()
        if (rawTitle.isNotEmpty()) {
            currentTitle = rawTitle
        } else if (currentTitle.isBlank()) {
            currentTitle = getString(R.string.app_name)
        }
        currentIsLocalSource = isLocalSource
        currentIsPlaying = isPlaying
        if (isPlaying) {
            if (AudioFocusPolicy.shouldManageSystemAudioFocus(isLocalSource)) {
                val decision = AudioFocusPolicy.onUserManualPlay(audioFocusState)
                audioFocusState = decision.state
                applyFocusActions(decision.actions)
                requestSystemAudioFocusIfNeeded()
            } else {
                abandonSystemAudioFocus()
            }
        } else if (!audioFocusState.pausedByTransientLoss) {
            val decision = AudioFocusPolicy.onUserManualPause(audioFocusState)
            audioFocusState = decision.state
            applyFocusActions(decision.actions)
        }
        if (isPlaying && sleepTimerState.mode == SleepTimerMode.END_OF_TRACK) {
            val (nextSleep, changedTrack) =
                SleepTimerLogic.evaluateTrackTitleChanged(sleepTimerState, currentTitle)
            if (changedTrack) {
                sleepTimerState = SleepTimerSnapshot.OFF
                sleepHandler.removeCallbacks(sleepTicker)
                MediaControlBridge.dispatch(MediaCommandScript.sleepStopCommand(0))
                notifySleepTimerListeners()
            } else if (nextSleep != sleepTimerState) {
                sleepTimerState = nextSleep
            }
        }
        refreshSessionAndNotification()
        notifyPlaybackStateListeners()
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        abandonSystemAudioFocus()
        sleepHandler.removeCallbacks(sleepTicker)
        mainHandler.removeCallbacksAndMessages(null)
        isInForeground = false
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        artworkLoader.close()
        notifyPlaybackStateListeners()
        super.onDestroy()
    }

    private fun handlePlayRequested() {
        currentIsPlaying = true
        if (AudioFocusPolicy.shouldManageSystemAudioFocus(currentIsLocalSource)) {
            val decision = AudioFocusPolicy.onUserManualPlay(audioFocusState)
            audioFocusState = decision.state
            applyFocusActions(decision.actions)
            requestSystemAudioFocusIfNeeded()
        }
        MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PLAY)
        refreshSessionAndNotification()
        notifyPlaybackStateListeners()
    }

    private fun handlePauseRequested() {
        currentIsPlaying = false
        val decision = AudioFocusPolicy.onUserManualPause(audioFocusState)
        audioFocusState = decision.state
        applyFocusActions(decision.actions)
        MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PAUSE)
        refreshSessionAndNotification()
        notifyPlaybackStateListeners()
    }

    private fun handleBecomingNoisy() {
        val decision = AudioFocusPolicy.onBecomingNoisy(audioFocusState, currentIsPlaying)
        audioFocusState = decision.state
        applyFocusActions(decision.actions)
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        if (!AudioFocusPolicy.shouldManageSystemAudioFocus(currentIsLocalSource)) return
        val decision = AudioFocusPolicy.onAudioFocusChange(audioFocusState, focusChange, currentIsPlaying)
        audioFocusState = decision.state
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
            releaseSystemAudioFocusHandle()
        }
        applyFocusActions(decision.actions)
    }

    private fun applyFocusActions(actions: List<AudioFocusAction>) {
        for (action in actions) {
            when (action) {
                AudioFocusAction.DUCK -> {
                    MediaControlBridge.dispatch(
                        MediaCommandScript.setDuckCommand(AudioFocusPolicy.DUCK_GAIN_PERCENT),
                    )
                }
                AudioFocusAction.UNDUCK -> {
                    MediaControlBridge.dispatch(
                        MediaCommandScript.setDuckCommand(AudioFocusPolicy.FULL_GAIN_PERCENT),
                    )
                }
                AudioFocusAction.PAUSE -> {
                    currentIsPlaying = false
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PAUSE)
                    refreshSessionAndNotification()
                    notifyPlaybackStateListeners()
                }
                AudioFocusAction.RESUME -> {
                    currentIsPlaying = true
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PLAY)
                    refreshSessionAndNotification()
                    notifyPlaybackStateListeners()
                }
            }
        }
    }

    private fun requestSystemAudioFocusIfNeeded() {
        if (!AudioFocusPolicy.shouldManageSystemAudioFocus(currentIsLocalSource)) {
            abandonSystemAudioFocus()
            return
        }
        if (audioFocusState.hasFocus) return
        val audioManager = getSystemService(AudioManager::class.java) ?: return
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(audioFocusChangeListener, mainHandler)
                .build()
                .also { audioFocusRequest = it }
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            )
        }
        if (granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            audioFocusState = AudioFocusPolicy.onFocusGranted(audioFocusState)
        }
    }

    private fun releaseSystemAudioFocusHandle() {
        val audioManager = getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { req ->
                runCatching { audioManager.abandonAudioFocusRequest(req) }
            }
            audioFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.abandonAudioFocus(audioFocusChangeListener) }
        }
    }

    private fun abandonSystemAudioFocus() {
        releaseSystemAudioFocusHandle()
        val decision = AudioFocusPolicy.onFocusAbandoned(audioFocusState)
        audioFocusState = decision.state
        applyFocusActions(decision.actions)
    }

    private fun handleStopRequested() {
        cancelSleepTimer()
        abandonSystemAudioFocus()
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

    /** Busca a capa nova fora da thread principal; enquanto não chega, fica sem capa. */
    private fun syncArtwork() {
        val url = details.artworkUrl
        if (url == artworkUrl) return
        artworkUrl = url
        artwork = null
        if (url.isEmpty()) return
        artworkLoader.load(url) { bitmap ->
            if (url == artworkUrl && activeInstance === this && isInForeground) {
                artwork = bitmap
                refreshSessionAndNotification()
            }
        }
    }

    private fun updateMediaSessionState() {
        val session = mediaSession ?: return
        syncArtwork()
        val info = details
        val now = SystemClock.elapsedRealtime()
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, currentTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, info.artist.ifEmpty { getString(R.string.app_name) })
                .apply {
                    if (info.canSeek) putLong(MediaMetadataCompat.METADATA_KEY_DURATION, info.durationMs)
                    artwork?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) }
                }
                .build(),
        )

        val state = if (currentIsPlaying) {
            PlaybackStateCompat.STATE_PLAYING
        } else {
            PlaybackStateCompat.STATE_PAUSED
        }
        var actions =
            PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_STOP or
                PlaybackStateCompat.ACTION_SET_REPEAT_MODE
        if (info.canSeek) actions = actions or PlaybackStateCompat.ACTION_SEEK_TO
        if (info.canNext) actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_NEXT
        if (info.canPrevious) actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS

        session.setRepeatMode(RepeatModeMapper.toSessionMode(repeatOn))

        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    state,
                    if (info.canSeek) info.positionAt(now) else PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                    if (currentIsPlaying) info.speed else 0f,
                    now,
                )
                .addCustomAction(
                    ACTION_TOGGLE_REPEAT,
                    getString(if (repeatOn) R.string.notif_repeat_on else R.string.notif_repeat_off),
                    if (repeatOn) R.drawable.ic_media_repeat_on else R.drawable.ic_media_repeat,
                )
                .addCustomAction(ACTION_STOP, getString(R.string.notif_stop), R.drawable.ic_media_stop)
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

        val baseStatusText = if (isPlaying) {
            getString(R.string.notif_playing_prefix, trackTitle)
        } else {
            getString(R.string.notif_paused_prefix, trackTitle)
        }
        val sleepSuffix = when (sleepTimerState.mode) {
            SleepTimerMode.DURATION -> getString(
                R.string.notif_sleep_suffix,
                SleepTimerLogic.formatRemaining(
                    sleepTimerState.remainingMs(SystemClock.elapsedRealtime()),
                ),
            )
            SleepTimerMode.END_OF_TRACK -> getString(R.string.notif_sleep_end)
            SleepTimerMode.OFF -> null
        }
        val statusText = if (sleepSuffix != null) "$baseStatusText · $sleepSuffix" else baseStatusText

        val info = details
        // fechada, a notificação mostra os três primeiros botões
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
            .setLargeIcon(artwork)
            .apply {
                if (info.canPrevious) {
                    addAction(
                        R.drawable.ic_media_previous,
                        getString(R.string.notif_previous),
                        buildServicePendingIntent(4, ACTION_PREVIOUS),
                    )
                }
                addAction(toggleIcon, toggleLabel, togglePending)
                if (info.canNext) {
                    addAction(
                        R.drawable.ic_media_next,
                        getString(R.string.notif_next),
                        buildServicePendingIntent(5, ACTION_NEXT),
                    )
                }
            }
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
        private const val ACTION_NEXT = "com.slowcore.studio.action.NEXT"
        private const val ACTION_PREVIOUS = "com.slowcore.studio.action.PREVIOUS"
        private const val ACTION_TOGGLE_REPEAT = "com.slowcore.studio.action.TOGGLE_REPEAT"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_IS_PLAYING = "extra_is_playing"
        private const val EXTRA_IS_LOCAL_SOURCE = "extra_is_local_source"

        private const val TAG = "SlowCoreMedia"

        /** Serviço em execução (acessado só na thread principal). */
        private var activeInstance: MediaPlaybackService? = null

        /**
         * Fase 10: repetição ligada na página que está tocando (música inteira ou trecho).
         * Fica aqui para a notificação nascer certa mesmo se o aviso chegar antes do serviço.
         */
        @Volatile
        private var repeatOn: Boolean = false

        /** Etapa 10.8: posição, duração e capa da página que está tocando. */
        @Volatile
        private var details: PlaybackDetails = PlaybackDetails.EMPTY

        fun updateDetails(next: PlaybackDetails) {
            details = next
            activeInstance?.let { service ->
                if (service.isInForeground) service.refreshSessionAndNotification()
            }
        }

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

        /** Fase 11: há uma sessão ativa do próprio SlowCore (tocando ou pausada)? */
        val hasAppSession: Boolean
            get() = activeInstance != null

        val currentTrackTitle: String
            get() = activeInstance?.currentTitle.orEmpty()

        private val playbackStateListeners = CopyOnWriteArraySet<() -> Unit>()
        private val sleepHandler = Handler(Looper.getMainLooper())
        private val sleepTimerListeners = CopyOnWriteArraySet<(SleepTimerSnapshot) -> Unit>()

        @Volatile
        private var sleepTimerState: SleepTimerSnapshot = SleepTimerSnapshot.OFF
        private var lastNotifHalfMinBucket: Long = -1L

        private val sleepTicker = object : Runnable {
            override fun run() {
                tickSleepTimer()
            }
        }

        private fun runOnSleepMain(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                action()
            } else {
                sleepHandler.post(action)
            }
        }

        private fun notifySleepTimerListeners() {
            val snapshot = sleepTimerState
            for (listener in sleepTimerListeners) {
                listener.invoke(snapshot)
            }
        }

        private fun refreshSleepNotificationIfForeground() {
            activeInstance?.let { service ->
                if (service.isInForeground) {
                    service.refreshSessionAndNotification()
                }
            }
        }

        fun getSleepTimerState(): SleepTimerSnapshot = sleepTimerState

        fun getSleepTimerJson(): String = sleepTimerState.toJson(SystemClock.elapsedRealtime())

        fun addSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) {
            sleepTimerListeners.add(listener)
        }

        fun removeSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) {
            sleepTimerListeners.remove(listener)
        }

        fun startSleepTimerMinutes(minutes: Int): Boolean {
            val now = SystemClock.elapsedRealtime()
            val next = SleepTimerLogic.startMinutes(minutes, now) ?: return false
            val wasFading = sleepTimerState.fadeStarted
            sleepTimerState = next
            lastNotifHalfMinBucket = -1L
            runOnSleepMain {
                if (wasFading) {
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_SLEEP_CANCEL)
                }
                sleepHandler.removeCallbacks(sleepTicker)
                sleepHandler.postDelayed(sleepTicker, 1_000L)
                refreshSleepNotificationIfForeground()
                notifySleepTimerListeners()
            }
            return true
        }

        fun startSleepTimerEndOfTrack(): Boolean {
            val wasFading = sleepTimerState.fadeStarted
            sleepTimerState = SleepTimerLogic.startEndOfTrack(currentTrackTitle)
            lastNotifHalfMinBucket = -1L
            runOnSleepMain {
                if (wasFading) {
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_SLEEP_CANCEL)
                }
                sleepHandler.removeCallbacks(sleepTicker)
                refreshSleepNotificationIfForeground()
                notifySleepTimerListeners()
            }
            return true
        }

        fun cancelSleepTimer(): Boolean {
            val wasActive = sleepTimerState.active
            val wasFading = sleepTimerState.fadeStarted
            sleepTimerState = SleepTimerSnapshot.OFF
            lastNotifHalfMinBucket = -1L
            runOnSleepMain {
                sleepHandler.removeCallbacks(sleepTicker)
                if (wasFading) {
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_SLEEP_CANCEL)
                }
                refreshSleepNotificationIfForeground()
                notifySleepTimerListeners()
            }
            return wasActive
        }

        fun notifyTrackEndedForSleepTimer(): Boolean {
            val (next, shouldStop) = SleepTimerLogic.evaluateTrackEnded(sleepTimerState)
            if (!shouldStop) return false
            sleepTimerState = next
            lastNotifHalfMinBucket = -1L
            runOnSleepMain {
                sleepHandler.removeCallbacks(sleepTicker)
                MediaControlBridge.dispatch(MediaCommandScript.sleepStopCommand(0))
                refreshSleepNotificationIfForeground()
                notifySleepTimerListeners()
            }
            return true
        }

        private fun tickSleepTimer() {
            val now = SystemClock.elapsedRealtime()
            val (next, action) = SleepTimerLogic.evaluateTick(sleepTimerState, now)
            sleepTimerState = next
            when (action) {
                SleepTimerTickAction.START_FADE -> {
                    val fadeSecs = SleepTimerLogic.fadeSecondsFor(next.remainingMs(now))
                    MediaControlBridge.dispatch(MediaCommandScript.sleepStopCommand(fadeSecs))
                    refreshSleepNotificationIfForeground()
                    notifySleepTimerListeners()
                    sleepHandler.postDelayed(sleepTicker, 1_000L)
                }
                SleepTimerTickAction.FINISH_PAUSE -> {
                    lastNotifHalfMinBucket = -1L
                    MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PAUSE)
                    refreshSleepNotificationIfForeground()
                    notifySleepTimerListeners()
                }
                SleepTimerTickAction.NONE -> {
                    if (next.mode == SleepTimerMode.DURATION) {
                        val rem = next.remainingMs(now)
                        val bucket = rem / 30_000L
                        if (bucket != lastNotifHalfMinBucket) {
                            lastNotifHalfMinBucket = bucket
                            refreshSleepNotificationIfForeground()
                        }
                        sleepHandler.postDelayed(sleepTicker, 1_000L)
                    }
                }
            }
        }

        fun addPlaybackStateListener(listener: () -> Unit) {
            playbackStateListeners.add(listener)
        }

        fun removePlaybackStateListener(listener: () -> Unit) {
            playbackStateListeners.remove(listener)
        }

        private fun notifyPlaybackStateListeners() {
            for (listener in playbackStateListeners) {
                listener.invoke()
            }
        }

        /**
         * Inicia o serviço de mídia ou atualiza o que já está rodando.
         * Com o serviço ativo (ex.: troca de faixa da fila com a tela desligada),
         * atualiza direto, sem novo startForegroundService — que o Android 12+
         * proíbe em segundo plano e derrubava o app.
         * Retorna false quando o sistema não permitiu iniciar (o áudio segue tocando).
         */
        fun startOrUpdate(
            context: Context,
            title: String,
            isPlaying: Boolean = true,
            isLocalSource: Boolean = true,
        ): Boolean {
            activeInstance?.let { service ->
                service.applyUpdate(title, isPlaying, isLocalSource)
                return true
            }
            val intent = Intent(context, MediaPlaybackService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_IS_PLAYING, isPlaying)
                putExtra(EXTRA_IS_LOCAL_SOURCE, isLocalSource)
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

        /**
         * Etapa 10.9: chamar com o app aberto. Se o serviço nasceu em segundo plano, o Android 15+
         * nega o som à próxima faixa do SoundCloud; refazer o startForeground com o app visível
         * devolve essa permissão.
         */
        fun renewFromVisibleApp() {
            val service = activeInstance ?: return
            if (!service.isInForeground) return
            service.isInForeground = false
            service.refreshSessionAndNotification()
        }

        fun stop(context: Context) {
            val intent = Intent(context, MediaPlaybackService::class.java)
            context.stopService(intent)
        }
    }
}
