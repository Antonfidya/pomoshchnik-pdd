package ru.p10.pdd.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningTest {
    private val kit = QuestionKit("test", "Учебный", (1..4).flatMap { ticket ->
        (1..20).map { Question("$ticket-$it", ticket, it, "Вопрос $it", listOf("Да", "Нет"), 0) }
    })

    private fun exam(vararg wrong: Int) = Attempt("test", AttemptMode.EXAM, kit.tickets.getValue(1).map(Question::id), 1000, ticket = 1)
        .let { attempt -> attempt.questions.fold(attempt) { state, id -> state.answer(id, if (id.substringAfter('-').toInt() in wrong) 1 else 0) } }

    private fun Attempt.next(now: Long = 2000) = ExamRules.advance(this, this@LearningTest.kit, now) { it.first() }

    @Test
    fun cleanExamPasses() {
        val done = exam().next()
        assertTrue(done.finished)
        assertEquals(ExamStage.PASSED, ExamRules.state(done, kit).stage)
    }

    @Test
    fun ticketIsMadeOfBlocksKeepingTheirPlaces() {
        val tickets = listOf(3, 1, 4, 1).iterator()
        val ids = ExamRules.ticket(kit) { tickets.next() }
        assertEquals((1..5).map { "3-$it" } + (6..10).map { "1-$it" } + (11..15).map { "4-$it" } + (16..20).map { "1-$it" }, ids)
    }

    @Test
    fun twoMistakesInDifferentGroupsAddTenQuestionsWithTheirOwnTime() {
        val more = exam(2, 20).next()
        assertFalse(more.finished)
        assertEquals((1..5).map { "2-$it" } + (16..20).map { "2-$it" }, more.extra)
        assertEquals(2000 + 10 * 60_000L, ExamRules.deadline(more))
        val passed = more.extra.fold(more) { state, id -> state.answer(id, 0) }.next(3000)
        assertEquals(ExamStage.PASSED, ExamRules.state(passed, kit).stage)
        assertTrue(passed.finished)
        val failed = more.answer(more.extra.first(), 1).next(3000)
        assertEquals(ExamFailure.EXTRA, ExamRules.state(failed, kit).failure)
        assertEquals(ExamFailure.TIME, ExamRules.state(more.next(2000 + 10 * 60_000L), kit).failure)
    }

    @Test
    fun examStopsAtOnceOnThirdMistakeOrTwoInOneBlock() {
        val empty = exam().copy(answers = emptyMap())
        val same = empty.answer("1-1", 1).answer("1-5", 1).next()
        assertTrue(same.finished)
        assertEquals(ExamFailure.SAME_BLOCK, ExamRules.state(same, kit).failure)
        assertEquals(2, LearningProgress().finish(same, kit).kit("test").exams.single().errors)
        val apart = empty.answer("1-1", 1).answer("1-6", 1).next()
        assertFalse(apart.finished)
        val third = apart.answer("1-11", 1).next()
        assertEquals(ExamFailure.TOO_MANY, ExamRules.state(third, kit).failure)
    }

    @Test
    fun missingAnswersAreMistakesWhenTimeIsOver() {
        val over = 1000 + 20 * 60_000L
        val almost = exam().let { it.copy(answers = it.answers - "1-20") }
        val more = almost.next(over)
        assertEquals((16..20).map { "2-$it" }, more.extra)
        assertEquals(more, more.answer("1-20", 0))
        val nothing = almost.copy(answers = emptyMap()).next(over)
        assertEquals(ExamFailure.TIME, ExamRules.state(nothing, kit).failure)
        assertTrue(LearningProgress().finish(nothing, kit).kit("test").mistakes.isEmpty())
    }

    @Test
    fun answerIsNotChangedAfterwards() {
        val attempt = exam(1)
        assertEquals(attempt, attempt.answer("1-1", 0))
    }

    @Test
    fun mistakesFormHistoryAndPersonalTicketUntilLearnt() {
        fun ticket(at: Long, wrong: Set<String>) = Attempt("test", AttemptMode.TICKET, kit.tickets.getValue(1).map(Question::id), at, ticket = 1)
            .let { a -> a.questions.fold(a) { s, id -> s.answer(id, if (id in wrong) 1 else 0) }.copy(finishedAt = at + 1) }
        val first = ticket(10, setOf("1-3", "1-7"))
        var progress = LearningProgress().finish(first, kit)
        assertEquals(progress, progress.finish(first, kit))
        assertEquals(setOf("1-3", "1-7"), progress.kit("test").toRepeat().map(Mistake::question).toSet())
        assertFalse(progress.kit("test").tickets.getValue(1).closed)

        progress = progress.postpone("test", "1-7", true).addPersonal("test", listOf("1-3"), 20)
        assertEquals(listOf("1-3"), progress.kit("test").toRepeat().map(Mistake::question))
        assertEquals(1, progress.kit("test").personal.single().number)

        progress = progress.finish(ticket(30, emptySet()), kit)
        assertTrue(progress.kit("test").tickets.getValue(1).closed)
        assertFalse(progress.kit("test").mistakes.getValue("1-3").learnt)
        progress = progress.finish(ticket(40, emptySet()), kit)
        assertTrue(progress.kit("test").mistakes.getValue("1-3").learnt)
        progress = progress.finish(ticket(50, setOf("1-3")), kit)
        assertEquals(2, progress.kit("test").mistakes.getValue("1-3").wrong)
        assertTrue(progress.kit("test").tickets.getValue(1).closed)
        assertEquals(progress, Json.decodeFromString<LearningProgress>(Json.encodeToString(LearningProgress.serializer(), progress)))
    }
}
