package ru.p10.pdd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import ru.p10.pdd.core.Attempt
import ru.p10.pdd.core.AttemptMode
import ru.p10.pdd.core.ExamRules
import ru.p10.pdd.core.KitProgress
import ru.p10.pdd.core.LicenceCategory
import ru.p10.pdd.core.Mistake
import ru.p10.pdd.core.PersonalTicket
import ru.p10.pdd.core.Question
import ru.p10.pdd.core.QuestionKit
import ru.p10.pdd.core.TicketResult

internal enum class LearningTab(val label: String) { TICKETS("Билеты"), MISTAKES("Ошибки"), BOOK("Учебник") }

private fun dateText(at: Long): String = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(at))

/** Tickets of the exam, the history of mistakes and the textbook. */
@Composable
internal fun Learning(onOwnSets: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val data by produceState<LearningData?>(null) { value = LearningLibrary.load(context) }
    val ready = data
    if (ready == null) {
        CircularProgressIndicator(Modifier.padding(16.dp).semantics { contentDescription = "Открываем обучение" })
        return
    }
    val store = ready.store
    val progress = store.progress
    var tab by rememberSaveable { mutableStateOf(LearningTab.TICKETS) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var topicId by rememberSaveable { mutableStateOf<String?>(null) }
    val states = rememberSaveableStateHolder()

    fun start(attempt: Attempt) {
        store.update { it.save(attempt) }
        opened = attempt.key
    }
    fun openOrStart(attempt: Attempt) {
        if (attempt.key in progress.attempts) opened = attempt.key else start(attempt)
    }
    fun about(question: Question): (() -> Unit)? = ready.topics.about(question)?.let { topic -> { topicId = topic.id } }
    fun fresh(kit: QuestionKit, mode: AttemptMode, number: Int = 0): Attempt {
        val now = System.currentTimeMillis()
        return when (mode) {
            AttemptMode.TICKET -> Attempt(kit.id, mode, kit.tickets.getValue(number).map(Question::id), now, ticket = number)
            AttemptMode.EXAM -> Attempt(kit.id, mode, ExamRules.ticket(kit) { it.random() }, now)
            AttemptMode.PERSONAL -> Attempt(kit.id, mode, store.progress.kit(kit.id).personal.first { it.number == number }.questions, now, personal = number)
        }
    }

    val topic = ready.topics.find { it.id == topicId }
    val attempt = opened?.let(progress.attempts::get)
    val attemptKit = attempt?.let { ready.kit(it.kit) }
    if (topic != null) {
        TopicScreen(topic, ready.topics, topic.id in progress.readTopics, { done -> store.update { it.read(topic.id, done) } },
            onOpen = { topicId = it }, onClose = { topicId = null })
        return
    }
    if (attempt != null && attemptKit != null) states.SaveableStateProvider("${attempt.key}-${attempt.startedAt}-${attempt.finished}") {
        if (attempt.finished) ResultScreen(attempt, attemptKit, ::about,
            onRetake = { start(fresh(attemptKit, attempt.mode, if (attempt.mode == AttemptMode.PERSONAL) attempt.personal else attempt.ticket)) },
            onPersonal = { questions ->
                store.update { it.addPersonal(attemptKit.id, questions, System.currentTimeMillis()) }
                opened = null
                tab = LearningTab.MISTAKES
            }, onClose = { opened = null })
        else QuizScreen(attempt, attemptKit, onAbout = ::about, onClose = { opened = null }, onChange = { changed ->
            store.update { if (changed.finished) it.finish(changed, attemptKit) else it.save(changed) }
        })
    }
    if (attempt != null && attemptKit != null) return

    val source = ready.chosen()
    val book = source?.book
    val categories = book?.categories.orEmpty()
    val category = categories.find { it.id == progress.category } ?: categories.find { it.id == "B" } ?: categories.firstOrNull()
    val kit = category?.let { book?.kit(it.kit) }
    Column(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Назад") }
            Text(Page.LEARN.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        SecondaryTabRow(tab.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
            LearningTab.entries.forEach { option ->
                Tab(selected = tab == option, onClick = { tab = option }, text = { Text(option.label, maxLines = 1, softWrap = false) })
            }
        }
        if (store.failed) Text("Прогресс не сохранился: проверьте свободное место на телефоне.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.padding(top = 8.dp))
        states.SaveableStateProvider(tab.name) {
            when (tab) {
                LearningTab.BOOK -> TopicList(ready.topics, progress.readTopics) { topicId = it }
                else -> if (book == null || category == null) {
                    Text("Вопросов пока нет. Учебник доступен полностью.", Modifier.padding(16.dp))
                } else if (tab == LearningTab.TICKETS) Tickets(ready.sources, source, onOwnSets, { chosen -> store.update { it.copy(source = chosen) } }, category, kit, progress.kit(category.kit), progress.attempts,
                    onCategory = { chosen -> store.update { it.copy(category = chosen) } },
                    onTicket = { openOrStart(fresh(kit!!, AttemptMode.TICKET, it)) },
                    onExam = { openOrStart(fresh(kit!!, AttemptMode.EXAM)) })
                else if (kit == null) Text(category.note, Modifier.padding(16.dp))
                else Mistakes(kit, progress.kit(kit.id), progress.attempts, ::about,
                    onBuild = { questions -> store.update { it.addPersonal(kit.id, questions, System.currentTimeMillis()) } },
                    onOpen = { openOrStart(fresh(kit, AttemptMode.PERSONAL, it)) },
                    onRemove = { number -> store.update { it.removePersonal(kit.id, number) } },
                    onLater = { question, later -> store.update { it.postpone(kit.id, question, later) } })
            }
        }
    }
}

private fun status(attempt: Attempt?, result: TicketResult?): String = when {
    attempt != null && !attempt.finished -> "${attempt.answers.size} из ${attempt.questions.size}"
    result == null -> "не начат"
    result.closed -> "✓ закрыт"
    else -> mistakes(result.lastErrors)
}

@Composable
private fun Tickets(
    sources: List<QuestionSource>, source: QuestionSource, onOwnSets: () -> Unit, onSource: (String) -> Unit, category: LicenceCategory, kit: QuestionKit?, progress: KitProgress, attempts: Map<String, Attempt>,
    onCategory: (String) -> Unit, onTicket: (Int) -> Unit, onExam: () -> Unit,
) {
    val book = source.book
    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize().testTag("tickets"),
        contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sources.size > 1) ChoiceChips(sources, source, { it.book.title }) { onSource(it.id) }
                else if (book.title.isNotEmpty()) Text(book.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (book.note.isNotEmpty()) Text(book.note, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onOwnSets) { Text("Добавить свои вопросы") }
                if (book.categories.size > 1) {
                    Text("Категория прав", style = MaterialTheme.typography.titleMedium)
                    ChoiceChips(book.categories, category, LicenceCategory::id) { onCategory(it.id) }
                    Text(category.title)
                }
                if (category.note.isNotEmpty()) Text(category.note, style = MaterialTheme.typography.bodyMedium)
                if (kit != null) {
                    val exam = attempts["${kit.id}/exam"]
                    if (kit.examTickets.isNotEmpty()) OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Как на экзамене", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                            Text("20 вопросов за 20 минут. Верные ответы видны только в конце. За ошибку дают 5 дополнительных вопросов и 5 минут. Две ошибки в одном блоке из 5 вопросов или три в билете — экзамен окончен.")
                            progress.exams.lastOrNull()?.let { last ->
                                Text("Последний раз ${dateText(last.at)}: ${if (last.passed) "сдан" else "не сдан"}. Сдано ${progress.exams.count { it.passed }} из ${progress.exams.size}.",
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                            Button(onClick = onExam, modifier = Modifier.fillMaxWidth()) {
                                Text(when {
                                    exam == null -> "Начать экзамен"
                                    exam.finished -> "Итог и новая попытка"
                                    else -> "Продолжить экзамен"
                                })
                            }
                        }
                    }
                    Text("Билеты", Modifier.padding(top = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text("Закрыто ${progress.tickets.values.count { it.closed }} из ${kit.tickets.size}. Билет закрыт, если пройден без ошибок.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (kit != null) items(kit.tickets.keys.toList(), key = { it }) { number ->
            val state = status(attempts["${kit.id}/ticket/$number"], progress.tickets[number])
            OutlinedCard(onClick = { onTicket(number) }, modifier = Modifier.heightIn(min = 72.dp).testTag("ticket-$number")
                .semantics { contentDescription = "Билет $number, $state" }) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    Text("$number", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(state, style = MaterialTheme.typography.labelLarge, color = when {
                        progress.tickets[number]?.closed == true -> MaterialTheme.colorScheme.primary
                        progress.tickets[number] != null -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurface
                    })
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text(listOf("Вопросы: ${book.source}", book.edition, if (book.retrievedOn.isEmpty()) "" else "Набор сохранён ${dayText(book.retrievedOn)}")
                    .filter(String::isNotEmpty).joinToString(". ", postfix = "."), style = MaterialTheme.typography.bodySmall)
                if (book.url.isNotEmpty()) LinkButton("Источник вопросов", book.url)
            }
        }
    }
}

private enum class MistakeGroup(val label: String) { REPEAT("Повторить"), LATER("Отложены"), LEARNT("Изучены") }

private val Mistake.group: MistakeGroup get() = when {
    learnt -> MistakeGroup.LEARNT
    later -> MistakeGroup.LATER
    else -> MistakeGroup.REPEAT
}

@Composable
private fun Mistakes(
    kit: QuestionKit, progress: KitProgress, attempts: Map<String, Attempt>, about: (Question) -> (() -> Unit)?,
    onBuild: (List<String>) -> Unit, onOpen: (Int) -> Unit, onRemove: (Int) -> Unit, onLater: (String, Boolean) -> Unit,
) {
    var group by rememberSaveable { mutableStateOf(MistakeGroup.REPEAT) }
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    var removing by remember { mutableStateOf<PersonalTicket?>(null) }
    val groups = progress.mistakes.values.groupBy(Mistake::group)
    val shown = if (group == MistakeGroup.REPEAT) progress.toRepeat() else groups[group].orEmpty().sortedByDescending(Mistake::lastWrongAt)
    val picked = chosen.filter(progress.mistakes::containsKey)
    LazyColumn(Modifier.fillMaxSize().testTag("mistakes"), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (progress.mistakes.isEmpty() && progress.personal.isEmpty()) {
            item { Text("Здесь появятся вопросы, в которых вы ошиблись. Пройдите любой билет или экзамен.") }
            return@LazyColumn
        }
        if (progress.personal.isNotEmpty()) item { Text("Личные билеты", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
        items(progress.personal.reversed(), key = { "personal-${it.number}" }) { ticket ->
            val state = status(attempts["${kit.id}/personal/${ticket.number}"], ticket.result)
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Личный билет ${ticket.number}", style = MaterialTheme.typography.titleMedium)
                    Text("${counted(ticket.questions.size, "вопрос", "вопроса", "вопросов")} • ${dateText(ticket.createdAt)} • $state")
                    Row {
                        Button(onClick = { onOpen(ticket.number) }) { Text(if (state == "не начат") "Начать" else "Открыть") }
                        TextButton(onClick = { removing = ticket }) { Text("Удалить") }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("История ошибок", Modifier.padding(top = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                ChoiceChips(MistakeGroup.entries, group, { "${it.label}: ${groups[it].orEmpty().size}" }) { group = it }
                Text(when (group) {
                    MistakeGroup.REPEAT -> "После двух верных ответов подряд вопрос перейдёт в «Изучены»."
                    MistakeGroup.LATER -> "Эти вопросы не попадают в личный билет, пока вы их не вернёте."
                    MistakeGroup.LEARNT -> "Новая ошибка вернёт вопрос в «Повторить»."
                }, style = MaterialTheme.typography.bodyMedium)
                val source = picked.ifEmpty { progress.toRepeat().map(Mistake::question) }
                Button(enabled = source.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
                    onBuild(source)
                    chosen = emptyList()
                }) {
                    Text(if (picked.isEmpty()) "Собрать личный билет" else "Собрать билет из выбранных: ${picked.size}")
                }
                Text("В билете до 20 вопросов: сначала те, где вы ошибались чаще. Можно отметить нужные самому.", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (shown.isEmpty()) item { Text("Здесь пока пусто.") }
        items(shown, key = { "mistake-${it.question}" }) { mistake ->
            val question = kit.question(mistake.question) ?: return@items
            var open by rememberSaveable(mistake.question) { mutableStateOf(false) }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.Top) {
                    Checkbox(mistake.question in picked, { on -> chosen = if (on) picked + mistake.question else picked - mistake.question },
                        Modifier.semantics { contentDescription = "В личный билет: ${question.text}" })
                    Column(Modifier.weight(1f).padding(top = 12.dp, end = 12.dp, bottom = 4.dp)) {
                        Text("Билет ${question.ticket}, вопрос ${question.number} • ${mistakes(mistake.wrong)} • ${dateText(mistake.lastWrongAt)}",
                            style = MaterialTheme.typography.labelLarge)
                        if (!open) Text(question.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (open) ReviewedQuestion(question, mistake.chosen, about(question))
                    Row {
                        TextButton(onClick = { open = !open }, modifier = Modifier.semantics { stateDescription = if (open) "Развёрнуто" else "Свёрнуто" }) {
                            Text(if (open) "Свернуть" else "Разобрать")
                        }
                        if (!mistake.learnt) TextButton(onClick = { onLater(mistake.question, !mistake.later) }) {
                            Text(if (mistake.later) "Вернуть в повторение" else "Вернуться позже")
                        }
                    }
                }
            }
        }
    }
    removing?.let { ticket ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Удалить личный билет ${ticket.number}?") },
            text = { Text("История ошибок останется.") },
            confirmButton = { TextButton(onClick = { removing = null; onRemove(ticket.number) }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Отмена") } })
    }
}
