package ru.p10.pdd.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.p10.pdd.ai.AiFailure
import ru.p10.pdd.ai.AiProvider
import ru.p10.pdd.ai.aiPresets
import ru.p10.pdd.ai.check
import ru.p10.pdd.ai.keySteps

private const val KEY_LIMIT = 512

private fun clipboardText(context: Context): String = runCatching {
    context.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
}.getOrNull().orEmpty().trim()

@Composable
internal fun AiSettingsScreen(access: AiAccess, onChanged: () -> Unit, onClose: () -> Unit) {
    var opened by rememberSaveable { mutableStateOf(access.preferred().provider?.name ?: AiProvider.entries.first().name) }
    var server by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize().testTag("ai.settings"), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.statusBarsPadding().navigationBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose) { Text("Назад") }
                    Text("Подключение ИИ", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                }
                Text("Выберите один сервис и подключите свой ключ. Ключ — это пароль к вашему аккаунту в сервисе ИИ. Общего ключа " +
                    "в приложении нет: у каждого водителя свой, с его лимитом и оплатой.")
                Text("Ключ хранится только на этом телефоне в зашифрованном виде и уходит только своему сервису. Никому его не отправляйте.")
                Text("Бесплатно можно начать с Z.ai, GigaChat или OpenRouter.")
                Text("Без ключа тоже можно: задайте вопрос в «Консультанте» и выберите чат DeepSeek, Kimi или Z.ai.")
                AiProvider.entries.forEach { provider ->
                    key(provider) {
                        ProviderCard(provider, access, opened == provider.name,
                            onToggle = { opened = if (opened == provider.name) "" else provider.name }, onChanged = onChanged)
                    }
                }
                TextButton(onClick = { server = !server }) {
                    Text(if (server) "Скрыть «Свой сервер»" else "Свой сервер • для опытных пользователей")
                }
                if (server) OwnServer(access, onChanged)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderCard(provider: AiProvider, access: AiAccess, open: Boolean, onToggle: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val settings = access.settings
    val scope = rememberCoroutineScope()
    val saved = provider in access.configured
    // The typed key stays out of the saved instance state on purpose.
    var draft by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(settings.model(provider)) }
    var address by rememberSaveable { mutableStateOf(settings.address) }
    var steps by rememberSaveable { mutableStateOf(false) }
    var manual by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }

    fun attempt(done: String, action: suspend () -> Unit) {
        busy = true
        message = null
        scope.launch {
            try {
                action()
                failed = false
                message = done
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failed = true
                message = if (failure is AiFailure || failure is IllegalArgumentException) failure.message
                else "Не получилось. Проверьте интернет и повторите."
            } finally {
                busy = false
            }
        }
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Surface(onClick = onToggle, color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(provider.title, style = MaterialTheme.typography.titleMedium)
                    Text(provider.price, style = MaterialTheme.typography.bodySmall)
                }
                Text(if (saved) "Ключ сохранён" else "Нет ключа", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!open) return@OutlinedCard
        Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(provider.note)
            if (!saved || steps) {
                Text("Как подключить", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                keySteps(provider).forEachIndexed { index, step ->
                    Row(Modifier.semantics(mergeDescendants = true) {}) {
                        Text("${index + 1}.", Modifier.padding(end = 8.dp))
                        Text(step)
                    }
                }
            } else TextButton(onClick = { steps = true }) { Text("Как получить новый ключ") }
            val custom = provider == AiProvider.CUSTOM
            if (custom) {
                Text("Готовые адреса", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    aiPresets.forEach { preset ->
                        FilterChip(selected = address == preset.address, enabled = !busy, label = { Text(preset.title) }, colors = choiceColors(),
                            modifier = Modifier.heightIn(min = 48.dp), onClick = { address = preset.address; model = preset.model })
                    }
                }
                aiPresets.find { it.address == address }?.let {
                    Text(it.note)
                    LinkButton("Получить ключ ${it.title}", it.keyPage, external = true)
                }
                OutlinedTextField(address, { address = it.trim().take(300) }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text("Адрес сервиса • https://…/v1") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                OutlinedTextField(model, { model = it.trim().take(120) }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text("Модель • идентификатор") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
            } else LinkButton("Получить ключ на сайте", provider.keyPage, external = true)
            OutlinedTextField(draft, { draft = it.trim().take(KEY_LIMIT) }, Modifier.fillMaxWidth().testTag("ai.key.${provider.name}"),
                enabled = !busy, label = { Text((if (saved) "Новый ключ " else "Ключ ") + if (provider == AiProvider.CUSTOM) "сервиса" else provider.title) },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
            // The clipboard is read only on this tap.
            OutlinedButton(enabled = !busy, onClick = {
                val copied = clipboardText(context)
                failed = copied.isEmpty()
                draft = copied.take(KEY_LIMIT)
                message = if (failed) "Сначала скопируйте ключ на сайте сервиса." else "Ключ вставлен. Теперь сохраните его."
            }) { Text("Вставить ключ") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = {
                    attempt("Сохранено. Нажмите «Проверить ключ», чтобы убедиться, что он работает.") {
                        withContext(Dispatchers.IO) { if (custom) settings.saveCustom(address, model, draft) else settings.saveKey(provider, draft) }
                        draft = ""
                        if (custom) address = settings.address
                        access.prefer(AiService(provider))
                        onChanged()
                    }
                }) { Text(if (custom) "Сохранить" else "Сохранить ключ") }
                if (saved) {
                    // The check uses the saved values, so changed fields are saved first.
                    val current = !custom || address == settings.address && model == settings.model(provider)
                    OutlinedButton(enabled = !busy && current, onClick = {
                        attempt("Ключ работает. Можно задавать вопросы в «Консультанте».") { settings.check(provider) }
                    }) { Text(if (busy) "Проверяем…" else "Проверить ключ") }
                    TextButton(enabled = !busy, onClick = {
                        attempt("Ключ удалён с телефона.") {
                            withContext(Dispatchers.IO) { settings.removeKey(provider) }
                            onChanged()
                        }
                    }) { Text("Удалить ключ", color = MaterialTheme.colorScheme.error) }
                }
            }
            message?.let {
                Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
            if (custom) return@Column
            Text("Модель", style = MaterialTheme.typography.titleSmall)
            fun choose(id: String) {
                try {
                    settings.saveModel(provider, id)
                    model = settings.model(provider)
                    failed = false
                    message = "Выбрана модель $model."
                } catch (invalid: IllegalArgumentException) {
                    failed = true
                    message = invalid.message
                }
            }
            val known = provider.models.map { it.id to it.title }
            val options = if (known.any { it.first == model }) known else known + (model to model)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (id, title) ->
                    FilterChip(selected = id == model, onClick = { choose(id) }, label = { Text(title) }, colors = choiceColors(),
                        modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            OutlinedTextField(manual, { manual = it.trim().take(120) }, Modifier.fillMaxWidth(),
                label = { Text("Другая модель • идентификатор") }, singleLine = true)
            if (manual.isNotEmpty()) OutlinedButton(onClick = { choose(manual); if (!failed) manual = "" }) {
                Text("Выбрать модель")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OwnServer(access: AiAccess, onChanged: () -> Unit) {
    val context = LocalContext.current
    val choices = remember(context) { SearchChoices(context) }
    val scope = rememberCoroutineScope()
    val gateway = access.gateway
    var address by rememberSaveable(gateway?.endpoint) { mutableStateOf(gateway?.endpoint.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(choices.serverModel) }
    var saving by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    Text(if (gateway == null) "Частный сервер поиска не подключён." else "Подключён сервер ${gateway.host}")
    ChoiceChips(serverModels, serverModels.first { it.first == model }, { it.second }) {
        model = it.first
        choices.serverModel = it.first
    }
    OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), enabled = !saving,
        label = { Text("HTTPS-адрес сервера поиска") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
    OutlinedTextField(token, { token = it.take(256) }, Modifier.fillMaxWidth(), enabled = !saving,
        label = { Text("Код доступа к серверу") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !saving, onClick = {
            saving = true
            message = null
            scope.launch {
                message = try {
                    withContext(Dispatchers.IO) { saveSearchGateway(context, address, token) }
                    token = ""
                    access.prefer(AiService(null))
                    onChanged()
                    "Сервер подключён."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (invalid: IllegalArgumentException) {
                    invalid.message
                } catch (_: Exception) {
                    "Не удалось сохранить подключение."
                } finally {
                    saving = false
                }
            }
        }) { Text("Сохранить подключение") }
        if (gateway != null) TextButton(enabled = !saving, onClick = {
            clearSearchGateway(context)
            choices.ownServer = false
            address = ""
            message = "Подключение удалено."
            onChanged()
        }) { Text("Удалить подключение") }
    }
    message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
}
