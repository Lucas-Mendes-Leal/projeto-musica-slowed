package com.slowcore.nativo.lyrics

import android.content.Context
import android.os.Handler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.slowcore.studio.playlist.LyricsContent
import com.slowcore.studio.playlist.LyricsImport
import com.slowcore.studio.playlist.PcLyricsBridge
import org.json.JSONObject

/** [host] = o PC pareado. [about] = a música do pedido ou do aviso: ela pode não ser mais a que está tocando. */
data class PcState(
    val host: String? = null,
    val busy: Boolean = false,
    val askingCode: Boolean = false,
    val message: String? = null,
    val about: String? = null,
)

/** A resposta do PC, já separada: ou veio a letra ([content]) ou o motivo de não ter vindo ([error]). */
data class PcAnswer(
    val content: LyricsContent? = null,
    val source: String = "ai-transcribed",
    val warning: String? = null,
    val error: String? = null,
    val needsPairing: Boolean = false,
) {
    companion object {
        /** `requestAiLyricsFromPc` de `lyrics.ts`. */
        fun of(json: String): PcAnswer = runCatching {
            val answer = JSONObject(json)
            if (!answer.optBoolean("ok")) {
                return PcAnswer(error = answer.optString("error").ifEmpty { FAILED }, needsPairing = answer.optBoolean("needsPairing"))
            }
            val result = answer.getJSONObject("result")
            val content = LyricsImport.fromText(if (result.isNull("syncedLyrics")) "" else result.optString("syncedLyrics"))
                ?: return PcAnswer(error = "A IA não encontrou voz cantada nesta música.")
            val warnings = result.optJSONArray("warnings")
            PcAnswer(
                content,
                if (result.optString("mode") == "aligned") "ai-aligned" else "ai-transcribed",
                (0 until (warnings?.length() ?: 0)).mapNotNull { warnings?.optString(it)?.ifBlank { null } }.joinToString(" ").ifEmpty { null },
            )
        }.getOrElse { PcAnswer(error = FAILED) }

        private const val FAILED = "O PC não conseguiu gerar a letra."
    }
}

/**
 * N5.4d: a letra feita pela IA do Estúdio no PC (`PcAiLyricsRow.tsx`). Fica fora da tela porque leva cerca de 1 minuto:
 * a pessoa pode fechar a janela ou trocar de música enquanto espera.
 */
class PcLyrics(private val context: Context, private val main: Handler, private val onAnswer: (LyricsSong, PcAnswer, startedAtMs: Long) -> Unit) {
    var state by mutableStateOf(PcState(host = pairedHost()))
        private set

    private fun pairedHost(): String? =
        runCatching { JSONObject(PcLyricsBridge.statusJson(context)) }.getOrNull()?.takeIf { it.optBoolean("paired") }?.optString("host")

    /** Com [plain], a IA só marca o tempo dessa letra; sem, ela escuta e escreve. */
    fun start(song: LyricsSong, plain: String?) {
        if (state.busy) return
        if (state.host == null) {
            state = state.copy(askingCode = !state.askingCode, message = null, about = song.key)
            return
        }
        state = PcState(state.host, busy = true, message = if (plain != null) "Sincronizando no PC… pode levar 1 minuto." else "Gerando a letra no PC… pode levar 1 minuto.", about = song.key)
        val startedAt = System.currentTimeMillis()
        PcLyricsBridge.generateAsync(context, song.key, plain, null) { json ->
            val answer = PcAnswer.of(json)
            main.post {
                state = PcState(pairedHost(), askingCode = answer.needsPairing, message = answer.error, about = song.key)
                onAnswer(song, answer, startedAt)
            }
        }
    }

    fun pair(song: LyricsSong, code: String, address: String, plain: String?) {
        if (state.busy) return
        if (code.count { it.isDigit() } != CODE_DIGITS) {
            state = state.copy(message = "Digite os 6 números que aparecem no PC.", about = song.key)
            return
        }
        state = state.copy(busy = true, message = "Procurando o PC na rede…", about = song.key)
        PcLyricsBridge.pairAsync(context, address.trim(), code) { json ->
            val answer = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
            main.post {
                if (answer.optBoolean("ok")) {
                    state = PcState(pairedHost())
                    start(song, plain)
                } else {
                    state = state.copy(busy = false, message = answer.optString("error").ifEmpty { "Não deu para parear com o PC." })
                }
            }
        }
    }

    fun forget() {
        if (state.busy) return
        PcLyricsBridge.forget(context)
        state = PcState()
    }

    private companion object {
        const val CODE_DIGITS = 6
    }
}
