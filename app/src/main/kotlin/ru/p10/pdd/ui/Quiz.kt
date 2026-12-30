package ru.p10.pdd.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import ru.p10.pdd.core.Attempt
import ru.p10.pdd.core.AttemptMode
import ru.p10.pdd.core.ExamFailure
import ru.p10.pdd.core.ExamRules
import ru.p10.pdd.core.ExamStage
import ru.p10.pdd.core.Question
import ru.p10.pdd.core.QuestionKit

internal fun Attempt.title(): String = when (mode) {
    AttemptMode.TICKET -> "Билет $ticket"
    AttemptMode.EXAM -> "Экзамен"
    AttemptMode.PERSONAL -> "Личный билет $personal"
}

/** «1 ошибка», «3 ошибки», «5 ошибок». */
internal fun counted(count: Int, one: String, few: String, many: String): String {
    val word = when {
        count % 100 in 11..14 -> many
        count % 10 == 1 -> one
        count % 10 in 2..4 -> few
        else -> many
    }
    return "$count $word"
}

internal fun mistakes(count: Int) = if (count == 0) "без ошибок" else counted(count, "ошибка", "ошибки", "ошибок")

internal fun clock(millis: Long): String = (millis.coerceAtLeast(0) + 999).div(1000)
    .let { String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60) }

/** Questions one by one. In practice every answer is explained at once, the exam keeps silent until its end. */
@Composable
internal fun QuizScreen(attempt: Attempt, kit: QuestionKit, onChange: (Attempt) -> Unit, onAbout: ((Question) -> (() -> Unit)?), onClose: () -> Unit) {
    val exam = attempt.mode == AttemptMode.EXAM
    val questions = remember(attempt.questions) { attempt.questions.mapNotNull(kit::question) }
    var index by rememberSaveable(attempt.key, attempt.startedAt) {
        mutableIntStateOf(questions.indexOfFirst { attempt.open(it.id) }.coerceAtLeast(0))
    }
    LaunchedEffect(attempt.extra) {
        if (attempt.extra.isNotEmpty() && questions[index].id !in attempt.extra) index = questions.indexOfFirst { attempt.open(it.id) }.coerceAtLeast(0)
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    fun step(changed: Attempt) = onChange(if (exam) ExamRules.advance(changed, kit, System.currentTimeMillis()) { it.random() } else changed)
    if (exam) LaunchedEffect(attempt) {
        while (true) {
            now = System.currentTimeMillis()
            if (now >= ExamRules.deadline(attempt)) step(attempt)
            delay(500)
        }
    }
    BackHandler { onClose() }
    val question = questions[index.coerceIn(questions.indices)]
    val chosen = attempt.answers[question.id]
    fun next() {
        val order = (index + 1..questions.lastIndex) + (0..index)
        index = order.firstOrNull { attempt.open(questions[it].id) && it != index } ?: (index + 1).coerceAtMost(questions.lastIndex)
    }

    Column(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("Выйти") }
            Text(attempt.title(), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (exam) {
                val left = clock(ExamRules.deadline(attempt) - now)
                Text(left, Modifier.padding(end = 8.dp).semantics { contentDescription = "Осталось $left" },
                    style = MaterialTheme.typography.titleLarge)
            }
        }
        val strip = rememberLazyListState()
        LaunchedEffect(index) { strip.animateScrollToItem((index - 2).coerceAtLeast(0)) }
        LazyRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("question-strip"), strip, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(questions) { position, item ->
                val answer = attempt.answers[item.id]
                val (mark, state) = when {
                    answer == null -> "" to "нет ответа"
                    exam -> "•" to "ответ дан"
                    answer == item.answer -> "✓" to "верно"
                    else -> "✕" to "ошибка"
                }
                FilterChip(position == index, { index = position }, { Text("${position + 1}$mark") }, colors = choiceColors(),
                    modifier = Modifier.heightIn(min = 48.dp).semantics {
                        contentDescription = "Вопрос ${position + 1}"
                        stateDescription = state
                    })
            }
        }
        key(question.id) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Вопрос ${index + 1} из ${questions.size}" + if (question.id in attempt.extra) " • дополнительный" else "",
                    style = MaterialTheme.typography.labelLarge)
                if (exam && question.id == attempt.extra.firstOrNull()) {
                    Text("За каждую ошибку дают 5 вопросов из той же группы и 5 минут. В них ошибаться нельзя.")
                }
                QuestionPicture(question, Modifier.fillMaxWidth())
                Text(question.text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                var picked by rememberSaveable { mutableStateOf(chosen) }
                val open = chosen != null && !exam
                question.options.forEachIndexed { option, text ->
                    OptionCard(option, text, selected = (chosen ?: picked) == option,
                        verdict = if (open) option == question.answer else null, enabled = attempt.open(question.id)) {
                        if (exam) picked = option else step(attempt.answer(question.id, option))
                    }
                }
                if (exam && attempt.open(question.id)) {
                    Button(enabled = picked != null, modifier = Modifier.fillMaxWidth(), onClick = {
                        val option = picked ?: return@Button
                        step(attempt.answer(question.id, option))
                        next()
                    }) { Text("Ответить") }
                    OutlinedButton(onClick = ::next, modifier = Modifier.fillMaxWidth()) { Text("Пропустить пока") }
                }
                if (open) {
                    Text(if (chosen == question.answer) "Верно" else "Ошибка. Правильный ответ: ${question.answer + 1}",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium,
                        color = if (chosen == question.answer) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                }
                if (attempt.complete && !exam) {
                    Button(onClick = { onChange(attempt.copy(finishedAt = System.currentTimeMillis())) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Показать итог")
                    }
                } else if (chosen != null) Button(onClick = ::next, modifier = Modifier.fillMaxWidth()) { Text("Следующий вопрос") }
                if (open) Explanation(question, onAbout(question))
            }
        }
    }
}

/** An option of an answer. [verdict] is null until the answer may be shown. */
@Composable
internal fun OptionCard(index: Int, text: String, selected: Boolean, verdict: Boolean?, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val wrong = selected && verdict == false
    val note = when {
        verdict == true && selected -> "ваш ответ, верно"
        verdict == true -> "правильный ответ"
        wrong -> "ваш ответ, ошибка"
        else -> ""
    }
    val border = when {
        wrong -> BorderStroke(2.dp, colors.error)
        verdict == true || selected -> BorderStroke(2.dp, colors.primary)
        else -> BorderStroke(1.dp, colors.outlineVariant)
    }
    val fill = if (verdict == true || (selected && verdict == null)) colors.secondaryContainer else colors.surface
    OutlinedCard(onClick = onClick, enabled = enabled, border = border,
        colors = CardDefaults.outlinedCardColors(containerColor = fill, contentColor = colors.onSurface,
            disabledContainerColor = fill, disabledContentColor = colors.onSurface),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("option-$index").semantics {
            role = Role.RadioButton
            this.selected = selected
            if (note.isNotEmpty()) stateDescription = note
        }) {
        Column(Modifier.padding(12.dp)) {
            Text("${index + 1}. $text")
            if (note.isNotEmpty()) Text((if (verdict == true) "✓ " else "✕ ") + note, style = MaterialTheme.typography.labelLarge,
                color = if (wrong) colors.error else colors.primary)
        }
    }
}

/** Why the answer is right: the comment, the text of the points and the topic of the book. */
@Composable
internal fun Explanation(question: Question, onTopic: (() -> Unit)?) {
    if (question.comment.isNotEmpty()) {
        Text("Разбор", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(question.comment)
    }
    question.points.forEach { RulePoint(it) }
    onTopic?.let { OutlinedButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text("Подробнее в учебнике") } }
}

/** The question with the given answer beside the right one. */
@Composable
internal fun ReviewedQuestion(question: Question, chosen: Int?, onTopic: (() -> Unit)?) {
    QuestionPicture(question, Modifier.fillMaxWidth())
    Text(question.text, style = MaterialTheme.typography.titleMedium)
    if (chosen == null) Text("Ответа не было", color = MaterialTheme.colorScheme.error)
    question.options.forEachIndexed { option, text ->
        OptionCard(option, text, selected = option == chosen, verdict = option == question.answer, enabled = false) {}
    }
    Explanation(question, onTopic)
}

internal fun examVerdict(attempt: Attempt, kit: QuestionKit): Pair<String, String> {
    val state = ExamRules.state(attempt, kit)
    if (state.stage == ExamStage.PASSED) return "Экзамен сдан" to
        if (state.errors == 0) "Ни одной ошибки." else "Дополнительные вопросы закрыли ${mistakes(state.errors)}."
    return "Экзамен не сдан" to when (state.failure) {
        ExamFailure.TOO_MANY -> "Допущено больше двух ошибок."
        ExamFailure.SAME_BLOCK -> "Две ошибки в одном блоке из пяти вопросов."
        ExamFailure.EXTRA -> "Ошибка в дополнительном вопросе."
        ExamFailure.TIME, null -> "Время вышло."
    }
}

/** The result with an explanation of every mistake. */
@Composable
internal fun ResultScreen(
    attempt: Attempt, kit: QuestionKit, onAbout: (Question) -> (() -> Unit)?, onRetake: () -> Unit, onPersonal: (List<String>) -> Unit, onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val exam = attempt.mode == AttemptMode.EXAM
    val wrong = remember(attempt) { if (exam) attempt.mistaken(kit) else attempt.wrong(kit) }
    val right = attempt.answers.size - attempt.mistaken(kit).size
    var everything by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.widthIn(max = 620.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onClose) { Text("Назад") }
        val (title, reason) = if (exam) examVerdict(attempt, kit) else
            (if (wrong.isEmpty()) "${attempt.title()} закрыт" else "${attempt.title()}: ${mistakes(wrong.size)}") to
                if (wrong.isEmpty()) "Все ответы верные." else "Разберите ошибки ниже и пересдайте билет, чтобы закрыть его."
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(reason)
        Text("Верно $right из ${attempt.questions.size}", style = MaterialTheme.typography.titleMedium)
        Button(onClick = onRetake, modifier = Modifier.fillMaxWidth()) {
            Text(if (exam) "Сдать ещё раз" else "Пересдать")
        }
        val missed = wrong.filter { it.id in attempt.answers }
        if (missed.isNotEmpty() && attempt.mode != AttemptMode.PERSONAL) {
            OutlinedButton(onClick = { onPersonal(missed.map(Question::id)) }, modifier = Modifier.fillMaxWidth()) { Text("Личный билет из этих ошибок") }
        }
        if (wrong.isNotEmpty()) Text("Разбор ошибок", Modifier.padding(top = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        val shown = if (everything) attempt.questions.mapNotNull(kit::question) else wrong
        shown.forEach { question ->
            key(question.id) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Вопрос ${attempt.questions.indexOf(question.id) + 1}", style = MaterialTheme.typography.labelLarge)
                        ReviewedQuestion(question, attempt.answers[question.id], onAbout(question))
                    }
                }
            }
        }
        TextButton(onClick = { everything = !everything }) { Text(if (everything) "Только ошибки" else "Показать все вопросы") }
    }
}
