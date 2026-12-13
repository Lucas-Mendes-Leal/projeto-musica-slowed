package com.slowcore.studio

/**
 * Etapa 10.11: o site do YouTube pausa quando o app sai da tela (tocar em segundo plano é recurso
 * do Premium). Sem aviso, parece defeito do SlowCore. Mostra poucas vezes, para não cansar.
 */
object YouTubeLeaveNotice {
    const val MAX_TIMES = 3

    fun isYouTubePage(pageUrl: String?): Boolean {
        if (pageUrl == null) return false
        val target = SharedUrlParser.parse(pageUrl)
        return target is SharedTarget.YouTubeMobile || target is SharedTarget.YouTubeMusic
    }

    fun shouldShow(isWebPlaying: Boolean, pageUrl: String?, timesShown: Int): Boolean {
        if (!isWebPlaying || timesShown >= MAX_TIMES) return false
        return isYouTubePage(pageUrl)
    }
}
