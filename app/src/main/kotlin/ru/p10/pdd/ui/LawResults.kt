package ru.p10.pdd.ui

import android.content.res.AssetManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import ru.p10.pdd.core.LawBook
import ru.p10.pdd.core.LawHit
import ru.p10.pdd.core.LawIndex

internal const val PDD = "ПДД РФ"
internal const val KOAP = "КоАП РФ"
internal const val OSAGO = "Закон об ОСАГО"
private const val CONTEXT_LIMIT = 6000
private const val CONTEXT_HITS = 4
// The list of definitions alone is three times longer than the whole context.
private const val FIRST_ENTRY_LIMIT = 2400
private const val ENTRY_LIMIT = 1000
private const val FIRST_HITS = 5

internal class LawShelf(books: List<LawBook>, val missing: List<String>) {
    private val index = LawIndex(books)
    private val editions = books.associateBy(LawBook::document)

    fun search(query: String, document: String?): List<LawHit> =
        if (query.isBlank() || editions.isEmpty()) emptyList() else index.search(query, document = document)

    fun book(document: String): LawBook? = editions[document]

    /** Text of the best matches, passed to the model together with the question. */
    fun context(query: String): String = buildString {
        // Rules explain what is forbidden, the code names the penalty, so both are represented.
        val hits = (search(query, null).take(CONTEXT_HITS) + listOf(PDD, KOAP).mapNotNull { search(query, it).firstOrNull() })
            .distinctBy { it.document to it.item.id }
        hits.forEachIndexed { index, hit ->
            val text = hit.item.text.shortened(if (index == 0) FIRST_ENTRY_LIMIT else ENTRY_LIMIT)
            val entry = "${hit.label()}. ${hit.item.title}\n$text\n${book(hit.document)?.editionLine().orEmpty()}\n\n"
            if (length + entry.length <= CONTEXT_LIMIT) append(entry)
        }
    }.trim()
}

private fun LawBook.editionLine(): String = "Редакция " + edition.removePrefix("ред. ")

/** The texts are large, so one parsed copy serves every screen of the process. */
internal object LawLibrary {
    private val files = listOf(PDD to "law-pdd.json", KOAP to "law-koap-12.json", OSAGO to "law-osago.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var shelf: LawShelf? = null

    suspend fun load(assets: AssetManager): LawShelf = lock.withLock {
        shelf ?: withContext(Dispatchers.IO) {
            val books = files.associate { (document, file) ->
                document to runCatching {
                    assets.open("reference/$file").bufferedReader().use { json.decodeFromString<LawBook>(it.readText()) }
                }.getOrNull()
            }
            LawShelf(books.values.filterNotNull(), books.filterValues { it == null }.keys.toList())
        }.also { shelf = it }
    }
}

private fun String.shortened(limit: Int): String =
    if (length <= limit) this else limitCharacters(limit).substringBeforeLast(' ') + " … (текст сокращён)"

internal fun LawHit.label(): String = when {
    !item.id.first().isDigit() -> "$document, ${item.section.replaceFirstChar(Char::lowercase)}"
    document == KOAP || document == OSAGO -> "$document, ст. ${item.id}"
    else -> "$document, п. ${item.id}"
}

private data class LawSearch(val hits: List<LawHit>, val shelf: LawShelf)

@Composable
internal fun LawResults(query: String, date: String, document: String, title: String, first: Int = FIRST_HITS) {
    val assets = LocalContext.current.assets
    val found by produceState<LawSearch?>(null, assets, query, document) {
        value = null
        val shelf = LawLibrary.load(assets)
        value = withContext(Dispatchers.Default) { LawSearch(shelf.search(query, document), shelf) }
    }
    var visible by rememberSaveable(query, document) { mutableIntStateOf(first) }
    val result = found
    if (result == null) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = "Ищем в текстах на телефоне" })
        return
    }
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    if (result.hits.isEmpty()) {
        Text(
            if (document in result.shelf.missing) "Полный текст на телефоне недоступен."
            else "Совпадений нет. Попробуйте другие слова, спросите ИИ или поищите в интернете."
        )
        return
    }
    if (date.isNotBlank()) {
        Text("Применимость на выбранную дату сверьте по источнику: на телефоне хранится одна редакция.",
            style = MaterialTheme.typography.bodySmall)
    }
    result.hits.take(visible).forEach { hit ->
        key(hit.document, hit.item.id) { LawCard(hit, result.shelf.book(hit.document)) }
    }
    if (result.hits.size > visible) TextButton(onClick = { visible += FIRST_HITS }) { Text("Показать ещё тексты") }
}

@Composable
private fun LawCard(hit: LawHit, book: LawBook?) {
    var open by rememberSaveable { mutableStateOf(false) }
    var long by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(hit.label(), style = MaterialTheme.typography.labelLarge)
            Text(hit.item.title.removePrefix("Пункт ${hit.item.id}. ").ifBlank { hit.item.section }, style = MaterialTheme.typography.titleMedium)
            if (open) SelectionContainer { Text(hit.item.text) }
            else Text(hit.item.text, maxLines = 4, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (it.hasVisualOverflow) long = true })
            if (long) TextButton(onClick = { open = !open }, modifier = Modifier.semantics {
                contentDescription = (if (open) "Свернуть текст, " else "Показать полностью, ") + hit.label()
            }) { Text(if (open) "Свернуть" else "Показать полностью") }
            book?.let { Text("${it.editionLine()}, сохранена ${it.retrievedOn.split('-').reversed().joinToString(".")}", style = MaterialTheme.typography.bodySmall) }
            LinkButton("Открыть источник", hit.item.url)
        }
    }
}
