package ru.p10.pdd.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import ru.p10.pdd.core.QuestionBook
import ru.p10.pdd.core.QuestionSetError
import ru.p10.pdd.core.QuestionSets
import ru.p10.pdd.core.TextFiles
import ru.p10.pdd.core.readLimited

class OwnQuestionSet(val id: String, val book: QuestionBook)

/** Sets of questions added by the user: a folder with the questions and the pictures for each. */
class QuestionSetFiles(context: Context) {
    private val app = context.applicationContext
    val directory = File(app.filesDir, "question-sets")

    fun list(): List<OwnQuestionSet> = directory.listFiles().orEmpty().filter { ID.matches(it.name) }.sortedBy(File::lastModified).mapNotNull { folder ->
        runCatching { OwnQuestionSet(folder.name, json.decodeFromString<QuestionBook>(File(folder, BOOK).readText())) }.getOrNull()
    }

    /** [reference] is «set/name», see [parse]. */
    fun picture(reference: String): File = File(directory, reference.substringBefore('/') + "/$PICTURES/" + reference.substringAfter('/'))

    suspend fun add(uri: Uri): OwnQuestionSet = withContext(Dispatchers.IO) {
        val name = fileName(app, uri)
        val input = app.contentResolver.openInputStream(uri) ?: throw QuestionSetError("Файл не открылся.")
        input.buffered().use { source ->
            source.mark(4)
            val zip = source.read() == 'P'.code && source.read() == 'K'.code
            source.reset()
            write { folder ->
                if (zip) parse(folder, name, unpack(ZipInputStream(source), folder))
                else parse(folder, name, TextFiles.decode(source.readLimited(MAX_TEXT, name)))
            }
        }
    }

    /** The folder appears under its name only when it is complete. */
    private fun write(fill: (File) -> QuestionBook): OwnQuestionSet {
        val id = "my" + UUID.randomUUID().toString().take(8)
        val fresh = File(directory, "$id.new")
        try {
            if (!File(fresh, PICTURES).mkdirs()) throw IOException("Нет места для набора")
            val book = fill(fresh)
            File(fresh, BOOK).writeText(json.encodeToString(QuestionBook.serializer(), book))
            if (!fresh.renameTo(File(directory, id))) throw IOException("Набор не сохранился")
            return OwnQuestionSet(id, book)
        } finally {
            fresh.deleteRecursively()
        }
    }

    private fun parse(folder: File, name: String, content: String): QuestionBook {
        val id = folder.name.removeSuffix(".new")
        val book = QuestionSets.parse(id, name.substringBeforeLast('.'), content, LocalDate.now().toString())
        return book.copy(kits = book.kits.map { kit ->
            kit.copy(questions = kit.questions.map { question ->
                val picture = question.picture.substringAfterLast('/')
                when {
                    picture.isEmpty() -> question
                    PICTURE.matches(picture) && File(folder, "$PICTURES/$picture").exists() -> question.copy(picture = "$id/$picture")
                    else -> throw QuestionSetError("Билет ${question.ticket}, вопрос ${question.number}: в архиве нет рисунка «$picture».")
                }
            })
        })
    }

    /** Folders inside the archive are ignored, so a name can never lead out of [folder]. */
    private fun unpack(zip: ZipInputStream, folder: File): String {
        var content: String? = null
        var total = 0L
        var count = 0
        for (entry in generateSequence(zip::getNextEntry)) {
            val name = entry.name.substringAfterLast('/')
            if (entry.isDirectory || name.startsWith(".") || "__MACOSX" in entry.name) continue
            if (++count > MAX_FILES) throw QuestionSetError("В архиве слишком много файлов.")
            val extension = name.substringAfterLast('.').lowercase()
            if (extension == "json" || extension == "txt") {
                if (content != null) throw QuestionSetError("В архиве должен быть один файл с вопросами.")
                content = TextFiles.decode(zip.readLimited(MAX_TEXT, name))
            } else if (PICTURE.matches(name)) {
                val bytes = zip.readLimited(MAX_PICTURE, name)
                total += bytes.size
                if (total > MAX_TOTAL) throw QuestionSetError("Рисунки занимают больше 200 МБ.")
                File(folder, "$PICTURES/$name").writeBytes(bytes)
            }
        }
        return content ?: throw QuestionSetError("В архиве нет файла с вопросами (JSON или TXT).")
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        require(ID.matches(id))
        val folder = File(directory, id)
        val gone = File(directory, "$id.new")
        if (folder.renameTo(gone)) gone.deleteRecursively()
    }

    internal companion object {
        const val BOOK = "book.json"
        const val PICTURES = "pictures"
        val ID = Regex("""my[0-9a-f]{8}""")
        val PICTURE = Regex("""[\p{L}\p{N}_ ()-][\p{L}\p{N}_. ()-]{0,120}\.(?i:jpe?g|png|webp|gif)""")
        private const val MAX_TEXT = 20 * 1024 * 1024
        private const val MAX_PICTURE = 5 * 1024 * 1024
        private const val MAX_TOTAL = 200L * 1024 * 1024
        private const val MAX_FILES = 6_000
        private val json = Json { ignoreUnknownKeys = true }
    }
}
