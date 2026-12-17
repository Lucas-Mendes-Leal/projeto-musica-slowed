package com.slowcore.studio.bubble

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaPlayer
import android.os.Handler
import android.util.Log

/**
 * Etapa 8.2: toca o loop de chuva do APK ao lado da música de outro app.
 *
 * - **Sem foco de áudio:** MediaPlayer não pede foco sozinho e aqui ninguém pede, então o app
 *   de música não recebe aviso para pausar ou abaixar.
 * - **Sem emenda:** dois players encadeados com `setNextMediaPlayer` (o loop já vem preparado
 *   para emendar; `isLooping` deixa um pequeno buraco em alguns aparelhos).
 * - Volume fixo com teto ([RainLoop.MAX_GAIN]); quem decide tocar ou pausar é a Bolha.
 */
class RainLoopPlayer(private val context: Context) {
    private var loop: RainLoop.Loop? = null
    private var current: MediaPlayer? = null
    private var queued: MediaPlayer? = null
    private var gain = 0f

    val isPlaying: Boolean
        get() = runCatching { current?.isPlaying == true }.getOrDefault(false)

    fun update(newLoop: RainLoop.Loop?, newGain: Float, play: Boolean) {
        if (newLoop != loop) {
            release()
            loop = newLoop
        }
        gain = newGain.coerceIn(0f, RainLoop.MAX_GAIN)
        val target = loop
        if (target == null || !play || gain <= 0f) {
            pause()
            return
        }
        if (current == null) {
            current = create(target) ?: return
            chainNext()
        }
        current?.setVolume(gain, gain)
        queued?.setVolume(gain, gain)
        runCatching { if (current?.isPlaying == false) current?.start() }
            .onFailure { Log.w(TAG, "Não deu para tocar a chuva", it) }
    }

    fun release() {
        runCatching { current?.release() }
        runCatching { queued?.release() }
        current = null
        queued = null
    }

    private fun pause() {
        runCatching { if (current?.isPlaying == true) current?.pause() }
    }

    private val onCompletion = MediaPlayer.OnCompletionListener { finished ->
        // O próximo já começou sozinho; prepara o seguinte para não haver buraco.
        if (finished !== current) return@OnCompletionListener
        runCatching { finished.release() }
        current = queued
        queued = null
        chainNext()
    }

    private fun chainNext() {
        val now = current ?: return
        val target = loop ?: return
        val next = create(target) ?: return
        queued = next
        runCatching {
            now.setNextMediaPlayer(next)
            now.setOnCompletionListener(onCompletion)
        }.onFailure { Log.w(TAG, "Não deu para encadear a chuva", it) }
    }

    private fun create(target: RainLoop.Loop): MediaPlayer? = runCatching {
        MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    // marca da chuva: o vigia de música não conta este player
                    .setContentType(MediaActivityWatcher.OWN_RAIN_CONTENT_TYPE)
                    .build(),
            )
            context.assets.openFd(target.assetPath).use { fd ->
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            prepare()
            setVolume(gain, gain)
        }
    }.onFailure { Log.w(TAG, "Loop de chuva indisponível: ${target.assetPath}", it) }.getOrNull()

    private companion object {
        const val TAG = "SlowCoreRain"
    }
}

/**
 * Etapa 8.2: avisa quando há música tocando no aparelho, pelos players ativos que o Android
 * mostra a qualquer app (sem permissão extra; os dados vêm anônimos, então só contamos).
 * A chuva da Bolha fica de fora pela marca [OWN_RAIN_CONTENT_TYPE] (contar e descontar o
 * próprio player falhava enquanto ele ainda estava começando a tocar).
 */
class MediaActivityWatcher(
    context: Context,
    private val onChange: (activeMediaPlayers: Int) -> Unit,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var registered = false

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            onChange(countMedia(configs))
        }
    }

    fun start(handler: Handler) {
        val manager = audioManager ?: return
        if (registered) return
        manager.registerAudioPlaybackCallback(callback, handler)
        registered = true
        onChange(countMedia(manager.activePlaybackConfigurations))
    }

    fun current(): Int = audioManager?.let { countMedia(it.activePlaybackConfigurations) } ?: 0

    fun stop() {
        if (!registered) return
        runCatching { audioManager?.unregisterAudioPlaybackCallback(callback) }
        registered = false
    }

    private fun countMedia(configs: List<AudioPlaybackConfiguration>): Int {
        val count = configs.count { config ->
            val attributes = config.audioAttributes
            attributes.usage in MEDIA_USAGES && attributes.contentType != OWN_RAIN_CONTENT_TYPE
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "players ativos: ${configs.map { "${it.audioAttributes.usage}/${it.audioAttributes.contentType}" }} -> música $count")
        }
        return count
    }

    companion object {
        /** Música de verdade não usa "som de interface"; a chuva da Bolha usa, como marca. */
        const val OWN_RAIN_CONTENT_TYPE = AudioAttributes.CONTENT_TYPE_SONIFICATION
        private const val TAG = "SlowCoreRain"
        private val MEDIA_USAGES = setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_UNKNOWN)
    }
}
