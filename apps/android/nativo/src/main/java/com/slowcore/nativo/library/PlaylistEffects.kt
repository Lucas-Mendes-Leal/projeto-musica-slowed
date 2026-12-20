package com.slowcore.nativo.library

import com.slowcore.core.presets.AudioClamp
import com.slowcore.core.presets.CustomPreset
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.studio.playlist.PlaylistEffect

/** N5.2e: o efeito guardado na playlist, no formato do app antigo (`PlaylistEffectConfig`), e o do tocador novo. */
object PlaylistEffects {
    const val USE_CURRENT = "Usar efeito atual"

    /**
     * null = a playlist não troca o efeito: não tem um guardado ou ele não existe mais. Um preset salvo (N5.3c) é
     * procurado em [saved] na hora, então alterar ele muda também a playlist.
     */
    fun choice(effect: PlaylistEffect?, saved: List<CustomPreset> = emptyList()): EffectChoice? {
        if (effect == null) return null
        if (effect.presetId == AudioClamp.CUSTOM) {
            val preset = saved.firstOrNull { it.id == effect.customPresetId } ?: return null
            return EffectChoice.of(null, effect.ambiences, saved = preset)
        }
        if (PresetCatalog.byId(effect.presetId) == null) return null
        return EffectChoice.of(effect.presetId, effect.ambiences)
    }

    fun stored(choice: EffectChoice): PlaylistEffect =
        choice.saved?.let { PlaylistEffect(AudioClamp.CUSTOM, choice.ambiences, it.id) } ?: PlaylistEffect(choice.speedId, choice.ambiences)

    /** "Slowed + Chuva", "Meu preset"; null sem efeito guardado. */
    fun label(effect: PlaylistEffect?, saved: List<CustomPreset> = emptyList()): String? {
        if (effect == null) return null
        choice(effect, saved)?.let { return it.title }
        val base = if (effect.presetId == AudioClamp.CUSTOM) EffectChoice.CUSTOM_TITLE else effect.presetId
        return (listOf(base) + effect.ambiences.map { PresetCatalog.byId(it)?.shortLabel ?: it }).joinToString(" + ")
    }
}
