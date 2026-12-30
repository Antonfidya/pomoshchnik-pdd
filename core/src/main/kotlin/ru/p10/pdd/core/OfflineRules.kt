package ru.p10.pdd.core

object SafetyRules {
    const val emergencyNumber = "112"
    const val emergencySourceUrl = "https://24.mchs.gov.ru/rekomendacii-naseleniyu/deystviya-pri-dtp"

    fun decide(input: SafetyInput): SafetyBranch = when {
        input.danger != Answer.NO || input.injuries != Answer.NO -> SafetyBranch.EMERGENCY
        input.obstruction == Answer.UNKNOWN -> SafetyBranch.INVESTIGATE
        input.obstruction == Answer.YES -> SafetyBranch.PROPERTY_OBSTRUCTION
        else -> SafetyBranch.PROPERTY_CLEAR
    }
}

object DiagramRules {
    /** Latin letters, as on the official accident notice. */
    private const val labels = "ABCDEFGHJKLMNPQRSTUVWXYZ"

    fun add(state: DiagramState): DiagramState {
        val usedIds = state.cars.mapTo(mutableSetOf()) { it.id }
        val usedLabels = state.cars.mapTo(mutableSetOf()) { it.label }
        val number = (1..state.cars.size + 1).first { "car-$it" !in usedIds }
        val label = (1..state.cars.size + 1).asSequence()
            .map { labels.getOrNull(it - 1)?.toString() ?: "A$it" }
            .first { it !in usedLabels }
        val car = DiagramCar("car-$number", label, 0.5f, 0.5f)
        return state.copy(cars = state.cars + car)
    }

    fun move(state: DiagramState, id: String, x: Float, y: Float): DiagramState {
        if (!x.isFinite() || !y.isFinite()) return state
        val left = x.coerceIn(0f, 1f)
        val top = y.coerceIn(0f, 1f)
        return state.copy(
            cars = state.cars.map { if (it.id == id) it.copy(x = left, y = top) else it },
            marks = state.marks.map { if (it.id == id) it.copy(x = left, y = top) else it },
        )
    }

    fun rotate(state: DiagramState, id: String, degrees: Int = 90): DiagramState =
        state.copy(cars = state.cars.map { car ->
            if (car.id == id) car.copy(angle = Math.floorMod(car.angle % 360 + degrees, 360)) else car
        })

    /** Another position of the same car, a little behind or ahead of the chosen one. */
    fun addPhase(state: DiagramState, id: String, phase: CarPhase): DiagramState {
        val car = state.cars.firstOrNull { it.id == id } ?: return state
        if (state.cars.any { it.label == car.label && it.phase == phase }) return state
        val shift = if (phase == CarPhase.BEFORE) -.2f else .12f
        val turn = Math.toRadians(car.angle.toDouble())
        val twin = add(state).cars.last().copy(label = car.label, angle = car.angle, basis = car.basis, phase = phase)
        return move(state.copy(cars = state.cars + twin), twin.id,
            car.x + shift * Math.cos(turn).toFloat(), car.y + shift * Math.sin(turn).toFloat())
    }

    fun addMark(state: DiagramState, kind: MarkKind): DiagramState {
        val used = state.marks.mapTo(mutableSetOf()) { it.id }
        val number = (1..state.marks.size + 1).first { "mark-$it" !in used }
        return state.copy(marks = state.marks + DiagramMark("mark-$number", kind, .25f, .25f))
    }

    fun remove(state: DiagramState, id: String): DiagramState =
        state.copy(cars = state.cars.filterNot { it.id == id }, marks = state.marks.filterNot { it.id == id })
}
