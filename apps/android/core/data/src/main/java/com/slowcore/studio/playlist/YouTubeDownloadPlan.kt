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

    /** O erro do baixador ([detail], em inglês) numa frase com o que a pessoa pode fazer. */
    fun failureMessage(detail: String): String = when {
        // muitos downloads seguidos: atualizar o baixador não resolve, só esperar
        detail.contains("not a bot", ignoreCase = true) ->
            "O YouTube está limitando os downloads nesta internet. Espere um pouco e tente de novo."
        listOf("Sign in", "403", "nsig").any { detail.contains(it, ignoreCase = true) } ->
            "O YouTube recusou esta faixa agora. Tente tocar em \"Atualizar baixador\" e baixar novamente."
        else -> "Não foi possível baixar o áudio deste link. Verifique a conexão ou tente \"Atualizar baixador\"."
    }
}
