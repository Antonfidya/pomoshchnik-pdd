package ru.p10.pdd.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnDataTest {
    private fun parse(content: String) = QuestionSets.parse("my", "Набор", content, "2026-12-31")

    @Test
    fun textBecomesTickets() {
        val one = "Кто уступает?\n- Первый\n+ Второй\n! Помеха справа"
        val book = parse(List(21) { one }.joinToString("\r\n\r\n"))
        val kit = book.kits.single()
        assertEquals("my-all", kit.id)
        assertEquals(setOf(1, 2), kit.tickets.keys)
        assertEquals(listOf(1), kit.examTickets)
        val question = kit.question("my-2-1")!!
        assertEquals("Кто уступает?" to 1, question.text to question.answer)
        assertEquals("Помеха справа", question.comment)
        assertEquals(kit, book.kit(book.categories.single().kit))
    }

    @Test
    fun mistakesInTextAreNamed() {
        fun message(content: String) = assertThrows(QuestionSetError::class.java) { parse(content) }.message.orEmpty()
        assertTrue("строка 5" in message("А?\n+ да\n- нет\n\nБ?\n- да\n- нет"))
        assertTrue("два ответа" in message("А?\n+ да"))
        assertTrue("Строка 4" in message("А?\n+ да\n- нет\nБ?\n+ да\n- нет"))
        assertTrue("нет вопросов" in message("\n\n"))
        assertTrue("JSON" in message("{\"questions\": 5}"))
        assertTrue("верный" in message("""[{"text":"А","options":["1","2"],"answer":2}]"""))
    }

    @Test
    fun jsonAndCompleteSetsAreAccepted() {
        assertEquals("Мой", parse("""{"title":"Мой","questions":[{"text":"А","options":["1","2"],"answer":1}]}""").title)
        val full = """{"edition":"e","retrievedOn":"","source":"s","url":"https://example.test","categories":[{"id":"B","title":"B","kit":"k"}],
            "kits":[{"id":"k","title":"K","questions":[{"id":"q","ticket":1,"number":1,"text":"А","options":["1","2"],"answer":0}]}]}"""
        val book = parse(full)
        assertEquals("my-k", book.categories.single().kit)
        assertEquals("my-q", book.kits.single().questions.single().id)
        assertEquals("", book.url)
    }

    @Test
    fun removedSetIsForgotten() {
        val attempt = Attempt("my-all", AttemptMode.TICKET, listOf("q"), 1, ticket = 1)
        val other = attempt.copy(kit = "other")
        val progress = LearningProgress(kits = mapOf("my-all" to KitProgress(), "other" to KitProgress())).save(attempt).save(other)
        assertEquals(LearningProgress(kits = mapOf("other" to KitProgress())).save(other), progress.without(setOf("my-all")))
    }

    @Test
    fun longDocumentGivesOnlyFittingParts() {
        val filler = (1..60).joinToString("\n") { "Раздел $it. Порядок хранения архивных бумаг и канцелярских принадлежностей организации, часть $it." + " Общие слова.".repeat(8) }
        val document = UserDocument("d", "Правила", "$filler\nФраншиза по повреждению стекла составляет десять тысяч рублей.", 0)
        val found = OwnDocuments.context(listOf(document), "Какая франшиза за стекло?")
        assertTrue("десять тысяч" in found)
        assertTrue(found.length <= 6_000)
        assertEquals("", OwnDocuments.context(listOf(document.copy(useInAi = false)), "франшиза"))
        assertEquals("Документ «Кратко»\nТекст", OwnDocuments.context(listOf(UserDocument("s", "Кратко", " Текст ", 0)), "иное"))
    }

    @Test
    fun wordAndOldEncodingsAreRead() {
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use {
                it.putNextEntry(ZipEntry("word/document.xml"))
                it.write("<w:document><w:body><w:p><w:r><w:t>Пункт 1 &amp; 2</w:t></w:r></w:p>\n<w:p><w:t>Дальше &#8470;</w:t></w:p></w:body></w:document>".toByteArray())
            }
        }.toByteArray()
        assertEquals("Пункт 1 & 2\nДальше №", TextFiles.docx(ByteArrayInputStream(bytes)))
        assertEquals("Правила", TextFiles.decode("Правила".toByteArray(charset("windows-1251"))))
        assertEquals("Правила", TextFiles.decode("\uFEFFПравила".toByteArray()))
    }

    private fun sealed(data: ByteArray, password: String = "пароль-1") =
        ByteArrayOutputStream().also { output -> SealedFile.seal(output, password, 1000).use { it.write(data) } }.toByteArray()

    private fun opened(data: ByteArray, password: String = "пароль-1") = SealedFile.open(ByteArrayInputStream(data), password).use { it.readBytes() }

    @Test
    fun sealedFileReturnsTheSameBytes() {
        for (size in listOf(0, 1, 256 * 1024, 256 * 1024 + 1, 1_000_000)) {
            val data = Random(size).nextBytes(size)
            assertArrayEquals(data, opened(sealed(data)))
        }
        assertFalse("секрет" in sealed("секрет".toByteArray()).decodeToString())
    }

    @Test
    fun wrongPasswordAndDamageAreNoticed() {
        val file = sealed(Random(1).nextBytes(600_000))
        assertThrows(WrongPassword::class.java) { opened(file, "другой") }
        assertThrows(NotSealedFile::class.java) { opened("PK".toByteArray()) }
        assertThrows(DamagedFile::class.java) { opened(file.copyOf(file.size - 20)) }
        // The first two whole pieces without the last one.
        assertThrows(DamagedFile::class.java) { opened(file.copyOf(28 + 2 * (5 + 256 * 1024 + 16))) }
        val changed = file.clone().also { it[file.size - 30] = (it[file.size - 30] + 1).toByte() }
        assertThrows(DamagedFile::class.java) { opened(changed) }
    }
}
