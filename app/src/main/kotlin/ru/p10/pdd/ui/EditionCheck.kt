package ru.p10.pdd.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val DAY = """(\d\d\.\d\d\.\d{4})"""
// The portal lists editions as «78 - от 28.08.2026 № 1088 (изм.)».
private val portalEdition = Regex("""<option[^>]*>\s*\d+\s+-\s+от\s+$DAY""")
private val siteEdition = Regex("""\(\s*ред\.\s+от\s+$DAY""")
private val editionDay = Regex(DAY)
private val dayPattern = DateTimeFormatter.ofPattern("dd.MM.uuuu")

private fun day(value: String): LocalDate? = runCatching { LocalDate.parse(value, dayPattern) }.getOrNull()

/** The portal builds its page for up to half a minute; the site answers at once or loses the first connection. */
internal enum class EditionSource(
    val title: String, val charset: String, val connectMillis: Int, val readMillis: Int, val attempts: Int,
) {
    PORTAL("pravo.gov.ru", "windows-1251", 15_000, 40_000, 1),
    SITE("consultant.ru", "UTF-8", 7_000, 12_000, 3);

    /** The newest edition named on the page, or null when the page is cut short or has no list. */
    fun edition(page: String): LocalDate? = when (this) {
        // The portal sometimes sends half of the list, and its last line would then look like the newest edition.
        PORTAL -> page.lastIndexOf("</select>").takeIf { it >= 0 }?.let { days(portalEdition, page.substring(0, it)).maxOrNull() }
        SITE -> days(siteEdition, page).firstOrNull()
    }

    /** The title of a site page is enough, the rest of it need not be downloaded. */
    fun complete(page: String): Boolean = this == SITE && siteEdition.containsMatchIn(page)

    private fun days(pattern: Regex, page: String) = pattern.findAll(page).mapNotNull { day(it.groupValues[1]) }
}

internal class EditionPage(val source: EditionSource, val url: String)

internal val editionPages: Map<String, List<EditionPage>> = mapOf(
    PDD to listOf(
        EditionPage(EditionSource.PORTAL, "http://pravo.gov.ru/proxy/ips/?docbody=&nd=102026836"),
        EditionPage(EditionSource.SITE, "https://www.consultant.ru/document/cons_doc_LAW_2709/"),
    ),
    KOAP to listOf(EditionPage(EditionSource.SITE, "https://www.consultant.ru/document/cons_doc_LAW_34661/")),
    OSAGO to listOf(EditionPage(EditionSource.SITE, "https://www.consultant.ru/document/cons_doc_LAW_36528/")),
)

internal enum class EditionStatus { SAME, NEWER, UNKNOWN }

internal data class EditionResult(val status: EditionStatus, val found: String = "", val source: String = "")

/** Compares the edition stored on the phone («ред. от 28.08.2026») with the one named online. */
internal fun compareEditions(stored: String, online: LocalDate?, source: String): EditionResult {
    val own = editionDay.findAll(stored).mapNotNull { day(it.value) }.maxOrNull()
    if (own == null || online == null) return EditionResult(EditionStatus.UNKNOWN)
    return EditionResult(if (online > own) EditionStatus.NEWER else EditionStatus.SAME, online.format(dayPattern), source)
}

private const val PAGE_LIMIT = 1_500_000
private const val PATIENCE_MILLIS = 45_000L

private fun InputStream.readPage(source: EditionSource): String {
    val bytes = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    val deadline = System.nanoTime() + PATIENCE_MILLIS * 1_000_000
    while (bytes.size() < PAGE_LIMIT && System.nanoTime() < deadline) {
        val count = read(buffer)
        if (count < 0) break
        bytes.write(buffer, 0, count)
        if (source.complete(bytes.toString(source.charset))) break
    }
    return bytes.toString(source.charset)
}

private fun readEdition(page: EditionPage): LocalDate? {
    val connection = URL(page.url).openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = page.source.connectMillis
        connection.readTimeout = page.source.readMillis
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) null
        else connection.inputStream.use { page.source.edition(it.readPage(page.source)) }
    } finally {
        connection.disconnect()
    }
}

/** Asks every page of a law at once; the official portal wins when several of them answered. */
internal suspend fun checkEdition(
    stored: String, pages: List<EditionPage>, read: (EditionPage) -> LocalDate? = ::readEdition,
): EditionResult = coroutineScope {
    val answers = pages.map { page ->
        async(Dispatchers.IO) {
            page to (1..page.source.attempts).firstNotNullOfOrNull {
                ensureActive()
                runCatching { read(page) }.getOrNull()
            }
        }
    }.awaitAll()
    val (page, found) = answers.firstOrNull { it.second != null } ?: return@coroutineScope EditionResult(EditionStatus.UNKNOWN)
    compareEditions(stored, found, page.source.title)
}

private const val CHECK_PREFS = "editions"
private const val CHECKED_ON = "checked-on"

private fun EditionResult.explain(): String = when (status) {
    EditionStatus.SAME -> "Совпадает: на $source последняя редакция от $found."
    EditionStatus.NEWER -> "На $source есть редакция от $found. Она могла ещё не вступить в силу. " +
        "Сверьте важный пункт по источнику и обновите приложение, когда выйдет новая версия."
    EditionStatus.UNKNOWN -> "Сверить не удалось: сайт не ответил. Попробуйте позже."
}

/** Compares the editions stored on the phone with the ones published online. Runs only when the user asks. */
@Composable
internal fun EditionDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(CHECK_PREFS, Context.MODE_PRIVATE) }
    var checkedOn by remember { mutableStateOf(prefs.getString(CHECKED_ON, null)) }
    val shelf by produceState<LawShelf?>(null, context) { value = LawLibrary.load(context.assets) }
    val results = remember { mutableStateMapOf<String, EditionResult>() }
    var running by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val books = editionPages.keys.mapNotNull { shelf?.book(it) }

    fun check() {
        running = true
        results.clear()
        scope.launch {
            books.map { book ->
                launch { results[book.document] = checkEdition(book.edition, editionPages.getValue(book.document)) }
            }.forEach { it.join() }
            if (results.values.none { it.status == EditionStatus.UNKNOWN }) {
                checkedOn = LocalDate.now().format(dayPattern)
                prefs.edit { putString(CHECKED_ON, checkedOn) }
            }
            running = false
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Редакции законов") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                books.forEach { book ->
                    Text(book.document, style = MaterialTheme.typography.titleMedium)
                    Text("На телефоне: ${book.edition}")
                    results[book.document]?.let {
                        Text(it.explain(), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = if (it.status == EditionStatus.SAME) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                    }
                    LinkButton("Открыть источник", editionPages.getValue(book.document).last().url)
                }
                if (running) {
                    LinearProgressIndicator()
                    Text("Сверяем. Официальный портал иногда отвечает до минуты.")
                }
                Text((checkedOn?.let { "Последняя полная сверка: $it. " } ?: "") +
                    "Приложение читает страницы законов на pravo.gov.ru и consultant.ru. Ваши данные туда не отправляются.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = !running && books.isNotEmpty(), onClick = ::check) { Text("Сверить сейчас") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}
