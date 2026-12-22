package com.slowcore.nativo.playback

import android.view.KeyEvent
import androidx.core.content.IntentCompat
import com.slowcore.nativo.online.OnlineWeb
import com.slowcore.nativo.online.SiteKeys
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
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
import com.slowcore.core.audio.EngineSettings
import com.slowcore.core.audio.RainTextures
import com.slowcore.core.audio.SlowCoreAudio
import com.slowcore.core.audio.TrackHead
import com.slowcore.core.audio.WavFormat
import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.AutoBpm
import com.slowcore.nativo.MainActivity
import com.slowcore.nativo.export.ExportJob
import com.slowcore.nativo.export.Exports
import com.slowcore.nativo.library.LibraryFiles
import com.slowcore.studio.LoopRange
import com.slowcore.studio.LoopSection
import com.slowcore.studio.LoopState
import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerMode
import com.slowcore.studio.SleepTimerSnapshot
import com.slowcore.studio.SleepTimerTickAction
import com.slowcore.studio.playlist.PersonalPlaylistManager
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * O serviço de música do app nativo. Um ExoPlayer com o motor do SlowCore (`:core:audio`) e uma
 * sessão de mídia, de onde saem a notificação, a tela bloqueada e os botões do fone (N4.1a).
 * N4.1c: lembra a fila e a posição para continuar ao reabrir, repete um trecho (A–B) e tem o
 * timer para dormir com o volume baixando aos poucos (regras de `:core:data`).
 * N4.2b: velocidade do motor pelo preset de velocidade, com a sessão contando a velocidade real.
 * N4.7b: "mesmo volume" entre as músicas ([SameVolumeLibrary]), ligado por padrão.
 * N4.10b: modo Automático: a velocidade e os efeitos de cada música saem do ritmo e do timbre dela; o motor
 * pede os ajustes no começo de cada uma ([engineFor]), para a troca cair na emenda.
 * N5.1b: o artista e a capa saem do arquivo ([TrackDetailsLibrary]) e entram na música da fila, de onde a tela, a
 * notificação e a tela bloqueada leem.
 * N4.7c3: passagem suave ([CrossfadeSetting]): uns 30 s antes, o começo da próxima é decodificado fora da
 * linha do áudio e entregue ao motor, que mistura as duas no fim da música.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var processor: EngineProcessor
    private lateinit var reporting: SpeedReportingPlayer
    private lateinit var sameVolume: SameVolumeLibrary
    private lateinit var details: TrackDetailsLibrary
    /** Lido também na linha do áudio (os ajustes de cada música, N4.10b). */
    @Volatile private var effect = EffectChoice()
    /** N5.3d: tocando a música como ela é, para comparar; o efeito escolhido continua guardado. Não é lembrado ao reabrir. */
    @Volatile private var comparing = false
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var listening: ListeningRecorder

    /** N5.1a: a ordem de antes (ids da fila) enquanto o aleatório está ligado. */
    private var originalOrder: List<String>? = null

    private var loop = LoopState.EMPTY
    private var sectionMessage: PlayerMessage? = null

    private var sleep = SleepTimerSnapshot.OFF
    private var fadeStartElapsedMs = 0L
    private var fadeDurationMs = 0L

    private var crossfade = CrossfadeSetting()
    private val headExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var headTask: Future<*>? = null
    /** A próxima música para a qual o começo foi pedido ("índice|id"); null = nada pedido. */
    private var headKey: String? = null
    private var headGeneration = 0

    override fun onCreate() {
        super.onCreate()
        processor = EngineProcessor(RainTextures.shared(this))
        sameVolume = SameVolumeLibrary(this) {
            // a música atual pode ter acabado de ser medida, já tocando: desliza devagar para o volume dela
            processor.refreshTrackGain(EngineProcessor.LATE_GLIDE_SECONDS)
            refreshTrackEffect(if (player.isPlaying) AUTO_GLIDE_SECONDS else 0.0)
            publishExtras()
        }
        details = TrackDetailsLibrary(this, ::applyDetails)
        listening = ListeningRecorder(this)
        // comparando, sem o "mesmo volume" também, como no app antigo
        processor.trackGain = { if (comparing) 1f else sameVolume.gainFor(it) }
        processor.trackSettings = { engineFor(it.mediaId) }
        player = SlowCoreAudio.playerBuilder(this, processor)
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
            .setMediaButtonPreferences(RepeatButton.of(this, on = false))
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
        isPlayingNow = false
        handler.removeCallbacksAndMessages(null)
        followListening()
        listening.release()
        sameVolume.release()
        details.release()
        headTask?.cancel(true)
        headExecutor.shutdownNow()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    // ---- comandos da tela ----

    private val callback = object : MediaSession.Callback {
        /** Cada música que entra ganha um id só dela: a mesma música pode estar duas vezes na fila. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            if (mediaItems.any { it.localConfiguration == null }) {
                super.onAddMediaItems(mediaSession, controller, mediaItems)
            } else {
                Futures.immediateFuture(mediaItems.map { it.withQueueId().withDetails() }.toMutableList())
            }

        /**
         * N5.6b: o Android manda as teclas de mídia (fone, relógio) para esta sessão mesmo com o site
         * tocando. Se o site foi o último a tocar, elas vão para ele.
         */
        override fun onMediaButtonEvent(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: Intent): Boolean {
            if (!OnlineWeb.siteIsLast || player.isPlaying) return false
            val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
            val command = SiteKeys.commandFor(key.keyCode) ?: return false
            if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) OnlineWeb.command(command)
            return true
        }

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
                PlaybackCommands.TOGGLE_REPEAT -> {
                    player.repeatMode = if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
                    true
                }
                PlaybackCommands.SET_SPEED -> setSpeed(args.getString(PlaybackCommands.ARG_PRESET))
                PlaybackCommands.TOGGLE_AMBIENCE -> toggleAmbience(args.getString(PlaybackCommands.ARG_AMBIENCE))
                PlaybackCommands.SET_EFFECT -> setEffect(effectFrom(args))
                PlaybackCommands.SET_SAME_VOLUME -> setSameVolume(args.getBoolean(PlaybackCommands.ARG_ENABLED, true)).let { true }
                PlaybackCommands.SET_CROSSFADE -> setCrossfade(
                    CrossfadeSetting(
                        args.getBoolean(PlaybackCommands.ARG_ENABLED),
                        args.getInt(PlaybackCommands.ARG_SECONDS, CrossfadeSetting.DEFAULT_SECONDS),
                    ),
                ).let { true }
                PlaybackCommands.SET_AUTO -> setAuto(args.getBoolean(PlaybackCommands.ARG_ENABLED, true)).let { true }
                PlaybackCommands.SET_COMPARING -> setComparing(args.getBoolean(PlaybackCommands.ARG_ENABLED)).let { true }
                PlaybackCommands.SET_BPM -> setBpm(args.getInt(PlaybackCommands.ARG_BPM))
                PlaybackCommands.EXPORT -> export()
                PlaybackCommands.SET_SHUFFLE -> setShuffle(args.getBoolean(PlaybackCommands.ARG_ENABLED))
                PlaybackCommands.PLAY_LIST -> playList(
                    args.getStringArrayList(PlaybackCommands.ARG_URIS).orEmpty(),
                    args.getStringArrayList(PlaybackCommands.ARG_TITLES).orEmpty(),
                    args.getInt(PlaybackCommands.ARG_INDEX),
                    args.getBoolean(PlaybackCommands.ARG_SHUFFLE),
                    effectFrom(args),
                )
                else -> false
            }
            return Futures.immediateFuture(SessionResult(if (ok) SessionResult.RESULT_SUCCESS else SessionError.ERROR_BAD_VALUE))
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) listening.track(mediaItem?.mediaId)
            // o trecho é da música em que foi marcado
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && loop.section != null) setLoopSection(null, false)
            reporting.setRate(currentRate()) // no Automático cada música tem a sua velocidade
            measureQueue()
            wantDetails()
            refreshCrossfade()
            publishExtras()
            save()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            armSectionMessage() // a fila mudou: o índice da música pode ter mudado
            val order = QueueShuffle.sync(originalOrder, queueIds())
            val turnedOff = originalOrder != null && order == null
            originalOrder = order
            if (turnedOff) publishExtras()
            measureQueue()
            wantDetails()
            refreshCrossfade()
            save()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            listening.jump(player.isPlaying, oldPosition.positionMs, newPosition.positionMs)
            // arrastou para fora do trecho ligado: volta para o começo dele, como no app antigo
            val section = loop.activeSection ?: return
            if (reason == Player.DISCONTINUITY_REASON_SEEK && LoopRange.isOutsideSection(newPosition.positionMs / 1000.0, section)) {
                player.seekTo((section.start * 1000).toLong())
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            isPlayingNow = isPlaying
            if (isPlaying) OnlineWeb.siteIsLast = false
            if (isPlaying) scheduleTick() else save()
            followListening(isPlaying)
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            session?.setMediaButtonPreferences(RepeatButton.of(this@PlaybackService, on = repeatMode == Player.REPEAT_MODE_ONE))
            refreshCrossfade()
            save()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = refreshCrossfade()

        /** Arquivo apagado ou sem acesso: sai da fila e a próxima continua (em vez de travar). */
        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "não deu para tocar (código ${error.errorCode}): ${error.errorCodeName}")
            if (PlaybackErrors.dropFromQueue(error.errorCode) && player.mediaItemCount > 0) {
                player.removeMediaItem(player.currentMediaItemIndex)
                if (player.mediaItemCount > 0) player.prepare()
            } else if (PlaybackErrors.skipToNext(error.errorCode)) {
                val title = player.mediaMetadata.title ?: return
                Toast.makeText(this@PlaybackService, "Não deu para tocar “$title”.", Toast.LENGTH_SHORT).show()
                if (player.playWhenReady && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // timer "fim da música": o player parou no fim da faixa
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                val (next, stop) = SleepTimerLogic.evaluateTrackEnded(sleep)
                if (stop) {
                    sleep = next
                    player.pauseAtEndOfMediaItems = false
                    refreshCrossfade()
                    publishExtras()
                }
            }
        }
    }

    // ---- biblioteca (N5.2b) ----

    /** Tudo num comando só: no aleatório, a primeira também é sorteada e a ordem da lista fica guardada. */
    private fun playList(uris: List<String>, titles: List<String>, start: Int, shuffle: Boolean, playlistEffect: EffectChoice?): Boolean {
        if (uris.isEmpty() || titles.size != uris.size) return false
        val items = uris.zip(titles) { uri, title -> PlaybackMemory.Item(uri, title).toMediaItem().withDetails() }
        val ids = items.map { it.queueId }
        if (playlistEffect != null) { // antes da troca: a música nova já começa com ele
            effect = playlistEffect
            stopComparing()
        }
        originalOrder = null
        if (shuffle && ids.size > 1) {
            val byId = items.associateBy { it.queueId }
            val arranged = QueueShuffle.shuffle(ids, (Math.random() * ids.size).toInt(), Math::random)
            player.setMediaItems(arranged.ids.map(byId::getValue), 0, 0)
            originalOrder = ids
        } else {
            player.setMediaItems(items, start.coerceIn(0, items.lastIndex), 0)
        }
        if (playlistEffect != null) refreshTrackEffect()
        player.prepare()
        player.play()
        publishExtras()
        save()
        return true
    }

    // ---- aleatório (N5.1a) ----

    private fun queueIds(): List<String> = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).queueId }

    private fun setShuffle(enabled: Boolean): Boolean {
        val ids = queueIds()
        val index = player.currentMediaItemIndex
        val original = originalOrder
        if (enabled) {
            if (ids.size < 2) return false
            arrange(QueueShuffle.shuffle(ids, index, Math::random))
            originalOrder = original ?: ids
        } else {
            if (original == null) return true
            arrange(QueueShuffle.restore(ids, index, original))
        }
        Log.i(TAG, "aleatório: ${if (enabled) "ligado" else "desligado"}")
        publishExtras()
        save()
        return true
    }

    /** Troca o que vem antes e depois da música atual; nela ninguém mexe, então o som não para. */
    private fun arrange(next: QueueShuffle.Arranged) {
        val byId = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }.associateBy { it.queueId }
        val items = next.ids.map(byId::getValue)
        originalOrder = null // as trocas abaixo passam por filas incompletas
        player.replaceMediaItems(player.currentMediaItemIndex + 1, player.mediaItemCount, items.drop(next.index + 1))
        player.replaceMediaItems(0, player.currentMediaItemIndex, items.take(next.index))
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
        refreshCrossfade()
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
        refreshCrossfade()
        scheduleTick()
        publishExtras()
        return true
    }

    private fun startSleepEndOfTrack() {
        restoreVolume()
        sleep = SleepTimerLogic.startEndOfTrack(player.mediaMetadata.title?.toString().orEmpty())
        player.pauseAtEndOfMediaItems = true // o Media3 para sozinho no fim da faixa
        refreshCrossfade()
        publishExtras()
    }

    private fun cancelSleep() {
        sleep = SleepTimerSnapshot.OFF
        player.pauseAtEndOfMediaItems = false
        restoreVolume()
        refreshCrossfade()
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
            TickPacing.nextDelayMs(sleep, player.isPlaying, SystemClock.elapsedRealtime())?.let { handler.postDelayed(this, it) }
        }
    }

    private fun scheduleTick() {
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    /** N5.5a: o histórico anda junto com a música, também com a tela apagada. */
    private fun followListening(isPlaying: Boolean = player.isPlaying) = listening.at(isPlaying, player.currentPosition, durationSeconds())

    private var lastSaveElapsedMs = 0L

    private fun onTick() {
        val now = SystemClock.elapsedRealtime()
        if (player.isPlaying && now - lastSaveElapsedMs >= SAVE_EVERY_MS) save()
        if (player.isPlaying) prepareNextHead()
        followListening()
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

    private fun setEffect(choice: EffectChoice?): Boolean {
        if (choice == null) return false
        if (choice == effect && !comparing) return true
        applyEffect(choice)
        // arrastando um controle chegam vários por segundo: guarda quando parar
        handler.removeCallbacks(saveEffect)
        handler.postDelayed(saveEffect, SAVE_EFFECT_MS)
        return true
    }

    private val saveEffect = Runnable { save() }

    /** O efeito pedido pela tela ou pela playlist; o Automático continua como está, como no app antigo. */
    private fun effectFrom(args: Bundle): EffectChoice? =
        args.getString(PlaybackCommands.ARG_PRESET)?.let {
            val custom = AudioSettingsJson.read(args.getString(PlaybackCommands.ARG_CUSTOM))
            val saved = CustomPresetJson.read(args.getString(PlaybackCommands.ARG_SAVED))
            EffectChoice.of(it, args.getStringArrayList(PlaybackCommands.ARG_AMBIENCES), effect.auto, custom, saved)
        }

    private fun applyEffect(choice: EffectChoice) {
        effect = choice
        stopComparing() // quem escolhe um efeito quer ouvir o efeito
        refreshTrackEffect()
        publishExtras()
    }

    // ---- comparar com o original (N5.3d) ----

    private fun setComparing(on: Boolean) {
        if (on == comparing) return
        if (on) comparing = true else stopComparing()
        processor.refreshTrackGain()
        refreshTrackEffect()
        publishExtras()
    }

    private fun stopComparing() {
        if (!comparing) return
        comparing = false
        processor.refreshTrackGain()
    }

    /** Velocidade, tom e efeitos de uma música: o preset com os ambientes e, no Automático, o ritmo e o timbre dela. */
    private fun settingsFor(mediaId: String?): AudioSettings = effect.settingsFor(sameVolume.bpmFor(mediaId), sameVolume.timbreFor(mediaId))

    private fun engineFor(mediaId: String?): EngineSettings = if (comparing) EffectChoice().engine else SpeedChoice.engineFor(settingsFor(mediaId))

    private fun currentRate(): Double = engineFor(player.currentMediaItem?.mediaId).rate

    /** O efeito ou o ritmo mudou: o motor relê os ajustes da música que está tocando. */
    private fun refreshTrackEffect(glideSeconds: Double = 0.0) {
        processor.refreshTrackSettings(glideSeconds)
        val rate = currentRate()
        reporting.setRate(rate)
        val name = when {
            comparing -> "original, comparando"
            effect.isCustom -> "personalizado"
            effect.saved != null -> "salvo ${effect.ambiences}"
            else -> "${effect.speedId} ${effect.ambiences}${if (effect.autoActive) " automático" else ""}"
        }
        Log.i(TAG, "efeito: $name, ${SpeedChoice.rateLabel(rate)}")
    }

    /** N4.10c: a música atual com o efeito de agora, aproveitando o que já foi medido dela. */
    private fun export(): Boolean {
        val item = player.currentMediaItem ?: return false
        val job = ExportJob(
            uri = item.mediaId,
            title = item.mediaMetadata.title?.toString().orEmpty(),
            effect = effect,
            manualBpm = sameVolume.manualBpmFor(item.mediaId),
            rhythm = sameVolume.rhythmFor(item.mediaId),
            lufs = sameVolume.lufsFor(item.mediaId),
        )
        return Exports.start(this, job)
    }

    // ---- modo Automático (N4.10b) ----

    private fun setAuto(enabled: Boolean) {
        applyEffect(effect.withAuto(enabled))
        save()
    }

    /** Corrige o ritmo da música atual (0 = voltar ao detectado). */
    private fun setBpm(bpm: Int): Boolean {
        val uri = player.currentMediaItem?.mediaId ?: return false
        if (bpm != 0 && !AutoBpm.isValidBpm(bpm)) return false
        sameVolume.setManualBpm(uri, bpm.takeIf { it != 0 })
        refreshTrackEffect()
        publishExtras()
        return true
    }

    // ---- mesmo volume (N4.7b) ----

    private fun setSameVolume(enabled: Boolean) {
        sameVolume.enabled = enabled
        processor.refreshTrackGain() // desliza em 30 ms, como o app antigo ao ligar ou desligar
        Log.i(TAG, "mesmo volume: ${if (enabled) "ligado" else "desligado"}")
        publishExtras()
        save()
    }

    // ---- passagem suave (N4.7c3) ----

    private fun setCrossfade(setting: CrossfadeSetting) {
        crossfade = setting.normalized()
        Log.i(TAG, "passagem suave: ${if (crossfade.enabled) "${crossfade.seconds} s" else "desligada"}")
        refreshCrossfade()
        publishExtras()
        save()
    }

    /** A próxima música da fila (seguindo repetir e ordem aleatória), ou −1. */
    private fun nextIndex(): Int = if (player.mediaItemCount == 0) C.INDEX_UNSET else player.nextMediaItemIndex

    private fun crossfadeAllowed(): Boolean = CrossfadeSetting.allowed(
        crossfade,
        hasNext = nextIndex() != C.INDEX_UNSET,
        repeatTrack = player.repeatMode == Player.REPEAT_MODE_ONE,
        sleepAtEndOfTrack = player.pauseAtEndOfMediaItems,
        sectionActive = loop.activeSection != null,
    )

    private fun keyOf(index: Int): String = "$index|${player.getMediaItemAt(index).mediaId}"

    /**
     * Algo mudou (a música, a fila, repetir, o timer, o trecho ou o ajuste): o motor só mistura se as regras
     * deixam, e o começo já preparado só vale se a próxima continua a mesma.
     */
    private fun refreshCrossfade() {
        if (!crossfadeAllowed()) {
            processor.crossfadeSeconds = 0.0
            dropHead()
            return
        }
        processor.crossfadeSeconds = crossfade.seconds.toDouble()
        val next = nextIndex()
        if (headKey != null && headKey != keyOf(next)) dropHead()
        prepareNextHead()
    }

    private fun dropHead() {
        headTask?.cancel(true)
        headTask = null
        headKey = null
        headGeneration++
        processor.nextHead = null
    }

    /** Uns 30 s antes da passagem, decodifica o começo da próxima (uma vez por música). */
    private fun prepareNextHead() {
        if (headKey != null || !crossfadeAllowed()) return
        val durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        val rate = currentRate()
        val remainingReal = (durationMs - player.currentPosition) / 1000.0 / rate
        if (!CrossfadeSetting.timeToPrepare(remainingReal, crossfade)) return
        val index = nextIndex()
        val item = player.getMediaItemAt(index)
        val uri = item.localConfiguration?.uri ?: return
        val seconds = CrossfadeSetting.headSeconds(crossfade, maxOf(rate, engineFor(item.mediaId).rate))
        val generation = ++headGeneration
        headKey = keyOf(index)
        headTask = headExecutor.submit {
            val started = SystemClock.elapsedRealtime()
            val head = TrackHead.decode(this, item, uri, seconds) { Thread.currentThread().isInterrupted }
            handler.post {
                if (generation != headGeneration || head == null) return@post
                processor.nextHead = head
                Log.i(TAG, "passagem suave: começo da próxima pronto (${"%.1f".format(head.frames / head.sampleRate.toDouble())} s em ${SystemClock.elapsedRealtime() - started} ms)")
            }
        }
    }

    /**
     * Mede a música atual e as próximas. Não a fila toda: com a biblioteca inteira na fila, o celular passaria
     * horas decodificando músicas que talvez nem toquem.
     */
    private fun measureQueue() {
        val count = player.mediaItemCount
        if (count == 0) return
        val current = player.currentMediaItemIndex.coerceIn(0, count - 1)
        val order = (current..current + MEASURE_AHEAD).filter { it < count }
        sameVolume.want(order.map { player.getMediaItemAt(it).mediaId })
    }

    // ---- artista e capa (N5.1b) ----

    /** A música atual e as vizinhas: quando a próxima começar, a capa dela já está pronta. */
    private fun detailIndexes(): List<Int> {
        val current = player.currentMediaItemIndex
        return listOf(current, nextIndex(), current + 1, current - 1).filter { it in 0 until player.mediaItemCount }.distinct()
    }

    private fun wantDetails() = details.want(detailIndexes().map { player.getMediaItemAt(it).mediaId })

    /** Põe nas músicas da fila o que foi lido. O arquivo continua o mesmo, então o som não para. */
    private fun applyDetails() {
        for (i in detailIndexes()) {
            val item = player.getMediaItemAt(i)
            val updated = item.withDetails()
            if (updated != item) player.replaceMediaItem(i, updated)
        }
    }

    private fun MediaItem.withDetails(): MediaItem {
        val found = details.detailsFor(mediaId) ?: return this
        val metadata = mediaMetadata.buildUpon().setArtist(found.artist).setArtworkUri(details.coverUri(found)).build()
        return if (metadata == mediaMetadata) this else buildUpon().setMediaMetadata(metadata).build()
    }

    // ---- estado para a tela ----

    private fun publishExtras() {
        followListening() // o que tocou até aqui foi com o efeito de antes
        listening.effect(effect, comparing, currentRate())
        val extras = Bundle().apply {
            loop.section?.let {
                putDouble(PlaybackCommands.EXTRA_SECTION_START_S, it.start)
                putDouble(PlaybackCommands.EXTRA_SECTION_END_S, it.end)
            }
            putBoolean(PlaybackCommands.EXTRA_SECTION_ACTIVE, loop.sectionActive)
            putString(PlaybackCommands.EXTRA_SLEEP_MODE, sleep.modeWireValue())
            putLong(PlaybackCommands.EXTRA_SLEEP_END_ELAPSED_MS, sleep.endAtElapsedMs)
            putLong(PlaybackCommands.EXTRA_SLEEP_TOTAL_MS, sleep.totalDurationMs)
            putBoolean(PlaybackCommands.EXTRA_SLEEP_FADING, sleep.fadeStarted)
            putString(PlaybackCommands.EXTRA_SPEED_PRESET, effect.speedId)
            putStringArrayList(PlaybackCommands.EXTRA_AMBIENCES, ArrayList(effect.ambiences))
            putBoolean(PlaybackCommands.EXTRA_SAME_VOLUME, sameVolume.enabled)
            putBoolean(PlaybackCommands.EXTRA_SHUFFLED, originalOrder != null)
            putBoolean(PlaybackCommands.EXTRA_CROSSFADE, crossfade.enabled)
            putInt(PlaybackCommands.EXTRA_CROSSFADE_S, crossfade.seconds)
            sameVolume.gainDbFor(player.currentMediaItem?.mediaId)?.let { putDouble(PlaybackCommands.EXTRA_SAME_VOLUME_DB, it) }
            sameVolume.rhythmFor(player.currentMediaItem?.mediaId)?.let { putInt(PlaybackCommands.EXTRA_BPM, it.rhythm.bpm ?: 0) }
            val current = player.currentMediaItem?.mediaId
            sameVolume.waveFor(current)?.let { putString(PlaybackCommands.EXTRA_WAVE, it) }
            sameVolume.manualBpmFor(current)?.let { putInt(PlaybackCommands.EXTRA_BPM_MANUAL, it) }
            putBoolean(PlaybackCommands.EXTRA_AUTO, effect.auto)
            val settings = settingsFor(current)
            putString(PlaybackCommands.EXTRA_SETTINGS, AudioSettingsJson.write(settings))
            putBoolean(PlaybackCommands.EXTRA_IS_CUSTOM, effect.isCustom)
            putBoolean(PlaybackCommands.EXTRA_COMPARING, comparing)
            effect.saved?.let { putString(PlaybackCommands.EXTRA_SAVED, CustomPresetJson.write(it)) }
            val engine = SpeedChoice.engineFor(settings)
            putDouble(PlaybackCommands.EXTRA_RATE, engine.rate)
            putDouble(PlaybackCommands.EXTRA_TAIL_S, WavFormat.tailSeconds(engine))
            effect.recommendation(sameVolume.bpmFor(current), sameVolume.timbreFor(current))?.let {
                putString(PlaybackCommands.EXTRA_AUTO_TEXT, it.explanation)
            }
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
            auto = effect.auto,
            custom = effect.custom,
            saved = effect.saved,
            sameVolume = sameVolume.enabled,
            crossfade = crossfade,
            originalOrder = originalOrder?.let { order -> queueIds().withIndex().associate { it.value to it.index }.let { at -> order.mapNotNull(at::get) } },
        )
        prefs.edit().putString(KEY_MEMORY, memory.toJson()).apply()
    }

    private fun restore() {
        val allowed = contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
        val saved = PlaybackMemory.fromJson(prefs.getString(KEY_MEMORY, null))
        applyEffect(EffectChoice.of(saved.speedPresetId, saved.ambienceIds, saved.auto, saved.custom, saved.saved)) // o efeito volta mesmo sem fila
        sameVolume.enabled = saved.sameVolume
        crossfade = saved.crossfade.normalized()
        val folder = PersonalPlaylistManager.playlistDir(this)
        val memory = saved.keepOnly { it in allowed || LibraryFiles.fileOf(it, folder)?.isFile == true }
        if (memory.isEmpty) return
        val items = memory.items.map { it.toMediaItem().withDetails() }
        originalOrder = memory.originalOrder?.map { items[it].queueId }
        player.setMediaItems(items, memory.index, memory.positionMs)
        player.repeatMode = if (memory.repeatTrack) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.prepare() // pronto, mas sem tocar: a pessoa aperta o play
        refreshCrossfade()
    }

    companion object {
        private const val TAG = "SlowCorePlayback"
        private const val PREFS = "playback"
        private const val KEY_MEMORY = "memory"
        /** N7.1b: há música tocando agora, para o app abrir no Player. */
        @Volatile var isPlayingNow = false
            private set

        private const val SAVE_EVERY_MS = 5_000L
        private const val SAVE_EFFECT_MS = 400L
        private const val MEASURE_AHEAD = 3

        /** O ritmo saiu com a música já tocando: a velocidade vai devagar até a do Automático. */
        private const val AUTO_GLIDE_SECONDS = 3.0
        /** O fim do trecho nunca encosta no fim da música: senão ela acaba antes de voltar. */
        private const val END_GUARD_MS = 100L

        fun PlaybackMemory.Item.toMediaItem(): MediaItem = MediaItem.Builder()
            .setUri(uri.toUri())
            .setMediaId(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()
            .withQueueId()

        private var lastQueueId = 0

        private val MediaItem.queueId: String get() = localConfiguration?.tag as? String ?: mediaId

        private fun MediaItem.withQueueId(): MediaItem = buildUpon().setTag("q${++lastQueueId}").build()
    }
}
