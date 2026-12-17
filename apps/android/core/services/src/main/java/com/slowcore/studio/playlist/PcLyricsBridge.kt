package com.slowcore.studio.playlist

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Etapa 15.4.2: "Gerar com IA no PC". Pareia com a ponte do Estúdio e envia a música
 * da playlist para o PC gerar (ou sincronizar) a letra. Tudo fora da thread da tela.
 */
object PcLyricsBridge {

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "pc-lyrics-bridge") }

    fun statusJson(context: Context): String {
        val saved = PcBridgeStore(context).load()
        return JSONObject()
            .put("paired", saved != null)
            .put("host", saved?.first?.host ?: "")
            .toString()
    }

    fun forget(context: Context) {
        PcBridgeStore(context).clear()
    }

    /** Acha o PC (endereço digitado ou procura na rede) e troca o código pela chave. */
    fun pairAsync(context: Context, manualAddress: String, code: String, onResult: (String) -> Unit) {
        val appContext = context.applicationContext
        worker.execute {
            val json = runCatching {
                val endpoint = if (manualAddress.isNotBlank()) {
                    PcBridgeClient.parseEndpoint(manualAddress)
                        ?: return@runCatching failure("Digite o endereço do PC da sua rede (ex.: 192.168.0.10).")
                } else {
                    PcBridgeClient.discover()
                        ?: return@runCatching failure(
                            "Não achei o PC na rede. Ligue a ponte no PC (mesmo Wi-Fi) ou digite o endereço.",
                        )
                }
                val info = PcBridgeClient.info(endpoint)
                if (!info.ok || !info.body.contains("slowcore-ponte")) {
                    return@runCatching failure("Nesse endereço não está a ponte do SlowCore.")
                }
                val deviceName = Build.MODEL?.take(60).orEmpty().ifBlank { "Celular" }
                val token = PcBridgeClient.pair(endpoint, code, deviceName)
                PcBridgeStore(appContext).save(endpoint, token)
                JSONObject().put("ok", true).put("host", endpoint.host).toString()
            }.getOrElse { failure(friendly(it)) }
            runCatching { onResult(json) }
        }
    }

    /** Envia a música da playlist; devolve `{ok, result}` com a resposta da ponte ou `{ok:false, error}`. */
    fun generateAsync(
        context: Context,
        trackKey: String,
        plainLyrics: String?,
        language: String?,
        onResult: (String) -> Unit,
    ) {
        val appContext = context.applicationContext
        worker.execute {
            val json = runCatching {
                val store = PcBridgeStore(appContext)
                val (savedEndpoint, token) = store.load()
                    ?: return@runCatching failure("Pareie o celular com o PC primeiro.", needsPairing = true)
                val audio = PersonalPlaylistManager.getStore(appContext).getAudioFile(trackKey)
                    ?: return@runCatching failure("Só dá para gerar letra de músicas da sua playlist.")

                val response = try {
                    PcBridgeClient.transcribe(savedEndpoint, token, audio, plainLyrics, language)
                } catch (first: IOException) {
                    // O PC pode ter trocado de endereço na rede: procura de novo e tenta mais uma vez.
                    val found = PcBridgeClient.discover() ?: throw first
                    store.updateEndpoint(found)
                    PcBridgeClient.transcribe(found, token, audio, plainLyrics, language)
                }
                when {
                    response.status == 401 -> {
                        store.clear()
                        failure("O PC não reconhece mais este celular. Pareie de novo.", needsPairing = true)
                    }
                    !response.ok -> failure(response.errorMessage("O PC não conseguiu gerar a letra."))
                    else -> JSONObject().put("ok", true).put("result", JSONObject(response.body)).toString()
                }
            }.getOrElse { failure(friendly(it)) }
            runCatching { onResult(json) }
        }
    }

    private fun friendly(error: Throwable): String = when (error) {
        is PcBridgeClient.BridgeException -> error.message ?: "Erro na ponte do PC."
        is java.net.SocketTimeoutException -> "O PC demorou demais para responder."
        is IOException -> "Não consegui falar com o PC. Ele está ligado, com a ponte aberta e no mesmo Wi-Fi?"
        else -> "Não deu para falar com o PC agora."
    }

    private fun failure(message: String, needsPairing: Boolean = false): String =
        JSONObject().put("ok", false).put("error", message).put("needsPairing", needsPairing).toString()
}
