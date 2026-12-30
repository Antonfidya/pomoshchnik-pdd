package ru.p10.pdd.feature.casefile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.p10.pdd.core.AccidentDraft
import ru.p10.pdd.core.CarPhase
import ru.p10.pdd.ui.Expander
import ru.p10.pdd.ui.FillNotice
import ru.p10.pdd.ui.mistakes
import ru.p10.pdd.ui.noticeBoxes
import ru.p10.pdd.ui.noticeFields

private const val BOXES = "11"

private fun keys(number: String, perCar: Boolean) = if (perCar) listOf("$number.A", "$number.B") else listOf(number)

private fun boxes(notice: Map<String, String>, car: String): Set<Int> =
    notice["$BOXES.$car"].orEmpty().split(',').mapNotNull(String::toIntOrNull).toSet()

/** Empty fields of the draft, named the way they are numbered on the form. */
internal fun emptyNoticeFields(notice: Map<String, String>): List<String> = noticeFields.filter { it.input }
    .filter { field -> keys(field.number, field.perCar).any { notice[it].isNullOrBlank() } }.map { it.number }

@Composable
internal fun NoticeDraft(draft: AccidentDraft, change: ((AccidentDraft) -> AccidentDraft) -> Unit) {
    fun put(key: String, value: String) = change { it.copy(notice = if (value.isEmpty()) it.notice - key else it.notice + (key to value)) }
    Text("Это черновик. Перепишите его на бланк или перенесите в «Госуслуги Авто». Пункты идут как в извещении.")
    FillNotice(draft.notice) { fill -> change { it.copy(notice = fill(it.notice)) } }
    val empty = emptyNoticeFields(draft.notice)
    Text(if (empty.isEmpty()) "Все пункты заполнены. Проверьте их вместе со вторым водителем."
        else "Не заполнены пункты: " + empty.joinToString() + ".")
    Expander("Частые ошибки и чего не писать") { mistakes.forEach { Text("• $it") } }
    Text("Лицевая сторона • заполняют вместе", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    noticeFields.forEach { field ->
        if (field.number == "14") {
            Text("Оборотная сторона • каждый сам", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${field.number}. ${field.title}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(field.how)
                Text("Пример: ${field.example}", style = MaterialTheme.typography.bodySmall)
                when {
                    !field.input -> Unit
                    field.number == BOXES -> Expander("Отметить клетки") {
                        for (car in listOf("A", "B")) {
                            val chosen = boxes(draft.notice, car)
                            Text("Машина $car • отмечено: ${chosen.size}", style = MaterialTheme.typography.titleSmall)
                            noticeBoxes.forEachIndexed { index, label ->
                                val number = index + 1
                                Row(Modifier.fillMaxWidth().toggleable(number in chosen, role = Role.Checkbox) { on ->
                                    change {
                                        val now = boxes(it.notice, car).let { old -> if (on) old + number else old - number }
                                        val key = "$BOXES.$car"
                                        it.copy(notice = if (now.isEmpty()) it.notice - key else it.notice + (key to now.sorted().joinToString(",")))
                                    }
                                }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Checkbox(number in chosen, null)
                                    Text("$number. $label")
                                }
                            }
                        }
                    }
                    else -> keys(field.number, field.perCar).forEach { key ->
                        val label = if (field.perCar) "П. ${field.number} • машина ${key.last()}" else "П. ${field.number}"
                        OutlinedTextField(draft.notice[key].orEmpty(), { put(key, it.take(1500)) }, Modifier.fillMaxWidth(),
                            label = { Text(label) }, maxLines = 8)
                    }
                }
            }
        }
    }
    Text("Подписи ставят только на настоящем бланке или в приложении.", style = MaterialTheme.typography.bodySmall)
}

/**
 * The question about this crash for an AI service. Names, plates and policies are left out on purpose;
 * the driver reads and edits the text before sending.
 */
internal fun accidentQuestion(draft: AccidentDraft): String = buildString {
    append("Разбери ДТП предварительно. Кто из водителей и какие пункты ПДД мог нарушить? ")
    append("Чего не хватает для вывода, что ещё сфотографировать и записать в извещение?\n\n")
    val diagram = draft.diagram
    if (diagram.cars.isNotEmpty()) {
        append("Место: ${diagram.template.title.lowercase()}. Схема, если смотреть сверху:\n")
        diagram.cars.sortedWith(compareBy({ it.label }, { it.phase })).forEach { car ->
            val moment = when (car.phase) {
                CarPhase.BEFORE -> "до ДТП"
                CarPhase.IMPACT -> "в момент удара"
                CarPhase.FINAL -> "после остановки"
            }
            append("• машина ${car.label} $moment: ${place(car.x, car.y)}, направлена ${direction(car.angle)}\n")
        }
        if (diagram.marks.isNotEmpty()) {
            append("На схеме отмечено: " + diagram.marks.joinToString { "${it.kind.title} (${place(it.x, it.y)})" } + "\n")
        }
    }
    for (car in listOf("A", "B")) {
        val chosen = boxes(draft.notice, car).sorted()
        if (chosen.isNotEmpty()) append("Водитель $car: " + chosen.joinToString("; ") { noticeBoxes[it - 1].lowercase() } + "\n")
    }
    draft.notes.ifBlank { draft.notice["15"].orEmpty() }.takeIf(String::isNotBlank)?.let { append("Что произошло: ${it.trim()}\n") }
    for ((label, value) in listOf("Погода" to draft.weather, "Освещение" to draft.lighting, "Дорога" to draft.roadConditions)) {
        if (value.isNotBlank()) append("$label: ${value.trim()}\n")
    }
    if (diagram.cars.isEmpty() && draft.notes.isBlank() && draft.notice["15"].isNullOrBlank()) {
        append("Опишите здесь: кто куда ехал, какие были знаки и сигналы, куда пришёлся удар.")
    }
}.trim()

private fun place(x: Float, y: Float): String {
    val row = when { y < .4f -> "вверху"; y > .6f -> "внизу"; else -> "посередине" }
    val column = when { x < .4f -> "слева"; x > .6f -> "справа"; else -> "в центре" }
    return "$row $column"
}

private fun direction(angle: Int): String =
    listOf("вправо", "вправо и вниз", "вниз", "влево и вниз", "влево", "влево и вверх", "вверх", "вправо и вверх")[
        Math.floorMod(Math.round(angle / 45f), 8)]
