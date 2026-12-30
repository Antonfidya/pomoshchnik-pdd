package ru.p10.pdd.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.p10.pdd.core.AccidentDraft
import ru.p10.pdd.core.DiagramBasis
import ru.p10.pdd.core.DiagramCar
import ru.p10.pdd.core.DiagramState
import ru.p10.pdd.feature.casefile.CaseExport

class CaseExportTest {
    @Test
    fun exportIdentifiesEachCarAndItsBasisWithoutScale() {
        val diagram = DiagramState(cars = listOf(
            DiagramCar("one", "A", .25f, .5f, basis = DiagramBasis.CONFIRMED),
            DiagramCar("two", "B", .75f, .5f, basis = DiagramBasis.HYPOTHESIS),
        ))
        val draft = AccidentDraft("synthetic", 0, 0, "UTC", diagram = diagram)
        val json = Json { encodeDefaults = true }
        val payload = json.parseToJsonElement(json.encodeToString(CaseExport(draft = draft))).jsonObject
        assertEquals("Условная схема без масштаба", payload.getValue("diagramNotice").jsonPrimitive.content)
        assertEquals(listOf("A — Подтверждено", "B — Предположение"),
            payload.getValue("diagramLegend").jsonArray.map { it.jsonPrimitive.content })
    }
}
