package ru.p10.pdd.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import ru.p10.pdd.core.*
import ru.p10.pdd.feature.casefile.accidentQuestion
import ru.p10.pdd.feature.casefile.emptyNoticeFields
import java.io.File

class AccidentGuideTest {
    private val points = Json.parseToJsonElement(File("src/main/assets/reference/law-pdd.json").readText())
        .jsonObject.getValue("items").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }.toSet()

    @Test
    fun everyOutcomeHasStepsWithSomethingToDo() {
        for (route in AccidentRoute.entries) {
            val plan = accidentPlan(route)
            assertTrue(route.name, plan.steps.size >= 6)
            assertEquals(route.name, plan.steps.size, plan.steps.map { it.id }.toSet().size)
            for (step in plan.steps) {
                assertTrue("$route ${step.id}", step.law.isNotEmpty() || step.advice.isNotEmpty())
                if (step.law.isNotEmpty()) assertTrue("$route ${step.id}", step.basis.isNotEmpty())
            }
        }
    }

    @Test
    fun noticeIsOfferedOnlyWhereItIsAllowed() {
        val offered = AccidentRoute.entries.filter { route -> accidentPlan(route).steps.any { StepTool.NOTICE in it.tools } }
        assertEquals(listOf(AccidentRoute.EUROPROTOCOL, AccidentRoute.DISPUTE), offered)
    }

    @Test
    fun examplesPointToExistingRulesAndBoxes() {
        assertEquals(22, noticeBoxes.size)
        for (item in situations) {
            for (rule in item.rules) assertTrue("${item.title}: $rule", rule in points)
            for (box in item.boxesA + item.boxesB) assertTrue(item.title, box in 1..22)
            assertEquals(item.title, setOf("A", "B"), item.diagram.cars.map { it.label }.toSet())
            assertEquals(item.title, 2, item.diagram.cars.count { it.phase == CarPhase.IMPACT })
            val ids = item.diagram.cars.map { it.id } + item.diagram.marks.map { it.id }
            assertEquals(item.title, ids.size, ids.toSet().size)
        }
    }

    @Test
    fun noticeHasAllEighteenPoints() {
        assertEquals((1..18).map(Int::toString), noticeFields.map { it.number })
        assertEquals(17, emptyNoticeFields(emptyMap()).size)
        assertFalse("4" in emptyNoticeFields(mapOf("4.A" to "а", "4.B" to "б")))
        assertTrue("4" in emptyNoticeFields(mapOf("4.A" to "а")))
    }

    @Test
    fun questionDescribesTheCrashWithoutPersonalFields() {
        val draft = AccidentDraft(
            id = "synthetic", createdAtMillis = 0, updatedAtMillis = 0, zoneId = "Europe/Moscow",
            location = "СЕКРЕТ-место", notes = "Ехал прямо", damageNote = "СЕКРЕТ-урон", insuranceNote = "СЕКРЕТ-полис",
            witnessNote = "СЕКРЕТ-свидетель", participants = listOf(Participant("СЕКРЕТ-имя", "driver", "СЕКРЕТ-телефон")),
            diagram = situations[1].diagram.copy(mainStreet = "СЕКРЕТ-улица"),
            notice = mapOf("11.A" to "5", "11.B" to "11,10", "4.A" to "СЕКРЕТ-номер", "6.B" to "СЕКРЕТ-права"),
        )
        val question = accidentQuestion(draft)
        assertFalse(question, "СЕКРЕТ" in question)
        assertTrue(question, "Ехал прямо" in question)
        assertTrue(question, "машина A в момент удара" in question)
        assertTrue(question, "Водитель B: столкнулся с попутной машиной на другой полосе; менял полосу" in question)
        assertTrue(accidentQuestion(draft.copy(notes = "", diagram = DiagramState(), notice = emptyMap())).contains("Опишите здесь"))
    }
}
