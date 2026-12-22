package com.slowcore.studio.storage

import com.slowcore.studio.playlist.PersonalPlaylistTrack

/**
 * N6.1: as regras da porta que o app antigo abre para o app novo copiar a biblioteca.
 * A porta só abre para apps com a mesma assinatura (permissão `signature`) e só entrega
 * a lista de músicas, o backup e os arquivos que estão nessa lista.
 */
object LibraryBridgeRules {
    const val OLD_APP_PACKAGE = "com.slowcore.studio"
    const val AUTHORITY = "com.slowcore.studio.librarybridge"
    const val PERMISSION = "com.slowcore.studio.permission.LIBRARY_BRIDGE"
    const val PATH_TRACKS = "tracks"
    const val PATH_BACKUP = "backup"
    const val PATH_FILE = "file"

    /** Um nome de arquivo simples, sem pasta e sem os nomes especiais. */
    fun isPlainName(name: String): Boolean =
        name.isNotBlank() && name.length <= 255 && '/' !in name && '\\' !in name && name != "." && name != ".." && '\u0000' !in name

    /** Os arquivos que a porta pode entregar: o áudio e a capa de cada música da lista. */
    fun servableFiles(tracks: List<PersonalPlaylistTrack>): Set<String> =
        tracks.flatMap { listOf(it.fileName, it.thumbnailFileName) }.filter(::isPlainName).toSet()

    /** Se a música do app antigo já está no novo: mesmo id, mesmo conteúdo ou mesmo vídeo. */
    fun isAlreadyHere(track: PersonalPlaylistTrack, local: List<PersonalPlaylistTrack>): Boolean =
        local.any { mine ->
            mine.id == track.id ||
                (track.contentHash.isNotEmpty() && mine.contentHash == track.contentHash) ||
                (track.videoId.isNotEmpty() && mine.videoId == track.videoId)
        }

    data class Summary(
        val tracks: Int,
        val bytes: Long,
        val alreadyHere: Int,
        val toCopy: Int,
        val bytesToCopy: Long,
    )

    /** O que falta trazer, na ordem do app antigo. */
    fun missing(incoming: List<PersonalPlaylistTrack>, local: List<PersonalPlaylistTrack>): List<PersonalPlaylistTrack> =
        incoming.filterNot { isAlreadyHere(it, local) }

    fun summarize(incoming: List<PersonalPlaylistTrack>, local: List<PersonalPlaylistTrack>): Summary {
        val missing = missing(incoming, local)
        return Summary(
            tracks = incoming.size,
            bytes = incoming.sumOf { it.sizeBytes },
            alreadyHere = incoming.size - missing.size,
            toCopy = missing.size,
            bytesToCopy = missing.sumOf { it.sizeBytes },
        )
    }
}
