package com.slowcore.nativo.online

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.studio.bubble.RadioHandoff
import com.slowcore.studio.bubble.WebHandoffPlanner
import org.json.JSONObject

/**
 * N5.6d: rádios, lançamentos e rádios guardadas abrem na aba Online com o efeito do Player, como o
 * `openYouTubeMusicHandoff` do app antigo. Os endereços e a conferência saem do mesmo [WebHandoffPlanner].
 */
internal object SiteHandoff {
    /** Como no app antigo: um pedido velho não vale mais para a página. */
    const val TTL_MS = 60_000L

    data class Pending(val url: String, val json: String, val createdAtMs: Long)

    /** O efeito que o site entende: o preset do catálogo e, com velocidade, até 2 ambientes (igual à tela antiga). */
    fun effectOf(choice: EffectChoice?): List<String?> {
        if (choice == null || !choice.fromCatalog) return listOf(null, null, null)
        val ids = choice.presetIds
        // o Normal não vai: a página abre como estava
        if (ids.firstOrNull()?.let(WebHandoffPlanner::isAllowedPreset) != true) return listOf(null, null, null)
        return if (choice.hasSpeed) listOf(ids[0], ids.getOrNull(1), ids.getOrNull(2)) else listOf(ids[0], null, null)
    }

    private fun effect() = effectOf(OnlineWeb.playerEffect?.invoke())

    /** "Rádio desta música": a rádio do vídeo ou, sem ele, a busca pelo nome. */
    fun radio(videoId: String?, title: String?, artist: String?): RadioHandoff? {
        val (preset, first, second) = effect()
        return WebHandoffPlanner.planRadio(videoId, title, artist, preset, first, second)
    }

    /** Um lançamento, ou a música de uma rádio guardada: o vídeo dela; sem vídeo, a busca. */
    fun watch(videoId: String?, title: String? = null, artist: String? = null): RadioHandoff? {
        if (!WebHandoffPlanner.isValidVideoId(videoId)) return if (title == null) null else radio(null, title, artist)
        val (preset, first, second) = effect()
        return WebHandoffPlanner.planWatchVideo(videoId, preset, first, second)
    }

    fun open(context: Context, handoff: RadioHandoff, message: String) {
        OnlineWeb.openHandoff(handoff)
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun pending(handoff: RadioHandoff): Pending? {
        val preset = handoff.presetId ?: return null
        val json = JSONObject().apply {
            put("presetId", preset)
            handoff.ambienceId?.let { put("ambienceId", it) }
            handoff.secondAmbienceId?.let { put("secondAmbienceId", it) }
            put("autoplayFirstResult", handoff.autoplayFirstResult)
        }.toString()
        return Pending(handoff.url, json, SystemClock.elapsedRealtime())
    }

    /** O pedido só vale para a página dele e dentro do prazo; depois de lido, some. */
    fun take(pending: Pending?, pageUrl: String?, nowMs: Long): Pair<String, Boolean> {
        if (pending == null) return "" to false
        if (nowMs - pending.createdAtMs > TTL_MS) return "" to true
        if (!WebHandoffPlanner.isSamePage(pending.url, pageUrl)) return "" to false
        return pending.json to true
    }
}
