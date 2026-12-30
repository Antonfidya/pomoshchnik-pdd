package ru.p10.pdd.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.net.URLEncoder
import ru.p10.pdd.core.LawItem

private val shortCategories = listOf(
    "Предупреждающие", "Приоритет", "Запрещающие", "Предписывающие",
    "Особые предписания", "Информационные", "Сервис", "Таблички",
)

private val hyphenated = TextStyle(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph, localeList = LocaleList("ru"))

/** The book of road signs: every sign with its picture by category, and a page for each of them. */
@Composable
internal fun SignsScreen() {
    val references = rememberReferences()
    var query by rememberSaveable { mutableStateOf("") }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyGridState()
    if (references == null) {
        CircularProgressIndicator(Modifier.padding(16.dp).semantics { contentDescription = "Открываем знаки" })
        return
    }
    val data = references.getOrNull()
    if (data == null) {
        Text("Знаки на телефоне недоступны. Переустановите приложение.", Modifier.padding(16.dp))
        return
    }
    val book = data.signs
    val focus = LocalFocusManager.current
    val sign = opened?.let(book::sign)
    if (sign != null) {
        BackHandler { opened = null }
        SignPage(sign, data, onOpen = { opened = it }, onClose = { opened = null })
        return
    }
    val found = remember(book, query) { book.search(query) }
    var shown by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (shown != query) {
            shown = query
            list.scrollToItem(0)
        }
    }
    val sections = remember(found) { found.groupBy(RoadSign::category).toSortedMap() }
    // Every category takes one full-width cell for its heading.
    val starts = remember(sections) {
        var next = 0
        sections.mapValues { (_, signs) -> next.also { next += signs.size + 1 } }
    }
    val current by remember(starts) {
        derivedStateOf { starts.entries.lastOrNull { it.value <= list.firstVisibleItemIndex }?.key }
    }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterField(query, "Номер или название знака") { query = it }
            if (query.isBlank()) {
                val chips = rememberLazyListState()
                LaunchedEffect(current) { current?.let { chips.animateScrollToItem((it - 2).coerceAtLeast(0)) } }
                LazyRow(state = chips, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(shortCategories) { index, title ->
                        FilterChip(
                            selected = current == index + 1, colors = choiceColors(), label = { Text(title) },
                            onClick = {
                                focus.clearFocus()
                                scope.launch { list.scrollToItem(starts.getValue(index + 1)) }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
        }
        if (found.isEmpty()) {
            Text("Такого знака нет. Попробуйте номер, например «3.27», или слово, например «обгон».", Modifier.padding(16.dp))
            return@Column
        }
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.fillMaxSize().testTag("signs"), list,
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sections.forEach { (number, signs) ->
                item(key = "category-$number", span = { GridItemSpan(maxLineSpan) }) {
                    val category = book.categories[number - 1]
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$number. ${category.title}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        if (query.isBlank() && category.intro.isNotEmpty()) {
                            Text(category.intro, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                items(signs, key = RoadSign::number) { SignCell(it) { focus.clearFocus(); opened = it.number } }
            }
        }
    }
}

@Composable
private fun SignCell(sign: RoadSign, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.heightIn(min = 172.dp)) {
        Column(Modifier.fillMaxWidth().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            SignPicture(sign.number, Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 76.dp, max = 76.dp))
            Text(sign.number, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(sign.title, style = MaterialTheme.typography.bodySmall.merge(hyphenated), textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SignPage(sign: RoadSign, data: References, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val signs = data.signs.signs
    val place = signs.indexOf(sign)
    key(sign.number) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextButton(onClick = onClose) { Text("Ко всем знакам") }
            SignPicture(sign.number, Modifier.size(200.dp).align(Alignment.CenterHorizontally))
            Text("${sign.number}. ${sign.title}", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold)
            Text(data.signs.categories[sign.category - 1].title, style = MaterialTheme.typography.labelLarge)
            SignDetails(sign, data, onOpen)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton(enabled = place > 0, onClick = { onOpen(signs[place - 1].number) }) { Text("Предыдущий") }
                OutlinedButton(enabled = place < signs.lastIndex, onClick = { onOpen(signs[place + 1].number) }) { Text("Следующий") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignDetails(sign: RoadSign, data: References, onOpen: ((String) -> Unit)?) {
    Heading("Что означает")
    SelectionContainer {
        Text(sign.text.ifEmpty { "«${sign.title}». Отдельного пояснения к названию в приложении 1 нет." })
    }
    if (sign.notes.isNotEmpty()) {
        Heading("Где действует и какие есть исключения")
        sign.notes.forEach { note ->
            Row {
                Text("•", Modifier.width(16.dp))
                SelectionContainer { Text(note) }
            }
        }
    }
    if (sign.points.isNotEmpty()) {
        Heading("Пункты ПДД об этом знаке")
        sign.points.forEach { RulePoint(it) }
    }
    val fines = sign.fines.mapNotNull(data.fines::fine)
    if (fines.isNotEmpty()) {
        Heading("Штрафы, связанные со знаком")
        Text("Статью определяют по обстоятельствам нарушения.", style = MaterialTheme.typography.bodySmall)
        fines.forEach { FineCard(it, data.fines) }
    }
    if (sign.related.isNotEmpty() && onOpen != null) {
        Heading("Применяют вместе или связаны по тексту")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            sign.related.mapNotNull(data.signs::sign).forEach { other ->
                Column(
                    Modifier.width(72.dp).clickable(role = Role.Button) { onOpen(other.number) }
                        .semantics(mergeDescendants = true) { contentDescription = other.title },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SignPicture(other.number, Modifier.size(56.dp))
                    Text(other.number, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    ReferenceAppendix(sign.page)
    Text("Тексты: приложение 1 к ПДД РФ, ${data.signs.edition}.", style = MaterialTheme.typography.bodySmall)
    data.credits[sign.number]?.let { credit ->
        Text("Рисунок: ${credit.author}, ${credit.license}" + if (credit.file.isEmpty()) "." else ", Wikimedia Commons, уменьшен.",
            style = MaterialTheme.typography.bodySmall)
        if (credit.file.isNotEmpty()) {
            LinkButton("Источник рисунка", "https://commons.wikimedia.org/wiki/File:" + URLEncoder.encode(credit.file, "UTF-8").replace("+", "_"))
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(top = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
internal fun RulePoint(number: String) {
    val assets = LocalContext.current.assets
    val item by produceState<LawItem?>(null, number) {
        value = LawLibrary.load(assets).book(PDD)?.items?.find { it.id == number }
    }
    var open by rememberSaveable(number) { mutableStateOf(false) }
    OutlinedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("п. $number ПДД РФ", style = MaterialTheme.typography.labelLarge)
            Text(item?.text.orEmpty(), maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Signs named in an ordinary question, shown under the texts of the rules. */
@Composable
internal fun SignMatches(query: String) {
    // A bare number means a point of the rules here, not a sign.
    if (query.none(Char::isLetter)) return
    val data = rememberReferences()?.getOrNull() ?: return
    val signs = remember(data, query) { data.signs.search(query, titlesOnly = true).take(4) }
    if (signs.isEmpty() || searchTerms(query).isEmpty()) return
    Text("Знаки по этим словам", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    signs.forEach { sign ->
        var open by rememberSaveable(sign.number) { mutableStateOf(false) }
        OutlinedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SignPicture(sign.number, Modifier.size(56.dp))
                    Text("${sign.number}. ${sign.title}", style = MaterialTheme.typography.titleMedium)
                }
                if (open) SignDetails(sign, data, onOpen = null)
            }
        }
    }
}
