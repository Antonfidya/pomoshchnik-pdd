package ru.p10.pdd.feature.casefile

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.p10.pdd.core.AccidentDraft
import ru.p10.pdd.core.FactSourceKind
import ru.p10.pdd.core.Fact
import ru.p10.pdd.core.Participant
import ru.p10.pdd.data.CaseRepository
import ru.p10.pdd.data.DraftWriteStatus
import java.time.*
import java.util.UUID
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/** Sections that other screens open directly. */
enum class CaseSection { DIAGRAM, NOTICE, EVIDENCE }

class CaseRequest(val id: String?, val section: CaseSection? = null)

/** [backToPlan] is present while the case is opened from the plan of actions. */
class CaseLinks(val openAccident: () -> Unit, val askAi: (String) -> Unit, val backToPlan: (() -> Unit)?)

@Composable
fun CaseWorkspace(repository: CaseRepository, request: CaseRequest, links: CaseLinks) {
    var selected by rememberSaveable(request.id) { mutableStateOf(request.id) }
    val id = selected
    key(id) {
        if (id == null) CaseList(repository) { selected = it }
        else OpenCase(repository, id, request.section.takeIf { id == request.id }, links) { selected = null }
    }
}

@Composable
private fun CasePage(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun CaseList(repository: CaseRepository, open: (String) -> Unit) {
    var cases by remember { mutableStateOf<List<AccidentDraft>?>(null) }
    var loadError by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(repository, retry) {
        loadError = false
        repository.observeCases().catch { loadError = true }.collect { cases = it }
    }
    CasePage {
        Text("Мои ДТП", style = MaterialTheme.typography.headlineMedium)
        Button(enabled = !creating, onClick = {
            if (!creating) {
                creating = true
                createError = false
                scope.launch {
                    try {
                        open(repository.create().id)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        createError = true
                    } finally {
                        creating = false
                    }
                }
            }
        }) { Text(if (creating) "Создаём дело…" else "Создать дело") }
        if (createError) ErrorText("Дело не создано. Проверьте свободное место и повторите.")
        if (loadError) {
            ErrorText("Не удалось прочитать список дел.")
            OutlinedButton(onClick = { retry++ }) { Text("Повторить загрузку") }
        } else if (cases == null) {
            CircularProgressIndicator()
        } else if (cases?.isEmpty() == true) {
            Text("Пока нет дел. Создайте первый черновик.")
        }
        cases.orEmpty().forEach { draft ->
            Card(onClick = { open(draft.id) }, enabled = !creating, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(draft.location.ifBlank { "Черновик ДТП" }, style = MaterialTheme.typography.titleMedium)
                    Text("Обновлён " + formatTime(draft.updatedAtMillis, draft.zoneId))
                    Text("Продолжить дело")
                }
            }
        }
    }
}

@Composable
private fun OpenCase(repository: CaseRepository, id: String, start: CaseSection?, links: CaseLinks, close: () -> Unit) {
    var draft by remember { mutableStateOf<AccidentDraft?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(repository, id, retry) {
        failed = false
        repository.observeCase(id).catch { failed = true }.collect {
            draft = it
            loaded = true
        }
    }
    val initial = remember(draft) {
        draft?.let { stored ->
            // Legacy rows acquire a deterministic identity before the first edit.
            stored.copy(
                facts = stored.facts.mapIndexed { index, fact ->
                    if (fact.id.isEmpty()) fact.copy(id = "legacy-fact-$index") else fact
                },
                participants = stored.participants.mapIndexed { index, participant ->
                    if (participant.id.isEmpty()) participant.copy(id = "legacy-participant-$index") else participant
                },
            )
        }
    }
    if (initial == null) {
        BackHandler(onBack = close)
        CasePage {
            OutlinedButton(onClick = close) { Text("Мои ДТП") }
            when {
                failed -> {
                    ErrorText("Не удалось открыть дело.")
                    OutlinedButton(onClick = { retry++ }) { Text("Повторить") }
                }
                loaded -> Text("Дело не найдено.")
                else -> CircularProgressIndicator()
            }
        }
    } else {
        CaseEditor(repository, initial, start, links, close)
    }
}

private enum class Section(val title: String, val image: String, val description: String) {
    SAFETY("Безопасность", "safety", "Остановленные автомобили и видимый просвет у обочины"),
    CONTEXT("Обстоятельства", "context", "Изгиб дороги, деревья и дорожное окружение"),
    PARTICIPANTS("Участники", "participants", "Три автомобиля разного цвета и формы"),
    EVIDENCE("Доказательства", "evidence", "Камера и условные снимки дорожной обстановки"),
    DIAGRAM("Схема", "diagram", "Объёмный перекрёсток и условная сетка"),
    NOTICE("Извещение о ДТП", "documents", "Открытый блокнот и карандаш у дорожной разметки"),
    INSURANCE("Страхование", "insurance", "Автомобиль и две условные страховые карточки"),
    DOCUMENTS("Документы", "documents", "Открытый блокнот и карандаш у дорожной разметки"),
    SUMMARY("Сводка и журнал", "summary", "Складная карта рядом с дорогой"),
}

private typealias DraftChange = ((AccidentDraft) -> AccidentDraft) -> Unit

@Composable
private fun CaseEditor(repository: CaseRepository, initial: AccidentDraft, start: CaseSection?, links: CaseLinks, close: () -> Unit) {
    var section by rememberSaveable { mutableStateOf(start?.let { Section.valueOf(it.name) }) }
    val edit by remember(repository, initial.id) { repository.observeEdit(initial.id) }.collectAsState(repository.currentEdit(initial.id))
    val draft = edit?.draft ?: initial
    var closing by remember { mutableStateOf(false) }
    var confirmExport by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val change: DraftChange = { transform -> if (!closing) repository.submitEdit(initial, transform) }

    val navigateBack: () -> Unit = {
        if (section != null) {
            section = null
        } else if (!closing) {
            close()
        }
    }
    BackHandler { links.backToPlan?.invoke() ?: navigateBack() }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить дело?") },
            text = { Text("Черновик, фото и журнал будут удалены с этого устройства.") },
            confirmButton = {
                TextButton(onClick = {
                    if (!closing) {
                        closing = true
                        confirmDelete = false
                        deleteError = false
                        scope.launch {
                            try {
                                repository.delete(draft.id)
                                close()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                deleteError = true
                                closing = false
                            }
                        }
                    }
                }) { Text("Удалить дело") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }

    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) {
            exporting = false
            exportMessage = "Экспорт отменён."
        } else {
            exporting = true
            scope.launch {
                try {
                    val snapshot = checkNotNull(repository.savedSnapshot(initial))
                    val contents = exportJson.encodeToString(CaseExport(draft = snapshot))
                    withContext(Dispatchers.IO) {
                        val output = checkNotNull(resolver.openOutputStream(uri, "wt"))
                        output.bufferedWriter(Charsets.UTF_8).use { it.write(contents) }
                    }
                    exportMessage = "Черновик сохранён в выбранный файл."
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    exportMessage = "Запись черновика не завершена. Повторите экспорт и выберите доступное место."
                } finally {
                    exporting = false
                }
            }
        }
    }
    if (confirmExport) {
        AlertDialog(
            onDismissRequest = { confirmExport = false },
            title = { Text("Сохранить черновик JSON?") },
            text = { Text("Файл содержит введённые сведения и условную схему без масштаба. Выберите место, которому доверяете. Фото остаются в деле.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmExport = false
                    exportMessage = null
                    exporting = true
                    try {
                        createDocument.launch("pdd-draft-" + draft.id + ".json")
                    } catch (_: Exception) {
                        exporting = false
                        exportMessage = "Не удалось открыть системный выбор файла."
                    }
                }) { Text("Выбрать файл") }
            },
            dismissButton = { TextButton(onClick = { confirmExport = false }) { Text("Отмена") } },
        )
    }
    val active = section
    key(active) {
        CasePage {
            links.backToPlan?.let { Button(enabled = !closing, onClick = it) { Text("К плану действий") } }
            OutlinedButton(onClick = navigateBack, enabled = !closing) { Text(if (active == null) "Мои ДТП" else "К карточке дела") }
            Text(active?.title ?: "Черновик ДТП", style = MaterialTheme.typography.headlineMedium)
            if (edit?.status == DraftWriteStatus.FAILED) {
                ErrorText("Не удалось сохранить изменения. Проверьте свободное место.")
                OutlinedButton(onClick = { repository.retryEdit(draft.id) }) { Text("Повторить сохранение") }
            } else {
                Text(if (edit?.status == DraftWriteStatus.SAVING) "Сохранение…" else "Сохранено на устройстве")
            }
            when (active) {
                null -> Section.entries.forEach { item ->
                    Card(onClick = { section = item }, modifier = Modifier.fillMaxWidth(), enabled = !closing) {
                        Column(Modifier.padding(14.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                            Text(sectionStatus(item, draft))
                        }
                    }
                }
                Section.SAFETY -> {
                    Text("Редактируйте дело после остановки в безопасном месте. При угрозе или сомнении откройте помощь при ДТП.")
                    // Edits are queued in the repository, so leaving the case does not drop them.
                    Button(enabled = !closing, onClick = links.openAccident, modifier = Modifier.fillMaxWidth()) {
                        Text("Открыть помощь при ДТП")
                    }
                }
                Section.CONTEXT -> Circumstances(draft, change)
                Section.PARTICIPANTS -> Participants(draft, change)
                Section.EVIDENCE -> Evidence(repository, draft.id, draft.zoneId)
                Section.NOTICE -> NoticeDraft(draft, change)
                Section.DIAGRAM -> DiagramEditor(
                    diagram = draft.diagram,
                    latestDiagram = { (repository.currentEdit(draft.id)?.draft ?: initial).diagram },
                ) { diagram -> change { it.copy(diagram = diagram) } }
                Section.INSURANCE -> CaseField("Страхование • если известно", draft.insuranceNote) { change { current -> current.copy(insuranceNote = it) } }
                Section.DOCUMENTS -> {
                    Text("Редактируемый черновик JSON. Схема условная, без масштаба.")
                    Button(enabled = !exporting, onClick = { confirmExport = true }) { Text(if (exporting) "Экспорт…" else "Сохранить файл") }
                    exportMessage?.let { Text(it) }
                }
                Section.SUMMARY -> {
                    Summary(repository, draft)
                    if (deleteError) ErrorText("Не удалось завершить удаление. Откройте список дел и проверьте его.")
                    OutlinedButton(enabled = !closing && !exporting, onClick = { confirmDelete = true }) { Text("Удалить дело…") }
                }
            }
            if (active == null || active == Section.DIAGRAM || active == Section.NOTICE) {
                Button(enabled = !closing, onClick = {
                    links.askAi(accidentQuestion(repository.currentEdit(draft.id)?.draft ?: draft))
                }, modifier = Modifier.fillMaxWidth()) { Text("Спросить ИИ о моём ДТП") }
            }
            if (active != null) SectionArtwork(active)
        }
    }
}

@Serializable
internal data class CaseExport(
    val version: Int = 1,
    val title: String = "Редактируемый черновик ДТП",
    val diagramNotice: String = "Условная схема без масштаба",
    val draft: AccidentDraft,
    val diagramLegend: List<String> = draft.diagram.cars.map { "${it.label} — ${it.basis.title}" },
)

private val exportJson = Json { encodeDefaults = true; prettyPrint = true }
private val inputDate = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm").withResolverStyle(ResolverStyle.STRICT)

private fun formatTime(millis: Long, zone: String): String =
    inputDate.format(Instant.ofEpochMilli(millis).atZone(ZoneId.of(zone)))

private fun parseTime(text: String, zone: String): Long? = runCatching {
    LocalDateTime.parse(text, inputDate).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
}.getOrNull()

private fun sectionStatus(section: Section, draft: AccidentDraft): String = when (section) {
    Section.CONTEXT -> if (draft.location.isBlank() && draft.eventAtMillis == null && draft.facts.isEmpty()) "Есть неизвестные сведения" else "Есть записи"
    Section.PARTICIPANTS -> if (draft.participants.isEmpty()) "Сведения неизвестны" else "Добавлено: " + draft.participants.size
    Section.INSURANCE -> if (draft.insuranceNote.isBlank()) "Сведения неизвестны" else "Есть записи"
    Section.DIAGRAM -> if (draft.diagram.cars.isEmpty()) "Нет объектов" else "Объектов: " + draft.diagram.cars.size
    Section.NOTICE -> if (draft.notice.isEmpty()) "Черновик с подсказками" else "Осталось пунктов: " + emptyNoticeFields(draft.notice).size
    Section.SAFETY -> "Памятка"
    Section.EVIDENCE -> "Фото и данные файлов"
    Section.DOCUMENTS -> "Локальный экспорт"
    Section.SUMMARY -> "Сведения и история"
}

@Composable
private fun CaseField(label: String, value: String, update: (String) -> Unit) {
    OutlinedTextField(value, update, modifier = Modifier.fillMaxWidth(), label = { Text(label) }, maxLines = 5)
}

@Composable
private fun ErrorText(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun Circumstances(draft: AccidentDraft, change: DraftChange) {
    var date by remember(draft.id) { mutableStateOf(draft.eventAtMillis?.let { formatTime(it, draft.zoneId) }.orEmpty()) }
    Text("Неизвестные сведения можно оставить пустыми.")
    Text("Часовой пояс дела: " + draft.zoneId)
    CaseField("Дата и время • ДД.ММ.ГГГГ ЧЧ:ММ", date) { input ->
        date = input
        val parsed = parseTime(input, draft.zoneId)
        // An unfinished or wrong value never replaces the stored date; an empty field clears it.
        if (parsed != null || input.isBlank()) change { it.copy(eventAtMillis = parsed) }
    }
    if (date.isNotBlank() && parseTime(date, draft.zoneId) == null) {
        val kept = draft.eventAtMillis?.let { " Осталась прежняя дата: " + formatTime(it, draft.zoneId) + "." }.orEmpty()
        ErrorText("Введите дату и время в указанном формате. Это значение не сохранено." + kept)
    }
    CaseField("Место", draft.location) { change { current -> current.copy(location = it) } }
    CaseField("Обстоятельства", draft.notes) { change { current -> current.copy(notes = it) } }
    CaseField("Погода", draft.weather) { change { current -> current.copy(weather = it) } }
    CaseField("Освещение", draft.lighting) { change { current -> current.copy(lighting = it) } }
    CaseField("Дорожные условия", draft.roadConditions) { change { current -> current.copy(roadConditions = it) } }
    CaseField("Свидетели", draft.witnessNote) { change { current -> current.copy(witnessNote = it) } }
    CaseField("Повреждения", draft.damageNote) { change { current -> current.copy(damageNote = it) } }
    Text("Факты и источники", style = MaterialTheme.typography.titleLarge)
    draft.facts.forEachIndexed { index, fact ->
        key(fact.id) {
            val update: ((Fact) -> Fact) -> Unit = { transform ->
                change { current ->
                    current.copy(facts = current.facts.map {
                        if (it.id == fact.id) transform(it) else it
                    })
                }
            }
            CaseField("Наблюдение " + (index + 1), fact.text) { update { current -> current.copy(text = it, confirmed = false) } }
            Text("Происхождение факта")
            FactSourceKind.entries.forEach { kind ->
                val label = when (kind) {
                    FactSourceKind.UNKNOWN -> "Неизвестно"
                    FactSourceKind.OWN_OBSERVATION -> "Собственное наблюдение"
                    FactSourceKind.REPORTED_BY_OTHER -> "Со слов другого лица"
                }
                FilterChip(
                    selected = fact.sourceKind == kind,
                    onClick = { update { current -> current.copy(sourceKind = kind, confirmed = false) } },
                    label = { Text(label) },
                )
            }
            CaseField("Источник наблюдения", fact.source) { update { current -> current.copy(source = it, confirmed = false) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(fact.confirmed, { update { current -> current.copy(confirmed = it && current.source.isNotBlank() && current.text.isNotBlank()) } }, enabled = fact.source.isNotBlank() && fact.text.isNotBlank())
                Text("Подтверждено пользователем")
            }
            TextButton(onClick = { change { current ->
                current.copy(facts = current.facts.filterNot { it.id == fact.id })
            } }) { Text("Убрать наблюдение " + (index + 1)) }
            HorizontalDivider()
        }
    }
    OutlinedButton(onClick = {
        val row = Fact("", "", id = UUID.randomUUID().toString())
        change { it.copy(facts = it.facts + row) }
    }) { Text("Добавить наблюдение") }
}

@Composable
private fun Participants(draft: AccidentDraft, change: DraftChange) {
    if (draft.participants.isEmpty()) Text("Участники пока неизвестны.")
    draft.participants.forEachIndexed { index, participant ->
        key(participant.id) {
            val update: ((Participant) -> Participant) -> Unit = { transform ->
                change { current ->
                    current.copy(participants = current.participants.map {
                        if (it.id == participant.id) transform(it) else it
                    })
                }
            }
            CaseField("Обозначение " + (index + 1), participant.label) { update { current -> current.copy(label = it) } }
            CaseField("Роль • если известна", participant.role) { update { current -> current.copy(role = it) } }
            CaseField("Сведения и источник", participant.note) { update { current -> current.copy(note = it) } }
            TextButton(onClick = { change { current ->
                current.copy(participants = current.participants.filterNot { it.id == participant.id })
            } }) { Text("Убрать участника " + (index + 1)) }
            HorizontalDivider()
        }
    }
    OutlinedButton(onClick = {
        val row = Participant("", "", id = UUID.randomUUID().toString())
        change { it.copy(participants = it.participants + row) }
    }) { Text("Добавить участника") }
}

@Composable
private fun Evidence(repository: CaseRepository, id: String, zone: String) {
    var loadError by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<ru.p10.pdd.data.EvidenceAsset?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val assets by produceState<List<ru.p10.pdd.data.EvidenceAsset>?>(null, id, retry) {
        loadError = false
        repository.observeEvidence(id).catch { loadError = true }.collect { value = it }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !busy) {
            busy = true
            importError = null
            scope.launch {
                try {
                    repository.importImage(id, uri)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: IllegalArgumentException) {
                    importError = "Фото отклонено. Выберите поддерживаемое изображение размером до 20 МиБ."
                } catch (_: Exception) {
                    importError = "Не удалось сохранить фото. Проверьте доступ к файлу и свободное место."
                } finally {
                    busy = false
                }
            }
        }
    }
    Button(enabled = !busy, onClick = {
        try {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: Exception) {
            importError = "Не удалось открыть системный выбор фотографий."
        }
    }) { Text(if (busy) "Сохраняем фото…" else "Добавить фото") }
    Text("До 20 МиБ на фотографию. Исходный файл сохраняется в закрытом хранилище приложения.")
    importError?.let { ErrorText(it) }
    if (deleteError) ErrorText("Не удалось удалить фото. Проверьте список и свободное место, затем повторите.")
    pendingDelete?.let { asset ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Удалить фото?") },
            text = { Text("«" + asset.name + "» и его файл будут удалены из дела на этом устройстве.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    deleting = true
                    deleteError = false
                    scope.launch {
                        try {
                            repository.deleteImage(asset.id)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            deleteError = true
                        } finally {
                            deleting = false
                        }
                    }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Отмена") } },
        )
    }
    if (loadError) {
        ErrorText("Не удалось прочитать список фотографий.")
        OutlinedButton(onClick = { retry++ }) { Text("Повторить загрузку") }
    } else if (assets == null) {
        CircularProgressIndicator()
    } else if (assets?.isEmpty() == true) {
        Text("В деле нет фотографий.")
    }
    assets.orEmpty().forEach { asset ->
        key(asset.id) {
            var open by rememberSaveable { mutableStateOf(false) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(asset.name, style = MaterialTheme.typography.titleMedium)
                    Text("Источник: выбран пользователем")
                    Text(asset.mime + " • " + asset.bytes + " байт")
                    Text("Импорт: " + formatTime(asset.importedAtMillis, zone))
                    SelectionContainer { Text("SHA-256: " + asset.sha256) }
                    OutlinedButton(onClick = { open = !open }) { Text(if (open) "Скрыть предпросмотр" else "Открыть предпросмотр") }
                    if (open) PhotoPreview(repository, asset.id, asset.name)
                    TextButton(enabled = !deleting, onClick = { pendingDelete = asset }) {
                        Text("Удалить фото", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoPreview(repository: CaseRepository, id: String, name: String) {
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val bitmap by produceState<ImageBitmap?>(null, id, retry) {
        failed = false
        try {
            val png = repository.readPreview(id)
            value = withContext(Dispatchers.Default) {
                checkNotNull(BitmapFactory.decodeByteArray(png, 0, png.size)).asImageBitmap()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }
    val image = bitmap
    if (image != null) {
        Image(image, "Предпросмотр фото " + name, Modifier.fillMaxWidth().heightIn(max = 320.dp), contentScale = ContentScale.Fit)
    } else if (failed) {
        ErrorText("Не удалось открыть предпросмотр.")
        OutlinedButton(onClick = { retry++ }) { Text("Повторить") }
    } else {
        CircularProgressIndicator()
    }
}

@Composable
private fun Summary(repository: CaseRepository, draft: AccidentDraft) {
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val events by produceState<List<ru.p10.pdd.data.CaseEvent>?>(null, draft.id, retry) {
        failed = false
        repository.observeEvents(draft.id).catch { failed = true }.collect { value = it }
    }
    Text("Создано: " + formatTime(draft.createdAtMillis, draft.zoneId))
    Text("Дата ДТП: " + (draft.eventAtMillis?.let { formatTime(it, draft.zoneId) } ?: "неизвестна") + " • " + draft.zoneId)
    Text("Место: " + draft.location.ifBlank { "неизвестно" })
    Text("Участников: " + draft.participants.size + " • Наблюдений: " + draft.facts.size)
    Text("Журнал дела", style = MaterialTheme.typography.titleLarge)
    if (failed) {
        ErrorText("Не удалось загрузить журнал.")
        OutlinedButton(onClick = { retry++ }) { Text("Повторить") }
    } else if (events == null) {
        CircularProgressIndicator()
    } else {
        events.orEmpty().take(30).forEach { event ->
            Text(formatTime(event.createdAtMillis, draft.zoneId) + " • " + event.action)
        }
        if (events.orEmpty().size > 30) Text("Показаны 30 последних записей.")
    }
}

@Composable
private fun SectionArtwork(section: Section) {
    val assets = LocalContext.current.assets
    val image by produceState<ImageBitmap?>(null, section) {
        value = withContext(Dispatchers.IO) {
            runCatching { assets.open("case/case-" + section.image + ".webp").use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
        }
    }
    image?.let {
        Text("Иллюстрация раздела", style = MaterialTheme.typography.labelMedium)
        Image(it, "Иллюстрация. " + section.description, Modifier.fillMaxWidth().height(116.dp), contentScale = ContentScale.Crop)
    }
}
