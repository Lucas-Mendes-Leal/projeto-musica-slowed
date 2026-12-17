package com.slowcore.nativo.playback

/** O que a aba Player mostra, lido do tocador (MediaController). */
data class PlayerUiState(
    val connected: Boolean = false,
    val title: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val index: Int = 0,
    val queueTitles: List<String> = emptyList(),
) {
    val hasQueue: Boolean get() = queueTitles.isNotEmpty()

    /** "2 de 5" quando há fila. */
    val queueLabel: String get() = if (hasQueue) "${index + 1} de ${queueTitles.size}" else ""
}

object PlayerFormat {
    /** Tempo como no app antigo: 3:07, 1:02:05. */
    fun time(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0) / 1000)
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** Nome do arquivo sem a extensão de áudio ("Minha música.mp3" → "Minha música"). */
    fun titleFromFileName(name: String?): String {
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty()) return "Música sem nome"
        val dot = clean.lastIndexOf('.')
        val ext = if (dot > 0) clean.substring(dot + 1).lowercase() else ""
        return if (ext in AUDIO_EXTENSIONS) clean.substring(0, dot).trim().ifEmpty { clean } else clean
    }

    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "opus", "ogg", "oga", "flac", "wav", "webm", "mka", "3gp", "amr", "mid")
}
