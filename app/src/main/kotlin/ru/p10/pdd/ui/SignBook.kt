package ru.p10.pdd.ui

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
internal data class SignCategory(val title: String, val intro: String = "")

/** A sign of Appendix 1: `text` and `notes` are quotations, the other fields are references. */
@Serializable
internal data class RoadSign(
    val number: String,
    val title: String,
    val category: Int,
    val text: String = "",
    val notes: List<String> = emptyList(),
    val points: List<String> = emptyList(),
    val related: List<String> = emptyList(),
    val fines: List<String> = emptyList(),
    val words: String = "",
    val page: Int,
)

@Serializable
internal data class SignCredit(val number: String, val file: String, val author: String, val license: String)

private val numberStart = Regex("[1-8](?:\\.\\d*)*")

@Serializable
internal data class SignBook(
    val edition: String,
    val source: String,
    val categories: List<SignCategory>,
    val signs: List<RoadSign>,
) {
    private class Entry(val sign: RoadSign, category: String) {
        val title = plainWords(sign.title + " " + sign.words)
        val rest = plainWords(category + " " + sign.text + " " + sign.notes.joinToString(" "))
    }

    @Transient private val byNumber = signs.associateBy(RoadSign::number)
    @Transient private val entries = signs.map { Entry(it, categories[it.category - 1].title) }

    fun sign(number: String): RoadSign? = byNumber[number]

    /** Signs named in the title first, then those that only mention the words. */
    fun search(query: String, titlesOnly: Boolean = false): List<RoadSign> {
        val terms = searchTerms(query)
        if (terms.isEmpty()) return if (asksForAll(query)) signs else emptyList()
        val typed = terms.singleOrNull() ?: ""
        if (numberStart.matches(typed) || numberStart.matches(query.trim())) {
            val number = (typed.ifEmpty { query.trim() }).trimEnd('.')
            return signs.filter { it.number == number || it.number.startsWith("$number.") }
                .ifEmpty { signs.filter { it.number.startsWith(number) } }
        }
        val numbered = terms.mapNotNull(byNumber::get)
        if (numbered.isNotEmpty()) return numbered
        val (named, other) = entries.partition { entry -> terms.all(entry.title::hasTerm) }
        if (titlesOnly) return named.map(Entry::sign)
        return (named + other.filter { entry -> terms.all { entry.title.hasTerm(it) || entry.rest.hasTerm(it) } }).map(Entry::sign)
    }
}
