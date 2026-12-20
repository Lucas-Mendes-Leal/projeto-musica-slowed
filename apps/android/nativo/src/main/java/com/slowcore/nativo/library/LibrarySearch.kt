package com.slowcore.nativo.library

import java.text.Normalizer
import java.util.Locale

/** N5.2d: a busca da biblioteca, sem ligar para acento nem maiúscula (como `normalizeSearchText` do app antigo). */
object LibrarySearch {
    private val ACCENTS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase(Locale.ROOT).trim()

    /** Todas as palavras digitadas precisam aparecer, em qualquer ordem: "banda lenta" acha "A lenta · Banda 1". */
    class Query(text: String) {
        private val words = normalize(text).split(SPACES).filter { it.isNotEmpty() }
        val isEmpty: Boolean get() = words.isEmpty()

        fun matches(track: LibraryTrack) = matches(track.searchText)

        /** O nome da playlist ou uma música dela. */
        fun matches(playlist: LibraryPlaylist) = matches(normalize(playlist.name)) || playlist.tracks.any(::matches)

        private fun matches(normalized: String) = words.all { it in normalized }
    }

    fun nothingFound(query: String) = "Nenhuma música encontrada para “${query.trim()}”."
}
