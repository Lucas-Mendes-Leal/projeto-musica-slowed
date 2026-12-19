package com.slowcore.core.audio

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider

/** Monta a saída de som do ExoPlayer com o motor do SlowCore. */
@UnstableApi
object SlowCoreAudio {
    /** ADR 014: 250 ms respondem mais rápido aos controles que os 500 ms padrão, sem falhas. */
    const val BUFFER_US = 250_000

    /**
     * O tocador do app, e o mesmo dos testes no aparelho. N4.9: em vez de acordar a cada 10 ms, o Media3
     * acorda quando metade da reserva já tocou (no máximo [BUFFER_US] / 2, em qualquer velocidade).
     */
    @OptIn(ExperimentalApi::class)
    fun playerBuilder(
        context: Context,
        processor: EngineProcessor,
        taps: List<AudioProcessor> = emptyList(),
    ): ExoPlayer.Builder =
        ExoPlayer.Builder(context, renderersFactory(context, processor, taps)).experimentalSetDynamicSchedulingEnabled(true)

    private fun renderersFactory(
        context: Context,
        processor: EngineProcessor,
        taps: List<AudioProcessor>,
    ): DefaultRenderersFactory =
        object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessorChain(EngineChain(processor, taps))
                    .setAudioTrackBufferSizeProvider(
                        DefaultAudioTrackBufferSizeProvider.Builder()
                            .setTargetPcmBufferDurationUs(BUFFER_US)
                            .setMinPcmBufferDurationUs(BUFFER_US)
                            .setMaxPcmBufferDurationUs(BUFFER_US)
                            .build(),
                    )
                    .build()
        }
}
