package com.slowcore.nativo.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.slowcore.core.audio.EngineProcessor
import com.slowcore.core.audio.RainTextures
import com.slowcore.core.audio.SlowCoreAudio
import com.slowcore.nativo.MainActivity
import com.slowcore.studio.LoopRange
import com.slowcore.studio.LoopSection
import com.slowcore.studio.LoopState
import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerMode
import com.slowcore.studio.SleepTimerSnapshot
import com.slowcore.studio.SleepTimerTickAction

/**
 * O serviço de música do app nativo. Um ExoPlayer com o motor do SlowCore (`:core:audio`) e uma
 * sessão de mídia, de onde saem a notificação, a tela bloqueada e os botões do fone (N4.1a).
 * N4.1c: lembra a fila e a posição para continuar ao reabrir, repete um trecho (A–B) e tem o
 * timer para dormir com o volume baixando aos poucos (regras de `:core:data`).
 * N4.2b: velocidade do motor pelo preset de velocidade, com a sessão contando a velocidade real.
 * N4.7b: "mesmo volume" entre as músicas ([SameVolumeLibrary]), ligado por padrão.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var processor: EngineProcessor
    private lateinit var reporting: SpeedReportingPlayer
    private lateinit var sameVolume: SameVolumeLibrary
    private var effect = EffectChoice()
    private val handler = Handler(Looper.getMainLooper())

    private var loop = LoopState.EMPTY
    private var sectionMessage: PlayerMessage? = null

    private var sleep = SleepTimerSnapshot.OFF
    private var fadeStartElapsedMs = 0L
    private var fadeDurationMs = 0L

    override fun onCreate() {
        super.onCreate()
        processor = EngineProcessor(RainTextures(assets, cacheDir))
        sameVolume = SameVolumeLibrary(this) {
            // a música atual pode ter acabado de ser medida, já tocando: desliza devagar para o volume dela
            processor.refreshTrackGain(EngineProcessor.LATE_GLIDE_SECONDS)
            publishExtras()
        }
        processor.trackGain = sameVolume::gainFor
        player = ExoPlayer.Builder(this, SlowCoreAudio.renderersFactory(this, processor))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(listener)
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        reporting = SpeedReportingPlayer(player)
        session = MediaSession.Builder(this, reporting)
            .setSessionActivity(openApp)
            .setCallback(callback)
            .build()
        restore()
        publishExtras()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Fechar o app pelos recentes só para o serviço se nada estiver tocando. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        save()
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        save()
        handler.removeCallbacksAndMessages(null)
        sameVolume.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    // ---- comandos da tela ----

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            // os comandos próprios valem só para o próprio app (a notificação usa os padrões)
            if (controller.packageName != packageName) return super.onConnect(session, controller)
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            PlaybackCommands.ALL.forEach { commands.add(SessionCommand(it, Bundle.EMPTY)) }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands.build())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val ok = when (customCommand.customAction) {
                PlaybackCommands.SET_SECTION -> setSection(
                    args.getDouble(PlaybackCommands.ARG_START_S, Double.NaN),
                    args.getDouble(PlaybackCommands.ARG_END_S, Double.NaN),
                    args.getBoolean(PlaybackCommands.ARG_ACTIVE),
                )
                PlaybackCommands.CLEAR_SECTION -> setLoopSection(null, false).let { true }
                PlaybackCommands.SLEEP_MINUTES -> startSleepMinutes(args.getInt(PlaybackCommands.ARG_MINUTES))
                PlaybackCommands.SLEEP_END_OF_TRACK -> startSleepEndOfTrack().let { true }
                PlaybackCommands.SLEEP_CANCEL -> cancelSleep().let { true }
                PlaybackCommands.SET_SPEED -> setSpeed(args.getString(PlaybackCommands.ARG_PRESET))
                PlaybackCommands.TOGGLE_AMBIENCE -> toggleAmbience(args.getString(PlaybackCommands.ARG_AMBIENCE))
                PlaybackCommands.SET_SAME_VOLUME -> setSameVolume(args.getBoolean(PlaybackCommands.ARG_ENABLED, true)).let { true }
                else -> false
            }
            return Futures.immediateFuture(SessionResult(if (ok) SessionResult.RESULT_SUCCESS else SessionError.ERROR_BAD_VALUE))
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // o trecho é da música em que foi marcado
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && loop.section != null) setLoopSection(null, false)
            measureQueue()
            publishExtras()
            save()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            armSectionMessage() // a fila mudou: o índice da música pode ter mudado
            measureQueue()
            save()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            // arrastou para fora do trecho ligado: volta para o começo dele, como no app antigo
            val section = loop.activeSection ?: return
            if (reason == Player.DISCONTINUITY_REASON_SEEK && LoopRange.isOutsideSection(newPosition.positionMs / 1000.0, section)) {
                player.seekTo((section.start * 1000).toLong())
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) scheduleTick() else save()
        }

        override fun onRepeatModeChanged(repeatMode: Int) = save()

        /** Arquivo apagado ou sem acesso: sai da fila e a próxima continua (em vez de travar). */
        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "não deu para tocar (código ${error.errorCode}): ${error.errorCodeName}")
            if (PlaybackErrors.dropFromQueue(error.errorCode) && player.mediaItemCount > 0) {
                player.removeMediaItem(player.currentMediaItemIndex)
                if (player.mediaItemCount > 0) player.prepare()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // timer "fim da música": o player parou no fim da faixa
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                val (next, stop) = SleepTimerLogic.evaluateTrackEnded(sleep)
                if (stop) {
                    sleep = next
                    player.pauseAtEndOfMediaItems = false
                    publishExtras()
                }
            }
        }
    }

    // ---- repetir trecho (A–B) ----

    private fun durationSeconds(): Double? = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { it / 1000.0 }

    private fun setSection(start: Double, end: Double, active: Boolean): Boolean {
        val section = LoopRange.normalizeSection(start, end, durationSeconds()) ?: return false
        setLoopSection(section, active)
        if (active && LoopRange.isOutsideSection(player.currentPosition / 1000.0, section)) {
            player.seekTo((section.start * 1000).toLong())
        }
        return true
    }

    private fun setLoopSection(section: LoopSection?, active: Boolean) {
        loop = loop.copy(section = section, sectionActive = section != null && active)
        armSectionMessage()
        publishExtras()
    }

    /** Uma mensagem do ExoPlayer no fim do trecho: chegou lá, volta para o começo. */
    private fun armSectionMessage() {
        sectionMessage?.cancel()
        sectionMessage = null
        val section = loop.activeSection ?: return
        if (player.mediaItemCount == 0) return
        val durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val endMs = minOf(
            ((section.end - LoopRange.SECTION_END_MARGIN_SECONDS) * 1000).toLong(),
            durationMs - END_GUARD_MS,
        ).coerceAtLeast(0)
        sectionMessage = player.createMessage { _, _ ->
            val current = loop.activeSection ?: return@createMessage
            player.seekTo((current.start * 1000).toLong())
        }
            .setLooper(Looper.getMainLooper())
            .setPosition(player.currentMediaItemIndex, endMs)
            .setDeleteAfterDelivery(false)
            .send()
    }

    // ---- timer para dormir ----

    private fun startSleepMinutes(minutes: Int): Boolean {
        val next = SleepTimerLogic.startMinutes(minutes, SystemClock.elapsedRealtime()) ?: return false
        restoreVolume()
        player.pauseAtEndOfMediaItems = false
        sleep = next
        scheduleTick()
        publishExtras()
        return true
    }

    private fun startSleepEndOfTrack() {
        restoreVolume()
        sleep = SleepTimerLogic.startEndOfTrack(player.mediaMetadata.title?.toString().orEmpty())
        player.pauseAtEndOfMediaItems = true // o Media3 para sozinho no fim da faixa
        publishExtras()
    }

    private fun cancelSleep() {
        sleep = SleepTimerSnapshot.OFF
        player.pauseAtEndOfMediaItems = false
        restoreVolume()
        publishExtras()
    }

    private fun restoreVolume() {
        fadeStartElapsedMs = 0
        fadeDurationMs = 0
        player.volume = 1f
    }

    private val tick = object : Runnable {
        override fun run() {
            onTick()
            if (sleep.mode == SleepTimerMode.DURATION || player.isPlaying) handler.postDelayed(this, TICK_MS)
        }
    }

    private fun scheduleTick() {
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private var lastSaveElapsedMs = 0L

    private fun onTick() {
        val now = SystemClock.elapsedRealtime()
        if (player.isPlaying && now - lastSaveElapsedMs >= SAVE_EVERY_MS) save()
        if (sleep.mode != SleepTimerMode.DURATION) return
        val (next, action) = SleepTimerLogic.evaluateTick(sleep, now)
        when (action) {
            SleepTimerTickAction.START_FADE -> {
                fadeStartElapsedMs = now
                fadeDurationMs = SleepFade.durationFor(sleep.remainingMs(now))
                sleep = next
                publishExtras()
            }
            SleepTimerTickAction.FINISH_PAUSE -> {
                sleep = next
                player.pause()
                restoreVolume()
                publishExtras()
                return
            }
            SleepTimerTickAction.NONE -> sleep = next
        }
        if (sleep.fadeStarted && fadeDurationMs > 0) {
            player.volume = SleepFade.volumeAt(now - fadeStartElapsedMs, fadeDurationMs)
        }
    }

    // ---- velocidade (N4.2b) e ambientes (N4.6d) ----

    private fun setSpeed(presetId: String?): Boolean {
        if (SpeedChoice.options.none { it.id == presetId }) return false
        applyEffect(effect.withSpeed(presetId!!))
        save()
        return true
    }

    private fun toggleAmbience(ambienceId: String?): Boolean {
        val next = ambienceId?.let { effect.toggle(it) } ?: return false
        applyEffect(next)
        save()
        return true
    }

    private fun applyEffect(choice: EffectChoice) {
        effect = choice
        processor.setSettings(choice.engine) // velocidade, tom e efeitos do preset com os ambientes
        reporting.setRate(choice.speed.rate)
        Log.i(TAG, "efeito: ${choice.speedId} ${choice.ambiences}")
        publishExtras()
    }

    // ---- mesmo volume (N4.7b) ----

    private fun setSameVolume(enabled: Boolean) {
        sameVolume.enabled = enabled
        processor.refreshTrackGain() // desliza em 30 ms, como o app antigo ao ligar ou desligar
        Log.i(TAG, "mesmo volume: ${if (enabled) "ligado" else "desligado"}")
        publishExtras()
        save()
    }

    /** Mede a música atual primeiro, depois as seguintes e por fim as anteriores. */
    private fun measureQueue() {
        val count = player.mediaItemCount
        if (count == 0) return
        val current = player.currentMediaItemIndex.coerceIn(0, count - 1)
        val order = (current until count) + (0 until current)
        sameVolume.want(order.map { player.getMediaItemAt(it).mediaId })
    }

    // ---- estado para a tela ----

    private fun publishExtras() {
        val extras = Bundle().apply {
            loop.section?.let {
                putDouble(PlaybackCommands.EXTRA_SECTION_START_S, it.start)
                putDouble(PlaybackCommands.EXTRA_SECTION_END_S, it.end)
            }
            putBoolean(PlaybackCommands.EXTRA_SECTION_ACTIVE, loop.sectionActive)
            putString(PlaybackCommands.EXTRA_SLEEP_MODE, sleep.modeWireValue())
            putLong(PlaybackCommands.EXTRA_SLEEP_END_ELAPSED_MS, sleep.endAtElapsedMs)
            putBoolean(PlaybackCommands.EXTRA_SLEEP_FADING, sleep.fadeStarted)
            putString(PlaybackCommands.EXTRA_SPEED_PRESET, effect.speedId)
            putStringArrayList(PlaybackCommands.EXTRA_AMBIENCES, ArrayList(effect.ambiences))
            putBoolean(PlaybackCommands.EXTRA_SAME_VOLUME, sameVolume.enabled)
            sameVolume.gainDbFor(player.currentMediaItem?.mediaId)?.let { putDouble(PlaybackCommands.EXTRA_SAME_VOLUME_DB, it) }
        }
        session?.setSessionExtras(extras)
    }

    // ---- continuar de onde parou ----

    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private fun save() {
        lastSaveElapsedMs = SystemClock.elapsedRealtime()
        val memory = PlaybackMemory(
            items = (0 until player.mediaItemCount).map {
                val item = player.getMediaItemAt(it)
                PlaybackMemory.Item(item.localConfiguration?.uri?.toString() ?: item.mediaId, item.mediaMetadata.title?.toString().orEmpty())
            },
            index = player.currentMediaItemIndex,
            positionMs = player.currentPosition,
            repeatTrack = player.repeatMode == Player.REPEAT_MODE_ONE,
            speedPresetId = effect.speedId,
            ambienceIds = effect.ambiences,
            sameVolume = sameVolume.enabled,
        )
        prefs.edit().putString(KEY_MEMORY, memory.toJson()).apply()
    }

    private fun restore() {
        val allowed = contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
        val saved = PlaybackMemory.fromJson(prefs.getString(KEY_MEMORY, null))
        applyEffect(EffectChoice.of(saved.speedPresetId, saved.ambienceIds)) // o efeito volta mesmo sem fila
        sameVolume.enabled = saved.sameVolume
        val memory = saved.keepOnly { it in allowed }
        if (memory.isEmpty) return
        player.setMediaItems(memory.items.map { it.toMediaItem() }, memory.index, memory.positionMs)
        player.repeatMode = if (memory.repeatTrack) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.prepare() // pronto, mas sem tocar: a pessoa aperta o play
    }

    companion object {
        private const val TAG = "SlowCorePlayback"
        private const val PREFS = "playback"
        private const val KEY_MEMORY = "memory"
        private const val TICK_MS = 100L
        private const val SAVE_EVERY_MS = 5_000L
        /** O fim do trecho nunca encosta no fim da música: senão ela acaba antes de voltar. */
        private const val END_GUARD_MS = 100L

        fun PlaybackMemory.Item.toMediaItem(): MediaItem = MediaItem.Builder()
            .setUri(uri.toUri())
            .setMediaId(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()
    }
}
