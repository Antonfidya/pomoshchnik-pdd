package ru.p10.pdd.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelsTest {
    @Test
    fun `legacy fact retains free source without assigning its origin`() {
        val fact = Json.decodeFromString<Fact>(
            """{"text":"Учебная запись","source":"Записка очевидца","confirmed":true}""",
        )
        assertEquals("Записка очевидца", fact.source)
        assertEquals(FactSourceKind.UNKNOWN, fact.sourceKind)
        assertEquals(true, fact.confirmed)
        assertEquals("", fact.id)
        val participant = Json.decodeFromString<Participant>(
            """{"label":"A","role":"driver","note":"Учебная запись"}""",
        )
        assertEquals(Participant("A", "driver", "Учебная запись"), participant)
        assertEquals("", participant.id)
    }

    @Test
    fun `case JSON round trip retains facts participants and positioned cars`() {
        val draft = AccidentDraft(
            id = "synthetic-case-1",
            createdAtMillis = 1_767_225_600_000,
            updatedAtMillis = 1_767_225_601_000,
            zoneId = "Europe/Moscow",
            eventAtMillis = 1_767_225_599_000,
            location = "Учебный перекрёсток",
            notes = "Учебный пример",
            facts = listOf(Fact("Машина остановилась", "observation", confirmed = true, sourceKind = FactSourceKind.OWN_OBSERVATION, id = "fact-1")),
            participants = listOf(Participant("А", "driver", "Участник учебного примера", id = "participant-1")),
            diagram = DiagramState(
                template = RoadTemplate.INTERSECTION,
                cars = listOf(DiagramCar("car-1", "А", 0.25f, 0.75f, 90, DiagramBasis.HYPOTHESIS)),
            ),
            weather = "Ясно",
            lighting = "Дневное",
            roadConditions = "Сухо",
            witnessNote = "Учебная запись",
            damageNote = "Царапина",
            insuranceNote = "Учебный полис",
            notice = mapOf("4.A" to "Учебная машина"),
        )

        val encoded = Json.encodeToString(draft)

        assertEquals(draft, Json.decodeFromString<AccidentDraft>(encoded))
    }
}
