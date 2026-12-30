package ru.p10.pdd.ui

import org.junit.Assert.*
import org.junit.Test
import ru.p10.pdd.core.Answer.*

class SafetyStepTest {
    @Test fun propertyAdviceRequiresExplicitAnswers() {
        assertEquals(Step.HELP, safetyStep(UNKNOWN))
        assertEquals(Step.INJURIES, safetyStep(NO))
        assertEquals(Step.HELP, safetyStep(NO, UNKNOWN))
        assertEquals(Step.OBSTRUCTION, safetyStep(NO, NO))
        assertEquals(Step.BLOCKED, safetyStep(NO, NO, YES))
        assertEquals(Step.CLEAR, safetyStep(NO, NO, NO))
    }
}
