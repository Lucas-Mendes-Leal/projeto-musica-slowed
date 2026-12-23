package com.slowcore.nativo.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.slowcore.core.audio.TrackRhythm
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.studio.LoopPoint
import com.slowcore.studio.LoopRange
import com.slowcore.studio.LoopSection
import com.slowcore.studio.LoopState

/**
 * A ponte entre as telas em Compose e o [PlaybackService]: um MediaController, que é o mesmo
 * caminho da notificação e da tela bloqueada. As telas leem [state] e chamam os comandos.
 */
@OptIn(UnstableApi::class) // o PlaybackService usa a cadeia de áudio própria (API marcada como instável)
class PlayerConnection(context: Context) {
    private val appContext = context.applicationContext
    private val future = MediaController.Builder(
        appContext,
        SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java)),
    ).setListener(
        object : MediaController.Listener {
            // trecho e timer chegam nos "extras" da sessão
            override fun onExtrasChanged(controller: MediaController, extras: Bundle) = refresh()
        },
    ).buildAsync()
    private var controller: MediaController? = null

    /**
     * Pedidos que chegaram antes da conexão com o serviço. Acontece de verdade: com pouca memória o
     * Android fecha o app enquanto o seletor de arquivos está aberto, e as músicas escolhidas chegam
     * logo que a tela volta, antes de o tocador conectar.
     */
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private fun withController(action: (MediaController) -> Unit) {
        val c = controller
        if (c != null) action(c) else pending += action
    }

    var state by mutableStateOf(PlayerUiState())
        private set

    /** Leia só onde a posição é usada (no desenho, num `derivedStateOf`): quem a lê é refeito 4 vezes por segundo. */
    var time by mutableStateOf(PlayerTime())
        private set

    /** N5.7a: avisa quem não é tela (a Bolha) a cada mudança do estado. */
    var onChange: ((PlayerUiState) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    init {
        future.addListener(
            {
                val c = runCatching { future.get() }.getOrNull() ?: return@addListener
                controller = c
                c.addListener(listener)
                pending.forEach { it(c) }
                pending.clear()
                refresh()
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun refresh() {
        val c = controller ?: return
        state = PlayerUiState(
            connected = true,
            title = c.mediaMetadata.title?.toString().orEmpty(),
            artist = TrackDetails.cleanArtist(c.mediaMetadata.artist?.toString()),
            currentUri = c.currentMediaItem?.mediaId,
            nextUri = c.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { c.getMediaItemAt(it).mediaId },
            coverUri = c.mediaMetadata.artworkUri?.toString(),
            isPlaying = c.isPlaying,
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            index = c.currentMediaItemIndex,
            queueTitles = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaMetadata.title?.toString().orEmpty() },
            repeatTrack = c.repeatMode == Player.REPEAT_MODE_ONE,
            loop = readLoop(c.sessionExtras),
            sleepMode = PlayerFormat.sleepMode(c.sessionExtras.getString(PlaybackCommands.EXTRA_SLEEP_MODE)),
            sleepEndElapsedMs = c.sessionExtras.getLong(PlaybackCommands.EXTRA_SLEEP_END_ELAPSED_MS),
            sleepTotalMs = c.sessionExtras.getLong(PlaybackCommands.EXTRA_SLEEP_TOTAL_MS),
            sleepFading = c.sessionExtras.getBoolean(PlaybackCommands.EXTRA_SLEEP_FADING),
            speedPresetId = c.sessionExtras.getString(PlaybackCommands.EXTRA_SPEED_PRESET) ?: SpeedChoice.NORMAL,
            ambienceIds = c.sessionExtras.getStringArrayList(PlaybackCommands.EXTRA_AMBIENCES).orEmpty(),
            settings = AudioSettingsJson.read(c.sessionExtras.getString(PlaybackCommands.EXTRA_SETTINGS)) ?: PlayerUiState().settings,
            isCustom = c.sessionExtras.getBoolean(PlaybackCommands.EXTRA_IS_CUSTOM),
            comparing = c.sessionExtras.getBoolean(PlaybackCommands.EXTRA_COMPARING),
            saved = CustomPresetJson.read(c.sessionExtras.getString(PlaybackCommands.EXTRA_SAVED)),
            sameVolume = c.sessionExtras.getBoolean(PlaybackCommands.EXTRA_SAME_VOLUME, true),
            sameVolumeDb = c.sessionExtras.getDouble(PlaybackCommands.EXTRA_SAME_VOLUME_DB, Double.NaN).takeIf { it.isFinite() },
            bpm = c.sessionExtras.getInt(PlaybackCommands.EXTRA_BPM, -1).takeIf { it >= 0 },
            manualBpm = c.sessionExtras.getInt(PlaybackCommands.EXTRA_BPM_MANUAL, 0).takeIf { it > 0 },
            auto = c.sessionExtras.getBoolean(PlaybackCommands.EXTRA_AUTO),
            rate = c.sessionExtras.getDouble(PlaybackCommands.EXTRA_RATE, Double.NaN).takeIf { it.isFinite() },
            tailSeconds = c.sessionExtras.getDouble(PlaybackCommands.EXTRA_TAIL_S),
            autoText = c.sessionExtras.getString(PlaybackCommands.EXTRA_AUTO_TEXT),
            wave = c.sessionExtras.getString(PlaybackCommands.EXTRA_WAVE),
            shuffled = c.sessionExtras.getBoolean(PlaybackCommands.EXTRA_SHUFFLED),
            hasNext = c.hasNextMediaItem(),
            ended = c.playbackState == Player.STATE_ENDED,
            crossfade = CrossfadeSetting(
                enabled = c.sessionExtras.getBoolean(PlaybackCommands.EXTRA_CROSSFADE),
                seconds = c.sessionExtras.getInt(PlaybackCommands.EXTRA_CROSSFADE_S, CrossfadeSetting.DEFAULT_SECONDS),
            ),
        )
        refreshPosition()
        onChange?.invoke(state)
    }

    /** A velocidade que está tocando, com o efeito. */
    val playbackSpeed: Float get() = controller?.playbackParameters?.speed ?: 1f

    /** Só a posição (N4.9): o resto do estado chega pelos eventos do tocador e da sessão. */
    fun refreshPosition() {
        val c = controller ?: return
        time = PlayerTime(c.currentPosition, readTime(c))
    }

    private fun readTime(player: Player) = if (player.isPlaying) SystemClock.elapsedRealtime() else 0L

    private fun readLoop(extras: Bundle): LoopState {
        val start = extras.getDouble(PlaybackCommands.EXTRA_SECTION_START_S, Double.NaN)
        val end = extras.getDouble(PlaybackCommands.EXTRA_SECTION_END_S, Double.NaN)
        val section = if (start.isNaN() || end.isNaN()) null else LoopSection(start, end)
        return LoopState(section = section, sectionActive = section != null && extras.getBoolean(PlaybackCommands.EXTRA_SECTION_ACTIVE))
    }

    private fun send(action: String, args: Bundle = Bundle.EMPTY) {
        controller?.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args)
    }

    // ---- repetir ----

    fun toggleRepeatTrack() {
        val c = controller ?: return
        c.repeatMode = if (c.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
    }

    /** "Marcar início" / "Marcar fim" com a posição atual (regras de `LoopRange`, como no app antigo). */
    fun markSection(point: LoopPoint) {
        val c = controller ?: return
        sendSection(LoopRange.applyLoopPoint(state.loop, point, c.currentPosition / 1000.0, durationSeconds(c)))
    }

    /** O início ou o fim digitado (N5.1d); um texto que não é tempo não muda nada. */
    fun typeSection(point: LoopPoint, text: String) {
        val c = controller ?: return
        LoopRange.applyTypedLoopTime(state.loop, point, text, durationSeconds(c))?.let(::sendSection)
    }

    private fun durationSeconds(c: MediaController): Double? = c.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { it / 1000.0 }

    fun setSectionActive(active: Boolean) = sendSection(state.loop.copy(sectionActive = active && state.loop.section != null))

    fun clearSection() = send(PlaybackCommands.CLEAR_SECTION)

    private fun sendSection(loop: LoopState) {
        val section = loop.section ?: return
        send(
            PlaybackCommands.SET_SECTION,
            Bundle().apply {
                putDouble(PlaybackCommands.ARG_START_S, section.start)
                putDouble(PlaybackCommands.ARG_END_S, section.end)
                putBoolean(PlaybackCommands.ARG_ACTIVE, loop.sectionActive)
            },
        )
    }

    // ---- velocidade (N4.2b) ----

    fun setSpeed(presetId: String) = send(PlaybackCommands.SET_SPEED, Bundle().apply { putString(PlaybackCommands.ARG_PRESET, presetId) })

    fun toggleAmbience(ambienceId: String) = send(PlaybackCommands.TOGGLE_AMBIENCE, Bundle().apply { putString(PlaybackCommands.ARG_AMBIENCE, ambienceId) })

    fun setEffect(effect: EffectChoice) = send(PlaybackCommands.SET_EFFECT, Bundle().apply { putEffect(effect) })

    private fun Bundle.putEffect(effect: EffectChoice) {
        putString(PlaybackCommands.ARG_PRESET, effect.speedId)
        putStringArrayList(PlaybackCommands.ARG_AMBIENCES, ArrayList(effect.ambiences))
        effect.custom?.let { putString(PlaybackCommands.ARG_CUSTOM, AudioSettingsJson.write(it)) }
        effect.saved?.let { putString(PlaybackCommands.ARG_SAVED, CustomPresetJson.write(it)) }
    }

    fun setCrossfade(setting: CrossfadeSetting) = send(
        PlaybackCommands.SET_CROSSFADE,
        Bundle().apply {
            putBoolean(PlaybackCommands.ARG_ENABLED, setting.enabled)
            putInt(PlaybackCommands.ARG_SECONDS, setting.seconds)
        },
    )

    // ---- modo Automático (N4.10b) ----

    fun setAuto(enabled: Boolean) = send(PlaybackCommands.SET_AUTO, Bundle().apply { putBoolean(PlaybackCommands.ARG_ENABLED, enabled) })

    /** N5.3d: ouvir a música original ou voltar ao efeito. */
    fun setComparing(on: Boolean) = send(PlaybackCommands.SET_COMPARING, Bundle().apply { putBoolean(PlaybackCommands.ARG_ENABLED, on) })

    /** Corrige o ritmo da música atual; null volta ao detectado. */
    fun setBpm(bpm: Int?) = send(PlaybackCommands.SET_BPM, Bundle().apply { putInt(PlaybackCommands.ARG_BPM, bpm ?: 0) })

    /** Os botões ½x e 2x do app antigo: partem do ritmo que vale agora, ou de 120 se não há nenhum. */
    fun halveBpm() = setBpm(TrackRhythm.halve(state.effectiveBpm ?: DEFAULT_BPM))

    fun doubleBpm() = setBpm(TrackRhythm.double(state.effectiveBpm ?: DEFAULT_BPM))

    fun export() = send(PlaybackCommands.EXPORT)

    // ---- timer para dormir ----

    fun setSameVolume(enabled: Boolean) = send(PlaybackCommands.SET_SAME_VOLUME, Bundle().apply { putBoolean(PlaybackCommands.ARG_ENABLED, enabled) })

    fun sleepMinutes(minutes: Int) = send(PlaybackCommands.SLEEP_MINUTES, Bundle().apply { putInt(PlaybackCommands.ARG_MINUTES, minutes) })

    fun sleepEndOfTrack() = send(PlaybackCommands.SLEEP_END_OF_TRACK)

    fun cancelSleep() = send(PlaybackCommands.SLEEP_CANCEL)

    // ---- fila ----

    fun setShuffle(enabled: Boolean) = send(PlaybackCommands.SET_SHUFFLE, Bundle().apply { putBoolean(PlaybackCommands.ARG_ENABLED, enabled) })

    /**
     * N5.2b: toca a lista a partir de [index] ou, no aleatório, de uma música sorteada. [effect] é o da playlist
     * (N5.2e); null deixa o atual.
     */
    fun playTracks(tracks: List<LibraryTrack>, index: Int = 0, shuffle: Boolean = false, effect: EffectChoice? = null) {
        if (tracks.isEmpty()) return
        val args = Bundle().apply {
            putStringArrayList(PlaybackCommands.ARG_URIS, tracks.mapTo(ArrayList()) { it.uri })
            putStringArrayList(PlaybackCommands.ARG_TITLES, tracks.mapTo(ArrayList()) { it.title })
            putInt(PlaybackCommands.ARG_INDEX, index)
            putBoolean(PlaybackCommands.ARG_SHUFFLE, shuffle)
            if (effect != null) putEffect(effect)
        }
        withController { it.sendCustomCommand(SessionCommand(PlaybackCommands.PLAY_LIST, Bundle.EMPTY), args) }
    }

    /** Vai para o fim da fila. Com a fila vazia, a música fica pronta, sem começar a tocar, como no app antigo. */
    fun addTrack(track: LibraryTrack) {
        val item = MediaItem.Builder()
            .setUri(track.uri)
            .setMediaId(track.uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).build())
            .build()
        withController { c ->
            c.addMediaItem(item)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
        }
    }

    fun addUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val items = uris.map(::toMediaItem)
        withController { c -> addItems(c, items) }
    }

    private fun addItems(c: MediaController, items: List<MediaItem>) {
        val startNow = c.mediaItemCount == 0
        c.addMediaItems(items)
        if (startNow) {
            c.prepare()
            c.play()
        }
    }

    fun removeAt(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    /** N5.2d: a música foi excluída do aparelho; sai da fila quantas vezes estiver. Se era a atual, a próxima continua. */
    fun removeTrack(uri: String) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId == uri) c.removeMediaItem(i)
    }

    fun move(from: Int, to: Int) {
        val c = controller ?: return
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) c.moveMediaItem(from, to)
    }

    /** N5.6a: o site começou a tocar; uma música por vez. */
    fun pause() {
        controller?.pause()
    }

    fun togglePlay() {
        val c = controller ?: return
        Util.handlePlayPauseButtonAction(c) // também recomeça quando a fila acabou ou a música deu erro
    }

    fun next() {
        val c = controller ?: return
        c.seekToNextMediaItem()
        wake(c)
    }

    fun previous() {
        val c = controller ?: return
        c.seekToPrevious()
        wake(c)
    }

    /** Depois de uma música com erro, o tocador fica parado até ser preparado de novo. */
    private fun wake(c: MediaController) {
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
        refreshPosition() // já mostra o lugar novo, sem voltar ao antigo por um instante
    }

    fun jumpTo(index: Int) {
        val c = controller ?: return
        c.seekTo(index, 0)
        wake(c)
        c.play()
    }

    /** Troca a fila pelas músicas escolhidas no seletor do Android e começa a tocar. */
    fun playUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val items = uris.map(::toMediaItem)
        withController { c ->
            c.setMediaItems(items)
            c.prepare()
            c.play()
        }
    }

    private fun toMediaItem(uri: Uri): MediaItem {
        // guarda o acesso ao arquivo para continuar de onde parou ao reabrir o app
        runCatching { appContext.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaId(uri.toString())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(PlayerFormat.titleFromFileName(displayName(uri))).build())
            .build()
    }

    private fun displayName(uri: Uri): String? =
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()

    fun release() {
        pending.clear()
        controller?.removeListener(listener)
        MediaController.releaseFuture(future)
        controller = null
    }

    companion object {
        /** N7.1b: há música tocando agora, antes mesmo de a tela conectar ao tocador. */
        val isPlayingNow: Boolean get() = PlaybackService.isPlayingNow

        private const val DEFAULT_BPM = 120
    }
}
