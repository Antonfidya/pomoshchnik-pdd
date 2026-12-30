package ru.p10.pdd.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.p10.pdd.ai.AiFailure
import ru.p10.pdd.ai.AiProvider
import ru.p10.pdd.ai.AiQuestion
import ru.p10.pdd.ai.AiReply
import ru.p10.pdd.ai.AiSettings
import ru.p10.pdd.ai.AiSource
import ru.p10.pdd.ai.ask
import ru.p10.pdd.ai.freeChats
import ru.p10.pdd.ai.isFree
import java.util.UUID
import ru.p10.pdd.core.OwnDocuments
import ru.p10.pdd.core.UserDocument
import ru.p10.pdd.data.PersonalStore

internal val serverModels = listOf(
    "gpt-5.4-mini" to "GPT-5.4 mini", "gpt-5.4" to "GPT-5.4", "deepseek-v4-pro" to "DeepSeek V4 Pro",
)

private const val SENSITIVE_CLIP = "android.content.extra.IS_SENSITIVE"

/** A service that can answer: one of the providers, or the user's own server when [provider] is null. */
internal data class AiService(val provider: AiProvider?) {
    val title: String get() = provider?.title ?: "Свой сервер"
}

internal class AiAccess(
    val settings: AiSettings,
    val configured: List<AiProvider>,
    val gateway: SearchGateway?,
    private val choices: SearchChoices,
    /** Own documents the user lets the AI read. */
    val documents: List<UserDocument> = emptyList(),
) {
    val connected: Boolean get() = configured.isNotEmpty() || gateway != null

    val services: List<AiService>
        get() = configured.map(::AiService) + listOfNotNull(gateway?.let { AiService(null) }) +
            (AiProvider.entries - configured.toSet()).map(::AiService)

    fun ready(service: AiService): Boolean = service.provider?.let(configured::contains) ?: (gateway != null)

    fun preferred(): AiService = when {
        choices.ownServer && gateway != null -> AiService(null)
        settings.preferred in configured || !connected -> AiService(settings.preferred)
        else -> services.first()
    }

    fun prefer(service: AiService) {
        choices.ownServer = service.provider == null
        service.provider?.let { settings.preferred = it }
    }

    suspend fun ask(service: AiService, question: AiQuestion): AiReply {
        service.provider?.let { return settings.ask(it, question) }
        val server = gateway ?: throw AiFailure("Свой сервер не подключён.")
        return try {
            val answer = server.ask(choices.serverModel, question.query, question.date, question.document)
            AiReply(answer.text, answer.sources.map { AiSource(it.title, it.url) })
        } catch (failure: SearchFailure) {
            throw AiFailure(failure.message.orEmpty())
        }
    }
}

/** [version] grows after every change in the settings screen. */
@Composable
internal fun rememberAiAccess(version: Int): AiAccess {
    val context = LocalContext.current.applicationContext
    val settings = remember(context) { AiSettings(context) }
    val choices = remember(context) { SearchChoices(context) }
    val configured = remember(settings, version) { settings.configured() }
    val gateway by produceState<SearchGateway?>(null, context, version) {
        value = withContext(Dispatchers.IO) { loadSearchGateway(context) }
    }
    val personal by produceState<PersonalStore?>(null, context) { value = PersonalStore.get(context) }
    val documents = personal?.documents.orEmpty().filter(UserDocument::useInAi)
    return remember(configured, gateway, version, documents) { AiAccess(settings, configured, gateway, choices, documents) }
}

internal class AiTask {
    var outcome by mutableStateOf<Result<AiReply>?>(null)
    var job: Job? = null
}

/**
 * Paid requests live outside the composition: a rotated screen finds its running request by id
 * and never sends the question twice.
 */
internal object AiTasks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tasks = mutableMapOf<String, AiTask>()

    /** Replaced in tests, the real network is never used there. */
    internal var transport: suspend (AiAccess, AiService, AiQuestion) -> AiReply = AiAccess::ask

    fun start(access: AiAccess, service: AiService, question: suspend () -> AiQuestion): String {
        val id = UUID.randomUUID().toString()
        val task = AiTask()
        tasks[id] = task
        task.job = scope.launch {
            task.outcome = try {
                Result.success(transport(access, service, question()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }
        return id
    }

    fun find(id: String): AiTask? = tasks[id]

    fun drop(id: String) {
        tasks.remove(id)?.job?.cancel()
    }
}

private val replySaver = listSaver<AiReply?, String>(
    save = { reply -> reply?.let { listOf(it.text) + it.sources.flatMap { source -> listOf(source.title, source.url) } }.orEmpty() },
    restore = { values -> AiReply(values.first(), values.drop(1).chunked(2).map { AiSource(it[0], it[1]) }) },
)

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
internal fun AiServiceChips(access: AiAccess, selected: AiService, onSelect: (AiService) -> Unit) {
    ChoiceChips(access.services, selected, { if (access.ready(it)) it.title else "${it.title} • нет ключа" }) {
        access.prefer(it)
        onSelect(it)
    }
}

internal fun sendNotice(access: AiAccess, service: AiService): String {
    val provider = service.provider ?: return "Вопрос, дату и документ получит ваш сервер."
    val careful = "Не указывайте имена, телефоны и номера машин: вопрос может пойти на обучение модели."
    val price = when {
        provider == AiProvider.CUSTOM -> "Цену и правила смотрите на сайте сервиса. $careful"
        provider == AiProvider.GIGACHAT -> "Запрос расходует ваш лимит GigaChat, в интернете модель не ищет. $careful"
        isFree(provider, access.settings.model(provider)) -> "Модель бесплатная, в интернете не ищет. $careful"
        else -> "Запрос оплачивается с вашего баланса."
    }
    val receiver = if (provider == AiProvider.CUSTOM) access.settings.address.substringAfter("//").substringBefore('/') else provider.title
    val own = if (access.documents.isEmpty()) "" else " Вместе с ними уйдут подходящие отрывки из ваших документов: " +
        access.documents.joinToString { "«${it.title}»" } + "."
    return "Вопрос, дату, документ и найденные на телефоне пункты получит $receiver.$own $price"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiAnswer(
    query: String,
    date: String,
    document: String,
    access: AiAccess,
    service: AiService,
    chooser: @Composable () -> Unit,
    onSettings: () -> Unit,
    onWebSearch: () -> Unit,
) {
    val context = LocalContext.current
    val assets = context.applicationContext.assets
    var started by rememberSaveable { mutableStateOf(false) }
    var taskId by rememberSaveable { mutableStateOf<String?>(null) }
    var askedTitle by rememberSaveable { mutableStateOf("") }
    var reply by rememberSaveable(stateSaver = replySaver) { mutableStateOf<AiReply?>(null) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    val ready = access.ready(service)

    fun send() {
        started = true
        reply = null
        message = null
        askedTitle = service.title
        taskId = AiTasks.start(access, service) {
            AiQuestion(query, date, document, withContext(Dispatchers.Default) { LawLibrary.load(assets).context(query) },
                withContext(Dispatchers.Default) { OwnDocuments.context(access.documents, query) })
        }
    }

    LaunchedEffect(Unit) {
        if (!started) {
            started = true
            // The tap on «Найти» or «Спросить ИИ» is the consent, so only the first pass sends.
            if (ready) send()
        }
    }
    val running = taskId
    val task = running?.let(AiTasks::find)
    val outcome = task?.outcome
    LaunchedEffect(running, outcome) {
        if (running == null) return@LaunchedEffect
        if (task == null) {
            taskId = null
            message = "Запрос прервался. Повторно он не отправлялся."
        } else if (outcome != null) {
            AiTasks.drop(running)
            taskId = null
            outcome.onSuccess { reply = it }.onFailure {
                message = (it as? AiFailure)?.message ?: "Ответ получить не удалось. Проверьте интернет и повторите."
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (context.activity()?.isChangingConfigurations != true) taskId?.let(AiTasks::drop)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (running == null) chooser()
        if (running != null) {
            Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text("$askedTitle готовит ответ. Это может занять до минуты.")
            }
            OutlinedButton(onClick = {
                AiTasks.drop(running)
                taskId = null
                message = "Запрос отменён."
            }) { Text("Отменить") }
        } else if (!ready) {
            NoKey(service, query, date, document, onSettings)
        }
        message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        reply?.let { AiReplyView(it, askedTitle) }
        if (running == null && ready) {
            Text(sendNotice(access, service), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (reply == null && message == null) Button(onClick = ::send) { Text("Отправить в ${service.title}") }
                else OutlinedButton(onClick = ::send) { Text("Повторить") }
                TextButton(onClick = onSettings) { Text("Настройки ИИ") }
            }
        }
        if (running == null) FreeChats(query, date, document, except = service.provider?.takeUnless { ready })
        TextButton(onClick = onWebSearch) { Text("Искать в интернете") }
    }
}

@Composable
private fun NoKey(service: AiService, query: String, date: String, document: String, onSettings: () -> Unit) {
    Text("${service.title} не подключён", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text("Чтобы ответ появился здесь, один раз введите ключ сервиса. Без ключа вопрос можно задать на сайте.")
    Button(onClick = onSettings) { Text("Подключить ИИ") }
    val provider = service.provider?.takeIf { it.site.isNotEmpty() } ?: return
    AskOnSite(provider.title, provider.site, "Скопировать вопрос и открыть ${provider.title}", query, date, document)
}

/** Works without a key: the answer appears on the site of the service. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FreeChats(query: String, date: String, document: String, except: AiProvider?) {
    Text("Бесплатно и без ключа", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text("Приложение скопирует вопрос и откроет чат на сайте. Вставьте вопрос туда. Сайт может попросить войти.",
        style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        freeChats.filter { it.title != except?.title }.forEach { chat ->
            Column { AskOnSite(chat.title, chat.site, "Чат ${chat.title}", query, date, document) }
        }
    }
}

@Composable
private fun AskOnSite(name: String, site: String, label: String, query: String, date: String, document: String) {
    val context = LocalContext.current
    val links = LocalLinks.current
    var copied by rememberSaveable(name) { mutableStateOf<String?>(null) }
    OutlinedButton(onClick = {
        val saved = copyText(context, "Вопрос по ПДД", externalPrompt(query, date, document))
        val opened = links.openExternally(site)
        copied = when {
            !saved -> "Скопировать вопрос не удалось."
            opened -> "Вопрос скопирован. Вставьте его на открывшемся сайте."
            else -> "Вопрос скопирован, но браузера на телефоне нет. Адрес сайта: $site"
        }
    }) { Text(label) }
    copied?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
}

@Composable
private fun AiReplyView(reply: AiReply, service: String) {
    val context = LocalContext.current
    var copied by remember(reply) { mutableStateOf<String?>(null) }
    Text("Ответ • $service", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text("Сверьте вывод с источниками.", style = MaterialTheme.typography.bodyMedium)
    val blocks = remember(reply) { answerBlocks(reply.text) }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            blocks.forEach { block ->
                when (block.kind) {
                    AnswerKind.HEADING -> Text(block.text, Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                    AnswerKind.ITEM -> Row {
                        Text(block.marker, Modifier.padding(start = (4 + 16 * block.level).dp, end = 8.dp))
                        Text(block.text)
                    }
                    AnswerKind.TEXT -> Text(block.text)
                }
            }
        }
    }
    if (reply.sources.isEmpty()) {
        Text("Сервис не прислал ссылок на источники. Проверьте ответ по тексту ПДД или КоАП.",
            color = MaterialTheme.colorScheme.error)
    } else {
        Text("Источники", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        reply.sources.forEachIndexed { index, source -> LinkButton("${index + 1}. ${source.title}", source.url) }
    }
    TextButton(onClick = {
        val links = reply.sources.mapIndexed { index, source -> "${index + 1}. ${source.title}: ${source.url}" }
        val text = (listOf(reply.text) + links).joinToString("\n")
        copied = if (copyText(context, "Ответ по ПДД", text)) "Ответ скопирован." else "Скопировать не удалось."
    }) { Text("Скопировать") }
    copied?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
}

/** The clip is marked sensitive, the keyboard and system previews then hide its contents. */
internal fun copyText(context: Context, label: String, text: String): Boolean = runCatching {
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply { putBoolean(SENSITIVE_CLIP, true) }
    checkNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
}.isSuccess

private fun externalPrompt(query: String, date: String, document: String): String = buildString {
    appendLine("Помоги найти норму ПДД или КоАП РФ. Проверь открытые источники. Приведи ссылки на официальные документы, укажи редакцию и отдели предположения от подтверждённого.")
    if (date.isNotBlank()) appendLine("Дата события: $date")
    if (document.isNotBlank()) appendLine("Документ: $document")
    append("Вопрос: $query")
}

internal enum class AnswerKind { HEADING, ITEM, TEXT }

internal data class AnswerBlock(val kind: AnswerKind, val text: AnnotatedString, val marker: String = "", val level: Int = 0)

private val headingLine = Regex("^#{1,6}\\s+(.+?)\\s*#*$")
private val bulletLine = Regex("^([ \\t]*)[-*•]\\s+(.+)$")
private val numberLine = Regex("^([ \\t]*)(\\d{1,3}[.)])\\s+(.+)$")
private val divider = Regex("^[-*_]{3,}$")
private val markdownLink = Regex("\\[([^]]+)]\\(https?://[^)\\s]+\\)")

/** Models answer in Markdown. Headings, lists and bold text are drawn, the rest stays readable as is. */
internal fun answerBlocks(text: String): List<AnswerBlock> {
    val blocks = mutableListOf<AnswerBlock>()
    var paragraph = mutableListOf<String>()
    fun flush() {
        if (paragraph.isNotEmpty()) blocks += AnswerBlock(AnswerKind.TEXT, styled(paragraph.joinToString("\n")))
        paragraph = mutableListOf()
    }
    for (raw in text.lines()) {
        val line = raw.trimEnd()
        val heading = headingLine.find(line.trim())
        val bullet = bulletLine.find(line)
        val number = numberLine.find(line)
        when {
            line.isBlank() || divider.matches(line.trim()) -> flush()
            heading != null -> {
                flush()
                blocks += AnswerBlock(AnswerKind.HEADING, styled(heading.groupValues[1]))
            }
            bullet != null -> {
                flush()
                val (indent, content) = bullet.destructured
                blocks += AnswerBlock(AnswerKind.ITEM, styled(content), "•", listLevel(indent))
            }
            number != null -> {
                flush()
                val (indent, marker, content) = number.destructured
                blocks += AnswerBlock(AnswerKind.ITEM, styled(content), marker, listLevel(indent))
            }
            else -> paragraph += line.trim()
        }
    }
    flush()
    return blocks
}

private fun listLevel(indent: String): Int = (indent.replace("\t", "  ").length / 2).coerceAtMost(3)

private fun styled(text: String): AnnotatedString = buildAnnotatedString {
    val parts = markdownLink.replace(text, "$1").split("**")
    parts.forEachIndexed { index, part ->
        // An unpaired marker is shown as written.
        if (index % 2 == 1 && index < parts.lastIndex) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
        else append(if (index % 2 == 1) "**$part" else part)
    }
}
