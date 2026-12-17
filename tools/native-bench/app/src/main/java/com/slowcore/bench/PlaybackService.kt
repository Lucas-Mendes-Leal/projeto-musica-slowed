package com.slowcore.bench

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Serviço de música da bancada: um ExoPlayer + MediaSession, como o app nativo vai ser. */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var player: ExoPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var underruns = 0
    private var startWall = 0L
    private var startPos = 0L
    private var offloaded = false

    override fun onCreate() {
        super.onCreate()
        val cfg = BenchConfig
        val processor = if (cfg.chain == "native") BenchProcessor() else null
        BenchConfig.processor = processor
        val factory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
                val builder = DefaultAudioSink.Builder(context)
                if (cfg.bufferMs != 500) {
                    val us = cfg.bufferMs * 1000
                    builder.setAudioTrackBufferSizeProvider(
                        DefaultAudioTrackBufferSizeProvider.Builder()
                            .setTargetPcmBufferDurationUs(us).setMinPcmBufferDurationUs(us).setMaxPcmBufferDurationUs(us).build()
                    )
                }
                if (processor != null) builder.setAudioProcessorChain(BenchChain(processor, cfg.rateMode == "live"))
                return builder.build()
            }
        }
        val p = ExoPlayer.Builder(this, factory).build()
        if (cfg.offload) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setAudioOffloadPreferences(
                    TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
                        .build()
                ).build()
        }
        p.addAudioOffloadListener(object : ExoPlayer.AudioOffloadListener {
            override fun onOffloadedPlayback(isOffloadedPlayback: Boolean) { offloaded = isOffloadedPlayback; log("offload", "{\"on\":$isOffloadedPlayback}") }
        })
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                underruns++
                log("underrun", "{\"bufferMs\":$bufferSizeMs,\"sinceFeedMs\":$elapsedSinceLastFeedMs}")
            }
            override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
                log("track", "{\"rate\":${audioTrackConfig.sampleRate},\"bufferBytes\":${audioTrackConfig.bufferSize},\"offload\":${audioTrackConfig.offload},\"encoding\":${audioTrackConfig.encoding}}")
            }
        })
        player = p
        session = MediaSession.Builder(this, p).build()
        handler.post(stats)
        log("service", "{\"chain\":\"${cfg.chain}\",\"rateMode\":\"${cfg.rateMode}\",\"rate\":${cfg.rate},\"bufferMs\":${cfg.bufferMs},\"offload\":${cfg.offload},\"ftz\":${cfg.ftz}}")
    }

    private val stats = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (p.isPlaying) {
                if (startWall == 0L) { startWall = SystemClock.elapsedRealtime(); startPos = p.currentPosition }
                val wall = SystemClock.elapsedRealtime() - startWall
                val pr = BenchConfig.processor
                val avgUs = if (pr != null && pr.processedBlocks > 0) pr.processNanos / pr.processedBlocks / 1000 else 0
                val maxUs = pr?.maxBlockNanos?.div(1000) ?: 0
                log("stats", "{\"wallMs\":$wall,\"posMs\":${p.currentPosition},\"mediaMsSinceStart\":${p.currentPosition - startPos},\"underruns\":$underruns,\"offloaded\":$offloaded,\"blocks\":${pr?.processedBlocks ?: 0},\"avgBlockUs\":$avgUs,\"maxBlockUs\":$maxUs,\"speed\":${p.playbackParameters.speed}}")
            }
            handler.postDelayed(this, 5000)
        }
    }

    fun log(kind: String, json: String) = Log.i("SlowBench", "$kind $json")

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        handler.removeCallbacks(stats)
        session?.run { player.release(); release() }
        session = null; player = null; BenchConfig.processor = null
        super.onDestroy()
    }
}

/** Cadeia própria: só o nosso processador (velocidade já incluída). */
@UnstableApi
class BenchChain(private val processor: BenchProcessor, private val live: Boolean) : AudioProcessorChain {
    override fun getAudioProcessors(): Array<AudioProcessor> = arrayOf(processor)
    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
        if (live) return PlaybackParameters(1f, 1.0001f) // força o Media3 a perguntar a posição para nós
        processor.setRate(playbackParameters.speed)
        return playbackParameters
    }
    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean) = false
    override fun getMediaDuration(playoutDuration: Long): Long = processor.mediaDurationUs(playoutDuration)
    override fun getSkippedOutputFrameCount(): Long = 0
}
