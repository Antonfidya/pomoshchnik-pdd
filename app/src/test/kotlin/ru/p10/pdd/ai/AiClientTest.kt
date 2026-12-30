package ru.p10.pdd.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Обмен проверяется на локальном сокете: настоящие сервисы и ключи не нужны. */
class AiClientTest {
    private val key = "synthetic-key-0001"

    private class Server(private val answer: (Socket) -> Unit) : AutoCloseable {
        private val socket = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val request = StringBuilder()
        val received = CountDownLatch(1)

        init {
            thread(isDaemon = true) {
                runCatching {
                    socket.accept().use { client ->
                        client.soTimeout = 10_000
                        val input = client.getInputStream().bufferedReader()
                        var length = 0
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            request.append(line).append('\n')
                            if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                        }
                        repeat(length) { input.read() }
                        received.countDown()
                        answer(client)
                    }
                }
            }
        }

        fun open() = URI("http://127.0.0.1:${socket.localPort}/x").toURL().openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        override fun close() = socket.close()
    }

    private fun Socket.reply(status: String, body: String, header: String = "") = getOutputStream().run {
        write("HTTP/1.1 $status\r\n${header}Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
        flush()
    }

    private fun exchange(server: Server, body: String? = "{}") =
        runBlocking { exchange(AiProvider.OPENAI, server.open(), body, key) }

    @Test fun gigachatKeyGoesOnlyAsBasicToTheTokenServer() = Server { it.reply("200 OK", "{}") }.use { server ->
        runBlocking { exchange(AiProvider.GIGACHAT, server.open(), GIGACHAT_TOKEN_BODY, key, tokenHeaders(key)) }
        val sent = server.request.toString()
        assertTrue(sent, "Authorization: Basic $key" in sent && "Bearer" !in sent)
        assertTrue(sent, "Content-Type: application/x-www-form-urlencoded" in sent && "RqUID: " in sent)
    }

    @Test
    fun sendsKeyInHeaderAndReadsReply() = Server { it.reply("200 OK", "{\"a\":1}") }.use { server ->
        val reply = exchange(server)
        assertEquals(200, reply.status)
        assertEquals("{\"a\":1}", reply.body)
        assertTrue(server.request.startsWith("POST /x"))
        assertTrue("Authorization: Bearer $key" in server.request)
    }

    @Test
    fun redirectIsNotFollowed() = Server { it.reply("302 Found", "", "Location: http://127.0.0.1:9/\r\n") }.use { server ->
        assertEquals(302, exchange(server, null).status)
    }

    @Test
    fun rejectedKeyKeepsItsStatus() = Server { it.reply("401 Unauthorized", "{}") }.use { server ->
        assertEquals(401, exchange(server).status)
    }

    @Test
    fun oversizedReplyIsRejected() = Server { it.reply("200 OK", "x".repeat(2 * 1024 * 1024 + 1)) }.use { server ->
        val error = assertThrows(AiFailure::class.java) { exchange(server) }
        assertTrue("слишком большой" in error.message!!)
    }

    @Test
    fun cancellationDisconnectsBlockedRead() {
        val closed = CountDownLatch(1)
        Server { client -> runCatching { client.getInputStream().read() }; closed.countDown() }.use { server ->
            runBlocking {
                val call = async(Dispatchers.IO) { exchange(AiProvider.OPENAI, server.open(), "{}", key) }
                assertTrue(server.received.await(5, TimeUnit.SECONDS))
                withTimeout(5_000) { call.cancelAndJoin() }
            }
            assertTrue(closed.await(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun networkErrorsAreExplainedWithoutDetails() {
        val offline = networkFailure(AiProvider.DEEPSEEK, UnknownHostException("SECRET")).message!!
        assertTrue("Проверьте интернет" in offline && "SECRET" !in offline)
        assertTrue("вовремя" in networkFailure(AiProvider.DEEPSEEK, SocketTimeoutException()).message!!)
        assertTrue("SECRET" !in networkFailure(AiProvider.DEEPSEEK, IllegalStateException("SECRET")).message!!)
    }
}
