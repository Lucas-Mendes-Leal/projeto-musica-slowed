package com.slowcore.core.audio

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi

/**
 * Cadeia própria do Media3 com um processador só (ADR 014). A velocidade vai ser do nosso
 * processador (N4.2), então o Media3 nunca muda velocidade nem tom por conta própria.
 */
@UnstableApi
class EngineChain(
    private val processor: EngineProcessor,
    /** Escutas depois do motor (testes e diagnóstico): recebem o que o motor entrega, sem mudar nada. */
    private val taps: List<AudioProcessor> = emptyList(),
) : AudioProcessorChain {
    override fun getAudioProcessors(): Array<AudioProcessor> = arrayOf(processor, *taps.toTypedArray())

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters =
        PlaybackParameters.DEFAULT

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean = false

    // Sem mudança de velocidade, o tempo tocado é o tempo da música
    override fun getMediaDuration(playoutDuration: Long): Long = playoutDuration

    override fun getSkippedOutputFrameCount(): Long = 0
}
