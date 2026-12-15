package com.slowcore.studio.playlist

/**
 * Ordem das tentativas de download do YouTube.
 *
 * O caminho padrão do yt-dlp exige resolver um desafio em JavaScript do YouTube. No celular
 * isso roda no QuickJS e leva cerca de 1 min 30 s (medido num aparelho de entrada), e por
 * isso o "Preparando download" parecia travado. O cliente `visionos` do próprio yt-dlp
 * entrega o mesmo áudio sem esse desafio (cerca de 20 s no mesmo aparelho), mas não aceita
 * a conta. Então: primeiro o modo rápido; se falhar (idade, região etc.), o caminho antigo,
 * com conta (se ligada) e depois sem conta.
 */
object YouTubeDownloadPlan {

    const val FAST_CLIENT_EXTRACTOR_ARGS = "youtube:player_client=visionos"

    data class Attempt(val fastClient: Boolean, val useCookies: Boolean)

    fun attempts(useAccount: Boolean): List<Attempt> = buildList {
        add(Attempt(fastClient = true, useCookies = false))
        if (useAccount) add(Attempt(fastClient = false, useCookies = true))
        add(Attempt(fastClient = false, useCookies = false))
    }
}
