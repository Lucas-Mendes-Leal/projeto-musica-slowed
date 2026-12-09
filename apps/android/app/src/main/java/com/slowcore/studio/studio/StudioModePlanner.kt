package com.slowcore.studio.studio

import com.slowcore.studio.audiofx.NativePresetSettings
import com.slowcore.studio.dsp.StudioPitch
import java.util.Locale
import kotlin.math.abs

/**
 * Regras do Modo Estúdio (Etapa 5C.4.1), sem Android: quando dá para ligar, quais tons a Bolha
 * oferece e o texto de cada situação.
 */
object StudioModePlanner {

    /** Chip de tom do Modo Estúdio (vem do catálogo oficial de presets). */
    data class PitchChip(val presetId: String, val label: String, val semitones: Float)

    enum class Availability { OK, NO_SESSION, BLOCKED_APP }

    /** Apps que bloqueiam a cópia do áudio (verificado no aparelho, pesquisa §8 E2). */
    private val BLOCKED_PACKAGES = mapOf("com.spotify.music" to "Spotify")

    private val PITCH_PRESETS = listOf("slowed-reverb" to "Slowed", "normal" to "Normal", "nightcore" to "Nightcore")

    fun pitchChips(catalog: List<NativePresetSettings>): List<PitchChip> =
        PITCH_PRESETS.mapNotNull { (id, name) ->
            val preset = catalog.firstOrNull { it.id == id } ?: return@mapNotNull null
            val semitones = StudioPitch.semitonesFor(preset)
            // nome em cima, semitons embaixo: os 3 chips ficam com a mesma altura
            PitchChip(id, "$name\n${formatSemitones(semitones)}", semitones)
        }

    /** "+4,3" / "−2,8" (sinal de menos tipográfico, vírgula decimal). */
    fun formatSemitones(semitones: Float): String {
        val text = String.format(Locale.ROOT, "%.1f", abs(semitones)).replace('.', ',')
        return when {
            semitones > 0.05f -> "+$text"
            semitones < -0.05f -> "−$text"
            else -> "0"
        }
    }

    /**
     * Só dá para silenciar o original com a sessão de áudio dele (> 0). A sessão 0 é o mix
     * global e calaria o próprio SlowCore.
     */
    fun availability(sessionId: Int?, packageName: String?): Availability = when {
        packageName != null && packageName in BLOCKED_PACKAGES -> Availability.BLOCKED_APP
        sessionId == null || sessionId <= 0 -> Availability.NO_SESSION
        else -> Availability.OK
    }

    fun blockedAppName(packageName: String?): String? = packageName?.let { BLOCKED_PACKAGES[it] }

    /**
     * Etapa 5C.4.3: velocidade do Slowed de verdade, do preset oficial "slowed-reverb" (0,85×).
     * null se o catálogo não tiver o preset ou ele não for mais lento.
     */
    fun slowedRealSpeed(catalog: List<NativePresetSettings>): Float? =
        catalog.firstOrNull { it.id == "slowed-reverb" && it.enabled }
            ?.speed
            ?.takeIf { it < 1f && it > 0f }
            ?.let { VinylPlan.clampSpeed(it) }

    /**
     * Filtro anti-chiado do Nightcore (regra do projeto), do preset oficial "nightcore"
     * (`lowPassHz`, 16 kHz). Fallback 16 kHz se o catálogo não tiver.
     */
    fun antiHissHz(catalog: List<NativePresetSettings>): Float =
        catalog.firstOrNull { it.id == "nightcore" }?.lowPassHz?.takeIf { it in 1_000f..19_000f } ?: 16_000f

    /** Liga o anti-chiado só quando o tom sobe (Nightcore, Sped Up, velocidade > 1). */
    fun lowPassForPitch(semitones: Float, antiHissHz: Float): Float = if (semitones > 0.05f) antiHissHz else 0f

    /** Apps de vídeo: o atraso do som aparece na boca de quem canta (5C.4.4). */
    private val VIDEO_PACKAGES = setOf(
        "com.google.android.youtube",
        "app.revanced.android.youtube",
        "com.google.android.apps.youtube.kids",
    )

    /**
     * Blocos menores no tom só para vídeo: ~75 ms de atraso em vez de ~140 ms, com qualidade um
     * pouco menor. Em app só de música o atraso quase não importa e a qualidade vale mais.
     */
    fun prefersLowLatency(packageName: String?): Boolean = packageName in VIDEO_PACKAGES

    /** Faixa de velocidade que o YouTube oferece (0,25× a 2×). */
    const val MIN_APP_SPEED = 0.25f
    const val MAX_APP_SPEED = 2f

    /**
     * Etapa 5C.4.2: o YouTube muda a velocidade mantendo o tom (*time-stretch*). Descendo ou
     * subindo `12·log2(v)` semitons, o resultado vira o disco mais lento/rápido de verdade
     * (ex.: 0,75× → −4,98 = Slowed real). null = velocidade desconhecida.
     */
    fun semitonesForAppSpeed(speed: Float?): Float? {
        if (speed == null || !speed.isFinite() || speed <= 0f) return null
        if (abs(speed - 1f) < 0.005f) return 0f
        return StudioPitch.semitonesForSpeed(speed.coerceIn(MIN_APP_SPEED, MAX_APP_SPEED).toDouble())
            .toFloat()
            .coerceIn(StudioPitch.MIN_SEMITONES, StudioPitch.MAX_SEMITONES)
    }

    /** 350 ms → "0,35". */
    fun formatSeconds(ms: Int): String =
        String.format(Locale.ROOT, "%.2f", ms / 1000f).replace('.', ',')

    /** "0,75×" / "1,25×". */
    fun formatSpeed(speed: Float): String =
        String.format(Locale.ROOT, "%.2f", speed).replace('.', ',') + "×"

    /**
     * Velocidade informada pelo app no PlaybackState: só vale tocando (pausado, alguns apps
     * mandam 0) e dentro da faixa plausível.
     */
    fun usableAppSpeed(isPlaying: Boolean, reported: Float): Float? =
        reported.takeIf { isPlaying && it.isFinite() && it in 0.1f..4f }
}

/**
 * Detecta app que bloqueia a cópia: se, desde que o Modo Estúdio ligou, só chegou silêncio por
 * [limitMs], a cópia está vazia (o app tocando e nós sem som). Depois do primeiro som de
 * verdade, pausas na música não contam.
 */
class SilenceWatchdog(private val sampleRate: Int, private val limitMs: Long = 5_000) {
    private var silentFrames = 0L
    var heardSound = false
        private set

    /** Retorna true quando deve desistir. */
    fun onBlock(frames: Int, silent: Boolean): Boolean {
        if (heardSound) return false
        if (!silent) {
            heardSound = true
            return false
        }
        silentFrames += frames
        return silentFrames * 1000 / sampleRate >= limitMs
    }

    companion object {
        /** Bloco "mudo": nenhuma amostra passa de ±2 (ruído de arredondamento). */
        fun isSilent(samples: ShortArray, length: Int): Boolean {
            for (i in 0 until length) if (samples[i] > 2 || samples[i] < -2) return false
            return true
        }
    }
}
