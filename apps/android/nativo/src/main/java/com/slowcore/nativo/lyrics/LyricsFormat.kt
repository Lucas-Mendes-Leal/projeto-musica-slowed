package com.slowcore.nativo.lyrics

import java.util.Locale
import kotlin.math.abs

/** Os textos da letra (`LyricsPanel.tsx`). */
object LyricsFormat {
    fun source(source: String): String = when (source) {
        "embedded" -> "Veio no arquivo da música"
        "youtube-subtitles" -> "Legenda do vídeo"
        "imported-lrc" -> "De um arquivo seu"
        "manual" -> "Escrita por você"
        "custom-provider" -> "Do seu serviço de letras"
        "lrclib" -> "LRCLIB"
        "youtube-music" -> "YouTube Music, sem tempo"
        "youtube-auto-captions" -> "Legenda automática do YouTube, aproximada"
        "kugou" -> "KuGou"
        "letras" -> "Letras.mus.br, sem tempo"
        "ai-aligned" -> "Sincronizada por IA no PC, pode ter erros"
        "ai-transcribed" -> "Gerada por IA no PC, pode ter erros"
        else -> "Guardada no aparelho"
    }

    /** "0,5 s mais cedo"; null sem ajuste. */
    fun offset(seconds: Double): String? =
        if (seconds == 0.0) null
        else String.format(Locale.ROOT, "%.1f", abs(seconds)).replace('.', ',') + if (seconds > 0) " s mais cedo" else " s mais tarde"

    /** Um silêncio marcado na letra aparece como uma nota. */
    fun line(text: String) = text.ifEmpty { "♪" }
}
