package com.slowcore.core.audio

import android.content.Context
import android.content.res.AssetManager
import android.media.MediaExtractor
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

    /** Como [textureFor], mas espera o loop ficar pronto (a exportação não pode começar sem ele). */
    fun awaitTexture(kind: Kind, sampleRate: Int): Long {
        textureFor(kind, sampleRate).takeIf { it != 0L }?.let { return it }
        worker.submit {}.get() // a fila é de uma linha só: quando este termina, o loop já foi preparado
        return ready[kind to sampleRate] ?: 0L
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

    // v2: a v1 guardava o enchimento do fim do Opus (N4.8b)
    private fun cacheFile(kind: Kind): File? = cacheDir?.let { File(it, "rain/${kind.name.lowercase()}-v2.pcm") }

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

        @Volatile private var sharedInstance: RainTextures? = null

        /** Um só por app: o tocador e a exportação usam os mesmos loops na memória. */
        fun shared(context: Context): RainTextures = sharedInstance ?: synchronized(this) {
            sharedInstance ?: context.applicationContext.let { RainTextures(it.assets, it.cacheDir) }.also { sharedInstance = it }
        }

        /** Opus dentro de Ogg: o `MediaExtractor` lê a partir do Android 10. */
        val SUPPORTED: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        /**
         * Decodifica um loop Opus inteiro para PCM 16 bits, no tamanho que o arquivo declara. O decodificador
         * do Android entrega também o enchimento do último pacote, que o Chrome corta: num loop, isso seria
         * um tropeço a cada volta.
         */
        fun decode(assets: AssetManager, path: String): Decoded {
            val all = decodeWithPadding(assets, path)
            val frames = OggOpusLength.frames(assets.open(path).use { it.readBytes() }) ?: return all
            // o tamanho declarado é sempre a 48 kHz; em outra taxa não há corte exato
            if (all.sampleRate != OggOpusLength.SAMPLE_RATE || frames >= all.frames) return all
            return Decoded(all.pcm.copyOf(frames.toInt() * all.channels), all.channels, all.sampleRate)
        }

        /** Tudo o que sai do decodificador, com o enchimento do fim. */
        internal fun decodeWithPadding(assets: AssetManager, path: String): Decoded {
            val extractor = MediaExtractor()
            try {
                assets.openFd(path).use { fd -> extractor.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
                var out = ShortArray(1 shl 20)
                var size = 0
                var channels = 0
                var sampleRate = 0
                AudioDecoder.decode(extractor, { samples, count, ch, rate ->
                    channels = ch
                    sampleRate = rate
                    if (size + count > out.size) out = out.copyOf(maxOf(out.size * 2, size + count))
                    System.arraycopy(samples, 0, out, size, count)
                    size += count
                })
                return Decoded(out.copyOf(size), channels, sampleRate)
            } finally {
                extractor.release()
            }
        }
    }
}
