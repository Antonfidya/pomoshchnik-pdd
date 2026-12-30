package ru.p10.pdd.ui

import android.app.Activity
import android.content.Context
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.p10.pdd.core.DamagedFile
import ru.p10.pdd.core.NotSealedFile
import ru.p10.pdd.core.OwnDocuments
import ru.p10.pdd.core.QuestionKit
import ru.p10.pdd.core.QuestionSetError
import ru.p10.pdd.core.WrongPassword
import ru.p10.pdd.data.Backup
import ru.p10.pdd.data.BackupContent
import ru.p10.pdd.data.CaseRepository
import ru.p10.pdd.data.DocumentError
import ru.p10.pdd.data.DocumentReader
import ru.p10.pdd.data.DriverProfile
import ru.p10.pdd.data.OwnQuestionSet
import ru.p10.pdd.data.PersonalStore
import ru.p10.pdd.data.QuestionSetFiles

private const val FIELD_LIMIT = 300
private const val PASSWORD_LENGTH = 8

@Composable
internal fun rememberPersonal(): PersonalStore? {
    val context = LocalContext.current.applicationContext
    val store by produceState<PersonalStore?>(null, context) { value = PersonalStore.get(context) }
    return store
}

@Composable
private fun Title(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Notice(text: String?, failed: Boolean = false) {
    if (text != null) Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
}

/** The invitation on the home screen. It lies below the actions for a crash and never covers them. */
@Composable
internal fun SetupCard(onOpen: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("setup", Context.MODE_PRIVATE) }
    var hidden by remember { mutableStateOf(prefs.getBoolean("hidden", false)) }
    if (hidden) return
    OutlinedCard(Modifier.fillMaxWidth().testTag("setup")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Настройте приложение под себя", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text("Добавьте машину, подключите ИИ или перенесите данные со старого телефона. Всё по желанию.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen) { Text("Настроить") }
                TextButton(onClick = {
                    prefs.edit { putBoolean("hidden", true) }
                    hidden = true
                }) { Text("Скрыть") }
            }
        }
    }
}

internal class SetupLinks(
    val myData: () -> Unit, val ai: () -> Unit, val sets: () -> Unit, val documents: () -> Unit, val transfer: () -> Unit, val about: () -> Unit,
)

@Composable
internal fun SetupScreen(connected: Boolean, links: SetupLinks) {
    val context = LocalContext.current
    val personal = rememberPersonal()
    val sets by produceState(0, context) { value = withContext(Dispatchers.IO) { QuestionSetFiles(context).list().size } }
    val documents = personal?.documents.orEmpty().size
    Text("Приложение работает и без настройки. Любой шаг можно пропустить и сделать позже в «Профиле».")
    Step("Мои данные и машина", "Сами встанут в черновик извещения о ДТП.",
        if (personal?.profile?.isEmpty == false) "Заполнено" else null, "Заполнить", links.myData)
    Step("ИИ-помощник", "Отвечает на вопросы своими словами. Нужен ваш ключ, есть бесплатные модели.",
        if (connected) "Подключено" else null, "Подключить", links.ai)
    Step("Мои билеты", "Учебные вопросы уже есть. Можно добавить свой набор из файла.",
        if (sets > 0) "Добавлено: $sets" else null, "Добавить", links.sets)
    Step("Мои документы", "Например, правила страховой. ИИ учтёт их в ответе.",
        if (documents > 0) "Добавлено: $documents" else null, "Добавить", links.documents)
    Step("Данные со старого телефона", "Дела, фото и прогресс переносятся одним файлом с паролем.", null, "Перенести", links.transfer)
    TextButton(onClick = links.about) { Text("Что хранится и куда уходит") }
}

@Composable
private fun Step(title: String, text: String, done: String?, action: String, onOpen: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(text)
            if (done != null) Text("✓ $done", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            OutlinedButton(onClick = onOpen, modifier = Modifier.semantics { contentDescription = "${if (done == null) action else "Изменить"}: $title" }) {
                Text(if (done == null) action else "Изменить")
            }
        }
    }
}

@Composable
internal fun MyDataScreen() {
    val store = rememberPersonal() ?: return
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf(store.profile) }
    var failed by remember { mutableStateOf(false) }
    var otherOwner by rememberSaveable { mutableStateOf(profile.owner.isNotBlank()) }
    var erasing by remember { mutableStateOf(false) }
    // The write itself is not cancelled when the screen closes, and writes keep their order.
    fun change(next: DriverProfile) {
        profile = next
        scope.launch {
            failed = try {
                store.save(next)
                false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                true
            }
        }
    }
    Text("Заполните один раз, и в черновике извещения останется нажать «Подставить мои данные». Все поля по желанию.")
    Text("Данные зашифрованы и хранятся только на этом телефоне. ИИ их не получает.", style = MaterialTheme.typography.bodyMedium)
    if (store.unreadable) Notice("Сохранённые данные не читаются. Новые записи заменят их.", failed = true)
    if (failed) Notice("Не сохранилось. Проверьте свободное место на телефоне.", failed = true)
    Title("Водитель")
    Field("Фамилия, имя, отчество", profile.name) { change(profile.copy(name = it)) }
    Field("Дата рождения", profile.birth) { change(profile.copy(birth = it)) }
    Field("Адрес", profile.address) { change(profile.copy(address = it)) }
    Field("Телефон", profile.phone, KeyboardType.Phone) { change(profile.copy(phone = it)) }
    Field("Серия и номер прав", profile.licence) { change(profile.copy(licence = it)) }
    Field("Категории прав", profile.categories) { change(profile.copy(categories = it)) }
    Field("Дата выдачи прав", profile.licenceDate) { change(profile.copy(licenceDate = it)) }
    Field("Документ на право владения", profile.right, hint = "СТС, доверенность или договор") { change(profile.copy(right = it)) }
    Title("Машина")
    Field("Марка и модель", profile.model) { change(profile.copy(model = it)) }
    Field("Госномер", profile.plate) { change(profile.copy(plate = it)) }
    Field("VIN", profile.vin) { change(profile.copy(vin = it)) }
    Field("Серия и номер СТС", profile.certificate) { change(profile.copy(certificate = it)) }
    Toggle("Собственник — другой человек или организация", otherOwner) {
        otherOwner = it
        if (!it) change(profile.copy(owner = "", ownerAddress = ""))
    }
    if (otherOwner) {
        Field("Собственник по СТС", profile.owner) { change(profile.copy(owner = it)) }
        Field("Адрес собственника", profile.ownerAddress) { change(profile.copy(ownerAddress = it)) }
    }
    Title("Страховка")
    Field("Страховая компания", profile.insurer) { change(profile.copy(insurer = it)) }
    Field("Серия и номер полиса ОСАГО", profile.policy) { change(profile.copy(policy = it)) }
    Field("Полис действует до", profile.policyUntil) { change(profile.copy(policyUntil = it)) }
    Toggle("Есть КАСКО", profile.casco) { change(profile.copy(casco = it)) }
    Text("Изменения сохраняются сразу.", style = MaterialTheme.typography.bodySmall)
    if (!profile.isEmpty) TextButton(onClick = { erasing = true }) { Text("Стереть мои данные", color = MaterialTheme.colorScheme.error) }
    if (erasing) Confirm("Стереть мои данные?", "Уже заполненные извещения не изменятся.", "Стереть", { erasing = false }) {
        otherOwner = false
        change(DriverProfile())
    }
}

@Composable
private fun Field(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, hint: String? = null, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.take(FIELD_LIMIT)) }, Modifier.fillMaxWidth(), label = { Text(label) }, maxLines = 3,
        supportingText = hint?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}

@Composable
private fun Toggle(label: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        Switch(on, null)
    }
}

@Composable
private fun Confirm(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { onClose(); onConfirm() }) { Text(action) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } })
}

/** Offers the data of the driver for the empty points of the notice. */
@Composable
internal fun FillNotice(notice: Map<String, String>, onFill: ((Map<String, String>) -> Map<String, String>) -> Unit) {
    val profile = rememberPersonal()?.profile ?: return
    if (profile.isEmpty) {
        Text("Заполните «Профиль» → «Мои данные», и пункты 4–7 можно будет подставить одним нажатием.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val side = notice["14"].orEmpty().trim().uppercase().replace('А', 'A').replace('В', 'B').takeIf { it == "A" || it == "B" }
    val offered = (if (side == null) listOf("A", "B") else listOf(side)).filter { car -> profile.fill(notice, car).size > notice.size }
    if (offered.isEmpty()) return
    if (side == null) Text("Какая машина ваша? Подставятся машина, собственник, водитель и полис. Заполненные пункты не изменятся.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        offered.forEach { car -> Button(onClick = { onFill { profile.fill(it, car) } }) { Text("Мои данные в $car") } }
    }
}

@Composable
internal fun DocumentsScreen() {
    val store = rememberPersonal() ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<String?>(null) }
    fun run(done: String?, action: suspend () -> Unit) {
        busy = true
        message = null
        scope.launch {
            try {
                action()
                failed = false
                message = done
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed = true
                message = (error as? DocumentError)?.message ?: "Не получилось. Попробуйте другой файл или вставьте текст вручную."
            } finally {
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run("Документ добавлен.") {
            val document = DocumentReader.read(context, uri)
            store.change { it + document }
        }
    }
    Text("Добавьте правила страховой, договор или постановление. Когда вы спросите ИИ, он получит подходящие отрывки и сошлётся на документ.")
    Text("Файл хранится на телефоне в зашифрованном виде. При вопросе отрывки уйдут в выбранный сервис ИИ: не добавляйте то, что нельзя показывать.",
        style = MaterialTheme.typography.bodyMedium)
    if (store.unreadable) Notice("Сохранённые документы не читаются. Новые заменят их.", failed = true)
    val full = store.documents.size >= OwnDocuments.MAX_DOCUMENTS
    if (full) Text("Добавлено ${OwnDocuments.MAX_DOCUMENTS} документов, это предел. Удалите ненужный, чтобы добавить новый.")
    Button(enabled = !busy && !full, onClick = { picker.launch(arrayOf("application/pdf", DOCX, "text/plain")) }, modifier = Modifier.fillMaxWidth()) {
        Text("Выбрать PDF, DOCX или TXT")
    }
    OutlinedButton(enabled = !busy && !full, onClick = { typing = !typing }, modifier = Modifier.fillMaxWidth()) {
        Text(if (typing) "Не вставлять текст" else "Вставить текст")
    }
    if (typing) {
        OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth(), label = { Text("Название") }, singleLine = true)
        OutlinedTextField(text, { text = it.take(OwnDocuments.MAX_TEXT) }, Modifier.fillMaxWidth(), label = { Text("Текст документа") }, minLines = 4, maxLines = 10)
        Button(enabled = !busy && !full && text.isNotBlank(), onClick = {
            run("Документ добавлен.") {
                val document = DocumentReader.document(title, text)
                store.change { it + document }
                title = ""
                text = ""
                typing = false
            }
        }) { Text("Сохранить документ") }
    }
    if (busy) CircularProgressIndicator(Modifier.semantics { contentDescription = "Читаем документ" })
    Notice(message, failed)
    store.documents.forEach { document ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(document.title, style = MaterialTheme.typography.titleMedium)
                Text("${pages(document.text.length)} • добавлен ${DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.forLanguageTag("ru")).format(Date(document.addedAt))}",
                    style = MaterialTheme.typography.bodyMedium)
                Toggle("Использовать в ответах ИИ", document.useInAi) { on ->
                    run(null) { store.change { list -> list.map { if (it.id == document.id) it.copy(useInAi = on) else it } } }
                }
                TextButton(onClick = { removing = document.id }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    removing?.let { id ->
        Confirm("Удалить документ?", "С телефона он исчезнет, исходный файл останется.", "Удалить", { removing = null }) {
            run("Документ удалён.") { store.change { list -> list.filter { it.id != id } } }
        }
    }
}

private const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

private fun pages(length: Int) = "Около " + counted((length / 1800).coerceAtLeast(1), "страницы", "страниц", "страниц")

private const val SAMPLE = """Кто уступает дорогу на перекрёстке равнозначных дорог?
- Тот, кто приближается справа
+ Тот, к кому приближаются справа
! Пункт 13.11 ПДД

Можно ли обгонять на пешеходном переходе?
+ Нет
- Да, если пешеходов нет"""

@Composable
internal fun SetsScreen(onOpen: () -> Unit) {
    val context = LocalContext.current
    val files = remember(context) { QuestionSetFiles(context) }
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val sets by produceState(emptyList<OwnQuestionSet>(), version) { value = withContext(Dispatchers.IO) { files.list() } }
    var busy by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<OwnQuestionSet?>(null) }
    fun run(action: suspend () -> String) {
        busy = true
        message = null
        scope.launch {
            try {
                message = action()
                failed = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed = true
                message = (error as? QuestionSetError)?.message ?: "Файл не читается. Проверьте его и свободное место на телефоне."
            } finally {
                busy = false
                version++
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            val added = files.add(uri)
            LearningStore.get(context).update { it.copy(source = added.id) }
            "Набор «${added.book.title}» добавлен и выбран в «Обучении»."
        }
    }
    Text("Добавьте свои вопросы: от автошколы, инструктора или собственные. По ним работают билеты, ошибки и личные билеты.")
    Text("Добавляйте только то, чем вам разрешено пользоваться. Ответы в чужом наборе приложение не проверяет.", style = MaterialTheme.typography.bodyMedium)
    Button(enabled = !busy, onClick = { picker.launch(arrayOf("text/plain", "application/json", "application/zip", "application/octet-stream")) },
        modifier = Modifier.fillMaxWidth()) { Text("Выбрать файл с вопросами") }
    if (busy) CircularProgressIndicator(Modifier.semantics { contentDescription = "Читаем набор" })
    Notice(message, failed)
    Expander("Как подготовить файл") {
        Text("Подойдёт обычный текстовый файл TXT. Сначала вопрос, под ним ответы: верный со знаком «+», остальные с «-». После «!» можно написать пояснение. Между вопросами оставьте пустую строку.")
        OutlinedCard(Modifier.fillMaxWidth()) { Text(SAMPLE, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium) }
        var copied by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { copied = copyText(context, "Образец вопросов", SAMPLE) }) { Text(if (copied) "Образец скопирован" else "Скопировать образец") }
        Text("Каждые 20 вопросов станут билетом. Экзамен появится, когда есть хотя бы один полный билет.")
        Text("Вопросы с рисунками: архив ZIP с одним файлом JSON и рисунками. Формат описан в файле docs/QUESTION_SETS.md в исходном коде.", style = MaterialTheme.typography.bodyMedium)
    }
    if (sets.isNotEmpty()) Title("Добавленные наборы")
    sets.forEach { set ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(set.book.title, style = MaterialTheme.typography.titleMedium)
                Text(counted(set.book.kits.sumOf { it.questions.size }, "вопрос", "вопроса", "вопросов"))
                Row {
                    TextButton(enabled = !busy, onClick = {
                        scope.launch {
                            LearningStore.get(context).update { it.copy(source = set.id) }
                            onOpen()
                        }
                    }) { Text("Открыть") }
                    TextButton(enabled = !busy, onClick = { removing = set }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    removing?.let { set ->
        Confirm("Удалить набор «${set.book.title}»?", "Прогресс и ошибки по нему тоже удалятся.", "Удалить", { removing = null }) {
            run {
                files.remove(set.id)
                LearningStore.get(context).update { progress ->
                    progress.without(set.book.kits.map(QuestionKit::id).toSet()).let { if (it.source == set.id) it.copy(source = "") else it }
                }
                "Набор удалён."
            }
        }
    }
}

/** A copy may take minutes, so the work outlives the screen. */
private object Transfers {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var busy by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    var failed by mutableStateOf(false)
    var found by mutableStateOf<BackupContent?>(null)

    fun run(title: String, action: suspend () -> String?) {
        if (busy != null) return
        busy = title
        message = null
        scope.launch {
            try {
                message = action()
                failed = false
            } catch (error: Exception) {
                failed = true
                message = when (error) {
                    is WrongPassword, is NotSealedFile, is DamagedFile -> error.message + "."
                    else -> "Не получилось: ${error.message ?: "проверьте файл и свободное место"}."
                }
            } finally {
                busy = null
            }
        }
    }
}

@Composable
internal fun TransferScreen(repository: CaseRepository) {
    val context = LocalContext.current
    val backup = remember(context, repository) { Backup(context, repository) }
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    val busy = Transfers.busy != null
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        when {
            uri == null -> Unit
            password.length < PASSWORD_LENGTH -> {
                Transfers.failed = true
                Transfers.message = "Пароль не сохранился, пока вы выбирали место. Введите его и создайте файл ещё раз."
            }
            else -> {
                val chosen = password
                Transfers.run("Собираем файл") {
                    backup.write(uri, chosen, LearningStore.get(context).progress)
                    password = ""
                    repeated = ""
                    "Файл готов. Перенесите его на новый телефон и откройте на этом же экране."
                }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            source = uri.toString()
            Transfers.found = null
            Transfers.message = null
        }
    }
    Text("Все ваши данные собираются в один файл с паролем: дела и фото, мои данные, документы, свои билеты, прогресс и оформление. Ключи ИИ в файл не попадают, на новом телефоне введите их заново.")
    Transfers.busy?.let {
        Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator()
            Text("$it. Не закрывайте приложение.")
        }
    }
    Notice(Transfers.message, Transfers.failed)
    Title("Создать файл")
    Text("Придумайте пароль от $PASSWORD_LENGTH символов и запишите его. Без него файл не откроет никто, восстановить пароль нельзя.")
    Password("Пароль", password) { password = it }
    Password("Пароль ещё раз", repeated) { repeated = it }
    val problem = when {
        password.isEmpty() || repeated.isEmpty() -> null
        password.length < PASSWORD_LENGTH -> "Пароль короче $PASSWORD_LENGTH символов."
        password != repeated -> "Пароли не совпадают."
        else -> null
    }
    Notice(problem, failed = true)
    Button(enabled = !busy && password.length >= PASSWORD_LENGTH && password == repeated, modifier = Modifier.fillMaxWidth(),
        onClick = { saver.launch("pomoshchnik-pdd-${LocalDate.now()}.p10") }) { Text("Создать файл переноса") }
    Title("Открыть файл")
    OutlinedButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
        Text(if (source == null) "Выбрать файл переноса" else "Выбрать другой файл")
    }
    source?.let { address ->
        val uri = address.toUri()
        val found = Transfers.found
        Password("Пароль файла", opening) {
            opening = it
            Transfers.found = null
        }
        if (found == null) Button(enabled = !busy && opening.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
            val chosen = opening
            Transfers.run("Проверяем файл") {
                Transfers.found = backup.check(uri, chosen)
                null
            }
        }) { Text("Проверить файл") }
        else {
            Text("Файл от ${DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.forLanguageTag("ru")).format(Date(found.createdAt))}. Дел: ${found.cases.size}, фото: ${found.cases.sumOf { it.evidence.size }}, " +
                "документов: ${found.documents.size}, наборов вопросов: ${found.sets.size}.")
            Button(enabled = !busy && opening.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = { confirming = true }) { Text("Перенести на этот телефон") }
        }
        if (confirming) Confirm("Перенести данные?", "Дела, документы и билеты добавятся к тем, что уже есть. «Мои данные», прогресс обучения, план ДТП и оформление на этом телефоне заменятся данными из файла.",
            "Перенести", { confirming = false }) {
            val chosen = opening
            Transfers.run("Переносим данные") {
                val store = LearningStore.get(context)
                val added = backup.restore(uri, chosen) { progress -> store.update { progress } }
                opening = ""
                source = null
                Transfers.found = null
                // Settings are read when the screen is created.
                (context as? Activity)?.recreate()
                "Готово. Новых дел: $added. Если пользовались ИИ, введите ключ заново."
            }
        }
    }
}

@Composable
private fun Password(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.take(200)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
}

@Composable
internal fun AboutScreen() {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    Text("Версия $version")
    Title("Что хранится на телефоне")
    Text("Дела о ДТП, фото, мои данные, документы и ключи ИИ зашифрованы. Прогресс обучения, свои билеты и оформление лежат в закрытой папке приложения. Регистрации нет, у разработчиков нет доступа к вашим данным, рекламы и счётчиков нет.")
    Text("Если удалить приложение, данные пропадут. Перед этим сделайте файл переноса.")
    Title("Что уходит в интернет")
    Text("• Вопрос ИИ, дата, документ и отрывки из ваших документов — в тот сервис, который вы подключили.")
    Text("• Запрос поиска — в выбранную поисковую систему.")
    Text("• Диктовка — в службу распознавания речи вашего телефона.")
    Text("• Ссылки, проверка редакции законов и чаты на сайтах открываются с этих сайтов.")
    Text("Без этих действий приложение работает без интернета.")
    Title("Чему можно верить")
    Text("Приложение не связано с Госавтоинспекцией, МВД и страховыми. Тексты законов сохранены на дату, указанную рядом с ними: перед спором сверяйте действующую редакцию.")
    Text("Подсказки и ответы ИИ не заменяют юриста. Раздел о первой помощи не заменяет курсы: при пострадавших звоните 112 и делайте то, что скажет диспетчер.")
    Text("Учебные вопросы приложения не являются экзаменационными билетами.")
}
