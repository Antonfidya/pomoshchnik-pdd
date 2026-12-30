package ru.p10.pdd.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import ru.p10.pdd.R
import ru.p10.pdd.core.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch

enum class Step { DANGER, HELP, INJURIES, OBSTRUCTION, BLOCKED, CLEAR, CHECK }

fun safetyStep(danger: Answer?, injuries: Answer? = null, obstruction: Answer? = null): Step {
    if (danger == null) return Step.DANGER
    if (danger == Answer.NO && injuries == null) return Step.INJURIES
    return when (SafetyRules.decide(SafetyInput(danger, injuries ?: Answer.UNKNOWN, obstruction ?: Answer.UNKNOWN))) {
        SafetyBranch.EMERGENCY -> Step.HELP
        SafetyBranch.INVESTIGATE -> if (obstruction == null) Step.OBSTRUCTION else Step.CHECK
        SafetyBranch.PROPERTY_OBSTRUCTION -> Step.BLOCKED
        SafetyBranch.PROPERTY_CLEAR -> Step.CLEAR
    }
}

@Composable
internal fun Safety(dial: () -> Boolean, cases: () -> Unit, resume: (() -> Unit)?, openPlan: (AccidentRoute) -> Unit) {
    var step by rememberSaveable { mutableStateOf(Step.DANGER) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val no = Answer.NO
    val question = when (step) {
        Step.DANGER -> "Есть угроза жизни или здоровью?"
        Step.INJURIES -> "Есть пострадавшие?"
        Step.OBSTRUCTION -> "Машины мешают движению?"
        Step.HELP -> "Перейдите в безопасное место. Сообщите оператору место ДТП и что произошло."
        Step.CHECK -> "Уточните, есть ли помеха, только если это безопасно."
        Step.BLOCKED -> "Вы указали помеху движению."
        Step.CLEAR -> "Вы указали, что помехи нет."
    }
    if (step == Step.DANGER) {
        Text("Остановите автомобиль. Пользуйтесь приложением, когда это безопасно.")
    }
    Button(onClick = { failed = !dial() }, modifier = Modifier.fillMaxWidth()) {
        Text("Открыть набор " + SafetyRules.emergencyNumber)
    }
    if (failed) Text("Набор недоступен. Позвоните по номеру 112 с другого телефона.")
    Text(question, style = MaterialTheme.typography.titleLarge)
    if (step in listOf(Step.DANGER, Step.INJURIES, Step.OBSTRUCTION)) {
        Answer.entries.forEach { answer ->
            val labels = when (step) {
                Step.DANGER -> listOf("Есть опасность", "Опасности нет")
                Step.INJURIES -> listOf("Да", "Нет, только имущество")
                else -> listOf("Да", "Нет")
            }
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                step = when (step) {
                    Step.DANGER -> safetyStep(answer)
                    Step.INJURIES -> safetyStep(no, answer)
                    else -> safetyStep(no, no, answer)
                }
            }) { Text(when(answer) {
                Answer.YES -> labels.first()
                Answer.NO -> labels.last()
                Answer.UNKNOWN -> "Не уверен(а)"
            }) }
        }
    }
    if (step == Step.HELP) {
        Button(onClick = { openPlan(AccidentRoute.INJURED) }, modifier = Modifier.fillMaxWidth()) { Text("Что делать дальше • по шагам") }
    }
    if (step == Step.BLOCKED) Text("Сначала снимите на фото положение машин, следы и повреждения. Потом освободите дорогу.")
    if (step == Step.BLOCKED || step == Step.CLEAR || step == Step.CHECK) CrashQuestions(openPlan)
    if (step == Step.DANGER && resume != null) {
        OutlinedButton(onClick = resume, modifier = Modifier.fillMaxWidth()) { Text("Продолжить начатый план") }
    }
    if (step != Step.DANGER) TextButton(onClick = { step = Step.DANGER }) { Text("Изменить ответы") }
    val point = when (step) {
        Step.HELP -> "2.6"
        Step.CLEAR, Step.BLOCKED -> "2.6.1"
        else -> "7.2"
    }
    Text("Памятка • ПДД РФ • снимок на " + LegalCatalog.provisions.first().checkedOn)
    for (id in listOf("2.5", point)) {
        val p = LegalCatalog.provisions.first { it.id == id }
        val condition = if (id == "2.6") "Если в результате ДТП погибли или ранены люди, действуйте по этому пункту. " else ""
        Text("П. $id. " + condition + p.summary)
    }
    Source(LegalCatalog.provisions.first().url)
    Button(onClick = cases) { Text("Мои ДТП") }
    Scene(Page.SOS)
    CrashLesson()
}

@Composable
private fun CrashLesson() {
    val progress = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var still by remember { mutableStateOf(false) }
    Text("Учебный пример • столкновение на перекрёстке")
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(2f).clipToBounds()) {
        Image(painterResource(R.drawable.crash_road), null, Modifier.fillMaxSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        val unit = maxWidth / 1200
        val time = progress.value * 3200
        val t = (time / 2200).coerceAtMost(1f)
        val distance = (1-t) * (1-.25f*t)
        val roll = ((time-2200)/1000).coerceAtLeast(0f)
        @Composable fun car(id: Int, x: Float, y: Float, length: Int, angle: Float) {
            Image(painterResource(id), null, Modifier.align(Alignment.Center)
                .offset(unit*(x-600), unit*(y-300)).width(unit*length).graphicsLayer { rotationZ = angle })
        }
        car(R.drawable.crash_car_amber,655+32*roll,284+380*distance-42*roll,270,-90-6*roll)
        car(R.drawable.crash_car_teal,485-436*distance+19*roll,348-10*roll,246,-4*roll)
    }
    Text("Бирюзовая машина касается задней двери оранжевой. Обе останавливаются.")
    OutlinedButton(enabled = !progress.isRunning, onClick = {
        scope.launch {
            still = (coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
            if (!still) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(3200))
            }
        }
    }) { Text("Показать движение") }
    if (still) Text("Анимация отключена в настройках телефона.")
}


