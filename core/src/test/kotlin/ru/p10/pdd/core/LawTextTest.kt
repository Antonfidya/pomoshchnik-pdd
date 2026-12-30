package ru.p10.pdd.core

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun item(id: String, title: String, text: String) =
    LawItem(id, "Учебный раздел", title, text, "https://example.invalid/$id")

private fun book(document: String, vararg items: LawItem) =
    LawBook(document, "учебная", "2026-12-29", "синтетический пример", items.toList())

class LawTextTest {
    private val synthetic = LawIndex(
        listOf(
            book(
                "ПДД РФ",
                item("11.4", "Пункт 11.4. Обгон", "Обгон запрещается на пешеходных переходах."),
                item("12.9", "Пункт 12.9. Стоянка", "Стоянка на левой стороне дороги разрешается в особых случаях."),
                item("13.9", "Пункт 13.9. Перекрёстки", "Водитель на второстепенной дороге уступает дорогу."),
                item("2.7", "Пункт 2.7. Водителю запрещается", "Управлять в состоянии алкогольного опьянения."),
            ),
            book(
                "КоАП РФ",
                item("12.9", "Превышение установленной скорости", "Превышение скорости влечет штраф."),
                item("12.15", "Расположение на дороге и обгон", "Выезд на полосу встречного движения влечет штраф."),
                item("12.21.1", "Тяжеловесный транспорт", "Движение тяжеловесного транспортного средства."),
            ),
        ),
    )

    private fun found(query: String, document: String? = null) =
        synthetic.search(query, document = document).map { "${it.document} ${it.item.id}" }

    @Test
    fun `ordinary words and word forms are ranked`() {
        assertEquals("ПДД РФ 11.4", found("можно ли обгонять на пешеходном переходе").first())
        assertEquals("КоАП РФ 12.15", found("выехал на встречку").first())
        assertEquals("ПДД РФ 2.7", found("пьяный за рулём").first())
        assertEquals("ПДД РФ 13.9", found("перекресток").first())
    }

    @Test
    fun `exact numbers win and the wording picks the document`() {
        assertEquals("ПДД РФ 13.9", found("п. 13.9").first())
        assertEquals("КоАП РФ 12.15", found("ст. 12.15 ч. 4").first())
        assertEquals("КоАП РФ 12.15", found("12.15.4").first())
        assertEquals("КоАП РФ 12.21.1", found("12.21.1").first())
        assertEquals("КоАП РФ 12.9", found("статья 12.9 обгон").first())
        assertEquals("ПДД РФ 12.9", found("пункт 12.9").first())
    }

    @Test
    fun `filter limit and gibberish`() {
        assertEquals(listOf("КоАП РФ 12.15"), found("обгон", "КоАП РФ"))
        assertEquals(1, synthetic.search("обгон штраф", limit = 1).size)
        assertTrue(found("фывапр йцукен qwerty").isEmpty())
        assertTrue(found("можно ли это").isEmpty())
        assertTrue(found("  ").isEmpty())
        assertTrue(LawIndex(emptyList()).search("обгон").isEmpty())
    }

    @Test
    fun `bundled official books answer driver questions`() {
        val books = listOf("law-pdd.json", "law-koap-12.json", "law-osago.json").map {
            Json.decodeFromString<LawBook>(File("../app/src/main/assets/reference/$it").readText())
        }
        val index = LawIndex(books)
        fun top(query: String, count: Int = 5) =
            index.search(query, count).map { "${it.document} ${it.item.id}" }
        fun expect(query: String, vararg wanted: String) =
            assertTrue("$query -> ${top(query)}", top(query).any(wanted::contains))

        expect("можно ли обгонять на пешеходном переходе", "ПДД РФ 11.4")
        expect("штраф за тонировку", "КоАП РФ 12.5")
        expect("выехал на встречку", "КоАП РФ 12.15")
        expect("отказ от медицинского освидетельствования", "КоАП РФ 12.26")
        expect("что делать при аварии", "ПДД РФ 2.5", "ПДД РФ 2.6", "ПДД РФ 2.6.1")
        expect("какой штраф за непристегнутый ремень", "КоАП РФ 12.6")
        expect("превышение скорости штраф", "КоАП РФ 12.9")
        expect("пьяный за рулем", "КоАП РФ 12.8", "ПДД РФ 2.7")
        expect("неисправности тормозной системы", "ПДД РФ перечень-1")
        expect("разговор по телефону за рулем", "КоАП РФ 12.36.1", "ПДД РФ 2.7")
        expect("проехал на красный свет", "КоАП РФ 12.12")
        expect("европротокол", "Закон об ОСАГО 11.1")
        expect("как оформить дтп без полиции", "Закон об ОСАГО 11.1", "ПДД РФ 2.6.1")
        expect("страховая сумма осаго", "Закон об ОСАГО 7")
        assertEquals("ПДД РФ 11.1", top("11.1").first())
        assertEquals("Закон об ОСАГО 11.1", top("ст. 11.1 осаго").first())
        assertEquals(listOf("ПДД РФ 2.4", "ПДД РФ 6.11", "ПДД РФ 2.1.1", "КоАП РФ 12.25"), top("гаишник остановил что делать", 4))
        assertEquals("ПДД РФ 2.1.1", top("какие документы показать инспектору").first())
        assertEquals("ПДД РФ 2.1.1", top("забыл права дома").first())
        assertEquals("ПДД РФ 2.3.2", top("инспектор просит продуть трубку").first())
        assertEquals("КоАП РФ 12.27", top("уехал с места ДТП").first())
        assertEquals("ПДД РФ 2.5", top("попал в аварию").first())
        assertEquals("КоАП РФ 12.27", top("ст. 12.27 скрылся с места аварии").first())
        assertTrue(top("остановка на мосту").none { it == "ПДД РФ 2.4" })
        assertTrue(index.search("привет как дела").isEmpty())
        assertEquals("ПДД РФ 10.2", top("10.2").first())
        assertEquals("КоАП РФ 12.15", top("ст. 12.15 ч. 4").first())
        assertTrue(index.search("инспектор требует выйти из машины").isNotEmpty())
        assertTrue(index.search("фывапр йцукен").isEmpty())
    }
}
