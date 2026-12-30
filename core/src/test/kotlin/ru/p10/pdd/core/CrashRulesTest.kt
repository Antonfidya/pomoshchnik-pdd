package ru.p10.pdd.core

import org.junit.Assert.*
import org.junit.Test

class CrashRulesTest {
    private val good = CrashAnswers(CarsInCrash.TWO, true, Answer.NO, Answer.YES, SecondDriver.AGREES)

    @Test
    fun `only the full set of conditions gives the europrotocol`() {
        assertEquals(AccidentRoute.EUROPROTOCOL, CrashRules.route(good))
        for ((answers, route) in listOf(
            good.copy(driver = SecondDriver.DISPUTES) to AccidentRoute.DISPUTE,
            good.copy(driver = SecondDriver.REFUSES) to AccidentRoute.REFUSAL,
            good.copy(cars = CarsInCrash.MORE) to AccidentRoute.MANY_CARS,
            good.copy(cars = CarsInCrash.ONE) to AccidentRoute.SINGLE_CAR,
            good.copy(driverPresent = false) to AccidentRoute.FLED,
            good.copy(otherProperty = Answer.YES) to AccidentRoute.OTHER_PROPERTY,
            good.copy(otherProperty = Answer.UNKNOWN) to AccidentRoute.OTHER_PROPERTY,
            good.copy(policies = Answer.NO) to AccidentRoute.NO_POLICY,
            good.copy(policies = Answer.UNKNOWN) to AccidentRoute.NO_POLICY,
        )) assertEquals(route, CrashRules.route(answers))
    }

    @Test
    fun `there is always either a question or a route`() {
        var answers = CrashAnswers()
        assertEquals(CrashQuestion.CARS, CrashRules.next(answers))
        answers = answers.copy(cars = CarsInCrash.TWO)
        assertEquals(CrashQuestion.PRESENT, CrashRules.next(answers))
        answers = answers.copy(driverPresent = true)
        assertEquals(CrashQuestion.PROPERTY, CrashRules.next(answers))
        answers = answers.copy(otherProperty = Answer.NO)
        assertEquals(CrashQuestion.POLICIES, CrashRules.next(answers))
        answers = answers.copy(policies = Answer.YES)
        assertEquals(CrashQuestion.DRIVER, CrashRules.next(answers))
        assertNull(CrashRules.route(answers))
        assertNull(CrashRules.next(good))
    }
}
