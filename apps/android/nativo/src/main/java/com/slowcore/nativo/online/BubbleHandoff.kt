package com.slowcore.nativo.online

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import com.slowcore.nativo.MainActivity
import com.slowcore.studio.OnlineSource
import com.slowcore.studio.SharedTarget
import com.slowcore.studio.SharedUrlParser
import com.slowcore.studio.bubble.WebHandoff
import com.slowcore.studio.bubble.WebHandoffPlanner
import org.json.JSONObject

/**
 * N5.7d: "Ouvir no SlowCore" na Bolha, com o YouTube ou outro app tocando, como o `openBubbleHandoff` do app antigo:
 * o pedido chega na tela pelo [Intent], é conferido de novo (só YouTube e YouTube Music, só presets e ambientes da
 * Bolha) e abre na aba Online com o efeito, continuando do mesmo ponto quando a duração bate.
 */
internal object BubbleHandoff {
    private const val EXTRA_URL = "com.slowcore.nativo.HANDOFF_URL"
    private const val EXTRA_PRESET = "com.slowcore.nativo.HANDOFF_PRESET"
    private const val EXTRA_LABEL = "com.slowcore.nativo.HANDOFF_LABEL"
    private const val EXTRA_AMBIENCE = "com.slowcore.nativo.HANDOFF_AMBIENCE"
    private const val EXTRA_SECOND_AMBIENCE = "com.slowcore.nativo.HANDOFF_SECOND_AMBIENCE"
    private const val EXTRA_QUERY = "com.slowcore.nativo.HANDOFF_QUERY"
    private const val EXTRA_AUTOPLAY = "com.slowcore.nativo.HANDOFF_AUTOPLAY"
    private const val EXTRA_RESUME_MS = "com.slowcore.nativo.HANDOFF_RESUME_MS"
    private const val EXTRA_DURATION_MS = "com.slowcore.nativo.HANDOFF_DURATION_MS"

    /** O que a tela abre: o site, o endereço, o efeito para a página e o aviso. */
    data class Plan(val source: OnlineSource, val url: String, val json: String, val message: String)

    fun intent(context: Context, handoff: WebHandoff, label: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_URL, handoff.url)
            putExtra(EXTRA_PRESET, handoff.presetId)
            putExtra(EXTRA_LABEL, label)
            handoff.ambienceId?.let { putExtra(EXTRA_AMBIENCE, it) }
            handoff.secondAmbienceId?.let { putExtra(EXTRA_SECOND_AMBIENCE, it) }
            handoff.query?.let { putExtra(EXTRA_QUERY, it) }
            putExtra(EXTRA_AUTOPLAY, handoff.autoplayFirstResult)
            handoff.resumeAtMs?.let { putExtra(EXTRA_RESUME_MS, it) }
            handoff.expectedDurationMs?.let { putExtra(EXTRA_DURATION_MS, it) }
        }

    /** A tela recebeu o pedido da Bolha: abre e apaga (girar a tela não abre de novo). */
    fun receive(context: Context, intent: Intent?): Boolean {
        if (intent?.hasExtra(EXTRA_PRESET) != true) return false
        val result = plan(
            presetId = intent.getStringExtra(EXTRA_PRESET),
            label = intent.getStringExtra(EXTRA_LABEL),
            ambienceId = intent.getStringExtra(EXTRA_AMBIENCE),
            secondAmbienceId = intent.getStringExtra(EXTRA_SECOND_AMBIENCE),
            query = intent.getStringExtra(EXTRA_QUERY),
            url = intent.getStringExtra(EXTRA_URL),
            autoplay = intent.getBooleanExtra(EXTRA_AUTOPLAY, false),
            resumeMs = intent.getLongExtra(EXTRA_RESUME_MS, -1L),
            durationMs = intent.getLongExtra(EXTRA_DURATION_MS, -1L),
        )
        intent.removeExtra(EXTRA_PRESET)
        result ?: return true
        OnlineWeb.openBubbleHandoff(result.source, result.url, SiteHandoff.Pending(result.url, result.json, SystemClock.elapsedRealtime()))
        Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
        return true
    }

    fun plan(
        presetId: String?,
        label: String?,
        ambienceId: String?,
        secondAmbienceId: String?,
        query: String?,
        url: String?,
        autoplay: Boolean,
        resumeMs: Long,
        durationMs: Long,
    ): Plan? {
        if (presetId == null || !WebHandoffPlanner.isAllowedPreset(presetId)) return null
        val source = when (val target = SharedUrlParser.parse(url)) {
            is SharedTarget.YouTubeMobile -> OnlineSource.YOUTUBE to target.url
            is SharedTarget.YouTubeMusic -> OnlineSource.YT_MUSIC to target.url
            else -> return null
        }
        // até 2 ambientes, conferidos de novo (o grupo e o par que combina)
        val ambiences = WebHandoffPlanner.validAmbiences(presetId, ambienceId, secondAmbienceId)
        val json = JSONObject().apply {
            put("presetId", presetId)
            ambiences.getOrNull(0)?.let { put("ambienceId", it) }
            ambiences.getOrNull(1)?.let { put("secondAmbienceId", it) }
            put("autoplayFirstResult", autoplay)
            if (resumeMs > 0 && durationMs > 0) {
                put("resumeAtMs", resumeMs)
                put("expectedDurationMs", durationMs)
            }
        }.toString()
        val name = label?.take(60)?.takeIf { it.isNotBlank() } ?: presetId
        val search = query?.take(120)?.takeIf { it.isNotBlank() }
        val message = if (search == null) {
            "$name pronto no SlowCore: escolha a música. Dica: nas Opções avançadas da Bolha, deixe ela ver o nome da música."
        } else {
            "Abrindo “$search” em $name no SlowCore. Toque no resultado certo."
        }
        return Plan(source.first, source.second, json, message)
    }
}
