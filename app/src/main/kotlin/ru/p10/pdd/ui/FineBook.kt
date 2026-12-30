package ru.p10.pdd.ui

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.time.LocalDate

internal data class FineCitation(val article: String, val part: String?)

private const val ARTICLE = "12(?:[.,]\\d+){1,3}(?!\\d|[.,]\\d)"
private val articleNumber = Regex("(?<![\\d.,])$ARTICLE")
private val markedArticle = Regex("(?:^|[^\\p{L}\\d])ст(?:атья|атьи|атье)?[.\\s]*($ARTICLE)", RegexOption.IGNORE_CASE)
private val dottedDate = Regex("12[.,](?:0?[1-9]|1[0-2])[.,](?:19|20)\\d{2}")
private val partNumber = Regex("(?:^|[^\\p{L}\\d])ч(?:асть|асти|астью)?[.\\s]*(\\d+(?:[.,]\\d+)?)(?!\\d|[.,]\\d)", RegexOption.IGNORE_CASE)

internal fun fineCitation(query: String, articles: Set<String>): FineCitation? {
    val citedNumber = markedArticle.find(query)?.groupValues?.get(1)
        ?: articleNumber.findAll(query).map { it.value }.firstOrNull { !dottedDate.matches(it) }
    val number = citedNumber?.replace(',', '.') ?: return null
    val explicitPart = partNumber.find(query)?.groupValues?.get(1)?.replace(',', '.')
    val base = number.substringBeforeLast('.')
    return if (number !in articles && base in articles) {
        FineCitation(base, explicitPart ?: number.substringAfterLast('.'))
    } else {
        FineCitation(number, explicitPart)
    }
}

/** One offence: a part of an article with its sanction in figures, copied from the text of the code. */
@Serializable
internal data class FineRule(
    val part: String? = null,
    val condition: String,
    val sanction: String,
    val title: String? = null,
    val words: String = "",
    val reduced: String? = null,
)

@Serializable
internal data class FineArticle(
    val number: String,
    val title: String,
    val words: String = "",
    val group: String,
    val verifiedFrom: String,
    val url: String,
    val rules: List<FineRule>,
    val notes: String? = null,
)

internal data class Fine(val article: FineArticle, val rule: FineRule) {
    val key: String = article.number + rule.part?.let { "/$it" }.orEmpty()
    val label: String = "ст. ${article.number}" + rule.part?.let { " ч. $it" }.orEmpty()
    val title: String = rule.title ?: rule.condition
}

internal enum class FineDateCoverage { SNAPSHOT, COVERED, OUTSIDE }

private val speedQuery = Regex("скорост|превы|км")
private val wholeNumber = Regex("(?<![\\d.,–-])\\d{1,3}(?![\\d.,–-])")
private val articlePrefix = Regex("12(?:\\.\\d*)*")

@Serializable
internal data class FineBook(
    val edition: String,
    val verifiedThrough: String,
    val groups: List<String>,
    val articles: List<FineArticle>,
) {
    private class Entry(val fine: Fine) {
        val near = plainWords(fine.rule.title.orEmpty() + " " + fine.rule.words)
        val far = plainWords(fine.article.title + " " + fine.article.words + " " + fine.rule.condition)
    }

    @Transient private val entries = articles
        .sortedBy { groups.indexOf(it.group) }
        .flatMap { article -> article.rules.map { Entry(Fine(article, it)) } }

    @Transient val fines: List<Fine> = entries.map { it.fine }

    @Transient private val numbers = articles.map(FineArticle::number).toSet()

    fun fine(key: String): Fine? = fines.find { it.key == key }

    fun coverage(article: FineArticle, date: String): FineDateCoverage {
        if (date.isBlank()) return FineDateCoverage.SNAPSHOT
        val selected = runCatching { LocalDate.parse(date) }.getOrNull()
        val period = LocalDate.parse(article.verifiedFrom)..LocalDate.parse(verifiedThrough)
        return if (selected != null && selected in period) FineDateCoverage.COVERED else FineDateCoverage.OUTSIDE
    }

    fun search(query: String): List<Fine> {
        fineCitation(query, numbers)?.takeIf { it.article in numbers }?.let { cited ->
            return fines.filter { it.article.number == cited.article && (cited.part == null || it.rule.part == cited.part) }
        }
        val typed = query.trim().replace(',', '.')
        if (articlePrefix.matches(typed)) return fines.filter { it.article.number.startsWith(typed) }
        speedExcess(query)?.let { excess ->
            val part = speedPart(excess) ?: return emptyList()
            // A repeated offence is a separate part: 6 for part 3, 7 for parts 4 and 5.
            val repeated = mapOf("3" to "6", "4" to "7", "5" to "7")[part]
            return listOfNotNull(fine("12.9/$part"), repeated?.let { fine("12.9/$it") })
        }
        val terms = searchTerms(query).ifEmpty { return if (asksForAll(query)) fines else emptyList() }
        val scored = entries.map { entry ->
            entry to terms.map { term -> if (entry.near.hasTerm(term)) 3 else if (entry.far.hasTerm(term)) 1 else 0 }
        }
        val best = scored.maxOf { (_, points) -> points.count { it > 0 } }
        if (best == 0 || best * 2 < terms.size) return emptyList()
        return scored.filter { (_, points) -> points.count { it > 0 } == best }
            .sortedByDescending { (_, points) -> points.sum() }.map { it.first.fine }
    }
}

/** «превысил на 30», «скорость 45»: the excess in km/h, or null when the query is about something else. */
internal fun speedExcess(query: String): Int? {
    if (!speedQuery.containsMatchIn(query.lowercase())) return null
    return wholeNumber.findAll(query).map { it.value.toInt() }.toList().singleOrNull()
}

/** The code has no sanction for an excess of 20 km/h or less. */
internal fun speedPart(excess: Int): String? = when {
    excess <= 20 -> null
    excess <= 40 -> "2"
    excess <= 60 -> "3"
    excess <= 80 -> "4"
    else -> "5"
}
