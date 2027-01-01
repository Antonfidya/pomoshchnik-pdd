package ru.p10.pdd.data

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.core.DamagedFile
import ru.p10.pdd.core.LearningProgress
import ru.p10.pdd.core.QuestionSetError
import ru.p10.pdd.core.WrongPassword

@RunWith(AndroidJUnit4::class)
class OwnDataStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repository = CaseRepository(context)
    private val sets = QuestionSetFiles(context)
    private val folder = File(context.cacheDir, "own-data-test")
    private val setup = context.getSharedPreferences("setup", Context.MODE_PRIVATE)
    private val png = Base64.decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC", Base64.DEFAULT)

    @Before @After
    fun clean() = runBlocking {
        folder.deleteRecursively()
        folder.mkdirs()
        setup.edit().clear().commit()
        repository.observeCases().first().forEach { repository.delete(it.id) }
        sets.list().forEach { sets.remove(it.id) }
        PersonalStore.get(context).run {
            save(DriverProfile())
            change { emptyList() }
        }
        Unit
    }

    private fun file(name: String, bytes: ByteArray) = Uri.fromFile(File(folder, name).apply { writeBytes(bytes) })

    private fun archive(vararg entries: Pair<String, ByteArray>): Uri {
        val target = File(folder, "set.zip")
        ZipOutputStream(target.outputStream()).use { zip -> entries.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes) } }
        return Uri.fromFile(target)
    }

    @Test
    fun everythingMovesInOneFileAndDamageChangesNothing() = runBlocking {
        val personal = PersonalStore.get(context)
        val draft = repository.create()
        repository.save(draft.copy(notes = "Учебное дело", updatedAtMillis = 5))
        val photo = EvidenceAsset(UUID.randomUUID().toString(), draft.id, "Фото", "image/png", png.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(png).joinToString("") { "%02x".format(it) }, 7)
        // A case with a photo appears here the same way it does on a new phone.
        val copy = repository.copies().single().let { it.copy(evidence = listOf(photo)) }
        repository.delete(draft.id)
        assertEquals(1, repository.restore(listOf(copy)) { save -> save(photo.id, png) })
        val events = repository.observeEvents(draft.id).first().map { it.action }
        val set = sets.add(archive("q.json" to """[{"text":"А","options":["1","2"],"answer":0,"picture":"a.png"}]""".toByteArray(), "pictures/a.png" to png))
        personal.save(DriverProfile(name = "Иванов", casco = true))
        val document = DocumentReader.document("Правила", "Франшиза")
        personal.change { listOf(document) }
        setup.edit().putBoolean("skipped", true).putString("text", "a:b").putStringSet("list", setOf("1", "2")).putLong("time", 9).commit()
        val progress = LearningProgress(category = "C", source = set.id)
        val target = Uri.fromFile(File(folder, "copy.p10"))
        val backup = Backup(context, repository)
        backup.write(target, "пароль-12", progress)
        assertFalse("Иванов" in File(folder, "copy.p10").readBytes().decodeToString())

        repository.delete(draft.id)
        sets.remove(set.id)
        personal.save(DriverProfile(name = "Другой"))
        personal.change { emptyList() }
        setup.edit().clear().commit()
        val whole = File(folder, "copy.p10").readBytes()
        val cut = file("cut.p10", whole.copyOf(whole.size - 1))
        for ((uri, password, expected) in listOf(Triple(target, "другой-12", WrongPassword::class), Triple(cut, "пароль-12", DamagedFile::class))) {
            try {
                backup.restore(uri, password) { fail("Progress was replaced") }
                fail("Damaged copy was accepted")
            } catch (error: Exception) {
                assertEquals(expected, error::class)
            }
        }
        assertTrue(repository.observeCases().first().isEmpty())
        assertEquals("Другой", personal.profile.name)

        var learning: LearningProgress? = null
        assertEquals(1, backup.restore(target, "пароль-12") { learning = it })
        assertEquals("Учебное дело", repository.observeCase(draft.id).first()?.notes)
        assertEquals(listOf(photo), repository.observeEvidence(draft.id).first())
        assertArrayEquals(png, repository.original(photo))
        assertEquals(listOf("Дело перенесено из копии") + events, repository.observeEvents(draft.id).first().map { it.action })
        assertEquals(DriverProfile(name = "Иванов", casco = true), personal.profile)
        assertEquals(listOf(document), personal.documents)
        assertEquals(progress, learning)
        assertArrayEquals(png, sets.picture(sets.list().single().book.kits.single().questions.single().picture).readBytes())
        assertEquals("a:b", setup.getString("text", null))
        assertEquals(setOf("1", "2"), setup.getStringSet("list", null))
        assertEquals(9, setup.getLong("time", 0))
        assertEquals("Nothing is added twice", 0, backup.restore(target, "пароль-12") {})
        assertEquals(1, sets.list().size)
        assertEquals(1, personal.documents.size)
    }

    @Test
    fun brokenSetsLeaveNothingBehind() = runBlocking {
        val question = """[{"text":"А","options":["1","2"],"answer":0,"picture":"a.png"}]""".toByteArray()
        for (uri in listOf(archive("q.json" to question), archive("a.png" to png), file("q.txt", "Вопрос без ответов".toByteArray()))) {
            try {
                sets.add(uri)
                fail("Broken set was accepted")
            } catch (_: QuestionSetError) {
                assertTrue(sets.directory.listFiles().orEmpty().isEmpty())
            }
        }
        // New versions of Android refuse such an archive themselves, on the old ones the path is ignored.
        runCatching { sets.add(archive("q.json" to question, "../../../a.png" to png)) }
        assertFalse(File(context.filesDir, "a.png").exists())
        assertTrue(sets.directory.listFiles().orEmpty().none { it.name.endsWith(".new") })
    }

    @Test
    fun pdfAndTextAreReadAndStoredEncrypted() = runBlocking {
        val pdf = PdfDocument()
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(400, 400, 1).create())
        page.canvas.drawText("Франшиза десять тысяч", 20f, 50f, Paint().apply { textSize = 18f })
        pdf.finishPage(page)
        val output = java.io.ByteArrayOutputStream().also(pdf::writeTo)
        pdf.close()
        val document = DocumentReader.read(context, file("rules.pdf", output.toByteArray()))
        assertTrue(document.text, "Франшиза десять тысяч" in document.text)
        assertEquals("Правила", DocumentReader.read(context, file("a.txt", "Правила".toByteArray(charset("windows-1251")))).text)
        PersonalStore.get(context).change { listOf(document) }
        assertFalse("Франшиза" in File(context.noBackupFilesDir, "personal/documents").readBytes().decodeToString())
        try {
            DocumentReader.read(context, file("a.docx", byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 0, 0)))
            fail("Broken document was accepted")
        } catch (_: DocumentError) {
            assertTrue(context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("document") })
        }
    }
}
