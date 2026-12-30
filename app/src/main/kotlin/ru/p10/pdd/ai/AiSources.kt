package ru.p10.pdd.ai

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.IDN
import java.net.URI

private const val MAX_SOURCES = 16

private val officialHosts = listOf(
    "gov.ru", "government.ru", "kremlin.ru", "mos.ru", "mvd.ru", "gibdd.ru", "gosuslugi.ru", "cbr.ru", "vsrf.ru",
    "мвд.рф", "гибдд.рф", "госавтоинспекция.рф",
).map { IDN.toASCII(it) }

private val addressPattern = Regex("https://([^/?#]+)([^#]*)(#.*)?", RegexOption.IGNORE_CASE)
private val hostPattern = Regex("(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z][a-z0-9-]*[a-z0-9]")
private val trackingPattern = Regex("(?<=[?&])utm_[a-z]+=[^&]*&?")

/** Приводит адрес к ASCII и отбрасывает всё, кроме обычных HTTPS-ссылок. */
internal fun sourceUrl(value: String): String? {
    if (value.length > 2048) return null
    val match = addressPattern.matchEntire(value.trim()) ?: return null
    val (authority, path, fragment) = match.destructured
    val name = authority.removeSuffix(":443").trimEnd('.')
    return runCatching {
        val host = IDN.toASCII(name).lowercase()
        require(hostPattern.matches(host))
        val address = path.replace(trackingPattern, "").trimEnd('?', '&')
        URI("https://$host$address$fragment").toASCIIString()
    }.getOrNull()
}

internal fun isOfficial(url: String): Boolean {
    val host = runCatching { URI(url).host }.getOrNull() ?: return false
    return officialHosts.any { host == it || host.endsWith(".$it") }
}

/** Собирает источники по порядку важности: повторный адрес может только уточнить название. */
internal class SourceList {
    private val found = LinkedHashMap<String, AiSource>()

    fun isEmpty() = found.isEmpty()

    fun add(entry: JsonElement) {
        val item = entry.obj()
        val url = if (item == null) (entry as? JsonPrimitive)?.contentOrNull else item.text("url")
        if (url != null) add(item?.text("title"), url)
    }

    fun add(title: String?, address: String) {
        val url = sourceUrl(address) ?: return
        val host = IDN.toUnicode(URI(url).host)
        val name = title.orEmpty().replace(Regex("[\\s\\p{Cntrl}]+"), " ").trim().take(160).ifEmpty { host }
        val key = url.substringBefore('#').trimEnd('/')
        val known = found[key]
        if (known == null) found[key] = AiSource(name, url)
        else if (known.title == host) found[key] = known.copy(title = name)
    }

    fun result(): List<AiSource> = found.values.sortedByDescending { isOfficial(it.url) }.take(MAX_SOURCES)
}
