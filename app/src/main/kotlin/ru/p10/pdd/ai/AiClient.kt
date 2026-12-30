package ru.p10.pdd.ai

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

private const val CONNECT_TIMEOUT = 15_000
private const val READ_TIMEOUT = 120_000
private const val TOTAL_TIMEOUT = 180_000L
private const val MAX_REPLY_BYTES = 2 * 1024 * 1024
private const val MAX_ERROR_BYTES = 16 * 1024

internal class AiHttpReply(val status: Int, val body: String)

internal suspend fun AiSettings.ask(provider: AiProvider, question: AiQuestion): AiReply = withContext(Dispatchers.IO) {
    if (question.query.isBlank()) throw AiFailure("Введите вопрос.")
    val model = model(provider)
    val request = askRequest(provider, model, question, LocalDate.now().toString(), address)
    parseReply(provider, model, send(provider, request, key(provider)))
}

internal suspend fun AiSettings.check(provider: AiProvider): Unit = withContext(Dispatchers.IO) {
    val model = model(provider)
    verifyCheck(provider, model, send(provider, checkRequest(provider, model, address), key(provider)))
}

private suspend fun send(provider: AiProvider, request: AiRequest, key: String): String {
    val reply = withTimeoutOrNull(TOTAL_TIMEOUT) {
        val access = if (provider == AiProvider.GIGACHAT) {
            val token = exchange(provider, open(GIGACHAT_TOKEN_URL), GIGACHAT_TOKEN_BODY, key, tokenHeaders(key))
            gigachatToken(token.status, token.body)
        } else key
        exchange(provider, open(request.url), request.body, access)
    } ?: throw timeoutFailure(provider)
    if (reply.status != 200) throw httpFailure(provider, reply.status, reply.body)
    return reply.body
}

private fun open(url: String) = URI(url).toURL().openConnection() as HttpsURLConnection

internal fun tokenHeaders(key: String) = mapOf(
    "Authorization" to "Basic $key",
    "RqUID" to UUID.randomUUID().toString(),
    "Content-Type" to "application/x-www-form-urlencoded",
)

/** Блокирующий обмен. При отмене корутины соединение разрывается, и чтение сразу прекращается. */
internal suspend fun exchange(
    provider: AiProvider,
    connection: HttpURLConnection,
    body: String?,
    key: String,
    headers: Map<String, String> = emptyMap(),
): AiHttpReply = withContext(Dispatchers.IO) {
    val finished = AtomicBoolean(false)
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            // Пока соединение только открывается, disconnect ничего не делает, поэтому он повторяется.
            withContext(NonCancellable + Dispatchers.IO) {
                while (!finished.get()) {
                    runCatching { connection.disconnect() }
                    delay(100)
                }
            }
        }
    }
    try {
        transfer(connection, body, key, headers)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        ensureActive()
        throw networkFailure(provider, error)
    } finally {
        finished.set(true)
        watcher.cancel()
        connection.disconnect()
    }
}

private fun transfer(connection: HttpURLConnection, body: String?, key: String, headers: Map<String, String>): AiHttpReply {
    connection.requestMethod = if (body == null) "GET" else "POST"
    // Ключ нельзя передавать на другой адрес, поэтому перенаправления запрещены.
    connection.instanceFollowRedirects = false
    connection.useCaches = false
    connection.connectTimeout = CONNECT_TIMEOUT
    connection.readTimeout = READ_TIMEOUT
    connection.setRequestProperty("Authorization", "Bearer $key")
    connection.setRequestProperty("Accept", "application/json")
    if (body != null) {
        val payload = body.encodeToByteArray()
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        headers.forEach(connection::setRequestProperty)
        connection.setFixedLengthStreamingMode(payload.size)
        connection.outputStream.use { it.write(payload) }
    }
    val status = try {
        connection.responseCode
    } catch (error: HttpRetryException) {
        // Так часть реализаций сообщает о 401 при потоковой отправке.
        return AiHttpReply(error.responseCode(), "")
    }
    if (status == 200) {
        val data = connection.inputStream.use { it.readUpTo(MAX_REPLY_BYTES + 1) }
        if (data.size > MAX_REPLY_BYTES) throw AiFailure("Ответ слишком большой. Уточните вопрос и повторите.")
        return AiHttpReply(status, data.decodeToString())
    }
    val details = runCatching { connection.errorStream?.use { it.readUpTo(MAX_ERROR_BYTES) } }.getOrNull()
    return AiHttpReply(status, details?.decodeToString().orEmpty())
}

private fun InputStream.readUpTo(limit: Int): ByteArray {
    val data = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (data.size() < limit) {
        val count = read(chunk, 0, minOf(chunk.size, limit - data.size()))
        if (count < 0) break
        data.write(chunk, 0, count)
    }
    return data.toByteArray()
}

internal fun networkFailure(provider: AiProvider, error: Exception): AiFailure = when (error) {
    is AiFailure -> error
    is SocketTimeoutException -> timeoutFailure(provider)
    is UnknownHostException, is ConnectException, is NoRouteToHostException ->
        AiFailure("Нет связи с ${provider.title}. Проверьте интернет и повторите.")
    is SSLException -> AiFailure("Не удалось установить защищённое соединение с ${provider.title}. Проверьте сеть и дату на телефоне.")
    is IOException -> AiFailure("Связь с ${provider.title} прервалась. Проверьте интернет и повторите.")
    else -> AiFailure("Не удалось выполнить запрос к ${provider.title}. Повторите позже.")
}
