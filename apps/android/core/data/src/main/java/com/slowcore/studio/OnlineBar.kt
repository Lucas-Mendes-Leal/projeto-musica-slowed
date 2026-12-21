package com.slowcore.studio

import java.net.URI

/**
 * Barra de sites da aba Online (D6.2): uma linha só, com os sites como botões e
 * "Colar link" para o resto. Pode ser escondida e vira uma faixa fina com o nome do site.
 */
/** O que aparece na barra Online: linha de sites, campo de endereço e faixa fina. */
data class OnlineBarLayout(
    val chipsVisible: Boolean,
    val linkFieldVisible: Boolean,
    val collapsedStripVisible: Boolean,
) {
    companion object {
        fun of(isOnlineTab: Boolean, collapsed: Boolean, linkFieldOpen: Boolean) = OnlineBarLayout(
            chipsVisible = !collapsed,
            linkFieldVisible = isOnlineTab && !collapsed && linkFieldOpen,
            collapsedStripVisible = collapsed,
        )
    }
}

enum class OnlineBarChip(val label: String) {
    YOUTUBE("YouTube"),
    YT_MUSIC("YT Music"),
    SOUNDCLOUD("SoundCloud"),
    BANDCAMP("Bandcamp"),
    LINK("Link"),
    ;

    companion object {
        /** Qual botão fica marcado para a fonte atual e o último endereço aberto em Links. */
        fun activeFor(source: OnlineSource, lastLinkUrl: String?): OnlineBarChip = when (source) {
            OnlineSource.YOUTUBE -> YOUTUBE
            OnlineSource.YT_MUSIC -> YT_MUSIC
            OnlineSource.LINKS -> when {
                hostMatches(lastLinkUrl, "soundcloud.com") -> SOUNDCLOUD
                hostMatches(lastLinkUrl, "bandcamp.com") -> BANDCAMP
                else -> LINK
            }
        }

        /** Nome curto mostrado na faixa fina quando a barra está escondida. */
        fun collapsedLabel(source: OnlineSource, lastLinkUrl: String?): String {
            val chip = activeFor(source, lastLinkUrl)
            if (chip != LINK) return chip.label
            val host = hostOf(lastLinkUrl)?.removePrefix("www.")?.removePrefix("m.")
            return if (host.isNullOrBlank()) chip.label else host
        }

        private fun hostOf(url: String?): String? =
            runCatching { URI(url?.trim().orEmpty()).host?.lowercase() }.getOrNull()

        private fun hostMatches(url: String?, domain: String): Boolean {
            val host = hostOf(url) ?: return false
            return host == domain || host.endsWith(".$domain")
        }
    }
}
