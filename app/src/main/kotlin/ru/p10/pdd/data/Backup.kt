package ru.p10.pdd.data

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.p10.pdd.core.AccidentDraft
import ru.p10.pdd.core.DamagedFile
import ru.p10.pdd.core.LearningProgress
import ru.p10.pdd.core.SealedFile
import ru.p10.pdd.core.UserDocument
import ru.p10.pdd.core.readLimited

@Serializable
data class CaseCopy(val draft: AccidentDraft, val evidence: List<EvidenceAsset>, val events: List<CaseEvent>)

@Serializable
data class BackupContent(
    val version: Int = VERSION,
    val createdAt: Long,
    val cases: List<CaseCopy>,
    val learning: LearningProgress,
    val profile: DriverProfile,
    val documents: List<UserDocument>,
    val sets: List<String>,
    /** Values of the chosen settings by the name of their file. Numbers are «i:» and «l:», texts «s:», lists «t:». */
    val settings: Map<String, Map<String, String>>,
) {
    companion object { const val VERSION = 1 }
}

/**
 * Everything of the user in one file closed with a password, for a new phone. AI keys are left out on purpose.
 * The first entry holds all texts, the rest are photos and the sets of questions.
 */
class Backup(context: Context, private val repository: CaseRepository) {
    private val app = context.applicationContext
    private val sets = QuestionSetFiles(app)

    suspend fun write(target: Uri, password: String, learning: LearningProgress) = withContext(Dispatchers.IO) {
        val personal = PersonalStore.get(app)
        if (personal.unreadable) throw IOException("Ваши данные на этом телефоне не читаются, копия была бы неполной.")
        val cases = repository.copies()
        val owned = sets.list().map(OwnQuestionSet::id)
        val content = BackupContent(createdAt = System.currentTimeMillis(), cases = cases, learning = learning, profile = personal.profile,
            documents = personal.documents, sets = owned, settings = SETTINGS.associateWith(::settings))
        val output = app.contentResolver.openOutputStream(target, "wt") ?: throw IOException("Файл не открылся")
        output.use { file ->
            ZipOutputStream(SealedFile.seal(file.buffered(), password)).use { zip ->
                zip.setLevel(1)
                zip.putNextEntry(ZipEntry(CONTENT))
                zip.write(json.encodeToString(BackupContent.serializer(), content).encodeToByteArray())
                for (asset in cases.flatMap(CaseCopy::evidence)) {
                    zip.putNextEntry(ZipEntry(IMAGES + asset.id))
                    zip.write(repository.original(asset))
                }
                for (id in owned) File(sets.directory, id).walk().filter(File::isFile).forEach { source ->
                    zip.putNextEntry(ZipEntry("$SETS$id/" + source.relativeTo(File(sets.directory, id)).invariantSeparatorsPath))
                    source.inputStream().use { it.copyTo(zip) }
                }
            }
        }
    }

    /** Reads the file to its end, so that a damaged copy is refused before anything is changed. */
    suspend fun check(source: Uri, password: String): BackupContent = withContext(Dispatchers.IO) {
        val images = mutableSetOf<String>()
        val content = read(source, password) { name, stream ->
            if (name.startsWith(IMAGES)) images += name.removePrefix(IMAGES)
            stream.copyTo(NOWHERE)
        }
        if (!images.containsAll(content.cases.flatMap(CaseCopy::evidence).map(EvidenceAsset::id))) throw DamagedFile()
        content
    }

    /** Cases, documents and sets are added to those on the phone; progress, the data of the driver and settings are replaced. */
    suspend fun restore(source: Uri, password: String, learning: (LearningProgress) -> Unit): Int = withContext(Dispatchers.IO + NonCancellable) {
        val content = check(source, password)
        val known = sets.list().map(OwnQuestionSet::id).toSet()
        val fresh = content.sets.filter { QuestionSetFiles.ID.matches(it) && it !in known }
        val folders = fresh.associateWith { File(sets.directory, "$it.new").apply { deleteRecursively(); File(this, QuestionSetFiles.PICTURES).mkdirs() } }
        try {
            val added = repository.restore(content.cases) { save ->
                read(source, password) { name, stream ->
                    if (name.startsWith(IMAGES)) save(name.removePrefix(IMAGES), stream.readLimited(EvidenceImages.MAX_BYTES, name))
                    else if (name.startsWith(SETS)) {
                        val (id, file) = name.removePrefix(SETS).split('/', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                        val picture = file.removePrefix(QuestionSetFiles.PICTURES + "/")
                        val folder = folders[id]
                        if (folder != null && (file == QuestionSetFiles.BOOK || QuestionSetFiles.PICTURE.matches(picture))) {
                            File(folder, file).outputStream().use(stream::copyTo)
                        }
                    }
                }
            }
            folders.forEach { (id, folder) -> if (!folder.renameTo(File(sets.directory, id))) throw IOException("Нет места для наборов вопросов") }
            val personal = PersonalStore.get(app)
            if (!content.profile.isEmpty) personal.save(content.profile)
            personal.change { old -> old + content.documents.filter { document -> old.none { it.id == document.id } } }
            if (content.learning != LearningProgress()) withContext(Dispatchers.Main) { learning(content.learning) }
            content.settings.filterKeys(SETTINGS::contains).forEach { (name, values) -> if (values.isNotEmpty()) settings(name, values) }
            added
        } finally {
            folders.values.forEach(File::deleteRecursively)
        }
    }

    private fun read(source: Uri, password: String, entry: (String, InputStream) -> Unit): BackupContent {
        val input = app.contentResolver.openInputStream(source) ?: throw IOException("Файл не открылся")
        input.buffered().use { file ->
            SealedFile.open(file, password).use { opened ->
                val zip = ZipInputStream(opened)
                if (zip.nextEntry?.name != CONTENT) throw DamagedFile()
                val content = try {
                    json.decodeFromString<BackupContent>(zip.readLimited(MAX_CONTENT, CONTENT).decodeToString())
                } catch (_: SerializationException) {
                    throw DamagedFile()
                }
                if (content.version > BackupContent.VERSION) throw IOException("Файл сделан в более новой версии приложения. Сначала обновите его.")
                generateSequence(zip::getNextEntry).forEach { entry(it.name, zip) }
                // The end of the archive is not the end of the file: a cut tail is noticed only there.
                opened.copyTo(NOWHERE)
                return content
            }
        }
    }

    private fun settings(name: String): Map<String, String> = app.getSharedPreferences(name, Context.MODE_PRIVATE).all.mapNotNull { (key, value) ->
        when (value) {
            is Int -> "i:$value"
            is Long -> "l:$value"
            is String -> "s:$value"
            is Set<*> -> "t:" + value.joinToString("\n")
            else -> null
        }?.let { key to it }
    }.toMap()

    private fun settings(name: String, values: Map<String, String>) = app.getSharedPreferences(name, Context.MODE_PRIVATE).edit(commit = true) {
        clear()
        values.forEach { (key, value) ->
            val body = value.drop(2)
            when (value.take(2)) {
                "i:" -> body.toIntOrNull()?.let { putInt(key, it) }
                "l:" -> body.toLongOrNull()?.let { putLong(key, it) }
                "s:" -> putString(key, body)
                "t:" -> putStringSet(key, body.split('\n').filter(String::isNotEmpty).toSet())
            }
        }
    }

    private companion object {
        const val CONTENT = "content.json"
        const val IMAGES = "images/"
        const val SETS = "sets/"
        const val MAX_CONTENT = 100 * 1024 * 1024
        val SETTINGS = listOf("appearance", "accident_plan", "setup")
        val json = Json { ignoreUnknownKeys = true }
        val NOWHERE = object : java.io.OutputStream() {
            override fun write(value: Int) = Unit
            override fun write(source: ByteArray, offset: Int, length: Int) = Unit
        }
    }
}
