package ru.p10.pdd.core

import java.util.Locale
import kotlin.math.ln
import kotlinx.serialization.Serializable

@Serializable
data class LawItem(val id: String, val section: String, val title: String, val text: String, val url: String)

@Serializable
data class LawBook(
    val document: String,
    val edition: String,
    val retrievedOn: String,
    val source: String,
    val items: List<LawItem>,
)

data class LawHit(val document: String, val item: LawItem, val score: Double)

private const val PDD = "ПДД РФ"
private const val KOAP = "КоАП РФ"
private const val OSAGO = "Закон об ОСАГО"
private const val TITLE_WEIGHT = 3
private const val TITLE_BONUS = 1.0
private const val SYNONYM_WEIGHT = 0.7
private const val EXACT_SCORE = 1000.0
private const val SITUATION_SCORE = 100.0
private const val K1 = 1.2
private const val B = 0.75

private val lawWord = Regex("""[a-zа-я0-9]+""")
private val reference = Regex("""(?<![\d.])\d{1,2}(?:\.\d{1,2}(?:\(\d\))?){1,3}(?![\d.]*\d)""")
private val koapHint = Regex("""(?<![а-я])(?:ст|стат[а-я]+|коап)(?![а-я])""")
private val pddHint = Regex("""(?<![а-я])(?:п|пп|пункт[а-я]*|пдд)(?![а-я])""")
private val insuranceHint = Regex("""осаго|страхов|европротокол|40-фз""")
private val penaltyHint = Regex("""(?<![а-я])(?:штраф|наказ|лишени|лишат|лишить|коап|грозит)""")

private val stopWords = (
    "а без бы был быть в вам вас ваш во вот все всех вы где да для до его ее если есть еще же за зачем и из " +
        "или им их к как какая какие какой когда ко коап кто ли мне мной может можно мой моя мы на над надо не " +
        "нельзя него нее ни них но нужно о об он она они от очень п пдд по под после почему при про пункт пункта " +
        "с сделать делать со сколько ст статья статьи так также то того тоже только тот ты у уже ч часть части " +
        "чем что чтобы эта эти это этот я меня могу должен должна ли будет будут мои свой раз " +
        "привет дела спасибо подскажи подскажите скажи скажите"
    ).split(' ').toSet()

private val endings = listOf(
    "иями", "ями", "ами", "ыми", "ими", "его", "ого", "ему", "ому", "ешь", "ишь",
    "ее", "ие", "ые", "ое", "ей", "ий", "ый", "ой", "ем", "им", "ым", "ом", "их", "ых", "ую", "юю",
    "ая", "яя", "ою", "ею", "ев", "ов", "ию", "ью", "ия", "ья", "ам", "ям", "ах", "ях",
    "ть", "ти", "ет", "ют", "ут", "ит", "ат", "ят", "ла", "ло", "ли",
    "а", "е", "и", "й", "о", "у", "ы", "ь", "ю", "я",
)

private fun normalizeLaw(text: String): String = text.lowercase(Locale.ROOT).replace('ё', 'е')

private fun stem(word: String): String {
    if (word.length <= 3 || word.first().isDigit()) return word
    var result = word
    if (result.length > 5 && (result.endsWith("ся") || result.endsWith("сь"))) result = result.dropLast(2)
    endings.firstOrNull { result.endsWith(it) && result.length - it.length >= 3 }
        ?.let { result = result.dropLast(it.length) }
    while (result.length > 3 && result.last() in "аяиь") result = result.dropLast(1)
    result = result.replace("нн", "н")
    // «пешеходный» and «пешеход», «встречный» and «встреча» share a stem.
    if (result.length > 5 && result.endsWith("н")) result = result.dropLast(1)
    if (result.length > 3 && result.endsWith("ь")) result = result.dropLast(1)
    // Fleeting vowel: «перекрёсток» — «перекрёстки».
    if (result.length > 5 && (result.endsWith("ок") || result.endsWith("ек"))) {
        result = result.dropLast(2) + "к"
    }
    // «остановка» and «остановить».
    if (result.length > 5 && result.endsWith("овк")) result = result.dropLast(1)
    return result
}

private val redLight = Regex("""(?<![а-я])(?:на )?красн[а-я]+ (?:свет|сигнал)[а-я]*""")

private fun stems(text: String): List<String> =
    lawWord.findAll(normalizeLaw(text)).map { it.value }.filterNot(stopWords::contains).map(::stem).toList()

/** Driver language on the left, the wording of the law on the right. */
private val synonyms: Map<String, Set<String>> = listOf(
    "встречка" to "встречный",
    "выехал выехала заехал" to "выезд выехать",
    "остановил остановили тормознул тормознули" to "остановить остановка требование",
    "эвакуировали эвакуировать увезли" to "задержание эвакуация",
    "забыл забыла" to "имеющий документы",
    "гаишник гаи гибдд дпс мент полицейский инспектор" to "сотрудник полиция",
    "права корочки" to "водительское удостоверение",
    "ксива документы" to "удостоверение документы регистрационные",
    "тонировка затонированный" to "светопропускание стекла",
    "пьяный пьянка выпивший алкоголь нетрезвый бухой" to "опьянение алкогольное",
    "штраф наказание" to "штраф административный",
    "авария дтп врезался столкновение" to "дтп дорожно транспортное происшествие",
    "евакуатор эвакуатор эвакуация штрафстоянка" to "задержание эвакуация",
    "машина тачка авто автомобиль" to "транспортное средство автомобиль",
    "непристегнутый пристегнулся пристегивался ремень" to "пристегнутый ремень безопасность",
    "зебра" to "пешеходный переход",
    "мигалка сирена" to "проблесковый маячок спецсигнал",
    "поворотник" to "указатель поворота",
    "аварийка" to "аварийная сигнализация",
    "гудок бибикать" to "звуковой сигнал",
    "парковка парковаться припарковаться" to "стоянка остановка",
    "страховка осаго полис" to "страхование полис",
    "телефон смартфон мобильный" to "телефон",
    "ребенок дети" to "ребенок дети детский",
    "кресло автокресло" to "удерживающие устройства",
    "шлем каска" to "мотошлем",
    "гонщик лихач превысил превышение" to "превышение скорости",
    "номера госномер" to "регистрационные знаки",
    "освидетельствование трубка алкотестер продуть" to "освидетельствование опьянение",
    "кирпич" to "въезд запрещен",
    "сплошная" to "разметка",
    "гололед резина покрышки" to "шины колеса",
).flatMap { (words, meanings) ->
    val targets = stems(meanings).toSet()
    stems(words).map { it to targets }
}.groupBy({ it.first }, { it.second }).mapValues { (_, sets) -> sets.flatten().toSet() }

/** Everyday situations and the norms that govern them, the most relevant first. */
private class Situation(pattern: String, vararg val norms: String) {
    val pattern = Regex(pattern)
}

private const val OFFICER = "(?:гаишник|гаи|гибдд|дпс|инспектор|полицейск|полици|сотрудник|мент)[а-я]*"
private const val STOPPED = "(?:останов|тормоз)[а-я]*"
private val situations = listOf(
    Situation("""европротокол|без (?:гибдд|гаи|дпс|полиц)|(?:оформ|дтп|авари)[а-я]*.*без (?:инспектор|сотрудник)""", "$PDD 2.6.1", "$OSAGO 11.1", "$PDD 2.5"),
    Situation(
        """(?:продут|продув|трубк|алкотестер|освидетельств)[а-я]*""",
        "$PDD 2.3.2", "$KOAP 12.26", "$KOAP 12.8",
    ),
    Situation(
        """$OFFICER.*(?:документ|права(?![а-я])|осаго|стс)|(?:документ|права(?![а-я])|осаго|стс).*$OFFICER|(?:забыл|без)[а-я]* (?:документ[а-я]*|права(?![а-я]))""",
        "$PDD 2.1.1", "$KOAP 12.3",
    ),
    Situation("""$OFFICER.*$STOPPED|$STOPPED.*$OFFICER""", "$PDD 2.4", "$PDD 6.11", "$PDD 2.1.1", "$KOAP 12.25"),
    Situation(
        """(?:скры|уеха|покину|оставл|остави)[а-я]*.*(?:дтп|авари)|(?:дтп|авари)[а-я]*.*(?:скры|уеха|покину|оставл|остави)""",
        "$KOAP 12.27", "$PDD 2.5", "$PDD 2.6.1",
    ),
    Situation("""(?<![а-я])(?:дтп|авари|врезал|столкн)[а-я]*""", "$PDD 2.5", "$PDD 2.6", "$PDD 2.6.1"),
)

class LawIndex(books: List<LawBook>) {
    private class Entry(
        val document: String,
        val item: LawItem,
        val counts: Map<String, Int>,
        val title: Set<String>,
        val length: Int,
    )

    private val entries = books.flatMap { book ->
        book.items.map { item ->
            val title = stems(item.title)
            val all = stems(item.text) + List(TITLE_WEIGHT) { title }.flatten()
            Entry(book.document, item, all.groupingBy { it }.eachCount(), title.toSet(), all.size)
        }
    }
    private val averageLength = entries.map { it.length }.average().takeIf { it > 0 } ?: 1.0
    private val frequency: Map<String, Int> =
        entries.flatMap { it.counts.keys }.groupingBy { it }.eachCount()
    private val ids: Set<String> = entries.map { it.item.id }.toSet()

    fun search(query: String, limit: Int = 12, document: String? = null): List<LawHit> {
        val normalized = normalizeLaw(query)
        val requested = reference.findAll(normalized).mapNotNull { resolve(it.value) }.toSet()
        var rest = redLight.replace(reference.replace(normalized, " "), " запрещающий сигнал светофора ")
        // «ч. 4» names a part of the article, not a word to look for.
        if (requested.isNotEmpty()) rest = rest.replace(Regex("""(?<![а-я])(?:ч|част[а-я]+)\.?\s*\d+(?:\.\d+)?"""), " ")
        val terms = stems(rest).distinct()
        if (terms.isEmpty() && requested.isEmpty()) return emptyList()

        val preferred = when {
            insuranceHint.containsMatchIn(normalized) -> OSAGO
            koapHint.containsMatchIn(normalized) -> KOAP
            pddHint.containsMatchIn(normalized) -> PDD
            else -> null
        }
        val governing = situations.firstOrNull { it.pattern.containsMatchIn(normalized) }?.norms.orEmpty()
        val penalty = penaltyHint.containsMatchIn(normalized)

        return entries.asSequence()
            .filter { document == null || it.document == document }
            .mapNotNull { entry ->
                var score = 0.0
                var matched = 0
                for (term in terms) {
                    var best = weight(entry, term)
                    for (synonym in synonyms[term].orEmpty()) {
                        best = maxOf(best, SYNONYM_WEIGHT * weight(entry, synonym))
                    }
                    if (best > 0) matched++
                    score += best
                }
                if (matched > 0) {
                    val coverage = matched.toDouble() / terms.size
                    score *= 0.3 + 0.7 * coverage * coverage
                    if (penalty && entry.document == KOAP) score *= 1.3
                }
                val place = governing.indexOf("${entry.document} ${entry.item.id}")
                if (place >= 0) score += SITUATION_SCORE * (governing.size - place)
                // Articles of the insurance law share numbers with points of the rules, which are asked about more often.
                if (entry.item.id in requested && (entry.document != OSAGO || OSAGO in listOf(preferred, document))) {
                    score += EXACT_SCORE
                    if (entry.document == preferred) score += EXACT_SCORE
                }
                if (score > 0) LawHit(entry.document, entry.item, score) else null
            }
            .sortedByDescending { it.score }
            .take(limit.coerceAtLeast(0))
            .toList()
    }

    /** «12.15.4» means part 4 of article 12.15 unless an item with the full number exists. */
    private fun resolve(number: String): String? = when {
        number in ids -> number
        number.count { it == '.' } >= 2 -> number.substringBeforeLast('.').takeIf { it in ids }
        else -> null
    }

    private fun weight(entry: Entry, term: String): Double {
        val count = entry.counts[term] ?: return 0.0
        val found = frequency.getValue(term)
        val rarity = ln(1 + (entries.size - found + 0.5) / (found + 0.5))
        val saturated = count * (K1 + 1) / (count + K1 * (1 - B + B * entry.length / averageLength))
        return rarity * (saturated + if (term in entry.title) TITLE_BONUS else 0.0)
    }
}
