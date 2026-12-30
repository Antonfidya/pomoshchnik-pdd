package ru.p10.pdd.feature.casefile

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.p10.pdd.core.CarPhase
import ru.p10.pdd.core.DiagramBasis
import ru.p10.pdd.core.DiagramRules
import ru.p10.pdd.core.DiagramState
import ru.p10.pdd.core.MarkKind
import ru.p10.pdd.core.RoadTemplate
import ru.p10.pdd.ui.DIAGRAM_INSET
import ru.p10.pdd.ui.DiagramPicture
import ru.p10.pdd.ui.diagramPoint
import ru.p10.pdd.ui.situations

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiagramEditor(
    diagram: DiagramState,
    latestDiagram: () -> DiagramState,
    change: (DiagramState) -> Unit,
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf(emptyList<DiagramState>()) }
    var redo by remember { mutableStateOf(emptyList<DiagramState>()) }
    val selected = diagram.cars.firstOrNull { it.id == selectedId }
    val selectedMark = diagram.marks.firstOrNull { it.id == selectedId }
    var tappedEmpty by remember { mutableStateOf(false) }

    fun edit(next: DiagramState) {
        val current = latestDiagram()
        if (next != current) {
            undo = (undo + current).takeLast(40)
            redo = emptyList()
            change(next)
        }
    }

    var templatesOpen by remember { mutableStateOf(false) }
    var examplesOpen by remember { mutableStateOf(false) }
    Text("Условная схема без масштаба. Стрелка показывает, куда ехала машина. Передвигайте объекты пальцем.")
    Box {
        OutlinedButton(onClick = { templatesOpen = true }) { Text("Шаблон: " + diagram.template.title) }
        DropdownMenu(expanded = templatesOpen, onDismissRequest = { templatesOpen = false }) {
            RoadTemplate.entries.forEach { template ->
                DropdownMenuItem(text = { Text(template.title) }, onClick = {
                    templatesOpen = false
                    edit(latestDiagram().copy(template = template))
                })
            }
        }
    }
    Box {
        OutlinedButton(onClick = { examplesOpen = true }) { Text("Готовые примеры") }
        DropdownMenu(expanded = examplesOpen, onDismissRequest = { examplesOpen = false }) {
            situations.forEach { example ->
                DropdownMenuItem(text = { Text(example.title) }, onClick = {
                    examplesOpen = false
                    selectedId = null
                    edit(example.diagram)
                })
            }
        }
    }
    DiagramCanvas(diagram, selectedId, select = { selectedId = it; tappedEmpty = false },
        commit = { id, x, y -> edit(DiagramRules.move(latestDiagram(), id, x, y)) }) { x, y ->
        val current = latestDiagram()
        val target = current.cars.firstOrNull { it.id == selectedId }?.id ?: current.marks.firstOrNull { it.id == selectedId }?.id
        tappedEmpty = target == null
        if (target != null) edit(DiagramRules.move(current, target, x, y))
    }
    // The line stays in the tree so that TalkBack reads the hint when its text appears.
    Text(
        when {
            !tappedEmpty || selected != null || selectedMark != null -> ""
            diagram.cars.isEmpty() -> "Сначала нажмите «Добавить машину»."
            else -> "Сначала выберите машину под схемой."
        },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            val current = latestDiagram()
            val next = DiagramRules.add(current)
            val added = next.cars.last()
            val usedLabels = current.cars.map { it.label }.toSet()
            val label = (1..current.cars.size + 1).asSequence()
                .map { number -> ('A'..'Z').elementAtOrNull(number - 1)?.toString() ?: "A" + number }
                .first { it !in usedLabels }
            selectedId = added.id
            edit(next.copy(cars = current.cars + added.copy(label = label)))
        }) { Text("Добавить машину") }
        OutlinedButton(enabled = undo.isNotEmpty(), onClick = {
            val previous = undo.lastOrNull()
            if (previous != null) {
                redo = redo + latestDiagram()
                undo = undo.dropLast(1)
                change(previous)
            }
        }) { Text("Отменить") }
        OutlinedButton(enabled = redo.isNotEmpty(), onClick = {
            val next = redo.lastOrNull()
            if (next != null) {
                undo = undo + latestDiagram()
                redo = redo.dropLast(1)
                change(next)
            }
        }) { Text("Повторить") }
    }
    if (diagram.cars.isNotEmpty()) {
        Text("Выберите машину в легенде, затем укажите точку на схеме или используйте кнопки.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            diagram.cars.forEach { car ->
                FilterChip(
                    selected = car.id == selectedId,
                    onClick = { selectedId = car.id },
                    label = { Text(car.label + car.phase.suffix + " • " + car.basis.title) },
                )
            }
        }
    }
    if (selected != null) {
        fun nudge(dx: Float, dy: Float) {
            val current = latestDiagram()
            val car = current.cars.firstOrNull { it.id == selected.id } ?: return
            edit(DiagramRules.move(current, car.id, car.x + dx, car.y + dy))
        }
        Text("Машина " + selected.label + selected.phase.suffix + " • направление " + selected.angle + "°")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { nudge(-.05f, 0f) }) { Text("Влево") }
            OutlinedButton(onClick = { nudge(.05f, 0f) }) { Text("Вправо") }
            OutlinedButton(onClick = { nudge(0f, -.05f) }) { Text("Вверх") }
            OutlinedButton(onClick = { nudge(0f, .05f) }) { Text("Вниз") }
            OutlinedButton(onClick = { edit(DiagramRules.rotate(latestDiagram(), selected.id)) }) { Text("Повернуть на 90°") }
            OutlinedButton(onClick = { edit(DiagramRules.rotate(latestDiagram(), selected.id, 15)) }) { Text("Повернуть на 15°") }
            OutlinedButton(onClick = { edit(DiagramRules.remove(latestDiagram(), selected.id)) }) { Text("Убрать машину " + selected.label) }
        }
        if (selected.phase == CarPhase.IMPACT) {
            Text("В извещении нужны ещё направление до ДТП и положение после остановки.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((phase, label) in listOf(CarPhase.BEFORE to "Добавить положение до ДТП", CarPhase.FINAL to "Добавить положение после")) {
                    if (diagram.cars.none { it.label == selected.label && it.phase == phase }) {
                        OutlinedButton(onClick = { edit(DiagramRules.addPhase(latestDiagram(), selected.id, phase)) }) { Text(label) }
                    }
                }
            }
        }
        Text("Основание положения")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DiagramBasis.entries.forEach { basis ->
                FilterChip(
                    selected = selected.basis == basis,
                    onClick = {
                        val current = latestDiagram()
                        edit(current.copy(cars = current.cars.map {
                            if (it.id == selected.id) it.copy(basis = basis) else it
                        }))
                    },
                    label = { Text(basis.title) },
                )
            }
        }
    }
    Text("Знаки и следы", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MarkKind.entries.forEach { kind ->
            AssistChip(onClick = {
                val next = DiagramRules.addMark(latestDiagram(), kind)
                selectedId = next.marks.last().id
                edit(next)
            }, label = { Text("+ " + kind.title) })
        }
    }
    if (selectedMark != null) {
        Text("Выбрано: " + selectedMark.kind.title + ". Передвиньте пальцем или укажите место на схеме.")
        OutlinedButton(onClick = { edit(DiagramRules.remove(latestDiagram(), selectedMark.id)) }) { Text("Убрать: " + selectedMark.kind.title) }
    }
    Text("Названия улиц", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(diagram.mainStreet, { value -> change(latestDiagram().copy(mainStreet = value.take(60))) }, Modifier.fillMaxWidth(),
        label = { Text("Улица слева направо") }, singleLine = true)
    OutlinedTextField(diagram.crossStreet, { value -> change(latestDiagram().copy(crossStreet = value.take(60))) }, Modifier.fillMaxWidth(),
        label = { Text("Улица сверху вниз") }, singleLine = true)
    Text("Обозначения: A1 — до ДТП, A — в момент удара, A3 — после остановки.", style = MaterialTheme.typography.bodySmall)
}

private val CarPhase.suffix: String
    get() = when (this) {
        CarPhase.BEFORE -> " до ДТП"
        CarPhase.IMPACT -> ""
        CarPhase.FINAL -> " после ДТП"
    }

internal val MarkKind.title: String
    get() = when (this) {
        MarkKind.STOP -> "Знак «Стоп»"
        MarkKind.GIVE_WAY -> "Знак «Уступите дорогу»"
        MarkKind.MAIN_ROAD -> "Знак «Главная дорога»"
        MarkKind.TRAFFIC_LIGHT -> "Светофор"
        MarkKind.CROSSING -> "Пешеходный переход"
        MarkKind.SKID -> "Следы торможения"
        MarkKind.DEBRIS -> "Осколки"
    }

/** A finger drags a car or a mark; a tap elsewhere puts the chosen object there. */
@Composable
private fun DiagramCanvas(
    diagram: DiagramState, selectedId: String?, select: (String) -> Unit,
    commit: (String, Float, Float) -> Unit, tapEmpty: (Float, Float) -> Unit,
) {
    var dragged by remember { mutableStateOf<DiagramState?>(null) }
    val current by rememberUpdatedState(diagram)
    val onSelect by rememberUpdatedState(select)
    val onCommit by rememberUpdatedState(commit)
    val onTap by rememberUpdatedState(tapEmpty)
    DiagramPicture(dragged ?: diagram, "Схема ДТП, " + diagram.template.title, height = 300.dp, selectedId = selectedId,
        modifier = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val inset = DIAGRAM_INSET.toPx()
                if (size.width <= 2 * inset || size.height <= 2 * inset) return@awaitEachGesture
                val area = Size(size.width.toFloat(), size.height.toFloat())
                fun share(point: Offset) =
                    (point.x - inset) / (area.width - 2 * inset) to (point.y - inset) / (area.height - 2 * inset)
                val down = awaitFirstDown(requireUnconsumed = false)
                val state = current
                val objects = state.cars.map { it.id to diagramPoint(it.x, it.y, area, inset) } +
                    state.marks.map { it.id to diagramPoint(it.x, it.y, area, inset) }
                val target = objects.minByOrNull { (it.second - down.position).getDistance() }
                    ?.takeIf { (it.second - down.position).getDistance() <= 26.dp.toPx() }
                if (target == null) {
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    val (x, y) = share(up.position)
                    onTap(x, y)
                    return@awaitEachGesture
                }
                down.consume()
                onSelect(target.first)
                val grip = target.second - down.position
                var moved = false
                var last = target.second
                val finished = drag(down.id) { change ->
                    change.consume()
                    if (moved || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        moved = true
                        last = change.position + grip
                        val (x, y) = share(last)
                        dragged = DiagramRules.move(state, target.first, x, y)
                    }
                }
                dragged = null
                if (moved && finished) {
                    val (x, y) = share(last)
                    onCommit(target.first, x, y)
                }
            }
        })
}

internal val RoadTemplate.title: String
    get() = when (this) {
        RoadTemplate.BLANK -> "Пустая схема"
        RoadTemplate.STRAIGHT -> "Прямая дорога"
        RoadTemplate.INTERSECTION -> "Перекрёсток"
        RoadTemplate.ROUNDABOUT -> "Круговое движение"
        RoadTemplate.PARKING -> "Парковка"
        RoadTemplate.YARD -> "Двор"
        RoadTemplate.MULTILANE -> "Несколько полос"
    }

internal val DiagramBasis.title: String
    get() = when (this) {
        DiagramBasis.CONFIRMED -> "Подтверждено"
        DiagramBasis.HYPOTHESIS -> "Предположение"
        DiagramBasis.UNKNOWN -> "Неизвестно"
    }
