package com.slowcore.nativo.lyrics

import com.slowcore.nativo.playback.PlayerFormat
import com.slowcore.studio.playlist.LyricsCandidate
import java.util.Locale
import kotlin.math.abs

/** Os textos da letra (`LyricsPanel.tsx`). */
object LyricsFormat {
    const val NOT_FOUND = "Nenhuma letra encontrada para este nome."
    const val OFFLINE = "Sem internet agora. Quando voltar, toque em Buscar."
    const val SEARCH_FAILED = "Não foi possível buscar a letra agora."

    const val FILE_TOO_BIG = "Este arquivo é grande demais para ser uma letra."
    const val TEXT_TOO_BIG = "Esse texto é grande demais para ser uma letra."

    fun searching(fromYouTube: Boolean) =
        if (fromYouTube) "Procurando a letra em várias fontes. Pode levar até 30 segundos." else "Procurando a letra…"

    /** O que sai do aparelho: as músicas do YouTube são procuradas também no próprio YouTube. */
    fun privacy(fromYouTube: Boolean) =
        (if (fromYouTube) "Vão para a internet só o nome, o artista, a duração e o endereço do vídeo." else "Só o nome da música e o do artista vão para a internet.") +
            " A letra fica guardada no aparelho."

    /** "Alfa · 3:20 · LRCLIB". */
    fun candidate(candidate: LyricsCandidate): String = listOfNotNull(
        candidate.artist.ifEmpty { "Artista desconhecido" },
        PlayerFormat.time(candidate.durationSeconds * 1000L).takeIf { candidate.durationSeconds > 0 },
        source(candidate.source),
    ).joinToString(" · ")

    fun kind(candidate: LyricsCandidate): String = when {
        candidate.source == "youtube-auto-captions" -> "Aproximada"
        candidate.syncedLyrics != null -> "Com tempo"
        else -> "Só texto"
    }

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
