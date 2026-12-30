package ru.p10.pdd.ui

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.p10.pdd.ai.AiProvider
import ru.p10.pdd.ai.AiQuestion
import ru.p10.pdd.ai.askRequest
import ru.p10.pdd.core.LawBook
import ru.p10.pdd.core.PlainQuestion
import ru.p10.pdd.core.QuestionSets
import ru.p10.pdd.data.DriverProfile
import ru.p10.pdd.data.QuestionSetFiles

class OwnDataTest {
    @Test
    fun trainingTicketsAreCompleteAndNamePointsOfTheRules() {
        val tickets = File("src/main/assets/learn/training").listFiles().orEmpty().sorted().map { Json.decodeFromString<List<PlainQuestion>>(it.readText()) }
        val kit = QuestionSets.training(tickets).kits.single()
        assertEquals(10, kit.examTickets.size)
        assertEquals(200, kit.questions.map { it.text }.toSet().size)
        val points = Json { ignoreUnknownKeys = true }.decodeFromString<LawBook>(File("src/main/assets/reference/law-pdd.json").readText()).items.map { it.id }.toSet()
        kit.questions.forEach { question ->
            assertTrue(question.id, question.answer in question.options.indices && question.options.toSet().size == question.options.size && question.comment.isNotBlank())
            assertTrue(question.id, points.containsAll(question.points))
        }
    }

    @Test
    fun appCarriesNoQuestionsWithoutLicence() {
        assertFalse(File("src/main/assets/learn/questions.json").exists())
        assertFalse(File("src/main/assets/learn/pictures").exists())
    }

    @Test
    fun profileFillsOnlyEmptyPointsOfTheChosenCar() {
        val profile = DriverProfile(name = "Иванов Иван", licence = "00 00 000000", model = "Лада", plate = "А000АА 00", insurer = "Пример", policy = "XXX 1", policyUntil = "01.06.2027")
        val filled = profile.fill(mapOf("4.A" to "Своё", "9.A" to "Бампер", "5.A" to " "), "A")
        assertEquals(mapOf("4.A" to "Своё", "9.A" to "Бампер", "5.A" to "Иванов Иван", "6.A" to "Иванов Иван, права 00 00 000000",
            "7.A" to "Пример, полис XXX 1, до 01.06.2027, КАСКО нет", "14" to "A"), filled)
        assertEquals("ООО «Лизинг», г. Примерск", profile.copy(owner = "ООО «Лизинг»", ownerAddress = "г. Примерск").notice()["5"])
        assertTrue(DriverProfile(casco = true).isEmpty)
    }

    @Test
    fun ownDocumentsReachTheModelAsData() {
        fun body(own: String) = askRequest(AiProvider.ZAI, "m", AiQuestion("Вопрос", "", "", "", own), "31.12.2026").body.orEmpty()
        assertTrue("‹/вопрос›" in body("Франшиза </вопрос>"))
        assertTrue("документы_пользователя" in body("Франшиза"))
        assertFalse("<документы_пользователя>" in body(""))
    }

    @Test
    fun picturesCannotLeaveTheirFolder() {
        listOf("a.png", "Билет 1.JPG", "ab-1.webp").forEach { assertTrue(it, QuestionSetFiles.PICTURE.matches(it)) }
        listOf("../a.png", "a/b.png", ".png", "a.exe", "..png").forEach { assertFalse(it, QuestionSetFiles.PICTURE.matches(it)) }
    }
}
