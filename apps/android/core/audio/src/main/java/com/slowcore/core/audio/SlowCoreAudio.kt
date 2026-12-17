package com.slowcore.core.audio

import android.content.Context
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider

/** Monta a saída de som do ExoPlayer com o motor do SlowCore. */
@UnstableApi
object SlowCoreAudio {
    /** ADR 014: 250 ms respondem mais rápido aos controles que os 500 ms padrão, sem falhas. */
    const val BUFFER_US = 250_000

    fun renderersFactory(
        context: Context,
        processor: EngineProcessor,
        taps: List<AudioProcessor> = emptyList(),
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
