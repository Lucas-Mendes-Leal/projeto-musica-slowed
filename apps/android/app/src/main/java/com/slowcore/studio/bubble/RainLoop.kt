package com.slowcore.studio.bubble

import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow

/**
 * Fase 8 (Etapa 8.2): Chuva e Tempestade sobre outros apps. Não dá para somar a chuva dentro
 * do áudio de outro app, então a Bolha toca o loop CC0 **ao lado** da música, como som próprio
 * do SlowCore, sem pedir foco de áudio (o app de música não é avisado para pausar).
 *
 * Volume: no app a chuva acompanha o volume medido da música; aqui não dá para ouvir o áudio
 * de outro app sem permissão de gravar, então a conta usa o volume típico dos serviços de
 * streaming (−14 LUFS) com o mesmo ajuste do app (nível 0,5 = 14 LU abaixo da música).
 * Lógica pura, testável em JUnit; quem toca é [RainLoopPlayer].
 */
object RainLoop {
    /** Um loop do APK (mesmos arquivos e volumes de apps/extension/src/audio/rainTextures.ts). */
    data class Loop(val presetId: String, val assetPath: String, val lufs: Float)

    val LOOPS: List<Loop> = listOf(
        Loop("rain", "textures/rain-calm.ogg", -20f),
        Loop("storm", "textures/rain-storm.ogg", -24f),
    )

    /** Volume típico da música nos apps de streaming (Spotify, YouTube e YT Music normalizam em −14). */
    const val ASSUMED_MUSIC_LUFS = -14f

    /** Nível 0,5 → chuva 14 LU abaixo da música (o mesmo aprovado de ouvido no app). */
    const val OFFSET_LU_AT_HALF = -14f

    /** Teto do ganho: os loops têm pico ≤ −3,5 dBFS, então a chuva sozinha nunca estoura. */
    const val MAX_GAIN = 1f

    const val DEFAULT_LEVEL = 0.5f

    /** Passo do controle de volume da Bolha (5 %). */
    const val LEVEL_STEPS = 20

    /** Loop dos ambientes escolhidos (Chuva e Tempestade são do mesmo grupo: no máximo um). */
    fun loopFor(ambiences: List<String>): Loop? = LOOPS.firstOrNull { it.presetId in ambiences }

    fun loopById(presetId: String?): Loop? = LOOPS.firstOrNull { it.presetId == presetId }

    /** Ganho linear (0–1) do loop para um nível de 0 a 1. Cada dobro do nível soma 6 dB. */
    fun gain(loop: Loop, level: Float): Float {
        if (!level.isFinite() || level <= 0f) return 0f
        val offset = OFFSET_LU_AT_HALF + 20f * log10(level / 0.5f)
        val gainDb = ASSUMED_MUSIC_LUFS + offset - loop.lufs
        return min(MAX_GAIN, 10f.pow(gainDb / 20f))
    }

    /**
     * A chuva só toca com a Bolha ligada, um chip de chuva escolhido, volume acima de zero e
     * outro app tocando música (não fica chovendo no silêncio nem por cima do player do SlowCore,
     * que já tem a chuva dele).
     */
    fun shouldPlay(loop: Loop?, enabled: Boolean, level: Float, otherMediaPlaying: Boolean): Boolean =
        loop != null && enabled && level > 0f && otherMediaPlaying

    /** Há música de outro app tocando? (o vigia já deixa a chuva da Bolha de fora da conta) */
    fun otherMediaPlaying(otherMediaPlayers: Int, slowCoreAppPlaying: Boolean): Boolean =
        !slowCoreAppPlaying && otherMediaPlayers > 0
}
