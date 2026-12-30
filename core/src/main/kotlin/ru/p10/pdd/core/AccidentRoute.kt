package ru.p10.pdd.core

/** What to do after a crash without injured people. */
enum class AccidentRoute { EUROPROTOCOL, DISPUTE, MANY_CARS, SINGLE_CAR, OTHER_PROPERTY, NO_POLICY, REFUSAL, FLED, INJURED }

enum class CarsInCrash { TWO, MORE, ONE }
enum class SecondDriver { AGREES, DISPUTES, REFUSES }

data class CrashAnswers(
    val cars: CarsInCrash? = null,
    val driverPresent: Boolean? = null,
    val otherProperty: Answer? = null,
    val policies: Answer? = null,
    val driver: SecondDriver? = null,
)

enum class CrashQuestion { CARS, PRESENT, PROPERTY, POLICIES, DRIVER }

/** Article 11.1 of the insurance law and points 7.5 and 7.6 of the Bank of Russia rules 837-П. */
object CrashRules {
    fun route(answers: CrashAnswers): AccidentRoute? = when {
        answers.cars == null -> null
        answers.cars == CarsInCrash.ONE -> AccidentRoute.SINGLE_CAR
        answers.cars == CarsInCrash.MORE -> AccidentRoute.MANY_CARS
        answers.driverPresent == null -> null
        !answers.driverPresent -> AccidentRoute.FLED
        answers.otherProperty == null -> null
        // A doubt never leads to leaving without the police.
        answers.otherProperty != Answer.NO -> AccidentRoute.OTHER_PROPERTY
        answers.policies == null -> null
        answers.policies != Answer.YES -> AccidentRoute.NO_POLICY
        else -> when (answers.driver) {
            null -> null
            SecondDriver.AGREES -> AccidentRoute.EUROPROTOCOL
            SecondDriver.DISPUTES -> AccidentRoute.DISPUTE
            SecondDriver.REFUSES -> AccidentRoute.REFUSAL
        }
    }

    fun next(answers: CrashAnswers): CrashQuestion? = when {
        route(answers) != null -> null
        answers.cars == null -> CrashQuestion.CARS
        answers.driverPresent == null -> CrashQuestion.PRESENT
        answers.otherProperty == null -> CrashQuestion.PROPERTY
        answers.policies == null -> CrashQuestion.POLICIES
        else -> CrashQuestion.DRIVER
    }
}
