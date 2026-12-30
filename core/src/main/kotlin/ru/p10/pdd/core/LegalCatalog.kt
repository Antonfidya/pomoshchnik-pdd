package ru.p10.pdd.core

import java.net.URI
import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
data class LegalProvision(
    val id: String,
    val title: String,
    val summary: String,
    val url: String,
    val effectiveFrom: String,
    val checkedOn: String,
    val effectiveThrough: String,
    val edition: String,
    val keywords: List<String> = emptyList(),
    val jurisdiction: String = "RU",
)

@Serializable
data class LegalPackage(val schemaVersion: Int, val version: String, val provisions: List<LegalProvision>) {
    fun validate() {
        require(schemaVersion == 1 && version.isNotBlank() && provisions.isNotEmpty())
        for (provision in provisions) {
            require(point.matches(provision.id) && provision.title.isNotBlank() && provision.summary.isNotBlank())
            require(provision.edition.isNotBlank() && provision.jurisdiction == "RU")
            require(provision.keywords.none(String::isBlank))
            val source = runCatching { URI(provision.url) }.getOrNull()
            require(source != null && source.scheme == "https" && source.userInfo == null &&
                source.port == -1 && source.host in trustedHosts && !source.path.isNullOrBlank() && source.path != "/")

            val from = requireNotNull(parseDate(provision.effectiveFrom))
            val through = requireNotNull(parseDate(provision.effectiveThrough))
            val checked = requireNotNull(parseDate(provision.checkedOn))
            require(from <= through && through <= checked)
        }
        for (editions in provisions.groupBy(LegalProvision::id).values) {
            val ordered = editions.sortedBy(LegalProvision::effectiveFrom)
            require(ordered.zipWithNext().none { (earlier, later) ->
                earlier.effectiveThrough >= later.effectiveFrom
            })
        }
    }
}

enum class LegalDateStatus { UNKNOWN_DATE, INVALID_DATE, UNVERIFIED_EDITION, COVERED }

data class LegalLookup(val dateStatus: LegalDateStatus, val provisions: List<LegalProvision> = emptyList())

private val point = Regex("""\d+(?:\.\d+)+""")
private val datePattern = Regex("""\d{4}-\d{2}-\d{2}""")
private val words = Regex("""[\p{L}\d]+""")
private val trustedHosts = setOf("www.mos.ru", "publication.pravo.gov.ru")
private const val sourceUrl =
    "https://www.mos.ru/upload/content/files/66465faf978d133f00173e8fbe68c9fc/" +
        "1090-PPRFot23101993_Opravilahdoroj_dvij%28sizmna16072025deistvs01092025po28022029%29.pdf"

private fun parseDate(value: String): LocalDate? =
    if (datePattern.matches(value)) runCatching { LocalDate.parse(value) }.getOrNull() else null

object LegalCatalog {
    private fun provision(id: String, title: String, summary: String, vararg keywords: String) = LegalProvision(
        id = id,
        title = title,
        summary = summary,
        url = sourceUrl,
        effectiveFrom = "2025-09-01",
        checkedOn = "2026-12-29",
        effectiveThrough = "2026-12-29",
        edition = "ПДД РФ, постановление № 1090. Текст пункта по редакции с 01.09.2025, сверено по 29.12.2026",
        keywords = keywords.toList(),
    )

    val snapshot = LegalPackage(
        schemaVersion = 1,
        version = "2026-12-29.1",
        provisions = listOf(
            provision("2.5", "Первые действия при ДТП",
                "Остановитесь, включите аварийку и выставьте знак по п. 7.2. Не перемещайте предметы с места ДТП. На проезжей части соблюдайте осторожность.",
                "дтп", "остановка", "аварийная сигнализация"),
            provision("2.6", "ДТП с погибшими или ранеными",
                "Примите меры для первой помощи, вызовите скорую и полицию. Запишите данные очевидцев и дождитесь полиции. Особые случаи перевозки пострадавших и освобождения дороги описаны в пункте.",
                "дтп", "пострадавшие", "вызов", "свидетели"),
            provision("2.6.1", "ДТП с ущербом только имуществу",
                "Если вы мешаете движению, сначала зафиксируйте положение машин, следы, относящиеся к ДТП предметы и повреждения, затем освободите дорогу. Уехать без полиции можно при соблюдении условий оформления без её участия. Иначе сообщите в полицию и уточните, где оформлять ДТП.",
                "дтп", "ущерб", "помеха", "европротокол", "фото", "страхование"),
            provision("7.2", "Знак аварийной остановки",
                "При ДТП сразу выставьте знак на расстоянии, которое позволит вовремя предупредить водителей. Минимум 15 м в населённом пункте и 30 м за его пределами.",
                "дтп", "знак", "расстояние"),
        ),
    ).also(LegalPackage::validate)

    val provisions: List<LegalProvision> get() = snapshot.provisions

    fun search(query: String, eventDate: String? = null): List<LegalProvision> =
        lookup(query, eventDate).provisions

    fun lookup(query: String, eventDate: String?): LegalLookup {
        if (eventDate.isNullOrBlank()) return LegalLookup(LegalDateStatus.UNKNOWN_DATE)
        val date = parseDate(eventDate.trim()) ?: return LegalLookup(LegalDateStatus.INVALID_DATE)
        val editions = provisions.filter { date.toString() in it.effectiveFrom..it.effectiveThrough }
        if (editions.isEmpty()) return LegalLookup(LegalDateStatus.UNVERIFIED_EDITION)

        val requestedPoints = point.findAll(query).map { it.value }.toSet()
        val terms = words.findAll(normalize(query)).map { it.value }.toList()
        val matches = editions.filter { provision ->
            if (requestedPoints.isNotEmpty()) {
                provision.id in requestedPoints
            } else {
                val searchable = normalize(provision.title + " " + provision.summary + " " +
                    provision.keywords.joinToString(" "))
                val tokens = words.findAll(searchable).map { it.value }.toSet()
                terms.isNotEmpty() && terms.all(tokens::contains)
            }
        }
        return LegalLookup(LegalDateStatus.COVERED, matches)
    }

    private fun normalize(text: String): String = text.lowercase(Locale.ROOT).replace('ё', 'е')
}
