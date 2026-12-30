package ru.p10.pdd.ui

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.p10.pdd.core.LawBook

class SignBookTest {
    private val assets = File("src/main/assets/reference")
    private val json = Json { ignoreUnknownKeys = true }
    private val book = json.decodeFromString<SignBook>(File(assets, "signs.json").readText())

    private fun found(query: String) = book.search(query).map(RoadSign::number)

    @Test
    fun everySignHasAPictureAWorkingReferenceAndACredit() {
        val fines = json.decodeFromString<FineBook>(File(assets, "fines.json").readText())
        val points = json.decodeFromString<LawBook>(File(assets, "law-pdd.json").readText()).items.map { it.id }.toSet()
        val credits = json.decodeFromString<List<SignCredit>>(File(assets, "sign-credits.json").readText()).map { it.number }.toSet()
        assertEquals(8, book.categories.size)
        assertEquals(311, book.signs.size)
        for (sign in book.signs) {
            assertTrue(sign.number, File(assets, "signs/${sign.number}.webp").length() > 300)
            assertEquals(sign.number, sign.number.substringBefore('.').toInt(), sign.category)
            assertTrue(sign.number, sign.title.isNotBlank() && sign.page in 51..120 && sign.number in credits)
            assertTrue(sign.number, sign.fines.all { fines.fine(it) != null })
            assertTrue(sign.number, points.containsAll(sign.points))
            assertTrue(sign.number, sign.related.all { book.sign(it) != null })
        }
        assertEquals(book.signs.size, File(assets, "signs").list()!!.size)
    }

    @Test
    fun numbersFindOneSignOrItsGroup() {
        assertEquals(listOf("3.27"), found("3.27"))
        assertEquals(listOf("3.27"), found("знак 3,27"))
        assertEquals(listOf("1.3.1", "1.3.2"), found("1.3"))
        assertTrue(found("3.2").first() == "3.2" && "3.20" !in found("3.2"))
        assertTrue(found("4.").all { it.startsWith("4.") } && found("4.").size > 15)
        assertTrue(found("9.9").isEmpty())
    }

    @Test
    fun wordsFindSignsByTitleFirst() {
        assertEquals("3.20", found("обгон запрещен").first())
        assertEquals("2.4", found("уступи дорогу").first())
        assertTrue("3.1" in found("кирпич"))
        assertTrue("3.28" in found("стоянка запрещена"))
        assertTrue("5.20" in found("лежачий полицейский"))
        assertTrue(found("фывапр").isEmpty())
        assertEquals(book.signs.size, found("").size)
        assertEquals(book.signs.size, found("дорожные знаки").size)
        assertTrue(book.search("пешеходный переход", titlesOnly = true).map(RoadSign::number).containsAll(listOf("1.22", "5.19.1")))
    }

    @Test
    fun meaningsKeepTheOfficialNotes() {
        val speed = book.sign("3.24")!!
        assertTrue(speed.text.startsWith("Запрещается движение со скоростью"))
        assertTrue(speed.notes.any { it.startsWith("Зона действия знаков 3.16, 3.20") })
        assertTrue(book.sign("3.27")!!.fines.containsAll(listOf("12.16/4", "12.16/5")))
        assertTrue(book.sign("3.1")!!.fines.contains("12.16/3"))
    }
}
