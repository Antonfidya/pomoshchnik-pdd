package ru.p10.pdd.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** A question of the official set. [answer] is the index of the right option. */
@Serializable
data class Question(
    val id: String,
    val ticket: Int,
    val number: Int,
    val text: String,
    val options: List<String>,
    val answer: Int,
    val picture: String = "",
    val comment: String = "",
    val points: List<String> = emptyList(),
    val topic: String = "",
) {
    /** The exam ticket has four groups of five questions, each with its own subject. */
    val block: Int get() = (number - 1) / ExamRules.BLOCK_SIZE
}

/** Tickets shared by several licence categories. */
@Serializable
data class QuestionKit(val id: String, val title: String, val questions: List<Question>) {
    @Transient private val byId = questions.associateBy(Question::id)
    @Transient val tickets: Map<Int, List<Question>> =
        questions.groupBy(Question::ticket).mapValues { (_, list) -> list.sortedBy(Question::number) }.toSortedMap()

    /** Only full tickets make an exam: a set of a user may end with a short one. */
    @Transient val examTickets: List<Int> = tickets.filterValues { list -> list.size == ExamRules.QUESTIONS }.keys.toList()

    fun question(id: String): Question? = byId[id]
}

/** [kit] is empty when no theory exam is held for the category; [note] then says why. */
@Serializable
data class LicenceCategory(val id: String, val title: String, val kit: String = "", val note: String = "")

@Serializable
data class QuestionBook(
    val edition: String,
    val retrievedOn: String,
    val source: String,
    val url: String,
    val categories: List<LicenceCategory>,
    val kits: List<QuestionKit>,
    val title: String = "",
    /** What to know before trusting the answers. */
    val note: String = "",
) {
    fun kit(id: String): QuestionKit? = kits.find { it.id == id }
}

@Serializable
enum class AttemptMode { TICKET, EXAM, PERSONAL }

/** One pass through a set of questions. The clock of an exam does not stop while the app is closed. */
@Serializable
data class Attempt(
    val kit: String,
    val mode: AttemptMode,
    val questions: List<String>,
    val startedAt: Long,
    val ticket: Int = 0,
    val personal: Int = 0,
    val answers: Map<String, Int> = emptyMap(),
    /** Questions added by the exam after mistakes; they also stand at the end of [questions]. */
    val extra: List<String> = emptyList(),
    /** The extra questions have their own time, counted from here. */
    val extraAt: Long = 0,
    val finishedAt: Long = 0,
    val timedOut: Boolean = false,
) {
    val key: String get() = when (mode) {
        AttemptMode.TICKET -> "$kit/ticket/$ticket"
        AttemptMode.EXAM -> "$kit/exam"
        AttemptMode.PERSONAL -> "$kit/personal/$personal"
    }
    val finished: Boolean get() = finishedAt > 0
    val complete: Boolean get() = questions.all(answers::containsKey)

    /** Extra questions close the main part, even if something there was left without an answer. */
    fun open(question: String): Boolean =
        !finished && question !in answers && question in (if (extra.isEmpty()) questions else extra)

    fun answer(question: String, option: Int): Attempt =
        if (!open(question)) this else copy(answers = answers + (question to option))

    /** Wrong and unanswered questions in the order of the ticket. */
    fun wrong(kit: QuestionKit): List<Question> =
        questions.mapNotNull(kit::question).filter { answers[it.id] != it.answer }

    /** Only the questions answered wrong: an exam may stop long before its last question. */
    fun mistaken(kit: QuestionKit): List<Question> = wrong(kit).filter { it.id in answers }
}

enum class ExamStage { MAIN, EXTRA, PASSED, FAILED }

enum class ExamFailure { TOO_MANY, SAME_BLOCK, EXTRA, TIME }

data class ExamState(val stage: ExamStage, val errors: Int, val failure: ExamFailure? = null)

/** Order 80 of the Ministry of Internal Affairs of 20.02.2021, points 130-139. */
object ExamRules {
    const val QUESTIONS = 20
    const val BLOCK_SIZE = 5
    const val MAX_ERRORS = 2
    const val MAIN_MINUTES = 20
    const val EXTRA_MINUTES = 5

    /** Every group of the ticket is a random group of the same place in the set. */
    fun ticket(kit: QuestionKit, pick: (List<Int>) -> Int): List<String> =
        (0 until QUESTIONS / BLOCK_SIZE).flatMap { block(kit, it, pick(kit.examTickets)) }

    private fun block(kit: QuestionKit, block: Int, ticket: Int) = kit.tickets.getValue(ticket).filter { it.block == block }.map(Question::id)

    fun deadline(attempt: Attempt): Long =
        if (attempt.extra.isEmpty()) attempt.startedAt + MAIN_MINUTES * 60_000L
        else attempt.extraAt + attempt.extra.size / BLOCK_SIZE * EXTRA_MINUTES * 60_000L

    /** Verdict on the answers given so far. Without time left, a question without an answer is a mistake. */
    fun state(attempt: Attempt, kit: QuestionKit): ExamState {
        val main = attempt.questions.dropLast(attempt.extra.size)
        fun wrong(ids: List<String>, closed: Boolean) = ids.mapNotNull(kit::question)
            .filter { question -> attempt.answers[question.id]?.let { it != question.answer } ?: closed }
        val errors = wrong(main, closed = attempt.timedOut || attempt.extra.isNotEmpty())
        val late = wrong(attempt.extra, closed = attempt.timedOut)
        val total = errors.size + late.size
        fun failed(reason: ExamFailure) = ExamState(ExamStage.FAILED, total, if (attempt.timedOut) ExamFailure.TIME else reason)
        return when {
            errors.size > MAX_ERRORS -> failed(ExamFailure.TOO_MANY)
            errors.distinctBy(Question::block).size < errors.size -> failed(ExamFailure.SAME_BLOCK)
            late.isNotEmpty() -> failed(ExamFailure.EXTRA)
            attempt.extra.isEmpty() && !attempt.timedOut && !main.all(attempt.answers::containsKey) -> ExamState(ExamStage.MAIN, total)
            errors.isEmpty() || (attempt.extra.isNotEmpty() && attempt.extra.all(attempt.answers::containsKey)) -> ExamState(ExamStage.PASSED, total)
            else -> ExamState(ExamStage.EXTRA, total)
        }
    }

    /** Moves the exam on: adds the extra questions, or closes it once the verdict is known. [pick] chooses among tickets. */
    fun advance(attempt: Attempt, kit: QuestionKit, now: Long, pick: (List<Int>) -> Int): Attempt {
        if (attempt.finished) return attempt
        val deadline = deadline(attempt)
        val late = now >= deadline
        val judged = if (late) attempt.copy(timedOut = true) else attempt
        return when (state(judged, kit).stage) {
            ExamStage.PASSED, ExamStage.FAILED -> judged.copy(finishedAt = if (late) deadline else now)
            ExamStage.EXTRA -> if (attempt.extra.isNotEmpty()) attempt else {
                val shown = attempt.questions.toSet()
                val added = attempt.wrong(kit).flatMap { mistake ->
                    val free = kit.examTickets.filter { ticket -> block(kit, mistake.block, ticket).none(shown::contains) }
                    if (free.isEmpty()) emptyList() else block(kit, mistake.block, pick(free))
                }
                // The set always has enough tickets; without them the verdict stands on the main part.
                if (added.isEmpty()) attempt.copy(finishedAt = now)
                else attempt.copy(questions = attempt.questions + added, extra = added, extraAt = now)
            }
            ExamStage.MAIN -> attempt
        }
    }
}

/** A mistake stays in the history; it is learnt after [Mistake.LEARNT] right answers in a row. */
@Serializable
data class Mistake(
    val question: String,
    val chosen: Int,
    val wrong: Int,
    val lastWrongAt: Long,
    val rightInRow: Int = 0,
    val later: Boolean = false,
) {
    val learnt: Boolean get() = rightInRow >= LEARNT

    companion object { const val LEARNT = 2 }
}

@Serializable
data class TicketResult(val attempts: Int, val lastErrors: Int, val bestErrors: Int, val lastAt: Long) {
    /** A ticket is closed by an attempt without mistakes, and stays closed. */
    val closed: Boolean get() = bestErrors == 0
}

@Serializable
data class PersonalTicket(val number: Int, val questions: List<String>, val createdAt: Long, val result: TicketResult? = null)

@Serializable
data class ExamRecord(val at: Long, val passed: Boolean, val errors: Int)

@Serializable
data class KitProgress(
    val tickets: Map<Int, TicketResult> = emptyMap(),
    val mistakes: Map<String, Mistake> = emptyMap(),
    val personal: List<PersonalTicket> = emptyList(),
    val exams: List<ExamRecord> = emptyList(),
) {
    /** Mistakes worth repeating now: the most frequent first, then the most recent. */
    fun toRepeat(): List<Mistake> = mistakes.values.filter { !it.learnt && !it.later }
        .sortedWith(compareByDescending(Mistake::wrong).thenByDescending(Mistake::lastWrongAt))
}

@Serializable
data class LearningProgress(
    val category: String = "",
    /** The chosen set; empty for the first one. */
    val source: String = "",
    val kits: Map<String, KitProgress> = emptyMap(),
    /** Attempts in progress and the last finished one of every ticket, by [Attempt.key]. */
    val attempts: Map<String, Attempt> = emptyMap(),
    val readTopics: Set<String> = emptySet(),
) {
    fun kit(id: String): KitProgress = kits[id] ?: KitProgress()

    fun save(attempt: Attempt): LearningProgress = copy(attempts = attempts + (attempt.key to attempt))

    fun drop(key: String): LearningProgress = copy(attempts = attempts - key)

    private fun change(id: String, edit: (KitProgress) -> KitProgress) = copy(kits = kits + (id to edit(kit(id))))

    /** Records the result once; [attempt] must be finished. */
    fun finish(attempt: Attempt, kit: QuestionKit): LearningProgress {
        if (!attempt.finished || attempts[attempt.key]?.let { it.finished && it.startedAt == attempt.startedAt } == true) return this
        // Questions the exam never showed an answer for are not mistakes of knowledge.
        val answered = attempt.questions.mapNotNull(kit::question).filter { it.id in attempt.answers }
        val errors = if (attempt.mode == AttemptMode.EXAM) ExamRules.state(attempt, kit).errors else attempt.wrong(kit).size
        return change(attempt.kit) { old ->
            val mistakes = old.mistakes.toMutableMap()
            for (question in answered) {
                val chosen = attempt.answers.getValue(question.id)
                val known = mistakes[question.id]
                if (chosen != question.answer) {
                    mistakes[question.id] = Mistake(question.id, chosen, (known?.wrong ?: 0) + 1, attempt.finishedAt)
                } else if (known != null) mistakes[question.id] = known.copy(rightInRow = known.rightInRow + 1)
            }
            fun next(result: TicketResult?) = TicketResult((result?.attempts ?: 0) + 1, errors,
                minOf(errors, result?.bestErrors ?: errors), attempt.finishedAt)
            when (attempt.mode) {
                AttemptMode.TICKET -> old.copy(mistakes = mistakes, tickets = old.tickets + (attempt.ticket to next(old.tickets[attempt.ticket])))
                AttemptMode.PERSONAL -> old.copy(mistakes = mistakes,
                    personal = old.personal.map { if (it.number == attempt.personal) it.copy(result = next(it.result)) else it })
                AttemptMode.EXAM -> old.copy(mistakes = mistakes, exams = old.exams +
                    ExamRecord(attempt.finishedAt, ExamRules.state(attempt, kit).stage == ExamStage.PASSED, errors))
            }
        }.save(attempt)
    }

    /** A personal ticket holds at most twenty questions, like an ordinary one. */
    fun addPersonal(kitId: String, questions: List<String>, now: Long): LearningProgress {
        val chosen = questions.distinct().take(ExamRules.QUESTIONS)
        if (chosen.isEmpty()) return this
        return change(kitId) { it.copy(personal = it.personal +
            PersonalTicket((it.personal.maxOfOrNull(PersonalTicket::number) ?: 0) + 1, chosen, now)) }
    }

    fun removePersonal(kitId: String, number: Int): LearningProgress =
        change(kitId) { kit -> kit.copy(personal = kit.personal.filter { it.number != number }) }.drop("$kitId/personal/$number")

    fun postpone(kitId: String, question: String, later: Boolean): LearningProgress = change(kitId) { kit ->
        kit.mistakes[question]?.let { kit.copy(mistakes = kit.mistakes + (question to it.copy(later = later))) } ?: kit
    }

    fun read(topic: String, done: Boolean): LearningProgress = copy(readTopics = if (done) readTopics + topic else readTopics - topic)

    /** Forgets everything about a removed set. */
    fun without(kitIds: Set<String>): LearningProgress =
        copy(kits = kits - kitIds, attempts = attempts.filterValues { it.kit !in kitIds })

    /** After an update of the set, everything about changed questions is dropped, the rest of the progress stays. */
    fun matching(book: QuestionBook): LearningProgress {
        val stale = attempts.filterValues { attempt ->
            val kit = book.kit(attempt.kit)
            kit == null || attempt.questions.any { kit.question(it) == null } ||
                (attempt.mode == AttemptMode.TICKET && kit.tickets[attempt.ticket]?.map(Question::id) != attempt.questions)
        }
        val changed = stale.values.filter { it.mode == AttemptMode.TICKET }.groupBy(Attempt::kit, Attempt::ticket)
        return copy(attempts = attempts - stale.keys, kits = kits.mapValues { (id, old) ->
            val kit = book.kit(id) ?: return@mapValues old
            old.copy(
                tickets = old.tickets - changed[id].orEmpty().toSet(),
                mistakes = old.mistakes.filterKeys { kit.question(it) != null },
                personal = old.personal.map { ticket -> ticket.copy(questions = ticket.questions.filter { kit.question(it) != null }) }
                    .filter { it.questions.isNotEmpty() },
            )
        })
    }
}
