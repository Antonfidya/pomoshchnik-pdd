package ru.p10.pdd.ui

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FineBookTest {
    private val articles = setOf("12.9", "12.12", "12.21.1", "12.36.1")

    @Test
    fun supportsPartBeforeOrAfterArticleAndKeepsRealDottedArticles() {
        assertEquals(FineCitation("12.9", "2"), fineCitation("ст. 12.9 ч. 2", articles))
        assertEquals(FineCitation("12.12", "1"), fineCitation("ч.1 ст. 12,12 КоАП РФ", articles))
        assertEquals(FineCitation("12.9", "2"), fineCitation("12.9.2", articles))
        assertEquals(FineCitation("12.36.1", null), fineCitation("12.36.1", articles))
        assertEquals(FineCitation("12.21.1", "3"), fineCitation("12.21.1.3", articles))
        assertEquals(FineCitation("12.9", "2"), fineCitation("12.06.2026 ч.2 ст. 12.9", articles))
        assertEquals(FineCitation("12.9", "2"), fineCitation("12.06.2026 12.9.2", articles))
        assertEquals(null, fineCitation("12.06.2026", articles))
        assertEquals(null, fineCitation("ремень безопасности", articles))
    }

    private val book = Json { ignoreUnknownKeys = true }
        .decodeFromString<FineBook>(File("src/main/assets/reference/fines.json").readText())

    private fun found(query: String) = book.search(query).map(Fine::key)

    @Test
    fun coverageKeepsBothBoundariesOfTheCheckedPeriod() {
        val article = book.fine("12.37/2")!!.article
        assertEquals("2026-03-23", article.verifiedFrom)
        assertEquals(FineDateCoverage.SNAPSHOT, book.coverage(article, ""))
        assertEquals(FineDateCoverage.OUTSIDE, book.coverage(article, "2026-03-22"))
        assertEquals(FineDateCoverage.COVERED, book.coverage(article, "2026-03-23"))
        assertEquals(FineDateCoverage.COVERED, book.coverage(article, book.verifiedThrough))
        assertEquals(FineDateCoverage.OUTSIDE, book.coverage(article, "2027-03-01"))
        assertEquals(FineDateCoverage.OUTSIDE, book.coverage(article, "2026-02-30"))
    }

    @Test
    fun everyOffenceHasASanctionInFiguresAndAUniqueKey() {
        assertEquals(44, book.articles.size)
        assertEquals(book.fines.size, book.fines.map(Fine::key).toSet().size)
        assertTrue(book.articles.all { it.group in book.groups && it.url.startsWith("https://") && it.rules.isNotEmpty() })
        val words = Regex("тысяч|сот |рубл|полутор")
        assertEquals(emptyList<String>(), book.fines.filter { words.containsMatchIn(it.rule.sanction) }.map(Fine::key))
        assertEquals("Штраф 750 ₽", book.fine("12.9/2")!!.rule.sanction)
        assertEquals("562,50 ₽", book.fine("12.9/2")!!.rule.reduced)
        assertNull(book.fine("12.8/1")!!.rule.reduced)
        assertNull(book.fine("12.12/3")!!.rule.reduced)
    }

    @Test
    fun everydayWordsAndNumbersFindTheOffence() {
        for ((query, key) in listOf(
            "встречка" to "12.15/4", "тонировка" to "12.5/3.1", "ремень" to "12.6", "телефон" to "12.36.1",
            "без осаго" to "12.37/2", "проехал на красный" to "12.12/1", "детское кресло" to "12.23/3",
            "отказ от освидетельствования" to "12.26/1", "пьяный" to "12.8/1", "парковка на месте инвалидов" to "12.19/2",
            "пешеход" to "12.18", "скрылся с места дтп" to "12.27/2", "поворотник" to "12.14/1", "стоп-линия" to "12.12/2",
        )) assertTrue("$query -> ${found(query).take(6)}", key in found(query).take(6))
        assertEquals(listOf("12.9/2"), found("12.9 ч. 2"))
        assertEquals(listOf("12.9/2"), found("12.9.2"))
        assertTrue(found("12.1").all { it.startsWith("12.1/") })
        assertTrue(found("12.3").isNotEmpty())
        assertEquals(book.fines.size, found(" ").size)
        assertEquals(book.fines.size, found("штраф").size)
        assertTrue(found("?").isEmpty())
        assertTrue(found("абракадабра").isEmpty())
    }

    @Test
    fun speedExcessPicksThePart() {
        assertEquals(listOf("12.9/2"), found("превысил скорость на 35"))
        assertEquals(listOf("12.9/2"), found("превышение 40 км/ч"))
        assertEquals(listOf("12.9/3", "12.9/6"), found("скорость 41"))
        assertEquals(listOf("12.9/4", "12.9/7"), found("превышение 80"))
        assertEquals(listOf("12.9/5", "12.9/7"), found("превышение 81"))
        assertTrue(found("превысил на 20").isEmpty())
        assertNull(speedExcess("ремень 40"))
    }
}
