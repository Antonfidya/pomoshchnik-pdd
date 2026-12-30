package ru.p10.pdd.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerBlocksTest {
    @Test
    fun drawsHeadingsListsAndBoldText() {
        val blocks = answerBlocks("### Вывод\nПервая строка\nвторая\n\n- **Обгон** запрещён\n  1. [ПДД](https://pravo.gov.ru/)\n---\nКонец")
        assertEquals(listOf(AnswerKind.HEADING, AnswerKind.TEXT, AnswerKind.ITEM, AnswerKind.ITEM, AnswerKind.TEXT), blocks.map { it.kind })
        assertEquals(listOf("Вывод", "Первая строка\nвторая", "Обгон запрещён", "ПДД", "Конец"), blocks.map { it.text.text })
        assertEquals(0 to 5, blocks[2].text.spanStyles.single().let { it.start to it.end })
        assertEquals("1." to 1, blocks[3].let { it.marker to it.level })
    }

    @Test
    fun keepsUnpairedMarkersReadable() {
        assertEquals("2 ** 3", answerBlocks("2 ** 3").single().text.text)
    }
}
