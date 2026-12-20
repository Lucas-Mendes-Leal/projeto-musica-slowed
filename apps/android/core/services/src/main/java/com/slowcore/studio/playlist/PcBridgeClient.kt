package com.slowcore.studio.playlist

import android.content.Context
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID

/**
 * Etapa 15.4.2: fala com a "ponte do celular" que roda no PC (Estúdio, `app.lan_bridge`).
 *
 * Só aceita endereços da rede de casa (IPv4 privado), para o áudio nunca sair para a internet.
 * A ponte usa HTTP simples na rede local; como o app bloqueia HTTP sem criptografia em geral,
 * aqui a conversa é feita direto pelo socket, só com o PC pareado.
 */
object PcBridgeClient {

    const val DEFAULT_HTTP_PORT = 8766
    const val DISCOVERY_PORT = 8767
    private const val DISCOVERY_QUESTION = "SLOWCORE_PONTE?"
    private const val DISCOVERY_ANSWER_PREFIX = "SLOWCORE_PONTE "
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val SHORT_READ_TIMEOUT_MS = 10_000
    private const val TRANSCRIBE_READ_TIMEOUT_MS = 6 * 60_000
    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024

    data class Endpoint(val host: String, val port: Int)

    data class Response(val status: Int, val body: String) {
        val ok: Boolean get() = status in 200..299

        /** Mensagem de erro da ponte (`detail`) ou um texto padrão. */
        fun errorMessage(fallback: String): String =
            runCatching { JSONObject(body).optString("detail") }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: fallback
    }

    class BridgeException(message: String) : Exception(message)

    /** 10.x, 172.16–31.x, 192.168.x (e o próprio aparelho, para testes). */
    fun isPrivateLanHost(host: String): Boolean {
        val parts = host.trim().split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b) = octets[0] to octets[1]
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || a == 127
    }

    /** "192.168.0.10" ou "192.168.0.10:8766" -> endereço da ponte (só rede de casa). */
    fun parseEndpoint(raw: String): Endpoint? {
        val clean = raw.trim().removePrefix("http://").trimEnd('/')
        val host = clean.substringBefore(':')
        val port = clean.substringAfter(':', "").toIntOrNull() ?: DEFAULT_HTTP_PORT
        if (!isPrivateLanHost(host) || port !in 1..65535) return null
        return Endpoint(host, port)
    }

    internal fun parseDiscoveryAnswer(message: String): Int? {
        if (!message.startsWith(DISCOVERY_ANSWER_PREFIX)) return null
        return message.removePrefix(DISCOVERY_ANSWER_PREFIX).trim().toIntOrNull()?.takeIf { it in 1..65535 }
    }

    /** Procura o PC na rede de casa (broadcast UDP). Devolve o primeiro que responder. */
    fun discover(timeoutMs: Int = 1_500): Endpoint? {
        return runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = timeoutMs
                val question = DISCOVERY_QUESTION.toByteArray(Charsets.US_ASCII)
                socket.send(
                    DatagramPacket(question, question.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT),
                )
                val buffer = ByteArray(64)
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        return@use null
                    }
                    val address = packet.address as? Inet4Address ?: continue
                    val port = parseDiscoveryAnswer(String(packet.data, 0, packet.length, Charsets.US_ASCII))
                        ?: continue
                    val host = address.hostAddress ?: continue
                    if (isPrivateLanHost(host)) return@use Endpoint(host, port)
                }
                null
            }
        }.getOrNull()
    }

    fun info(endpoint: Endpoint): Response =
        request(endpoint, "GET", "/ponte/info", emptyMap(), null, SHORT_READ_TIMEOUT_MS)

    /** Troca o código mostrado no PC por uma chave deste aparelho. */
    fun pair(endpoint: Endpoint, code: String, deviceName: String): String {
        val body = JSONObject().put("code", code.filter { it.isDigit() }.take(12)).put("deviceName", deviceName.take(60))
            .toString().toByteArray(Charsets.UTF_8)
        val response = request(
            endpoint,
            "POST",
            "/ponte/pair",
            mapOf("Content-Type" to "application/json"),
            Body(body.size.toLong()) { it.write(body) },
            SHORT_READ_TIMEOUT_MS,
        )
        if (!response.ok) throw BridgeException(response.errorMessage("O PC recusou o código."))
        return JSONObject(response.body).optString("token").takeIf { it.isNotBlank() }
            ?: throw BridgeException("O PC não devolveu a chave.")
    }

    /** Envia a música (e a letra sem tempo, se houver) e devolve o JSON da letra gerada. */
    fun transcribe(
        endpoint: Endpoint,
        token: String,
        audioFile: File,
        plainLyrics: String?,
        language: String?,
    ): Response {
        val boundary = "slowcore-" + UUID.randomUUID().toString().replace("-", "")
        val fields = buildList {
            plainLyrics?.takeIf { it.isNotBlank() }?.let { add("plainLyrics" to it.take(20_000)) }
            language?.takeIf { it.isNotBlank() }?.let { add("language" to it.take(8)) }
        }
        val fieldBytes = fields.joinToString("") { (name, value) ->
            "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
        }.toByteArray(Charsets.UTF_8)
        val safeName = audioFile.name.filter { it.isLetterOrDigit() || it in "._-" }.ifBlank { "musica.opus" }
        val fileHead = ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n" +
            "Content-Type: application/octet-stream\r\n\r\n").toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val length = fieldBytes.size + fileHead.size + audioFile.length() + tail.size
        return request(
            endpoint,
            "POST",
            "/ponte/lyrics/transcribe",
            mapOf(
                "Content-Type" to "multipart/form-data; boundary=$boundary",
                "Authorization" to "Bearer $token",
            ),
            Body(length) { out ->
                out.write(fieldBytes)
                out.write(fileHead)
                audioFile.inputStream().use { it.copyTo(out, 64 * 1024) }
                out.write(tail)
            },
            TRANSCRIBE_READ_TIMEOUT_MS,
        )
    }

    class Body(val length: Long, val writeTo: (OutputStream) -> Unit)

    /** HTTP/1.1 mínimo (uma requisição por conexão) só para a ponte na rede de casa. */
    private fun request(
        endpoint: Endpoint,
        method: String,
        path: String,
        headers: Map<String, String>,
        body: Body?,
        readTimeoutMs: Int,
    ): Response {
        if (!isPrivateLanHost(endpoint.host)) throw BridgeException("Endereço fora da rede de casa.")
        Socket().use { socket ->
            try {
                socket.connect(InetSocketAddress(endpoint.host, endpoint.port), CONNECT_TIMEOUT_MS)
            } catch (_: SocketTimeoutException) {
                // Com a ponte fechada, o firewall do PC não recusa: fica mudo. É "não atendeu", e não "demorou".
                throw ConnectException("O PC não atendeu.")
            }
            socket.soTimeout = readTimeoutMs
            val out = socket.getOutputStream().buffered(64 * 1024)
            val head = buildString {
                append("$method $path HTTP/1.1\r\n")
                append("Host: ${endpoint.host}:${endpoint.port}\r\n")
                append("Connection: close\r\n")
                append("User-Agent: SlowCoreStudio-Android\r\n")
                headers.forEach { (k, v) -> append("$k: $v\r\n") }
                if (body != null) append("Content-Length: ${body.length}\r\n")
                append("\r\n")
            }
            out.write(head.toByteArray(Charsets.UTF_8))
            body?.writeTo?.invoke(out)
            out.flush()
            return parseResponse(BufferedInputStream(socket.getInputStream()))
        }
    }

    internal fun parseResponse(input: InputStream): Response {
        val statusLine = readLine(input) ?: throw BridgeException("O PC não respondeu.")
        val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
            ?: throw BridgeException("Resposta estranha do PC.")
        var contentLength = -1
        var chunked = false
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val name = line.substringBefore(':').trim().lowercase()
            val value = line.substringAfter(':', "").trim()
            if (name == "content-length") contentLength = value.toIntOrNull() ?: -1
            if (name == "transfer-encoding" && value.lowercase().contains("chunked")) chunked = true
        }
        val bytes = ByteArrayOutputStream()
        if (chunked) {
            while (true) {
                val size = readLine(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: break
                if (size == 0) break
                copyExactly(input, bytes, size)
                readLine(input)
            }
        } else if (contentLength >= 0) {
            copyExactly(input, bytes, contentLength)
        } else {
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                bytes.write(buffer, 0, read)
                if (bytes.size() > MAX_RESPONSE_BYTES) throw BridgeException("Resposta grande demais.")
            }
        }
        return Response(status, bytes.toString(Charsets.UTF_8.name()))
    }

    private fun copyExactly(input: InputStream, out: ByteArrayOutputStream, count: Int) {
        if (count > MAX_RESPONSE_BYTES) throw BridgeException("Resposta grande demais.")
        val buffer = ByteArray(8 * 1024)
        var remaining = count
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read < 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun readLine(input: InputStream): String? {
        val line = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (line.size() == 0) null else line.toString(Charsets.UTF_8.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) line.write(b)
            if (line.size() > 16 * 1024) throw BridgeException("Resposta estranha do PC.")
        }
        return line.toString(Charsets.UTF_8.name())
    }
}

/** PC pareado: endereço e chave (só neste aparelho). */
class PcBridgeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pc_bridge", Context.MODE_PRIVATE)

    fun load(): Pair<PcBridgeClient.Endpoint, String>? {
        val host = prefs.getString("host", null) ?: return null
        val token = prefs.getString("token", null) ?: return null
        val endpoint = PcBridgeClient.parseEndpoint("$host:${prefs.getInt("port", PcBridgeClient.DEFAULT_HTTP_PORT)}")
            ?: return null
        return endpoint to token
    }

    fun save(endpoint: PcBridgeClient.Endpoint, token: String) {
        prefs.edit().putString("host", endpoint.host).putInt("port", endpoint.port).putString("token", token).apply()
    }

    fun updateEndpoint(endpoint: PcBridgeClient.Endpoint) {
        prefs.edit().putString("host", endpoint.host).putInt("port", endpoint.port).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
