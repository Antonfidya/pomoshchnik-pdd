package ru.p10.pdd.ui

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.p10.pdd.data.CaseCipher
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal data class SearchGateway(val endpoint: String, val token: String) {
    val host: String get() = URI(endpoint).host
}

internal data class SearchCitation(val title: String, val url: String)

internal data class SearchAnswer(val text: String, val sources: List<SearchCitation>)
internal class SearchFailure(message: String) : IOException(message)

private const val GATEWAY_PREFS = "search_gateway"
private const val MAX_REPLY_BYTES = 192 * 1024
private val gatewayTokenPattern = Regex("[A-Za-z0-9._~-]{24,256}")

internal fun httpsAddress(value: String): URI? = runCatching { URI(value) }.getOrNull()?.takeIf {
    it.scheme.equals("https", true) && !it.host.isNullOrBlank() && it.userInfo == null
}

internal fun saveSearchGateway(context: Context, address: String, token: String): SearchGateway {
    val endpoint = httpsAddress(address.trim())?.takeIf { it.rawQuery == null && it.rawFragment == null }
        ?: throw IllegalArgumentException("Укажите HTTPS-адрес сервера поиска без параметров.")
    val key = token.trim()
    require(gatewayTokenPattern.matches(key)) { "Введите код доступа к серверу длиной от 24 символов." }
    val url = endpoint.toASCIIString()
    val encrypted = Base64.encodeToString(CaseCipher.encrypt(key.encodeToByteArray(), "search-gateway:$url"), Base64.NO_WRAP)
    val editor = context.getSharedPreferences(GATEWAY_PREFS, Context.MODE_PRIVATE).edit()
    editor.putString("address", url).putString("access", encrypted)
    check(editor.commit()) {
        "Не удалось сохранить подключение."
    }
    return SearchGateway(url, key)
}

internal fun loadSearchGateway(context: Context): SearchGateway? = runCatching {
    val prefs = context.getSharedPreferences(GATEWAY_PREFS, Context.MODE_PRIVATE)
    val endpoint = prefs.getString("address", null) ?: return null
    val encrypted = prefs.getString("access", null) ?: return null
    requireNotNull(httpsAddress(endpoint))
    val secret = CaseCipher.decrypt(Base64.decode(encrypted, Base64.NO_WRAP), "search-gateway:$endpoint").decodeToString()
    require(gatewayTokenPattern.matches(secret))
    SearchGateway(endpoint, secret)
}.getOrNull()

internal fun clearSearchGateway(context: Context) {
    context.getSharedPreferences(GATEWAY_PREFS, Context.MODE_PRIVATE).edit { clear() }
}

internal suspend fun SearchGateway.ask(model: String, query: String, date: String, document: String): SearchAnswer =
    withContext(Dispatchers.IO) {
        val connection = URI(endpoint).toURL().openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 70_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val payload = JSONObject().put("model", model).put("query", query).put("date", date).put("document", document)
                .toString().encodeToByteArray()
            connection.setFixedLengthStreamingMode(payload.size)
            connection.outputStream.use { it.write(payload) }
            when (connection.responseCode) {
                200 -> Unit
                401, 403 -> throw SearchFailure("Сервер отклонил код доступа. Проверьте подключение.")
                429 -> throw SearchFailure("Лимит запросов исчерпан. Повторите позже.")
                422 -> throw SearchFailure("Поиск не нашёл ссылки на официальный источник. Откройте веб-поиск.")
                503 -> throw SearchFailure("Выбранная модель пока не подключена на сервере.")
                else -> throw SearchFailure("Сервер поиска недоступен. Повторите позже.")
            }
            val reply = connection.inputStream.use { input ->
                val data = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    check(data.size() + count <= MAX_REPLY_BYTES) { "Ответ превышает допустимый размер." }
                    data.write(chunk, 0, count)
                }
                JSONObject(data.toString(Charsets.UTF_8.name()))
            }
            val links = reply.getJSONArray("sources")
            require(links.length() in 1..16)
            val sources = (0 until links.length()).mapNotNull { index ->
                val item = links.getJSONObject(index)
                val url = item.getString("url")
                val host = httpsAddress(url)?.host ?: return@mapNotNull null
                SearchCitation(item.optString("title", host).ifBlank { host }.take(160), url)
            }
            val answer = reply.getString("answer")
            require(answer.isNotBlank() && answer.length <= 16_000 && sources.isNotEmpty())
            SearchAnswer(answer, sources)
        } finally {
            connection.disconnect()
        }
    }
