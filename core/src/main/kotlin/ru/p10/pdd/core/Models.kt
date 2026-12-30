package ru.p10.pdd.core

import kotlinx.serialization.Serializable

@Serializable
enum class Answer { YES, NO, UNKNOWN }

@Serializable
data class SafetyInput(val danger: Answer, val injuries: Answer, val obstruction: Answer)

@Serializable
enum class SafetyBranch { EMERGENCY, INVESTIGATE, PROPERTY_OBSTRUCTION, PROPERTY_CLEAR }

@Serializable
enum class FactSourceKind { UNKNOWN, OWN_OBSERVATION, REPORTED_BY_OTHER }

@Serializable
data class Fact(
    val text: String,
    val source: String,
    val confirmed: Boolean = false,
    val sourceKind: FactSourceKind = FactSourceKind.UNKNOWN,
    val id: String = "",
)

@Serializable
data class Participant(
    val label: String,
    val role: String,
    val note: String = "",
    val id: String = "",
)

@Serializable
data class AccidentDraft(
    val id: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val zoneId: String,
    val eventAtMillis: Long? = null,
    val location: String = "",
    val notes: String = "",
    val facts: List<Fact> = emptyList(),
    val participants: List<Participant> = emptyList(),
    val diagram: DiagramState = DiagramState(),
    val weather: String = "",
    val lighting: String = "",
    val roadConditions: String = "",
    val witnessNote: String = "",
    val damageNote: String = "",
    val insuranceNote: String = "",
    /** Draft of the paper accident notice: the field key, such as «4.A», to the typed text. */
    val notice: Map<String, String> = emptyMap(),
)

@Serializable
enum class RoadTemplate { BLANK, STRAIGHT, INTERSECTION, ROUNDABOUT, PARKING, YARD, MULTILANE }

@Serializable
enum class DiagramBasis { CONFIRMED, HYPOTHESIS, UNKNOWN }

/** The notice asks for the way before the crash, the crash itself and the final position. */
@Serializable
enum class CarPhase { BEFORE, IMPACT, FINAL }

@Serializable
enum class MarkKind { STOP, GIVE_WAY, MAIN_ROAD, TRAFFIC_LIGHT, CROSSING, SKID, DEBRIS }

@Serializable
data class DiagramMark(val id: String, val kind: MarkKind, val x: Float, val y: Float)

@Serializable
data class DiagramCar(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val angle: Int = 0,
    val basis: DiagramBasis = DiagramBasis.UNKNOWN,
    val phase: CarPhase = CarPhase.IMPACT,
)

@Serializable
data class DiagramState(
    val template: RoadTemplate = RoadTemplate.BLANK,
    val cars: List<DiagramCar> = emptyList(),
    val marks: List<DiagramMark> = emptyList(),
    val mainStreet: String = "",
    val crossStreet: String = "",
)
