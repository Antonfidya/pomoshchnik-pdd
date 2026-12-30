package ru.p10.pdd.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.net.URLEncoder

internal enum class SearchMode(val label: String) { LOCAL("Офлайн"), AI("ИИ"), WEB("Интернет") }

internal enum class SearchEngine(val title: String, val address: String) {
    YANDEX("Яндекс", "https://yandex.ru/search/?text="),
    GOOGLE("Google", "https://www.google.com/search?q="),
}

private val officialSites = listOf("pravo.gov.ru", "government.ru", "mos.ru", "мвд.рф")

internal fun webSearchUri(
    query: String, date: String, document: String, officialOnly: Boolean, engine: SearchEngine = SearchEngine.YANDEX,
): String {
    val either = if (engine == SearchEngine.YANDEX) " | " else " OR "
    val sites = if (officialOnly) officialSites.joinToString(either, "(", ")") { "site:$it" } else ""
    val terms = listOf(query.trim(), document.trim(), date.trim(), sites).filter(String::isNotBlank).joinToString(" ")
    return engine.address + URLEncoder.encode(terms, "UTF-8")
}

internal const val SEARCH_PREFS = "search"

/** Remembers the chosen source of each search page, the web engine and the AI service. */
internal class SearchChoices(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(SEARCH_PREFS, Context.MODE_PRIVATE)

    fun mode(page: Page): SearchMode? = SearchMode.entries.find { it.name == prefs.getString("mode-${page.name}", null) }
    fun saveMode(page: Page, mode: SearchMode) = prefs.edit { putString("mode-${page.name}", mode.name) }

    var engine: SearchEngine
        get() = SearchEngine.entries.find { it.name == prefs.getString("engine", null) } ?: SearchEngine.YANDEX
        set(value) = prefs.edit { putString("engine", value.name) }

    var ownServer: Boolean
        get() = prefs.getBoolean("own-server", false)
        set(value) = prefs.edit { putBoolean("own-server", value) }

    var serverModel: String
        get() = prefs.getString("server-model", null)?.takeIf { id -> serverModels.any { it.first == id } }
            ?: serverModels.first().first
        set(value) = prefs.edit { putString("server-model", value) }
}

/** The standard selected tone almost merges with the sand background. */
@Composable
internal fun choiceColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
)

@Composable
internal fun <T> ChoiceChips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) },
                label = { Text(label(option)) }, colors = choiceColors(), modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}

@Composable
internal fun WebResults(query: String, date: String, document: String, engine: SearchEngine, chooser: @Composable () -> Unit) {
    val links = LocalLinks.current
    var started by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    fun search(officialOnly: Boolean) {
        failed = !links.open(webSearchUri(query, date, document, officialOnly, engine))
    }
    LaunchedEffect(Unit) {
        if (!started) {
            started = true
            search(false)
        }
    }
    Text("Поиск в интернете", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    chooser()
    Text("Запрос получит ${engine.title}. Страница откроется внутри приложения.", style = MaterialTheme.typography.bodySmall)
    if (failed) Text("Не удалось открыть поиск.", color = MaterialTheme.colorScheme.error)
    OutlinedButton(onClick = { search(false) }) { Text("Открыть результаты поиска") }
    TextButton(onClick = { search(true) }) { Text("Официальные сайты") }
}
