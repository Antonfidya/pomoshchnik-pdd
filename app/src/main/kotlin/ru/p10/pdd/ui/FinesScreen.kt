package ru.p10.pdd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val ALL_GROUPS = "Все"
private const val KOAP_PAYMENT = "https://www.consultant.ru/document/cons_doc_LAW_34661/"

private val dayFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu")

internal fun dayText(value: String): String = runCatching { LocalDate.parse(value).format(dayFormat) }.getOrDefault(value)

/** A search field that filters as the user types. */
@Composable
internal fun FilterField(value: String, label: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value, { onChange(it.limitCharacters(200)) }, Modifier.fillMaxWidth(),
        label = { Text(label) }, singleLine = true,
        trailingIcon = { if (value.isNotEmpty()) TextButton(onClick = { onChange("") }) { Text("Очистить") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

@Composable
internal fun FinesScreen() {
    val references = rememberReferences()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf(ALL_GROUPS) }
    if (references == null) {
        CircularProgressIndicator(Modifier.padding(16.dp).semantics { contentDescription = "Открываем штрафы" })
        return
    }
    val book = references.getOrNull()?.fines
    if (book == null) {
        Text("Штрафы на телефоне недоступны. Переустановите приложение.", Modifier.padding(16.dp))
        return
    }
    val found = remember(book, query, group) {
        if (query.isBlank()) book.fines.filter { group == ALL_GROUPS || it.article.group == group } else book.search(query)
    }
    val list = rememberLazyListState()
    // A new search or group starts from its first card; returning to the tab keeps the place.
    var shown by rememberSaveable { mutableStateOf("$query|$group") }
    LaunchedEffect(query, group) {
        if (shown != "$query|$group") {
            shown = "$query|$group"
            list.scrollToItem(0)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterField(query, "Нарушение, статья или скорость") { query = it }
            if (query.isBlank()) ChoiceChips(listOf(ALL_GROUPS) + book.groups, group, { it }) { group = it }
        }
        LazyColumn(
            Modifier.fillMaxSize(), list,
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (query.isBlank() && group == ALL_GROUPS) item(key = "payment") { PaymentCard(book) }
            if (found.isEmpty()) item(key = "empty") {
                val excess = speedExcess(query)
                Text(
                    if (excess != null && speedPart(excess) == null)
                        "За превышение не более чем на 20 км/ч санкции в ст. 12.9 КоАП РФ нет."
                    else "Ничего не найдено. Попробуйте другое слово, например «встречка», или номер статьи.",
                )
            }
            if (query.isNotBlank()) {
                items(found, key = Fine::key) { FineCard(it, book) }
            } else {
                found.groupBy { it.article.group }.forEach { (title, fines) ->
                    item(key = "group-$title") {
                        Text(title, Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    }
                    items(fines, key = Fine::key) { FineCard(it, book) }
                }
            }
        }
    }
}

@Composable
private fun PaymentCard(book: FineBook) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Суммы на ${dayText(book.verifiedThrough)}", style = MaterialTheme.typography.titleMedium)
            Text("Глава 12 КоАП РФ, ${book.edition}. Скидка 25% действует 30 дней со дня постановления.")
            if (open) {
                Text("Платёж со скидкой: 75% суммы не позднее 30 дней со дня вынесения постановления. " +
                    "Для части нарушений скидки нет, это указано в карточке. Если платёж отсрочен или рассрочен, штраф платят полностью.")
                Text("Полная сумма: не позднее 60 дней со дня вступления постановления в силу.")
                Text("Неуплата в срок: двойной размер неуплаченного штрафа, но не менее 1 000 ₽, " +
                    "либо арест до 15 суток, либо обязательные работы до 50 часов.")
                Text("Основание: ст. 32.2 и ч. 1 ст. 20.25 КоАП РФ.", style = MaterialTheme.typography.bodySmall)
                LinkButton("Открыть КоАП РФ", KOAP_PAYMENT)
            }
            Text(if (open) "Свернуть" else "Как платить", color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** An offence with its sum; a tap opens the wording of the code. */
@Composable
internal fun FineCard(fine: Fine, book: FineBook, date: String = "") {
    var open by rememberSaveable(fine.key) { mutableStateOf(false) }
    val coverage = book.coverage(fine.article, date)
    OutlinedCard(
        onClick = { open = !open },
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (open) "Развёрнуто" else "Свёрнуто" },
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(fine.title, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            if (coverage == FineDateCoverage.OUTSIDE) {
                Text("Для выбранной даты сумму нужно проверить. Сверен период с ${dayText(fine.article.verifiedFrom)} " +
                    "по ${dayText(book.verifiedThrough)}.")
            } else {
                Text(fine.rule.sanction, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                fine.rule.reduced?.let {
                    Text(if (it.endsWith("₽")) "Со скидкой $it" else "Есть скидка $it", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text("КоАП РФ · ${fine.label}", style = MaterialTheme.typography.labelLarge)
            if (open) {
                HorizontalDivider()
                if (fine.rule.title != null) SelectionContainer { Text(fine.rule.condition) }
                if (fine.rule.reduced == null && "₽" in fine.rule.sanction) {
                    Text("Скидка 25% на это нарушение не распространяется.", style = MaterialTheme.typography.bodyMedium)
                }
                fine.article.notes?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text(
                    (if (coverage == FineDateCoverage.COVERED) "Сумма сверена для ${dayText(date)}."
                    else "Сверено для событий с ${dayText(fine.article.verifiedFrom)} по ${dayText(book.verifiedThrough)}.") +
                        " Наказание назначает инспектор, другой уполномоченный орган или суд.",
                    style = MaterialTheme.typography.bodySmall,
                )
                LinkButton("Открыть статью", fine.article.url)
            }
        }
    }
}

/** Sums for a question asked on another screen. */
@Composable
internal fun FineMatches(query: String, date: String, limit: Int = 8) {
    val book = rememberReferences()?.getOrNull()?.fines ?: return
    val found = remember(book, query) {
        // «Скорость 60 в городе» asks about a limit, only «превысил на 60» names an excess.
        val limit = speedExcess(query) != null && "превы" !in query.lowercase()
        if (limit || asksForAll(query)) emptyList() else book.search(query)
    }
    if (found.isEmpty()) return
    var all by rememberSaveable(query) { mutableStateOf(false) }
    Text("Суммы штрафов", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    found.take(if (all) found.size else limit).forEach { FineCard(it, book, date) }
    if (!all && found.size > limit) TextButton(onClick = { all = true }) { Text("Показать ещё суммы") }
}
