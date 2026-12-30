package ru.p10.pdd.core

import org.junit.Assert.*
import org.junit.Test

class OfflineRulesTest {
    @Test
    fun safetyTable() {
        for (obstruction in Answer.entries) {
            for ((danger, injuries) in listOf(
                Answer.YES to Answer.NO, Answer.UNKNOWN to Answer.NO,
                Answer.NO to Answer.YES, Answer.NO to Answer.UNKNOWN,
                Answer.UNKNOWN to Answer.YES, Answer.YES to Answer.UNKNOWN,
                Answer.YES to Answer.YES, Answer.UNKNOWN to Answer.UNKNOWN,
            )) {
                assertEquals(SafetyBranch.EMERGENCY, SafetyRules.decide(SafetyInput(danger, injuries, obstruction)))
            }
        }
        for ((obstruction, expected) in mapOf(
            Answer.UNKNOWN to SafetyBranch.INVESTIGATE,
            Answer.YES to SafetyBranch.PROPERTY_OBSTRUCTION,
            Answer.NO to SafetyBranch.PROPERTY_CLEAR,
        )) {
            assertEquals(expected, SafetyRules.decide(SafetyInput(Answer.NO, Answer.NO, obstruction)))
        }
    }

    @Test
    fun diagramEdits() {
        val blank = DiagramState(RoadTemplate.INTERSECTION)
        val two = DiagramRules.add(DiagramRules.add(blank))
        assertEquals(listOf("A", "B"), two.cars.map { it.label })
        assertEquals(two, DiagramRules.add(DiagramRules.add(blank)))
        assertEquals(RoadTemplate.INTERSECTION, two.template)
        val target = two.cars.first().id
        val moved = DiagramRules.move(two, target, -1f, 9f)
        assertEquals(0f to 1f, moved.cars.first().let { it.x to it.y })
        assertEquals(two.cars.last(), moved.cars.last())
        assertEquals(moved, DiagramRules.move(moved, target, Float.NaN, 0.3f))
        val rotated = DiagramRules.rotate(moved, target)
        assertEquals(90, rotated.cars.first().angle)
        assertEquals(moved, (1..3).fold(rotated) { state, _ -> DiagramRules.rotate(state, target) })
        val remaining = DiagramRules.remove(rotated, target)
        assertEquals(listOf(two.cars.last()), remaining.cars)
        assertEquals(remaining, DiagramRules.remove(remaining, target))
        assertEquals(listOf("B", "A"), DiagramRules.add(remaining).cars.map { it.label })
    }

    @Test
    fun `other positions of a car keep its letter and marks move like cars`() {
        val one = DiagramRules.rotate(DiagramRules.add(DiagramState()), "car-1")
        val both = DiagramRules.addPhase(one, "car-1", CarPhase.BEFORE)
        assertEquals(listOf("A" to CarPhase.IMPACT, "A" to CarPhase.BEFORE), both.cars.map { it.label to it.phase })
        // The car looks down, so it came from above.
        assertTrue(both.cars.last().y < both.cars.first().y)
        assertEquals(both, DiagramRules.addPhase(both, "car-1", CarPhase.BEFORE))
        assertEquals("B", DiagramRules.add(both).cars.last().label)

        val marked = DiagramRules.addMark(both, MarkKind.STOP)
        val moved = DiagramRules.move(marked, "mark-1", 2f, .5f)
        assertEquals(1f to .5f, moved.marks.single().let { it.x to it.y })
        assertEquals(marked.cars, moved.cars)
        assertTrue(DiagramRules.remove(moved, "mark-1").marks.isEmpty())
    }

    @Test
    fun editionSelection() {
        for (boundary in listOf("2025-09-01", "2026-09-07", "2026-09-08", "2026-12-29")) {
            assertEquals(listOf("2.6.1"), LegalCatalog.search("п. 2.6.1 ПДД", boundary).map { it.id })
        }
        assertEquals(listOf("2.6"), LegalCatalog.search("2.6", "2025-10-01").map { it.id })
        assertEquals(listOf("7.2"), LegalCatalog.search("ЗНАК РАССТОЯНИЕ", "2025-10-01").map { it.id })
        for (date in listOf(null, "2025-02-29", "2025-08-31", "2026-12-30", "2030-01-01")) {
            assertTrue(LegalCatalog.search("ДТП", date).isEmpty())
        }
    }
}
