package com.slowcore.core.audio

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * N4.7c2: o começo da próxima música, já decodificado em PCM 16 bits (buffer direto, na ordem do aparelho),
 * para a passagem suave: o processador toca esse começo num segundo motor enquanto a música atual termina.
 * Fica pronto fora da linha do áudio ([decode]) e só é lido depois.
 */
class TrackHead(
    /** A faixa que vem depois na fila (a passagem só acontece se o Media3 for mesmo para ela). */
    val item: MediaItem,
    val pcm: ByteBuffer,
    val frames: Int,
    val channels: Int,
    val sampleRate: Int,
    /** Duração da música inteira (do arquivo), ou 0 se não se sabe. */
    val durationUs: Long,
) {
    /** O começo vai até o fim da música (ela é curta). */
    val complete: Boolean get() = durationUs > 0 && frames >= durationUs * sampleRate / 1_000_000L

    /** Amostra `c` do quadro `frame`. */
    fun sample(frame: Int, c: Int): Short = pcm.getShort((frame * channels + c) * 2)

    companion object {
        /**
         * Os primeiros `seconds` segundos de `uri` (ou a música inteira, se for menor). null se foi cancelado
         * ou o arquivo não abre.
         */
        fun decode(
            context: Context,
            item: MediaItem,
            uri: Uri,
            seconds: Double,
            isCancelled: () -> Boolean = { false },
        ): TrackHead? {
            val extractor = MediaExtractor()
            return try {
                extractor.setDataSource(context, uri, null)
                val format = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                    .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                val durationUs = format?.takeIf { it.containsKey(MediaFormat.KEY_DURATION) }?.getLong(MediaFormat.KEY_DURATION) ?: 0L
                var pcm: ByteBuffer? = null
                var frames = 0
                var maxFrames = 0
                var headChannels = 0
                var headRate = 0
                var full = false
                AudioDecoder.decode(extractor, { samples, count, channels, rate ->
                    if (pcm == null) {
                        headChannels = channels
                        headRate = rate
                        maxFrames = (seconds * rate).toInt().coerceAtLeast(1)
                        pcm = ByteBuffer.allocateDirect(maxFrames * channels * 2).order(ByteOrder.nativeOrder())
                    }
                    if (channels != headChannels || rate != headRate) {
                        full = true // o formato mudou no meio (raro): fica com o que já tem
                    } else {
                        val take = minOf(count / channels, maxFrames - frames)
                        val buffer = pcm!!
                        buffer.position(frames * channels * 2)
                        buffer.asShortBuffer().put(samples, 0, take * channels)
                        frames += take
                        if (frames >= maxFrames) full = true
                    }
                }) { full || isCancelled() }
                val buffer = pcm
                if (isCancelled() || buffer == null || frames == 0) {
                    null
                } else {
                    buffer.position(0)
                    TrackHead(item, buffer, frames, headChannels, headRate, durationUs)
                }
            } catch (e: Exception) {
                Log.w(TAG, "não deu para preparar o começo da próxima música: ${e.javaClass.simpleName}")
                null
            } finally {
                extractor.release()
            }
        }

        private const val TAG = "SlowCoreEngine"
    }
}
