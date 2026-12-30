package ru.p10.pdd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal enum class LibraryTab(val label: String) { RULES("ПДД"), SIGNS("Знаки"), FINES("Штрафы"), OSAGO("ОСАГО") }

/** The reference section: the rules, the book of signs, the fines and the insurance law. */
@Composable
internal fun Library(
    tab: LibraryTab, onTab: (LibraryTab) -> Unit, onBack: () -> Unit, access: AiAccess, onAiSettings: () -> Unit, onEuroprotocol: () -> Unit,
) {
    var editions by rememberSaveable { mutableStateOf(false) }
    val states = rememberSaveableStateHolder()
    Column(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Назад") }
            Text(Page.GUIDE.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { editions = true }) { Text("Сверить законы") }
        }
        SecondaryTabRow(tab.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
            LibraryTab.entries.forEach { option ->
                Tab(selected = tab == option, onClick = { onTab(option) }, text = { Text(option.label, maxLines = 1, softWrap = false) })
            }
        }
        Spacer(Modifier.padding(top = 8.dp))
        states.SaveableStateProvider(tab.name) {
            when (tab) {
                LibraryTab.SIGNS -> SignsScreen()
                LibraryTab.FINES -> FinesScreen()
                LibraryTab.RULES, LibraryTab.OSAGO -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val document = if (tab == LibraryTab.OSAGO) OSAGO else PDD
                    if (document == OSAGO) InsuranceNotes(onEuroprotocol) else Scene(Page.GUIDE)
                    Guide(Page.GUIDE, access, onAiSettings, document)
                }
            }
        }
    }
    if (editions) EditionDialog { editions = false }
}

/** Facts from articles 7 and 11.1 of the insurance law, in plain words. */
@Composable
private fun InsuranceNotes(onEuroprotocol: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Европротокол: ДТП без полиции", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Button(onClick = onEuroprotocol, modifier = Modifier.fillMaxWidth()) { Text("Пошаговое руководство") }
            Text("Можно, если столкнулись две машины, у обоих водителей есть ОСАГО, вред причинён только этим машинам и людей не ранили.")
            Text("Сколько выплатят", fontWeight = FontWeight.Bold)
            Text("До 100 000 ₽ — без разногласий, заполнено только извещение.")
            Text("До 200 000 ₽ — есть разногласия, но ДТП зафиксировано через приложение страховщиков или прибор ГЛОНАСС.")
            Text("До 400 000 ₽ — разногласий нет, и ДТП зафиксировано так же.")
            if (open) {
                Text("Что сделать после", fontWeight = FontWeight.Bold)
                Text("Передайте извещение своему страховщику за 5 рабочих дней со дня ДТП.")
                Text("Не ремонтируйте и не утилизируйте машину 15 календарных дней без письменного согласия страховщика. Нерабочие праздничные дни не считаются.")
                Text("Покажите машину страховщику за 5 рабочих дней после его требования.")
                Text("Предел по ОСАГО", fontWeight = FontWeight.Bold)
                Text("Имущество каждого потерпевшего — 400 000 ₽. Жизнь и здоровье каждого потерпевшего — 500 000 ₽.")
            }
            TextButton(onClick = { open = !open }) { Text(if (open) "Свернуть памятку" else "Сроки и пределы выплат") }
            Text("Основание: ст. 7 и 11.1 Закона об ОСАГО. Полный текст есть ниже.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Contents of a law: a section opens into its points. */
@Composable
internal fun LawContents(document: String) {
    val assets = LocalContext.current.assets
    val book by produceState<ru.p10.pdd.core.LawBook?>(null, document) { value = LawLibrary.load(assets).book(document) }
    val items = book?.items ?: return
    val chapters = remember(items) {
        if (document == PDD) items.groupBy { it.section } else items.groupBy { "Статья ${it.id}. ${it.title}" }
    }
    Text("Содержание", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    chapters.forEach { (title, points) ->
        var open by rememberSaveable(document, title) { mutableStateOf(false) }
        OutlinedCard(onClick = { open = !open },
            modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (open) "Развёрнуто" else "Свёрнуто" }) {
            Text(title, Modifier.padding(12.dp), style = MaterialTheme.typography.titleSmall)
        }
        if (open) {
            SelectionContainer {
                Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    points.forEach { point ->
                        Column {
                            if (!point.id.first().isDigit()) Text(point.title, fontWeight = FontWeight.Bold)
                            Text(point.text)
                        }
                    }
                }
            }
            LinkButton("Открыть источник", points.first().url)
        }
    }
    Text("Редакция ${book?.edition?.removePrefix("ред. ")}. Тексты хранятся на телефоне.", style = MaterialTheme.typography.bodySmall)
}
