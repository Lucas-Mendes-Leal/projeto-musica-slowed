package com.slowcore.nativo.ui

import com.slowcore.core.presets.CustomPreset
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.core.presets.PresetDefinition
import com.slowcore.nativo.playback.SpeedChoice

/** Os filtros da aba Presets, como no app antigo; [family] = null mostra todos. */
enum class PresetFilter(val label: String, val family: String?) {
    All("Todos", null),
    Slowed("Slowed", "slowed"),
    Fast("Acelerados", "nightcore"),
    Ambience("Ambiente", "atmospheric"),
    ;

    /** O Normal aparece em todos, para voltar ao som original de qualquer filtro. */
    fun accepts(preset: PresetDefinition): Boolean = family == null || preset.family == family || preset.id == SpeedChoice.NORMAL

    fun accepts(preset: CustomPreset): Boolean = family == null || preset.kind == family
}

object PresetText {
    /** "Slowed", "Acelerados", "Ambiente": a categoria de um preset salvo, com o nome do filtro. */
    fun family(id: String): String = PresetFilter.entries.first { it.family == id }.label

    /** "Slowed · 0,80x · Salão": a linha de baixo de um preset salvo. */
    fun summary(preset: CustomPreset): String = family(preset.kind) + " · " + FineTune.summary(preset.settings)

    /** A linha de baixo do cartão, a mesma do app antigo; [rate] = a velocidade que a música usa agora (Automático). */
    fun summary(preset: PresetDefinition, rate: Double? = null): String {
        val speed = SpeedChoice.rateLabel(rate ?: SpeedChoice.engineFor(preset.settings).rate)
        return when (preset.id) {
            "normal" -> "Som original"
            "8d-audio" -> "$speed · Movimento 8D"
            "daycore" -> "$speed · Grave e seco"
            "sped-up" -> "$speed · Limpo"
            "lofi" -> "$speed · Vinil quente"
            "muffled" -> "Som abafado"
            "underwater" -> "Fundo + Eco"
            "vintage-radio" -> "Rádio AM"
            "bass-boost" -> "Graves fortes"
            "empty-mall" -> "Catedral · Vaporwave"
            "concert-hall" -> "Salão · Arena"
            "phonk-drive" -> "Graves e distorção"
            "cassette" -> "Fita K7 · Chiado"
            "rain" -> "Chuva · Quarto"
            "storm" -> "Tempestade · Trovões"
            else -> "$speed · " + PresetCatalog.reverbRoomLabels[preset.settings.reverbRoom].orEmpty().replaceFirstChar(Char::uppercase)
        }
    }
}
