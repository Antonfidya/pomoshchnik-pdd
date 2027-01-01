package ru.p10.pdd.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.p10.pdd.core.BlockKind
import ru.p10.pdd.core.TextbookBlock
import ru.p10.pdd.core.TextbookCheck
import ru.p10.pdd.core.TextbookTopic

/** Every word of the topic, for the search by the contents. */
private fun TextbookTopic.words(): List<String> = plainWords((listOf(title, summary) + sections.flatMap { section ->
    listOf(section.title) + section.blocks.flatMap { listOf(it.title, it.text) + it.items }
}).joinToString(" "))

/** The cover of the topic: it sets the mood, the rules are in the text and the schemes. */
internal val TextbookTopic.picture: String get() = "learn/covers/$id.webp"

internal fun List<TextbookTopic>.search(query: String): List<TextbookTopic> {
    val terms = searchTerms(query)
    if (terms.isEmpty()) return this
    val (named, other) = partition { topic -> plainWords(topic.title).let { title -> terms.all(title::hasTerm) } }
    return named + other.filter { topic -> topic.words().let { words -> terms.all(words::hasTerm) } }
}

@Composable
internal fun TopicList(topics: List<TextbookTopic>, read: Set<String>, onOpen: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(topics, query) { topics.search(query) }
    LazyColumn(Modifier.fillMaxSize().testTag("topics"), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterField(query, "Найти в учебнике") { query = it }
            Text("Прочитано ${topics.count { it.id in read }} из ${topics.size}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
            if (found.isEmpty()) Text("Такой темы нет. Попробуйте другое слово.", Modifier.padding(top = 8.dp))
        }
        items(found, key = TextbookTopic::id) { topic ->
            OutlinedCard(onClick = { onOpen(topic.id) }, modifier = Modifier.fillMaxWidth()) {
                AssetPicture(topic.picture, null, Modifier.fillMaxWidth().aspectRatio(3f))
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${topic.order}. ${topic.title}", style = MaterialTheme.typography.titleMedium)
                    Text(topic.summary, style = MaterialTheme.typography.bodyMedium)
                    Text("${topic.minutes} мин" + if (topic.id in read) " • ✓ прочитано" else "", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
internal fun TopicScreen(topic: TextbookTopic, topics: List<TextbookTopic>, read: Boolean, onRead: (Boolean) -> Unit, onOpen: (String) -> Unit, onClose: () -> Unit) {
    BackHandler { onClose() }
    key(topic.id) {
        LazyColumn(Modifier.widthIn(max = 620.dp).fillMaxSize().testTag("topic"), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                TextButton(onClick = onClose) { Text("Назад") }
                AssetPicture(topic.picture, null, Modifier.fillMaxWidth().aspectRatio(SCENE_RATIO).clip(RoundedCornerShape(16.dp)))
                Text(topic.title, Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(topic.summary, Modifier.padding(top = 4.dp))
            }
            topic.sections.forEachIndexed { index, section ->
                item(key = "section-$index") {
                    Text(section.title, Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                }
                itemsIndexed(section.blocks, key = { place, _ -> "block-$index-$place" }) { _, block -> Block(block) }
            }
            item {
                Text("Проверьте себя", Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text("Учебные вопросы к теме. Они не из официальных билетов.", style = MaterialTheme.typography.bodySmall)
            }
            itemsIndexed(topic.checks, key = { place, _ -> "check-$place" }) { place, check -> Check(place + 1, check) }
            item {
                val place = topics.indexOf(topic)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (read) OutlinedButton(onClick = { onRead(false) }, modifier = Modifier.fillMaxWidth()) { Text("Снять отметку «прочитано»") }
                    else Button(onClick = { onRead(true) }, modifier = Modifier.fillMaxWidth()) { Text("Отметить прочитанной") }
                    topics.getOrNull(place + 1)?.let { next ->
                        OutlinedButton(onClick = { onOpen(next.id) }, modifier = Modifier.fillMaxWidth()) { Text("Дальше: ${next.title}") }
                    }
                    Text("Учебник объясняет правила простыми словами. Точный текст — в пунктах ПДД.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun Block(block: TextbookBlock) {
    when (block.kind) {
        BlockKind.TEXT -> Body(block)
        BlockKind.LIST -> Body(block)
        BlockKind.RULE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Note("Правило", block)
            block.points.forEach { RulePoint(it) }
        }
        BlockKind.LIFE -> Note("Случай из жизни", block)
        BlockKind.MISTAKE -> Note("Частая ошибка", block, warning = true)
        BlockKind.ADVICE -> Note("Совет, а не требование закона", block)
        BlockKind.SIGNS -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Body(block)
            Signs(block.signs)
        }
        BlockKind.SCENE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LessonScene(block.scene)
            Body(block)
        }
    }
    if (block.kind != BlockKind.RULE && block.points.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { block.points.forEach { RulePoint(it) } }
    }
}

@Composable
private fun Body(block: TextbookBlock) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (block.title.isNotEmpty()) Text(block.title, style = MaterialTheme.typography.titleMedium)
    if (block.text.isNotEmpty()) Text(block.text)
    block.items.forEach { item ->
        Row {
            Text("•", Modifier.width(16.dp))
            Text(item)
        }
    }
}

@Composable
private fun Note(label: String, block: TextbookBlock, warning: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(Modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor = colors.surface, contentColor = colors.onSurface)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = if (warning) colors.error else colors.primary)
            Body(block)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Signs(numbers: List<String>) {
    val book = rememberReferences()?.getOrNull()?.signs
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        numbers.forEach { number ->
            Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SignPicture(number, Modifier.size(72.dp))
                Text(number, style = MaterialTheme.typography.labelLarge)
                Text(book?.sign(number)?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Check(number: Int, check: TextbookCheck) {
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$number. ${check.question}", style = MaterialTheme.typography.titleMedium)
        check.options.forEachIndexed { index, option ->
            OptionCard(index, option, selected = chosen == index, verdict = chosen?.let { index == check.answer }, enabled = chosen == null) { chosen = index }
        }
        if (chosen != null) {
            Text(check.why)
            check.points.forEach { RulePoint(it) }
            TextButton(onClick = { chosen = null }) { Text("Ответить ещё раз") }
        }
    }
}
