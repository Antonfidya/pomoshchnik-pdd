package ru.p10.pdd.ui

import android.content.Context
import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import ru.p10.pdd.core.LearningProgress
import ru.p10.pdd.core.PlainQuestion
import ru.p10.pdd.core.Question
import ru.p10.pdd.core.QuestionBook
import ru.p10.pdd.core.QuestionKit
import ru.p10.pdd.core.QuestionSets
import ru.p10.pdd.core.TextbookTopic
import ru.p10.pdd.data.QuestionSetFiles

private val json = Json { ignoreUnknownKeys = true }

/** One file with the progress. A new copy replaces the old one only after it is fully written. */
internal class ProgressFile(private val file: File) {
    /** An unreadable file is kept aside, so that nothing is overwritten silently. */
    fun read(): LearningProgress {
        if (!file.exists()) return LearningProgress()
        return try {
            json.decodeFromString(file.readText())
        } catch (_: SerializationException) {
            file.renameTo(File(file.path + ".broken"))
            LearningProgress()
        }
    }

    fun write(progress: LearningProgress) {
        val fresh = File(file.path + ".new")
        fresh.outputStream().use {
            it.write(json.encodeToString(LearningProgress.serializer(), progress).toByteArray())
            it.fd.sync()
        }
        Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}

/** Progress of learning on this phone. Changes are visible at once and are written in their order. */
internal class LearningStore private constructor(private val file: ProgressFile) {
    var progress by mutableStateOf(LearningProgress())
        private set
    var failed by mutableStateOf(false)
        private set
    private val writer = Executors.newSingleThreadExecutor()

    fun update(edit: (LearningProgress) -> LearningProgress) {
        val next = edit(progress)
        if (next == progress) return
        progress = next
        writer.execute {
            failed = try {
                file.write(next)
                false
            } catch (_: IOException) {
                true
            }
        }
    }

    companion object {
        private val lock = Mutex()
        private var store: LearningStore? = null

        suspend fun get(context: Context): LearningStore = lock.withLock {
            store ?: withContext(Dispatchers.IO) {
                val file = ProgressFile(File(context.applicationContext.filesDir, "learning.json"))
                LearningStore(file).also { it.progress = file.read() }
            }.also { store = it }
        }
    }
}

/** One set of questions: of the app or added by the user. The first one opens until the user chooses another. */
internal class QuestionSource(val id: String, val book: QuestionBook)

internal class LearningData(val sources: List<QuestionSource>, val topics: List<TextbookTopic>, val store: LearningStore) {
    /** Sets have different names of kits, so an attempt finds its kit without knowing the set. */
    fun kit(id: String): QuestionKit? = sources.firstNotNullOfOrNull { it.book.kit(id) }

    fun chosen(): QuestionSource? = sources.find { it.id == store.progress.source } ?: sources.firstOrNull()
}

internal object LearningLibrary {
    private val lock = Mutex()
    private var topics: List<TextbookTopic>? = null
    private var built: List<QuestionSource>? = null

    /** Tests put a small synthetic set here. */
    @VisibleForTesting
    @Volatile
    var substitute: QuestionBook? = null

    suspend fun load(context: Context): LearningData {
        val assets = context.assets
        val own = lock.withLock {
            withContext(Dispatchers.IO) {
                if (topics == null) topics = assets.list("learn/topics").orEmpty().sorted().map { name ->
                    json.decodeFromString<TextbookTopic>(assets.text("learn/topics/$name"))
                }
                if (built == null) built = listOfNotNull(training(assets))
                QuestionSetFiles(context).list().map { QuestionSource(it.id, it.book) }
            }
        }
        val sources = substitute?.let { listOf(QuestionSource("test", it)) } ?: (built.orEmpty() + own)
        val store = LearningStore.get(context)
        if (sources.isNotEmpty()) store.update { progress ->
            progress.matching(sources.first().book.copy(kits = sources.flatMap { it.book.kits }))
        }
        return LearningData(sources, topics.orEmpty(), store)
    }

    private fun training(assets: AssetManager): QuestionSource? {
        val tickets = assets.list("learn/training").orEmpty().sorted().map { json.decodeFromString<List<PlainQuestion>>(assets.text("learn/training/$it")) }
        return if (tickets.isEmpty()) null else QuestionSource(QuestionSets.TRAINING, QuestionSets.training(tickets))
    }

    private fun AssetManager.text(name: String): String = open(name).bufferedReader().use { it.readText() }
}

/** The topic that explains the points of the question; without an exact point, the one about the same section of the rules. */
internal fun List<TextbookTopic>.about(question: Question): TextbookTopic? {
    fun best(match: (String) -> Boolean) = map { topic ->
        topic to topic.sections.sumOf { section -> section.blocks.sumOf { block -> block.points.count(match) } }
    }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    val sections = question.points.map { it.substringBefore('.') }
    return best { it in question.points } ?: best { it.substringBefore('.') in sections }
}

/** A picture of a question. The question itself tells what to look for. */
@Composable
internal fun QuestionPicture(question: Question, modifier: Modifier = Modifier) {
    if (question.picture.isEmpty()) return
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, question.picture) {
        value = withContext(Dispatchers.IO) {
            runCatching { QuestionSetFiles(context).picture(question.picture).inputStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
        }
    }
    bitmap?.let { Image(it, "Рисунок к вопросу ${question.number}", modifier, contentScale = ContentScale.FillWidth) }
}
