package com.slowcore.core.audio

import android.content.res.AssetManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * N4.6c: os loops de chuva e tempestade do motor web (gravações CC0 de `apps/extension/public/textures`,
 * com os créditos em `textures/CREDITOS.md`), que o build deste módulo copia para os assets.
 *
 * Cada loop é decodificado uma vez (Opus em Ogg, pelo decodificador do Android) e convertido pelo motor
 * C++ para a taxa da música, numa linha de execução própria, longe do áudio. Enquanto não fica pronto,
 * o motor toca sem chuva, como o motor web enquanto baixa o arquivo.
 *
 * O decodificador de Opus do Android leva uns 4 s para cada loop num celular de entrada; com [cacheDir], o
 * PCM decodificado fica guardado (cerca de 8 MB por loop) e das próximas vezes carrega em instantes.
 *
 * O Android só lê Opus dentro de Ogg a partir do 10; antes disso a chuva não toca (o resto do som segue).
 */
class RainTextures(private val assets: AssetManager, private val cacheDir: File? = null) {
    enum class Kind(val code: Int, val assetPath: String, val lufs: Double) {
        RAIN(0, "textures/rain-calm.ogg", -20.0),
        STORM(1, "textures/rain-storm.ogg", -24.0),
    }

    /** PCM 16 bits intercalado, como saiu do decodificador. */
    class Decoded(val pcm: ShortArray, val channels: Int, val sampleRate: Int) {
        val frames: Int get() = if (channels > 0) pcm.size / channels else 0
    }

    private val ready = ConcurrentHashMap<Pair<Kind, Int>, Long>()
    private val loading = ConcurrentHashMap.newKeySet<Pair<Kind, Int>>()
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "SlowCoreRain").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    /** O loop pronto para um motor nesta taxa, ou 0 se ainda não está (e começa a preparar). */
    fun textureFor(kind: Kind, sampleRate: Int): Long {
        val key = kind to sampleRate
        ready[key]?.let { return it }
        if (SUPPORTED && loading.add(key)) worker.execute { prepare(key) }
        return 0L
    }

    private fun prepare(key: Pair<Kind, Int>) {
        val (kind, rate) = key
        try {
            val started = System.nanoTime()
            val decoded = cached(kind) ?: decode(assets, kind.assetPath).also { store(kind, it) }
            val texture = NativeEngine.createRainTexture(decoded.pcm, decoded.channels, decoded.sampleRate, rate, kind.lufs)
            if (texture != 0L) ready[key] = texture
            Log.i(TAG, "chuva ${kind.name.lowercase()} pronta para $rate Hz em ${(System.nanoTime() - started) / 1_000_000} ms")
        } catch (e: Exception) {
            Log.w(TAG, "não deu para preparar a chuva ${kind.name.lowercase()}", e)
        }
    }

    private fun cacheFile(kind: Kind): File? = cacheDir?.let { File(it, "rain/${kind.name.lowercase()}-v1.pcm") }

    /** PCM guardado de uma vez anterior: canais, taxa e as amostras em 16 bits. */
    private fun cached(kind: Kind): Decoded? {
        val file = cacheFile(kind)?.takeIf { it.isFile } ?: return null
        return try {
            val bytes = file.readBytes()
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val channels = buffer.int
            val rate = buffer.int
            val pcm = ShortArray((bytes.size - 8) / 2)
            buffer.asShortBuffer().get(pcm)
            Decoded(pcm, channels, rate)
        } catch (e: Exception) {
            Log.w(TAG, "cache da chuva ilegível; decodificando de novo", e)
            null
        }
    }

    private fun store(kind: Kind, decoded: Decoded) {
        val file = cacheFile(kind) ?: return
        try {
            file.parentFile?.mkdirs()
            val buffer = ByteBuffer.allocate(8 + decoded.pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(decoded.channels).putInt(decoded.sampleRate)
            buffer.asShortBuffer().put(decoded.pcm)
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeBytes(buffer.array())
            if (!temp.renameTo(file)) temp.delete()
        } catch (e: Exception) {
            Log.w(TAG, "não deu para guardar a chuva decodificada", e)
        }
    }

    companion object {
        private const val TAG = "SlowCoreRain"
        private const val TIMEOUT_US = 10_000L

        /** Opus dentro de Ogg: o `MediaExtractor` lê a partir do Android 10. */
        val SUPPORTED: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        /** Decodifica um asset de áudio inteiro para PCM 16 bits. */
        fun decode(assets: AssetManager, path: String): Decoded {
            val extractor = MediaExtractor()
            try {
                assets.openFd(path).use { fd -> extractor.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
                val track = (0 until extractor.trackCount).first {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                }
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                var out = ShortArray(1 shl 20)
                var size = 0
                try {
                    codec.configure(format, null, null, 0)
                    codec.start()
                    val info = MediaCodec.BufferInfo()
                    var inputDone = false
                    var outputDone = false
                    while (!outputDone) {
                        // entrega todos os pacotes que couberem, sem esperar
                        while (!inputDone) {
                            val index = codec.dequeueInputBuffer(0)
                            if (index < 0) break
                            val read = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                        // recolhe tudo o que já saiu; só espera quando não há mais nada a entregar
                        while (true) {
                            val index = codec.dequeueOutputBuffer(info, if (inputDone) TIMEOUT_US else 0L)
                            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) break
                            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                sampleRate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                continue
                            }
                            if (index < 0) continue
                            val bytes = codec.getOutputBuffer(index)!!
                            bytes.position(info.offset)
                            bytes.limit(info.offset + info.size)
                            val count = info.size / 2
                            if (size + count > out.size) out = out.copyOf(maxOf(out.size * 2, size + count))
                            bytes.order(ByteOrder.nativeOrder()).asShortBuffer().get(out, size, count)
                            size += count
                            codec.releaseOutputBuffer(index, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                                break
                            }
                        }
                    }
                } finally {
                    codec.stop()
                    codec.release()
                }
                return Decoded(out.copyOf(size), channels, sampleRate)
            } finally {
                extractor.release()
            }
        }
    }
}
