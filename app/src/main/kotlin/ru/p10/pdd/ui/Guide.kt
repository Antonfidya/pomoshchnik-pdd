package ru.p10.pdd.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ru.p10.pdd.core.LegalCatalog
import ru.p10.pdd.core.LegalDateStatus

@Composable
internal fun Source(url: String) = LinkButton("Открыть источник • PDF в интернете", url)

private data class SubmittedSearch(
    val query: String,
    val date: String,
    val document: String,
    val mode: SearchMode,
    val request: Int
)

private const val queryLimit = 4000
private const val documentLimit = 160

internal fun String.limitCharacters(limit: Int): String =
    if (length <= limit || codePointCount(0, length) <= limit) this
    else substring(0, offsetByCodePoints(0, limit))

private val submittedSearchSaver = listSaver<SubmittedSearch?, Any>(
    save = {
        if (it == null) emptyList()
        else listOf(it.query, it.date, it.document, it.mode.name, it.request)
    },
    restore = {
        SubmittedSearch(
            it[0] as String, it[1] as String, it[2] as String,
            SearchMode.entries.find { mode -> mode.name == it[3] } ?: SearchMode.LOCAL,
            it[4] as Int
        )
    }
)

private const val ANY_LAW = "ПДД и КоАП РФ"
private const val OTHER_DOCUMENT = "Другой"

private fun examples(page: Page, document: String): List<String> = when {
    page == Page.ASK -> listOf(
        "Как оформить ДТП без полиции?",
        "Что делать, если в ДТП есть пострадавшие?",
        "Какие документы показать инспектору?",
        "Где запрещён обгон?",
    )
    page == Page.STORY -> listOf(
        "Инспектор говорит, что я не уступил дорогу пешеходу",
        "Не был пристёгнут ремень безопасности",
        "Просят пройти медицинское освидетельствование",
        "Обвиняют в оставлении места ДТП",
    )
    page == Page.POINT && document.isKoap() -> listOf("ч. 2 ст. 12.12", "12.9", "12.27")
    page == Page.POINT -> listOf("2.5", "2.6.1", "11.4", "обгон")
    else -> emptyList()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun Guide(page: Page, access: AiAccess, onAiSettings: () -> Unit, book: String = PDD, draft: String = "") {
    val context = LocalContext.current
    val choices = remember(context) { SearchChoices(context) }
    var query by rememberSaveable { mutableStateOf(draft.limitCharacters(queryLimit)) }
    var date by rememberSaveable { mutableStateOf("") }
    var document by rememberSaveable { mutableStateOf(PDD) }
    var ownDocument by rememberSaveable { mutableStateOf(false) }
    // A question prepared by another screen is meant for AI, but it is sent only after a tap.
    var chosenMode by remember { mutableStateOf(if (draft.isEmpty()) choices.mode(page) else SearchMode.AI) }
    val talk = page == Page.ASK || page == Page.STORY
    val mode = chosenMode ?: if (talk && access.connected) SearchMode.AI else SearchMode.LOCAL
    var engine by remember { mutableStateOf(choices.engine) }
    var chosenService by remember { mutableStateOf<AiService?>(null) }
    val service = chosenService?.takeIf { it in access.services } ?: access.preferred()
    var request by rememberSaveable { mutableIntStateOf(0) }
    var submitted by rememberSaveable(stateSaver = submittedSearchSaver) {
        mutableStateOf<SubmittedSearch?>(null)
    }
    var pendingVoiceSearch by rememberSaveable(stateSaver = submittedSearchSaver) {
        mutableStateOf<SubmittedSearch?>(null)
    }
    var speechMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var hint by rememberSaveable { mutableStateOf<String?>(null) }
    val onlineState = rememberSaveableStateHolder()
    val focus = LocalFocusManager.current
    val isGuide = page == Page.GUIDE

    fun snapshot(text: String): SubmittedSearch {
        val selectedDocument = when {
            isGuide -> book
            page == Page.POINT -> document.trim().ifEmpty { ANY_LAW }
            else -> ANY_LAW
        }
        return SubmittedSearch(text.trim(), date, selectedDocument, mode, request)
    }

    fun submit(search: SubmittedSearch) {
        focus.clearFocus()
        hint = null
        submitted = search.copy(request = ++request)
    }

    fun submitDraft() {
        if (query.isNotBlank()) submit(snapshot(query))
        else hint = when {
            isGuide || page == Page.POINT -> "Введите номер или слово, например «2.5» или «обгон»."
            else -> "Напишите вопрос или выберите пример ниже."
        }
    }

    if (page == Page.POINT) {
        ChoiceChips(listOf(PDD, KOAP, OTHER_DOCUMENT), if (ownDocument) OTHER_DOCUMENT else document, { it }) {
            ownDocument = it == OTHER_DOCUMENT
            document = if (ownDocument) "" else it
        }
        if (ownDocument) OutlinedTextField(
            document, { document = it.limitCharacters(documentLimit) }, Modifier.fillMaxWidth(),
            label = { Text("Название документа") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
        )
    }
    val queryLabel = when (page) {
        Page.GUIDE -> if (book == OSAGO) "Статья или слово" else "Пункт или слово"
        Page.POINT -> "Пункт или статья"
        Page.STORY -> "Что сказал инспектор?"
        else -> "Ваш вопрос"
    }
    OutlinedTextField(
        query, {
            query = it.limitCharacters(queryLimit)
            speechMessage = null
            hint = null
        }, Modifier.fillMaxWidth(),
        label = { Text(queryLabel) },
        singleLine = isGuide || page == Page.POINT,
        maxLines = if (draft.isEmpty()) 5 else 14,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submitDraft() })
    )
    if (draft.isNotEmpty()) Text("Проверьте и дополните текст. Уберите имена, телефоны и номера машин.")
    ChoiceChips(SearchMode.entries, mode, SearchMode::label) {
        chosenMode = it
        choices.saveMode(page, it)
    }
    val serviceChips: @Composable () -> Unit = {
        AiServiceChips(access, service) { chosenService = it }
    }
    val engineChips: @Composable () -> Unit = {
        ChoiceChips(SearchEngine.entries, engine, SearchEngine::title) {
            engine = it
            choices.engine = it
        }
    }
    when (mode) {
        SearchMode.LOCAL -> Unit
        SearchMode.AI -> if (access.connected) serviceChips()
        SearchMode.WEB -> engineChips()
    }
    Button(onClick = ::submitDraft, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(if (talk) "Найти ответ" else "Найти")
    }
    hint?.let {
        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
    Text(
        when (mode) {
            SearchMode.LOCAL -> "Поиск по текстам на телефоне. Интернет не нужен."
            SearchMode.AI -> if (access.ready(service)) sendNotice(access, service)
            else "ИИ пока не подключён. После нажатия можно ввести ключ или скопировать вопрос для сайта."
            SearchMode.WEB -> "Запрос, документ и дату получит ${engine.title}. Страница откроется внутри приложения."
        },
        style = MaterialTheme.typography.bodySmall
    )
    GuideDictation(
        onStart = { searchAfterSpeech ->
            focus.clearFocus()
            speechMessage = null
            pendingVoiceSearch = if (searchAfterSpeech) snapshot("") else null
        },
        onText = {
            val search = pendingVoiceSearch
            pendingVoiceSearch = null
            hint = null
            query = it.limitCharacters(queryLimit)
            when {
                query != it ->
                    speechMessage = "Текст диктовки сокращён до $queryLimit символов. Проверьте его перед поиском."
                search == null -> speechMessage = "Проверьте распознанный текст перед поиском."
                else -> submit(search.copy(query = query))
            }
        },
        onError = {
            pendingVoiceSearch = null
            speechMessage = it
        }
    )
    speechMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    val samples = examples(page, document)
    if (samples.isNotEmpty() && submitted == null) {
        Text("Примеры", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            samples.forEach { sample ->
                SuggestionChip(onClick = {
                    query = sample
                    speechMessage = null
                    hint = null
                    // Only the offline search starts at once: other sources send the text to a service.
                    if (mode == SearchMode.LOCAL) submitDraft()
                    else speechMessage = "Вопрос подставлен. Проверьте его и нажмите кнопку поиска."
                }, label = { Text(sample, Modifier.padding(vertical = 6.dp)) }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
    }
    GuideDatePicker(date, onDateChange = { date = it })

    val result = submitted
    if (result == null) {
        if (isGuide) LawContents(book)
        return
    }
    // The block is at least a screen tall, so even a short or still loading result reaches the top.
    val resultHeight = (LocalConfiguration.current.screenHeightDp - 200).coerceAtLeast(200).dp
    val revealHeight = with(LocalDensity.current) { resultHeight.toPx() }
    val results = remember { BringIntoViewRequester() }
    LaunchedEffect(result.request) {
        withFrameNanos { }
        results.bringIntoView(Rect(0f, 0f, 1f, revealHeight))
    }
    val content: @Composable () -> Unit = content@{
        Text(
            if (result.query.isEmpty()) "Результаты • ${result.mode.label}"
            else "Результаты • ${result.mode.label} • ${result.query}",
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium
        )
        if (result.mode != SearchMode.LOCAL) {
            onlineState.SaveableStateProvider("online") {
                key(result.request) {
                    if (result.mode == SearchMode.WEB) {
                        WebResults(result.query, result.date, result.document, engine) { if (mode != SearchMode.WEB) engineChips() }
                    } else {
                        AiAnswer(result.query, result.date, result.document, access, service,
                            chooser = { if (mode != SearchMode.AI || !access.connected) serviceChips() },
                            onSettings = onAiSettings, onWebSearch = { submit(result.copy(mode = SearchMode.WEB)) })
                    }
                }
            }
            return@content
        }
        if (page == Page.POINT && result.document.isKoap()) {
            FineMatches(result.query, result.date)
            LawResults(result.query, result.date, KOAP, "Полный текст статей")
        } else {
            LocalRules(page, result)
        }
        Text("Не нашли нужное?", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (access.ready(service)) Text(sendNotice(access, service), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { submit(result.copy(mode = SearchMode.AI)) }) { Text("Спросить ИИ") }
            OutlinedButton(onClick = { submit(result.copy(mode = SearchMode.WEB)) }) {
                Text("Искать в интернете")
            }
        }
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(results).heightIn(min = resultHeight),
        verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

private fun String.isKoap(): Boolean = trim().equals(KOAP, ignoreCase = true) || trim().equals("КоАП", ignoreCase = true)
private fun String.isPdd(): Boolean = trim().equals(PDD, ignoreCase = true) || trim().equals("ПДД", ignoreCase = true)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuideDictation(onStart: (Boolean) -> Unit, onText: (String) -> Unit, onError: (String) -> Unit) {
    var running by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        running = false
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull { it.isNotBlank() }?.trim()
            if (text == null) onError("Речь не удалось распознать. Можно ввести текст вручную.")
            else onText(text)
        } else {
            onError("Диктовка прервана. Можно ввести текст вручную.")
        }
    }
    fun dictate(searchAfterSpeech: Boolean) {
        if (running) return
        running = true
        onStart(searchAfterSpeech)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Продиктуйте запрос")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        try {
            launcher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            running = false
            onError("Распознавание речи недоступно на устройстве. Введите текст вручную.")
        } catch (_: SecurityException) {
            running = false
            onError("Устройство ограничило доступ к диктовке. Введите текст вручную.")
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = { dictate(false) }, enabled = !running) {
            MicrophoneMark()
            Spacer(Modifier.width(8.dp))
            Text("Продиктовать")
        }
        TextButton(onClick = { dictate(true) }, enabled = !running) {
            Text("Продиктовать и найти")
        }
    }
    Text("Голос обрабатывает служба распознавания устройства.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun MicrophoneMark() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(20.dp)) {
        val unit = size.width / 20
        val stroke = 1.5f * unit
        drawRoundRect(
            color, Offset(7f * unit, 2f * unit), Size(6f * unit, 10f * unit),
            CornerRadius(3f * unit)
        )
        drawArc(
            color, startAngle = 0f, sweepAngle = 180f, useCenter = false,
            topLeft = Offset(4.5f * unit, 4f * unit), size = Size(11f * unit, 11f * unit),
            style = Stroke(stroke, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(10f * unit, 15f * unit), Offset(10f * unit, 18f * unit), stroke, StrokeCap.Round)
        drawLine(color, Offset(7.5f * unit, 18f * unit), Offset(12.5f * unit, 18f * unit), stroke, StrokeCap.Round)
    }
}

/** Short checked notes come first, then the full texts. Only the notes know the dates they cover. */
@Composable
private fun LocalRules(page: Page, result: SubmittedSearch) {
    val (query, date, document) = result
    val anyLaw = document == ANY_LAW
    if (document == OSAGO) {
        LawResults(query, date, OSAGO, "Закон об ОСАГО")
        return
    }
    if (!anyLaw && !document.isPdd()) {
        Text("На телефоне есть только ПДД РФ, глава 12 КоАП РФ и Закон об ОСАГО. Другой документ ищите в интернете или спросите ИИ.")
        return
    }
    CheckedNotes(page, query, date)
    LawResults(query, date, PDD, "Правила дорожного движения", if (anyLaw) 3 else 5)
    if (anyLaw) {
        FineMatches(query, date, limit = 3)
        LawResults(query, date, KOAP, "Ответственность по КоАП РФ", 3)
        if (insurance.containsMatchIn(query.lowercase())) LawResults(query, date, OSAGO, "Закон об ОСАГО", 3)
        SignMatches(query)
    }
}

private val insurance = Regex("осаго|страхов|европротокол|возмещени|полис(?!мен)|авари|дтп")
private val pointNumber = Regex("""\d+\.\d+""")
private val noteWord = Regex("""[\p{L}\d]+""")

@Composable
private fun CheckedNotes(page: Page, query: String, date: String) {
    val snapshot = LegalCatalog.snapshot
    val lookup = LegalCatalog.lookup(query, date)
    when (lookup.dateStatus) {
        LegalDateStatus.INVALID_DATE -> {
            Text("Проверьте формат и дату.")
            return
        }
        LegalDateStatus.UNVERIFIED_EDITION -> {
            Text("Редакция на $date не подтверждена. Ниже тексты другой редакции, их применимость не оценивается.")
            return
        }
        LegalDateStatus.UNKNOWN_DATE, LegalDateStatus.COVERED -> Unit
    }
    val day = date.ifBlank { snapshot.provisions.first().checkedOn }
    val notes = if (page == Page.GUIDE || page == Page.POINT || pointNumber.containsMatchIn(query)) {
        LegalCatalog.search(query, day)
    } else {
        // Prepositions of a spoken question would match every note.
        noteWord.findAll(query).map { it.value }.filter { it.length > 3 || it.equals("дтп", true) }.take(100)
            .flatMap { LegalCatalog.search(it, day) }.distinctBy { it.id }.toList()
    }
    if (notes.isEmpty()) return
    Text("Краткая памятка", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text(
        if (lookup.dateStatus == LegalDateStatus.COVERED) "Дата $date входит в проверенный период памятки."
        else "Дата не выбрана. Памятка справочная, применимость не оценивается.",
        style = MaterialTheme.typography.bodySmall
    )
    notes.forEach { note ->
        Text("П. ${note.id} • ${note.title}", style = MaterialTheme.typography.titleMedium)
        Text(note.summary)
        Text(note.edition, style = MaterialTheme.typography.bodySmall)
    }
    Source(notes.first().url)
}
