package ru.p10.pdd.ui

import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditionCheckTest {
    private val list = "<select><option value='0'>Исходная редакция</option>" +
        "<option value='77' class='blue'>77 - от 16.07.2025 № 1073 (изм.)</option>" +
        "<option id=\"s1o78\" value=\"78\">78 - от 28.08.2026 № 1088 (изм.)</option></select>"

    @Test
    fun readsTheNewestEditionOfThePortal() {
        assertEquals(LocalDate.of(2026, 8, 28), EditionSource.PORTAL.edition(list))
        assertNull(EditionSource.PORTAL.edition("<html>Текст документа</html>"))
    }

    @Test
    fun refusesAListThatWasCutShort() {
        assertNull(EditionSource.PORTAL.edition(list.substringBefore("<option id")))
    }

    @Test
    fun readsTheEditionInTheTitleOfTheSitePage() {
        val page = "<h1>Федеральный закон от 25.04.2002 N 40-ФЗ\n(ред. от 31.07.2025, с изм. от 26.05.2026)</h1> (ред. от 01.01.2001)"
        assertEquals(LocalDate.of(2025, 7, 31), EditionSource.SITE.edition(page))
        assertTrue(EditionSource.SITE.complete(page))
        assertNull(EditionSource.SITE.edition("<h1>Доступ ограничен</h1>"))
    }

    @Test
    fun comparesStoredAndPublishedEditions() {
        val stored = "ред. от 28.08.2026"
        assertEquals(EditionStatus.SAME, compareEditions(stored, LocalDate.of(2026, 8, 28), "a").status)
        assertEquals(EditionStatus.SAME, compareEditions(stored, LocalDate.of(2025, 1, 1), "a").status)
        assertEquals(EditionResult(EditionStatus.NEWER, "01.03.2027", "a"), compareEditions(stored, LocalDate.of(2027, 3, 1), "a"))
        assertEquals(EditionStatus.UNKNOWN, compareEditions(stored, null, "a").status)
        assertEquals(EditionStatus.UNKNOWN, compareEditions("нет даты", LocalDate.of(2027, 3, 1), "a").status)
    }

    @Test
    fun usesTheOtherPageWhenThePortalFails() = runBlocking {
        val pages = editionPages.getValue(PDD)
        val answer = checkEdition("ред. от 28.08.2026", pages) {
            if (it.source == EditionSource.PORTAL) throw IOException("нет связи") else LocalDate.of(2026, 8, 28)
        }
        assertEquals(EditionResult(EditionStatus.SAME, "28.08.2026", "consultant.ru"), answer)
        val silent = checkEdition("ред. от 28.08.2026", pages) { throw IOException("нет связи") }
        assertEquals(EditionStatus.UNKNOWN, silent.status)
    }
}
