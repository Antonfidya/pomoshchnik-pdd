package ru.p10.pdd.ui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import ru.p10.pdd.R
import ru.p10.pdd.core.AccidentRoute
import ru.p10.pdd.core.Answer
import ru.p10.pdd.core.CarsInCrash
import ru.p10.pdd.core.CrashAnswers
import ru.p10.pdd.core.CrashQuestion
import ru.p10.pdd.core.CrashRules
import ru.p10.pdd.core.SecondDriver
import java.text.DateFormat
import java.util.Date

/** The plan in progress. It outlives the process: people leave the app to take photos. */
internal class PlanStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("accident_plan", Context.MODE_PRIVATE)

    val route: AccidentRoute? get() = AccidentRoute.entries.find { it.name == prefs.getString("route", null) }
    val startedAt: Long get() = prefs.getLong("started", 0)
    var caseId: String?
        get() = prefs.getString("case", null)
        set(value) = prefs.edit { putString("case", value) }
    var done: Set<String>
        get() = prefs.getStringSet("done", null).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet("done", value) }

    /** Changed answers belong to the same crash, so the time and the case stay. */
    fun change(route: AccidentRoute) = prefs.edit {
        putString("route", route.name)
        remove("done")
    }

    fun start(route: AccidentRoute) = prefs.edit {
        clear()
        putString("route", route.name)
        putLong("started", System.currentTimeMillis())
    }

}

/** One question at a time; the last answer gives the route. */
@Composable
internal fun CrashQuestions(onRoute: (AccidentRoute) -> Unit) {
    var saved by rememberSaveable { mutableStateOf(listOf<String>()) }
    val answers = saved.fold(CrashAnswers(), ::answered)
    val question = CrashRules.next(answers) ?: return
    val (title, hint) = when (question) {
        CrashQuestion.CARS -> "Сколько машин столкнулось?" to "Машина с прицепом считается одной."
        CrashQuestion.PRESENT -> "Второй водитель на месте?" to ""
        CrashQuestion.PROPERTY -> "Повреждено что-то кроме этих двух машин?" to "Например, забор, столб, светофор или чужие вещи."
        CrashQuestion.POLICIES -> "У обоих водителей действует ОСАГО?" to
            "Попросите номер полиса. Проверить его можно в «Госуслуги Авто» или на сайте НСИС."
        CrashQuestion.DRIVER -> "Что говорит второй водитель?" to "Согласие нужно с тем, что произошло и что повреждено."
    }
    Text("Подберём порядок оформления • вопрос ${question.ordinal + 1} из 5", style = MaterialTheme.typography.labelLarge)
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    if (hint.isNotEmpty()) Text(hint)
    options(question).forEach { (code, label) ->
        OutlinedButton(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
            val next = saved + code
            val route = CrashRules.route(next.fold(CrashAnswers(), ::answered))
            if (route == null) saved = next else onRoute(route)
        }) { Text(label) }
    }
    if (saved.isNotEmpty()) TextButton(onClick = { saved = saved.dropLast(1) }) { Text("Вернуться к прошлому вопросу") }
}

private fun options(question: CrashQuestion): List<Pair<String, String>> = when (question) {
    CrashQuestion.CARS -> listOf("TWO" to "Две машины", "MORE" to "Три или больше", "ONE" to "Одна машина и препятствие")
    CrashQuestion.PRESENT -> listOf("HERE" to "Да, на месте", "GONE" to "Нет, уехал")
    CrashQuestion.PROPERTY -> listOf("P_NO" to "Нет, только машины", "P_YES" to "Да", "P_UNKNOWN" to "Не уверен(а)")
    CrashQuestion.POLICIES -> listOf("O_YES" to "Да, у обоих", "O_NO" to "Нет", "O_UNKNOWN" to "Не могу проверить")
    CrashQuestion.DRIVER -> listOf("AGREES" to "Согласен, спора нет", "DISPUTES" to "Спорит, но готов подписать",
        "REFUSES" to "Отказывается подписывать")
}

private fun answered(answers: CrashAnswers, code: String): CrashAnswers = when (code) {
    "TWO", "MORE", "ONE" -> answers.copy(cars = CarsInCrash.valueOf(code))
    "HERE" -> answers.copy(driverPresent = true)
    "GONE" -> answers.copy(driverPresent = false)
    "AGREES", "DISPUTES", "REFUSES" -> answers.copy(driver = SecondDriver.valueOf(code))
    else -> {
        val value = Answer.valueOf(code.substringAfter('_'))
        if (code.startsWith("P_")) answers.copy(otherProperty = value) else answers.copy(policies = value)
    }
}

internal class PlanActions(
    val diagram: () -> Unit,
    val notice: () -> Unit,
    val casePhotos: () -> Unit,
    val askAi: () -> Unit,
    val takeExample: (Situation) -> Unit,
    val askAbout: (Situation) -> Unit,
    val dial: () -> Boolean,
    val restart: () -> Unit,
)

@Composable
internal fun PlanScreen(store: PlanStore, route: AccidentRoute, actions: PlanActions) {
    val plan = remember(route) { accidentPlan(route) }
    var done by remember(route) { mutableStateOf(store.done) }
    var opened by rememberSaveable(route) { mutableStateOf(plan.steps.firstOrNull { it.id !in done }?.id.orEmpty()) }
    var dialFailed by rememberSaveable { mutableStateOf(false) }
    val finished = plan.steps.count { it.id in done }

    Text(plan.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Text(plan.calm)
    Text(plan.why, style = MaterialTheme.typography.bodyMedium)
    val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    if (route == AccidentRoute.EUROPROTOCOL || route == AccidentRoute.DISPUTE) {
        Text("План открыт ${time.format(Date(store.startedAt))}. Фото через приложение отправляют не позже 60 минут после ДТП.",
            fontWeight = FontWeight.Bold)
    }
    Button(onClick = { dialFailed = !actions.dial() }, modifier = Modifier.fillMaxWidth()) { Text("Открыть набор 112") }
    if (dialFailed) Text("Набор недоступен. Позвоните по номеру 112 с другого телефона.")
    Text("Сделано $finished из ${plan.steps.size}", style = MaterialTheme.typography.labelLarge)
    LinearProgressIndicator({ finished / plan.steps.size.toFloat() }, Modifier.fillMaxWidth().clearAndSetSemantics {})

    plan.steps.forEachIndexed { index, step ->
        val open = opened == step.id
        val checked = step.id in done
        OutlinedCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked, {
                    done = if (it) done + step.id else done - step.id
                    store.done = done
                    if (it && open) opened = plan.steps.drop(index + 1).firstOrNull { next -> next.id !in done }?.id.orEmpty()
                }, Modifier.semantics { contentDescription = "Сделано: ${step.title}" })
                TextButton(onClick = { opened = if (open) "" else step.id },
                    modifier = Modifier.weight(1f).semantics { stateDescription = if (open) "Развёрнуто" else "Свёрнуто" }) {
                    Text("${index + 1}. ${step.title}", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
                }
            }
            if (open) StepDetails(step, actions)
        }
    }
    Text("Это справка, а не юридическая консультация. Тексты сверены 30.12.2026.", style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = actions.restart) { Text("Изменить ответы") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepDetails(step: PlanStep, actions: PlanActions) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Bullets("По закону", step.law)
        Bullets("Советуем", step.advice)
        step.tools.forEach { tool ->
            when (tool) {
                StepTool.PHOTOS -> PhotoGuide()
                StepTool.SITUATIONS -> Expander("Примеры ДТП со схемами") { Situations(actions.takeExample, actions.askAbout) }
                StepTool.MISTAKES -> Expander("Частые ошибки и чего не писать") { mistakes.forEach { Text("• $it") } }
                else -> Unit
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            step.tools.forEach { tool ->
                when (tool) {
                    StepTool.DIAGRAM -> Button(onClick = actions.diagram) { Text("Нарисовать схему") }
                    StepTool.NOTICE -> Button(onClick = actions.notice) { Text("Черновик извещения") }
                    StepTool.ASK_AI -> Button(onClick = actions.askAi) { Text("Спросить ИИ о моём ДТП") }
                    StepTool.CASE_PHOTOS -> OutlinedButton(onClick = actions.casePhotos) { Text("Добавить фото в дело") }
                    else -> Unit
                }
            }
        }
        if (StepTool.GOSUSLUGI in step.tools) LinkButton("Открыть «Госуслуги Авто»", GOSUSLUGI_AUTO, external = true)
        if (step.basis.isNotEmpty()) Text("Основание: ${step.basis}.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Bullets(title: String, lines: List<String>) {
    if (lines.isEmpty()) return
    Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    lines.forEach { Text("• $it") }
}

@Composable
internal fun Expander(title: String, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    OutlinedButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .semantics { stateDescription = if (open) "Развёрнуто" else "Свёрнуто" }) { Text(title) }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** Where to stand: numbered points around two cars on the picture of a road. */
@Composable
internal fun PhotoGuide() {
    Text("Откуда снимать", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.6f).testTag("photo-plan")
        .semantics(mergeDescendants = true) { contentDescription = "Две машины на дороге и восемь точек съёмки вокруг них" }) {
        val width = maxWidth
        val height = maxHeight
        Image(painterResource(R.drawable.crash_road), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        @Composable fun crashed(id: Int, x: Float, y: Float, angle: Float) = Image(painterResource(id), null,
            Modifier.align(Alignment.Center).offset(width * (x - .5f), height * (y - .5f)).width(width * .22f)
                .graphicsLayer { rotationZ = angle })
        crashed(R.drawable.crash_car_amber, .56f, .46f, -92f)
        crashed(R.drawable.crash_car_teal, .41f, .56f, -4f)
        listOf(.93f to .52f, .07f to .56f, .42f to .1f, .5f to .93f, .5f to .7f, .72f to .4f, .27f to .74f, .2f to .4f)
            .forEachIndexed { index, (x, y) ->
                Box(Modifier.align(Alignment.Center).offset(width * (x - .5f), height * (y - .5f)).size(28.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape).clearAndSetSemantics {},
                    contentAlignment = Alignment.Center) {
                    Text("${index + 1}", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                }
            }
    }
    shots.forEachIndexed { index, shot ->
        Text("${index + 1}. ${shot.title}", fontWeight = FontWeight.Bold)
        Text(shot.how)
    }
    photoTips.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Situations(onTake: (Situation) -> Unit, onAsk: (Situation) -> Unit) {
    Text("B — водитель, который вероятнее нарушил. Это подсказка: вывод зависит от знаков, сигналов и доказательств.")
    situations.forEach { item ->
        var open by rememberSaveable(item.title) { mutableStateOf(false) }
        OutlinedCard(Modifier.fillMaxWidth()) {
            TextButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { stateDescription = if (open) "Развёрнуто" else "Свёрнуто" }) {
                Text(item.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
            }
            if (open) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DiagramPicture(item.diagram, "Пример схемы. ${item.title}")
                Text(item.likely, fontWeight = FontWeight.Bold)
                Text(item.changes)
                item.rules.forEach { RulePoint(it) }
                Text("Клетки в п. 11 извещения", fontWeight = FontWeight.Bold)
                Text("A: " + item.boxesA.joinToString { "$it — ${noticeBoxes[it - 1].lowercase()}" })
                Text("B: " + item.boxesB.joinToString { "$it — ${noticeBoxes[it - 1].lowercase()}" })
                Text("Как описать в п. 15", fontWeight = FontWeight.Bold)
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Водитель A: «${item.textA}»")
                        Text("Водитель B: «${item.textB}»")
                    }
                }
                Text("Замените улицы и детали своими. Пишите только то, что было.", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onTake(item) }) { Text("Взять эту схему") }
                    OutlinedButton(onClick = { onAsk(item) }) { Text("Спросить ИИ") }
                }
            }
        }
    }
}
