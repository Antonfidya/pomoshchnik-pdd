package ru.p10.pdd.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** A question without its place: files of the training questions and of the users look like this. */
@Serializable
data class PlainQuestion(
    val text: String,
    val options: List<String>,
    val answer: Int,
    val picture: String = "",
    val comment: String = "",
    val points: List<String> = emptyList(),
    val topic: String = "",
)

@Serializable
private data class PlainSet(val title: String = "", val questions: List<PlainQuestion>)

/** The message is shown to the user as it is. */
class QuestionSetError(message: String) : IllegalArgumentException(message)

object QuestionSets {
    const val TRAINING = "training"
    private const val MAX_QUESTIONS = 5_000
    private const val MAX_TEXT = 4_000
    private const val MAX_OPTIONS = 10
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The own questions of the app. An edited question gets a new id, so its old mistakes are forgotten. */
    fun training(tickets: List<List<PlainQuestion>>): QuestionBook = QuestionBook(
        edition = "", retrievedOn = "", source = "учебные вопросы приложения", url = "",
        categories = listOf(LicenceCategory("ПДД", "Общие правила для всех категорий", TRAINING)),
        kits = listOf(QuestionKit(TRAINING, "Учебные", tickets.flatMapIndexed { ticket, questions ->
            questions.mapIndexed { index, question ->
                val print = Integer.toHexString((question.text + question.options).hashCode())
                question.placed("$TRAINING-${ticket + 1}-${index + 1}-$print", ticket + 1, index + 1)
            }
        })),
        title = "Учебные вопросы",
        note = "Это вопросы приложения, а не экзаменационные билеты. Они помогают понять правила. Перед экзаменом решайте официальные билеты Госавтоинспекции.",
    )

    /** Text, a list of plain questions, or a complete set with categories. [id] keeps sets apart from each other. */
    fun parse(id: String, name: String, content: String, today: String): QuestionBook {
        val start = content.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val book = if (start.startsWith('{') || start.startsWith('[')) fromJson(start, name) else plain(name, fromText(content))
        check(book)
        return book.copy(
            retrievedOn = today, source = "файл «$name»", url = "", title = book.title.ifBlank { name },
            note = "Этот набор добавили вы. Приложение не проверяло его ответы.",
            categories = book.categories.map { if (it.kit.isEmpty()) it else it.copy(kit = "$id-${it.kit}") },
            kits = book.kits.map { kit ->
                kit.copy(id = "$id-${kit.id}", questions = kit.questions.map { it.copy(id = "$id-${it.id}") })
            },
        )
    }

    private fun PlainQuestion.placed(id: String, ticket: Int, number: Int) =
        Question(id, ticket, number, text.trim(), options.map(String::trim), answer, picture, comment.trim(), points, topic)

    private fun plain(title: String, questions: List<PlainQuestion>) = QuestionBook(
        edition = "", retrievedOn = "", source = "", url = "", categories = listOf(LicenceCategory("Все", "Все вопросы набора", "all")),
        kits = listOf(QuestionKit("all", title, questions.mapIndexed { index, question ->
            val ticket = index / ExamRules.QUESTIONS + 1
            val number = index % ExamRules.QUESTIONS + 1
            question.placed("$ticket-$number", ticket, number)
        })), title = title,
    )

    private fun fromJson(content: String, name: String): QuestionBook = try {
        val root = json.parseToJsonElement(content)
        when {
            root is JsonObject && "kits" in root -> json.decodeFromJsonElement(QuestionBook.serializer(), root)
            root is JsonObject -> json.decodeFromJsonElement(PlainSet.serializer(), root).let { plain(it.title.ifBlank { name }, it.questions) }
            else -> plain(name, json.decodeFromString<List<PlainQuestion>>(content))
        }
    } catch (_: SerializationException) {
        throw QuestionSetError("Файл JSON не удалось прочитать. Проверьте его или запишите вопросы простым текстом.")
    }

    /** A question, then the options with «-», the right one with «+», an explanation with «!». An empty line ends the question. */
    private fun fromText(content: String): List<PlainQuestion> {
        val questions = mutableListOf<PlainQuestion>()
        var first = 0
        val text = mutableListOf<String>()
        val options = mutableListOf<String>()
        val comment = mutableListOf<String>()
        val right = mutableListOf<Int>()
        fun close() {
            if (text.isEmpty() && options.isEmpty() && comment.isEmpty()) return
            val place = "Вопрос ${questions.size + 1} (строка $first)"
            if (text.isEmpty()) throw QuestionSetError("$place: нет текста вопроса.")
            if (options.size < 2) throw QuestionSetError("$place: нужны хотя бы два ответа, каждый с новой строки и со знаком «-» или «+».")
            if (right.size != 1) throw QuestionSetError("$place: отметьте знаком «+» один верный ответ.")
            questions += PlainQuestion(text.joinToString("\n"), options.toList(), right.single(), comment = comment.joinToString("\n"))
            text.clear(); options.clear(); comment.clear(); right.clear()
        }
        content.trimStart('\uFEFF').lineSequence().forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachIndexed close()
            if (text.isEmpty() && options.isEmpty() && comment.isEmpty()) first = index + 1
            val body = line.drop(1).trim()
            when {
                line.first() == '+' -> { right += options.size; options += body }
                line.first() in "-–—" -> options += body
                line.first() == '!' -> comment += body
                options.isEmpty() && comment.isEmpty() -> text += line
                else -> throw QuestionSetError("Строка ${index + 1}: перед новым вопросом нужна пустая строка, а перед ответом — знак «-» или «+».")
            }
        }
        close()
        return questions
    }

    private fun check(book: QuestionBook) {
        val all = book.kits.flatMap(QuestionKit::questions)
        if (all.isEmpty()) throw QuestionSetError("В файле нет вопросов.")
        if (all.size > MAX_QUESTIONS) throw QuestionSetError("В файле больше $MAX_QUESTIONS вопросов. Разделите его на части.")
        if (book.kits.map(QuestionKit::id).toSet().size < book.kits.size) throw QuestionSetError("В файле повторяются наборы.")
        if (book.categories.none { it.kit.isNotEmpty() } || book.categories.any { it.kit.isNotEmpty() && book.kit(it.kit) == null }) {
            throw QuestionSetError("В файле не указано, к какой категории относятся вопросы.")
        }
        for (kit in book.kits) {
            if (kit.questions.map(Question::id).toSet().size < kit.questions.size ||
                kit.questions.map { it.ticket to it.number }.toSet().size < kit.questions.size) throw QuestionSetError("В файле повторяются номера вопросов.")
            for (question in kit.questions) {
                val place = "Билет ${question.ticket}, вопрос ${question.number}"
                val problem = when {
                    question.ticket !in 1..MAX_QUESTIONS || question.number !in 1..ExamRules.QUESTIONS -> "неверный номер"
                    question.text.isBlank() || question.options.any(String::isBlank) -> "есть пустой текст"
                    question.options.size !in 2..MAX_OPTIONS -> "нужно от 2 до $MAX_OPTIONS ответов"
                    question.answer !in question.options.indices -> "не указан верный ответ"
                    question.text.length > MAX_TEXT || question.comment.length > MAX_TEXT || question.options.any { it.length > MAX_TEXT } -> "слишком длинный текст"
                    else -> null
                }
                if (problem != null) throw QuestionSetError("$place: $problem.")
            }
        }
    }
}
