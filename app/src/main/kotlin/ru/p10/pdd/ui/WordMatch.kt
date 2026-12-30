package ru.p10.pdd.ui

private val wordPattern = Regex("[\\p{L}]+|\\d+(?:[.,]\\d+)*")
private val fillers = setOf(
    "за", "по", "в", "во", "на", "при", "для", "и", "о", "об", "у", "с", "со", "не", "без", "к", "до", "или",
    "пдд", "коап", "рф", "ст", "статья", "статьи", "ч", "часть", "штраф", "штрафы", "знак", "знака", "знаки",
    "дорожный", "дорожные", "какой", "какая", "сколько", "что", "как", "если", "это", "значит", "означает", "мне",
)

internal fun plainWords(text: String): List<String> =
    wordPattern.findAll(text.lowercase().replace('ё', 'е')).map { it.value.replace(',', '.') }.toList()

internal fun searchTerms(query: String): List<String> = plainWords(query).filterNot(fillers::contains).distinct()

/** An empty query and general words such as «штраф» or «знак» leave the whole list on the screen. */
internal fun asksForAll(query: String): Boolean = query.isBlank() || query.any(Char::isLetter) && searchTerms(query).isEmpty()

/** Russian endings change, so a typed word matches by its beginning. */
internal fun List<String>.hasTerm(term: String): Boolean {
    if (term.first().isDigit()) return term in this
    val root = when {
        term.length <= 4 -> term
        term.length <= 6 -> term.dropLast(1)
        else -> term.dropLast(2)
    }
    return any { it.startsWith(root) }
}
