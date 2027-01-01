package ru.p10.pdd.ui

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.p10.pdd.core.Attempt
import ru.p10.pdd.core.AttemptMode
import ru.p10.pdd.core.LearningProgress
import ru.p10.pdd.core.LicenceCategory
import ru.p10.pdd.core.Question
import ru.p10.pdd.core.QuestionBook
import ru.p10.pdd.core.QuestionKit
import ru.p10.pdd.core.TextbookTopic

class LearningTest {
    @get:Rule val folder = TemporaryFolder()

    private val topics = File("src/main/assets/learn/topics").listFiles().orEmpty().sorted()
        .map { Json.decodeFromString<TextbookTopic>(it.readText()) }

    private fun book(vararg ids: String) = QuestionBook("", "2026-12-30", "", "", listOf(LicenceCategory("B", "", "k")),
        listOf(QuestionKit("k", "", ids.mapIndexed { index, id -> Question(id, 1, index + 1, id, listOf("да", "нет"), 0) })))

    @Test
    fun everyTopicHasItsCover() {
        val covers = File("src/main/assets/learn/covers").list().orEmpty().map { "learn/covers/$it" }.toSet()
        assertEquals(covers, topics.map { it.picture }.toSet())
    }

    @Test
    fun progressSurvivesRestartAndBrokenFileIsKept() {
        val file = File(folder.root, "learning.json")
        val saved = LearningProgress(category = "C", readTopics = setOf("terms"))
        ProgressFile(file).write(saved)
        assertEquals(saved, ProgressFile(file).read())
        file.writeText("{")
        assertEquals(LearningProgress(), ProgressFile(file).read())
        assertTrue(File(folder.root, "learning.json.broken").exists())
    }

    @Test
    fun updatedQuestionsReopenTheTicketAndKeepTheRest() {
        val old = book("a", "b")
        val attempt = Attempt("k", AttemptMode.TICKET, listOf("a", "b"), 1, ticket = 1, answers = mapOf("a" to 1, "b" to 1), finishedAt = 2)
        val progress = LearningProgress().finish(attempt, old.kits.single()).addPersonal("k", listOf("a", "b"), 3)
        assertEquals(progress, progress.matching(old))
        val fresh = progress.matching(book("a", "c"))
        assertTrue(fresh.attempts.isEmpty())
        assertTrue(fresh.kit("k").tickets.isEmpty())
        assertEquals(setOf("a"), fresh.kit("k").mistakes.keys)
        assertEquals(listOf("a"), fresh.kit("k").personal.single().questions)
    }

    @Test
    fun questionLeadsToTheTopicAboutItsPoint() {
        fun topic(vararg points: String) = topics.about(Question("q", 1, 1, "", listOf("", ""), 0, points = points.toList()))?.id
        assertEquals("overtaking", topic("11.4"))
        assertEquals("railway", topic("15.3"))
        assertEquals("crossroads-priority", topic("13.11"))
        assertNull(topic())
    }

    @Test
    fun textbookIsCompleteAndSearchable() {
        assertEquals((1..topics.size).toList(), topics.map(TextbookTopic::order))
        assertEquals("overtaking", topics.search("обгон").first().id)
        assertTrue(topics.flatMap(TextbookTopic::checks).all { it.answer in it.options.indices })
    }

    @Test
    fun wordsAndTimeAreReadable() {
        assertEquals(listOf("1 ошибка", "3 ошибки", "11 ошибок", "21 ошибка", "без ошибок"), listOf(1, 3, 11, 21, 0).map(::mistakes))
        assertEquals("20:00", clock(1_200_000))
        assertEquals("0:01", clock(1))
        assertEquals("0:00", clock(-5))
    }
}
