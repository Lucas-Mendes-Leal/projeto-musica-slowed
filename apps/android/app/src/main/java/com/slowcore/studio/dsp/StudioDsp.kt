package com.slowcore.studio.dsp

/**
 * Motor nativo da Camada B (Etapa 5C.3): tom ao vivo (Signalsmith Stretch, MIT), ganho e
 * limiter a -1 dBFS. Recebe blocos PCM 16 bits intercalados e devolve o mesmo número de
 * amostras (só o tom muda, o tempo não). Processar e fechar são seguros entre threads.
 */
class StudioDsp(
    sampleRate: Int,
    val channels: Int,
    maxFrames: Int = sampleRate / 10,
    quality: Quality = Quality.CHEAPER,
) : AutoCloseable {
    /** Tamanho dos blocos do Stretch: menos atraso custa um pouco mais de processamento. */
    enum class Quality(val blockMs: Int, val intervalMs: Int) {
        /** Preset "mais barato" do Signalsmith: ~140 ms de atraso. */
        CHEAPER(0, 0),

        /** Etapa 5C.4.4: ~75 ms de atraso, para acompanhar vídeo. */
        LOW_LATENCY(60, 15),
    }

    private val lock = Any()
    private var handle: Long

    init {
        ensureLoaded()
        handle = nativeCreate(sampleRate, channels, maxFrames, quality.blockMs, quality.intervalMs)
        check(handle != 0L) { "motor nativo recusou $sampleRate Hz / $channels canais" }
    }

    /** Tom em semitons (-12 a +12); 0 desliga o Stretch (passagem limpa, sem atraso extra). */
    fun setPitchSemitones(semitones: Float) = synchronized(lock) {
        if (handle != 0L) nativeSetPitch(handle, semitones)
    }

    /** Filtro anti-chiado (passa-baixa) em Hz, ex.: 16 000 no Nightcore; 0 desliga. */
    fun setLowPassHz(hz: Float) = synchronized(lock) {
        if (handle != 0L) nativeSetLowPassHz(handle, hz)
    }

    /** Ajuste de volume em dB (-12 a +12); o limiter segura o teto em -1 dBFS. */
    fun setGainDb(gainDb: Float) = synchronized(lock) {
        if (handle != 0L) nativeSetGainDb(handle, gainDb)
    }

    /** Atraso extra do tom, em quadros. */
    val latencyFrames: Int
        get() = synchronized(lock) { if (handle != 0L) nativeLatencyFrames(handle) else 0 }

    /** Processa [length] amostras de [buffer] no lugar. */
    fun process(buffer: ShortArray, length: Int = buffer.size) {
        require(length in 0..buffer.size && length % channels == 0) { "bloco inválido: $length" }
        synchronized(lock) {
            if (handle != 0L) nativeProcess(handle, buffer, length)
        }
    }

    override fun close() = synchronized(lock) {
        if (handle != 0L) {
            nativeRelease(handle)
            handle = 0L
        }
    }

    companion object {
        @Volatile
        private var loaded = false

        /** true quando a biblioteca nativa existe neste aparelho (ABI suportada). */
        fun isAvailable(): Boolean = runCatching { ensureLoaded() }.isSuccess

        private fun ensureLoaded() {
            if (!loaded) {
                System.loadLibrary("slowcore_dsp")
                loaded = true
            }
        }

        @JvmStatic private external fun nativeCreate(
            sampleRate: Int,
            channels: Int,
            maxFrames: Int,
            blockMs: Int,
            intervalMs: Int,
        ): Long
        @JvmStatic private external fun nativeRelease(handle: Long)
        @JvmStatic private external fun nativeSetPitch(handle: Long, semitones: Float)
        @JvmStatic private external fun nativeSetGainDb(handle: Long, gainDb: Float)
        @JvmStatic private external fun nativeSetLowPassHz(handle: Long, hz: Float)
        @JvmStatic private external fun nativeLatencyFrames(handle: Long): Int
        @JvmStatic private external fun nativeProcess(handle: Long, buffer: ShortArray, length: Int): Int
    }
}
