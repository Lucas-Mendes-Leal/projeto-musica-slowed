package com.slowcore.nativo.library

import com.slowcore.nativo.playback.PlayerFormat
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import java.io.File
import kotlin.math.roundToInt

/** N5.2a: uma música da biblioteca, já com os textos prontos para a lista rolar sem fazer contas. */
data class LibraryTrack(
    val id: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int,
    val audioPath: String,
    val coverPath: String?,
    /** Como veio da música; vazio = não se sabe ([artist] tem sempre um texto para mostrar). */
    val author: String = "",
    /** De onde a música foi baixada (N5.5c: a rádio dela); vazio = arquivo do celular. */
    val videoId: String = "",
) {
    /** "Banda · 3:17"; sem duração conhecida, só o artista. */
    val subtitle: String =
        if (durationSeconds > 0) "$artist · ${PlayerFormat.time(durationSeconds * 1000L)}" else artist

    /** O endereço da música no tocador, para saber qual está tocando. */
    val uri: String = LibraryFiles.uriOf(audioPath)

    /** O que a busca olha, já sem acento. */
    val searchText: String = LibrarySearch.normalize("$title $artist")

    companion object {
        fun from(track: PersonalPlaylistTrack, folder: File) = LibraryTrack(
            id = track.id,
            title = track.title,
            artist = track.author.trim().ifEmpty { if (track.videoId.isNotEmpty()) "YouTube" else "Arquivo do celular" },
            durationSeconds = track.durationSeconds,
            audioPath = File(folder, track.fileName).path,
            coverPath = track.thumbnailFileName.takeIf { it.isNotBlank() && '/' !in it }?.let { File(folder, it).path },
            author = track.author.trim(),
            videoId = track.videoId.trim(),
        )
    }
}

/** Os textos da biblioteca, com as regras do app antigo (`PlaylistsView.tsx` e as mensagens do `strings.xml`). */
object LibraryFormat {
    /** "1 música", "25 músicas · 1 h 20 min". */
    fun summary(tracks: List<LibraryTrack>): String {
        val count = count(tracks.size)
        val total = totalDuration(tracks.sumOf { it.durationSeconds.coerceAtLeast(0).toLong() })
        return if (total.isEmpty()) count else "$count · $total"
    }

    fun count(songs: Int) = if (songs == 1) "1 música" else "$songs músicas"

    fun totalDuration(seconds: Long): String {
        if (seconds <= 0) return ""
        if (seconds < 3600) return "${(seconds / 60.0).roundToInt().coerceAtLeast(1)} min"
        val minutes = (seconds / 60.0).roundToInt()
        return if (minutes % 60 > 0) "${minutes / 60} h ${minutes % 60} min" else "${minutes / 60} h"
    }

    fun importing(count: Int) = if (count == 1) "Adicionando 1 música…" else "Adicionando $count músicas…"

    /** O aviso do fim da importação. Diferente do app antigo, conta também as que não abriram. */
    fun importResult(added: Int, duplicates: Int, failed: Int): String {
        val base = when {
            added == 1 && duplicates == 0 -> "1 música adicionada do celular."
            added > 1 && duplicates == 0 -> "$added músicas adicionadas do celular."
            added > 0 -> "$added adicionada(s) · $duplicates já estava(m) no aparelho."
            duplicates == 1 -> "Esta música já está salva no aparelho."
            duplicates > 1 -> "Essas $duplicates músicas já estão salvas no aparelho."
            failed > 1 -> return "Não foi possível adicionar os arquivos selecionados."
            else -> return "Não foi possível adicionar o arquivo selecionado."
        }
        return when (failed) {
            0 -> base
            1 -> "$base 1 arquivo não abriu."
            else -> "$base $failed arquivos não abriram."
        }
    }

    /** O nome do arquivo salvo em Downloads: o título, sem o que não pode em nome de arquivo. */
    fun downloadName(title: String, extension: String): String {
        val clean = title.replace(FORBIDDEN, " ").replace(Regex("\\s+"), " ").trim(' ', '.')
        val short = if (clean.length <= MAX_NAME) clean else clean.take(MAX_NAME).trimEnd { it.isHighSurrogate() || it == ' ' }
        return "${short.ifEmpty { "Música" }}.${extension.lowercase().ifEmpty { "m4a" }}"
    }

    private val FORBIDDEN = Regex("[<>:\"/\\\\|?*\\u0000-\\u001F]")
    private const val MAX_NAME = 100

    const val DOWNLOAD_FAILED = "Não foi possível salvar o áudio em Downloads."
    const val DELETE_FAILED = "Não foi possível excluir a música agora."
    const val SAVE_FAILED = "Não foi possível salvar a playlist agora."
    /** N5.3d: "3 presets abertos; 1 trocou o que você já tinha." */
    fun presetsOpened(total: Int, replaced: Int): String = (if (total == 1) "1 preset aberto" else "$total presets abertos") + when (replaced) {
        0 -> "."
        1 -> if (total == 1) ", no lugar do que você já tinha." else "; 1 trocou o que você já tinha."
        else -> "; $replaced trocaram os que você já tinha."
    }

    fun presetsSaved(total: Int, folder: String, fileName: String): String =
        (if (total == 1) "1 preset salvo" else "$total presets salvos") + " em $folder: $fileName"

    const val PRESET_FAILED = "Não foi possível guardar os presets agora."
    const val LOW_SPACE = "Pouco espaço livre. Libere 20 MB para adicionar músicas."
}
