package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.net.ServerSocket
import kotlin.concurrent.thread

class PcBridgeClientTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun acceptsOnlyHomeNetworkAddresses() {
        assertTrue(PcBridgeClient.isPrivateLanHost("192.168.0.10"))
        assertTrue(PcBridgeClient.isPrivateLanHost("10.0.0.5"))
        assertTrue(PcBridgeClient.isPrivateLanHost("172.20.1.2"))
        assertFalse(PcBridgeClient.isPrivateLanHost("172.40.1.2"))
        assertFalse(PcBridgeClient.isPrivateLanHost("8.8.8.8"))
        assertFalse(PcBridgeClient.isPrivateLanHost("exemplo.com"))
        assertFalse(PcBridgeClient.isPrivateLanHost("192.168.0.300"))
    }

    @Test
    fun parsesTypedAddress() {
        assertEquals(PcBridgeClient.Endpoint("192.168.0.10", 8766), PcBridgeClient.parseEndpoint(" 192.168.0.10 "))
        assertEquals(PcBridgeClient.Endpoint("192.168.0.10", 9000), PcBridgeClient.parseEndpoint("http://192.168.0.10:9000/"))
        assertNull(PcBridgeClient.parseEndpoint("8.8.8.8"))
        assertNull(PcBridgeClient.parseEndpoint("192.168.0.10:99999"))
    }

    @Test
    fun readsDiscoveryAnswer() {
        assertEquals(8766, PcBridgeClient.parseDiscoveryAnswer("SLOWCORE_PONTE 8766"))
        assertNull(PcBridgeClient.parseDiscoveryAnswer("OUTRA COISA 8766"))
        assertNull(PcBridgeClient.parseDiscoveryAnswer("SLOWCORE_PONTE x"))
    }

    @Test
    fun readsContentLengthAndChunkedResponses() {
        val plain = "HTTP/1.1 200 OK\r\ncontent-length: 11\r\n\r\n{\"ok\":true}"
        val r1 = PcBridgeClient.parseResponse(ByteArrayInputStream(plain.toByteArray()))
        assertEquals(200, r1.status)
        assertEquals("{\"ok\":true}", r1.body)
        val chunked = "HTTP/1.1 403 Forbidden\r\nTransfer-Encoding: chunked\r\n\r\n" +
            "c\r\n{\"detail\":\"c\r\n6\r\nódigo\r\n3\r\n\"}x\r\n0\r\n\r\n"
        val r2 = PcBridgeClient.parseResponse(ByteArrayInputStream(chunked.toByteArray()))
        assertEquals(403, r2.status)
        assertFalse(r2.ok)
    }

    @Test
    fun pairsAndSendsTheSongAsMultipart() {
        val server = ServerSocket(0)
        val requests = mutableListOf<String>()
        val replies = listOf(
            "{\"token\":\"chave-de-teste\"}",
            "{\"mode\":\"aligned\",\"syncedLyrics\":\"[00:01.00]verso\"}",
        )
        val worker = thread {
            for (reply in replies) {
                server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val head = StringBuilder()
                    var length = 0
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        head.append(line).append('\n')
                        if (line.lowercase().startsWith("content-length:")) length = line.substringAfter(':').trim().toInt()
                    }
                    val body = CharArray(length)
                    var read = 0
                    while (read < length) read += input.read(body, read, length - read)
                    requests += head.toString() + "\n" + String(body)
                    val bytes = reply.toByteArray()
                    socket.getOutputStream().write(
                        ("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\n\r\n").toByteArray() + bytes,
                    )
                }
            }
        }
        val endpoint = PcBridgeClient.Endpoint("127.0.0.1", server.localPort)
        assertEquals("chave-de-teste", PcBridgeClient.pair(endpoint, "123 456", "Celular de teste"))
        val song = tmp.newFile("yt_abcDEF12345.opus").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val response = PcBridgeClient.transcribe(endpoint, "chave-de-teste", song, "verso", "pt")
        worker.join(5_000)
        server.close()

        assertTrue(response.ok)
        assertTrue(response.body.contains("[00:01.00]verso"))
        assertTrue(requests[0].startsWith("POST /ponte/pair HTTP/1.1"))
        assertTrue(requests[0].contains("\"code\":\"123456\""))
        assertTrue(requests[1].startsWith("POST /ponte/lyrics/transcribe HTTP/1.1"))
        assertTrue(requests[1].contains("Authorization: Bearer chave-de-teste"))
        assertTrue(requests[1].contains("name=\"plainLyrics\"\r\n\r\nverso"))
        assertTrue(requests[1].contains("filename=\"yt_abcDEF12345.opus\""))
    }
}
