package com.slowcore.nativo.library

import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.studio.playlist.PlaylistEffect

/**
 * N5.2e: o efeito guardado na playlist, no formato do app antigo (`PlaylistEffectConfig`), e o do tocador novo.
 * Os presets personalizados chegam na N5.3c: até lá ficam guardados como estão e, ao tocar, vale o efeito atual.
 */
object PlaylistEffects {
    const val USE_CURRENT = "Usar efeito atual"

    /** null = a playlist não troca o efeito: não tem um guardado ou ele ainda não existe no tocador novo. */
    fun choice(effect: PlaylistEffect?): EffectChoice? {
        if (effect == null || PresetCatalog.byId(effect.presetId) == null) return null
        return EffectChoice.of(effect.presetId, effect.ambiences)
    }

    fun stored(choice: EffectChoice) = PlaylistEffect(choice.speedId, choice.ambiences)

    /** "Slowed + Chuva"; null sem efeito guardado. */
    fun label(effect: PlaylistEffect?): String? {
        if (effect == null) return null
        choice(effect)?.let { return it.title }
        val base = if (effect.presetId == CUSTOM) "Personalizado" else effect.presetId
        return (listOf(base) + effect.ambiences.map { PresetCatalog.byId(it)?.shortLabel ?: it }).joinToString(" + ")
    }

    private const val CUSTOM = "custom"
}
