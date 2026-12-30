package ru.p10.pdd.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Scenes of the textbook. Everything is measured in units of a picture that is SCENE_WIDTH wide;
// y grows downwards, an angle of 0 looks right and grows clockwise, so a right turn is positive.
internal const val SCENE_WIDTH = 320f
private const val LANE = 34f
private const val HALF = LANE / 2

internal data class Pose(val x: Float, val y: Float, val angle: Float)

internal enum class Signal { NONE, LEFT, RIGHT, HAZARD }

internal class Piece(val length: Float, val turn: Float, val signal: Signal)

/** A path made of straight pieces and arcs, so whatever follows it always looks along its own movement. */
internal class Track(val start: Pose, private val pieces: List<Piece> = emptyList(), private val signal: Signal = Signal.NONE) {
    val length = pieces.map { it.length }.sum()

    fun go(distance: Float) = Track(start, pieces + Piece(distance, 0f, signal), signal)
    fun turn(degrees: Float, radius: Float) =
        Track(start, pieces + Piece(radius * abs(degrees) * RADIAN, degrees, signal), signal)
    fun signal(next: Signal) = Track(start, pieces, next)

    /** Moves to the neighbouring lane: to the right when [side] is positive. */
    fun shift(side: Float, radius: Float = 40f): Track {
        val angle = if (side > 0) 30f else -30f
        val arcs = 2 * radius * (1 - cos(30 * RADIAN))
        return turn(angle, radius).go((abs(side) - arcs) / sin(30 * RADIAN)).turn(-angle, radius)
    }

    fun signalAt(distance: Float): Signal {
        var left = distance
        for (piece in pieces) {
            if (left < piece.length) return piece.signal
            left -= piece.length
        }
        return pieces.lastOrNull()?.signal ?: signal
    }

    fun at(distance: Float): Pose {
        var pose = start
        var left = distance.coerceIn(0f, length)
        for (piece in pieces) {
            val part = left.coerceAtMost(piece.length)
            pose = pose.along(piece, part)
            left -= part
            if (left <= 0f) break
        }
        return pose
    }

    private fun Pose.along(piece: Piece, part: Float): Pose {
        val heading = angle * RADIAN
        if (piece.turn == 0f) return copy(x = x + part * cos(heading), y = y + part * sin(heading))
        val radius = piece.length / (piece.turn * RADIAN)
        val swept = piece.turn * part / piece.length
        val end = heading + swept * RADIAN
        return Pose(x + radius * (sin(end) - sin(heading)), y - radius * (cos(end) - cos(heading)), angle + swept)
    }
}

private const val RADIAN = (PI / 180).toFloat()

private fun track(x: Float, y: Float, angle: Float) = Track(Pose(x, y, angle))

/** Where a participant is on its track at [time] and how fast it goes there. */
internal data class Key(val time: Float, val distance: Float, val speed: Float)

private fun steady(length: Float, until: Float) = listOf(Key(0f, 0f, length / until), Key(until, length, length / until))

/** Brakes evenly up to [stop], waits, then speeds up evenly. */
private fun yielding(stop: Float, stopped: Float, leaves: Float, length: Float, until: Float) = listOf(
    Key(0f, 0f, 2 * stop / stopped), Key(stopped, stop, 0f), Key(leaves, stop, 0f),
    Key(until, length, 2 * (length - stop) / (until - leaves)),
)

internal enum class Body(val length: Float, val width: Float) {
    CAR(38f, 19f), BUS(72f, 23f), TRAM(88f, 22f), TRAIN(150f, 28f), AMBULANCE(48f, 21f),
    PERSON(9f, 14f), CYCLIST(26f, 10f), BARRIER(40f, 22f),
}

internal data class Actor(
    val id: String,
    val body: Body,
    val track: Track,
    val keys: List<Key> = emptyList(),
    val label: String = "",
    val own: Boolean = false,
    /** Place in the order of passing. The same number starts the matching step of the text. */
    val order: Int = 0,
    val yieldsTo: Set<String> = emptySet(),
    val arrow: Boolean = keys.isNotEmpty(),
) {
    fun distanceAt(time: Float): Float {
        if (keys.isEmpty()) return 0f
        val next = keys.indexOfFirst { it.time > time }
        if (next == 0) return keys.first().distance
        if (next < 0) return keys.last().distance
        val a = keys[next - 1]
        val b = keys[next]
        val span = b.time - a.time
        val t = (time - a.time) / span
        val t2 = t * t
        val t3 = t2 * t
        return (2 * t3 - 3 * t2 + 1) * a.distance + (t3 - 2 * t2 + t) * span * a.speed +
            (3 * t2 - 2 * t3) * b.distance + (t3 - t2) * span * b.speed
    }

    fun poseAt(time: Float): Pose = track.at(distanceAt(time))
    fun signalAt(time: Float): Signal = track.signalAt(distanceAt(time))
}

internal enum class Stroke { SOLID, DASHED, DOUBLE, SOLID_NEAR, STOP }
internal enum class Lamp { RED, YELLOW, GREEN }
internal enum class Gesture { SIDES, FORWARD, UP }

/** Everything that stands still. */
internal sealed interface Mark {
    data class Road(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val width: Float) : Mark
    data class Corners(val x: Float, val y: Float, val halfX: Float, val halfY: Float) : Mark
    data class Ring(val x: Float, val y: Float, val outer: Float, val island: Float) : Mark
    data class Bay(val left: Float, val right: Float, val y: Float, val depth: Float) : Mark
    data class Walk(val x: Float, val y: Float, val width: Float, val height: Float) : Mark
    data class Main(val track: Track) : Mark
    data class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val stroke: Stroke) : Mark
    /** Stripes run along the movement of cars; [across] is true for a crossing over a horizontal road. */
    data class Zebra(val x: Float, val y: Float, val width: Float, val height: Float, val across: Boolean) : Mark
    data class Rails(val x1: Float, val y1: Float, val x2: Float, val y2: Float) : Mark
    data class Zone(val points: List<Pair<Float, Float>>) : Mark
    data class Size(val from: Float, val to: Float, val y: Float, val text: String) : Mark
    data class Note(val x: Float, val y: Float, val text: String, val onRoad: Boolean = false) : Mark
    data class Light(val x: Float, val y: Float, val phases: List<Pair<Float, Lamp>>, val rightArrow: Boolean = false) : Mark
    data class Sign(val x: Float, val y: Float, val number: String) : Mark
    data class Officer(val x: Float, val y: Float, val gesture: Gesture) : Mark
    data class Route(val track: Track, val allowed: Boolean, val own: Boolean = false) : Mark
    data class Stop(val x: Float, val y: Float) : Mark
    data class Triangle(val x: Float, val y: Float) : Mark
    data class Hitch(val x1: Float, val x2: Float, val y: Float, val rigid: Boolean) : Mark
}

internal data class LessonPlan(
    val id: String,
    val title: String,
    val height: Float,
    val marks: List<Mark>,
    val actors: List<Actor>,
    /** Seconds of movement; zero for a still picture. */
    val duration: Float,
    val picture: String,
    val steps: List<String>,
    val points: List<String>,
) {
    val basis = (if (points.size == 1) "ПДД РФ, пункт " else "ПДД РФ, пункты ") + points.joinToString()
    val description = "$title. $picture $basis."
}

// --- A crossroads with one lane each way: centre, half-lengths of the arms and the four approaches.

private const val CX = 160f
private const val CY = 132f
private const val CROSS_HEIGHT = 2 * CY
private const val ARM_X = 136f
private const val ARM_Y = 108f
/** From the centre of the crossroads to the centre of a car that waits at the stop line. */
private const val WAIT = LANE + 4 + 5 + 19

private enum class From(val angle: Float, val arm: Float, val exit: Float) {
    SOUTH(-90f, ARM_Y, ARM_X), NORTH(90f, ARM_Y, ARM_X), WEST(0f, ARM_X, ARM_Y), EAST(180f, ARM_X, ARM_Y);

    val stop = arm - WAIT

    private fun begin(back: Float): Track {
        val heading = angle * RADIAN
        return track(CX - back * cos(heading) - HALF * sin(heading), CY - back * sin(heading) + HALF * cos(heading), angle)
    }

    fun straight(back: Float = arm) = begin(back).go(back + arm)
    fun right(back: Float = arm, radius: Float = 28f) = begin(back).signal(Signal.RIGHT).go(back - HALF - radius)
        .turn(90f, radius).signal(Signal.NONE).go(exit - HALF - radius)
    fun left(back: Float = arm, radius: Float = 42f) = begin(back).signal(Signal.LEFT).go(back + HALF - radius)
        .turn(-90f, radius).signal(Signal.NONE).go(exit + HALF - radius)
    /** A flatter left turn: two oncoming cars pass each other without crossing paths. */
    fun flatLeft() = begin(arm).signal(Signal.LEFT).go(arm + HALF - 62f).turn(-45f, 18f).go(44f * sqrt(2f)).turn(-45f, 18f)
        .signal(Signal.NONE).go(exit + HALF - 62f)
    fun waiting(back: Float = WAIT) = begin(back)
}

private fun crossroads(halfX: Float = LANE, stopLines: Boolean = false): List<Mark> = buildList {
    add(Mark.Road(0f, CY, SCENE_WIDTH, CY, 2 * LANE))
    add(Mark.Road(CX, 0f, CX, CROSS_HEIGHT, 2 * halfX))
    add(Mark.Corners(CX, CY, halfX, LANE))
    val gapX = halfX + 6
    val gapY = LANE + 6
    val middle = if (halfX > LANE) Stroke.DOUBLE else Stroke.DASHED
    add(Mark.Line(0f, CY, CX - gapX, CY, Stroke.DASHED))
    add(Mark.Line(CX + gapX, CY, SCENE_WIDTH, CY, Stroke.DASHED))
    add(Mark.Line(CX, 0f, CX, CY - gapY, middle))
    add(Mark.Line(CX, CY + gapY, CX, CROSS_HEIGHT, middle))
    if (halfX > LANE) for (side in listOf(-LANE, LANE)) {
        add(Mark.Line(CX + side, 0f, CX + side, CY - gapY, Stroke.DASHED))
        add(Mark.Line(CX + side, CY + gapY, CX + side, CROSS_HEIGHT, Stroke.DASHED))
    }
    if (stopLines) {
        add(Mark.Line(CX + 3, CY + gapY, CX + halfX - 2, CY + gapY, Stroke.STOP))
        add(Mark.Line(CX - halfX + 2, CY - gapY, CX - 3, CY - gapY, Stroke.STOP))
        add(Mark.Line(CX - gapX, CY + 3, CX - gapX, CY + LANE - 2, Stroke.STOP))
        add(Mark.Line(CX + gapX, CY - LANE + 2, CX + gapX, CY - 3, Stroke.STOP))
    }
}

private fun light(vararg phases: Pair<Float, Lamp>, x: Float = 216f, rightArrow: Boolean = false) =
    Mark.Light(x, 206f, phases.toList(), rightArrow)

private fun street(y: Float, lanes: Int = 2, stroke: Stroke = Stroke.DASHED): List<Mark> = buildList {
    add(Mark.Road(0f, y, SCENE_WIDTH, y, lanes * LANE))
    for (line in 1 until lanes) {
        val at = y + (line - lanes / 2f) * LANE
        add(Mark.Line(0f, at, SCENE_WIDTH, at, stroke))
    }
}

private fun own(track: Track, keys: List<Key> = emptyList(), order: Int = 0, yieldsTo: Set<String> = emptySet(),
    arrow: Boolean = keys.isNotEmpty(), id: String = "own") =
    Actor(id, Body.CAR, track, keys, "Вы", true, order, yieldsTo, arrow)

private fun car(label: String, track: Track, keys: List<Key> = emptyList(), order: Int = 0, yieldsTo: Set<String> = emptySet()) =
    Actor(label, Body.CAR, track, keys, label, false, order, yieldsTo)

private fun walker(track: Track, until: Float, order: Int = 1) =
    Actor("walker", Body.PERSON, track, steady(track.length, until), "пешеход", order = order)

private fun MutableList<LessonPlan>.scene(id: String, title: String, height: Float, marks: List<Mark>, actors: List<Actor>,
    picture: String, steps: List<String>, vararg points: String) {
    add(LessonPlan(id, title, height, marks, actors, actors.flatMap { it.keys }.maxOfOrNull { it.time } ?: 0f, picture, steps, points.toList()))
}

// --- Stopping distance: an example with assumptions, not a norm.

internal const val EXAMPLE_KMH = 60
internal const val EXAMPLE_REACTION = 1f
internal const val DRY_GRIP = 0.7f
internal const val WET_GRIP = 0.4f
private const val GRAVITY = 9.81f
private const val EXAMPLE_SPEED = EXAMPLE_KMH / 3.6f

internal val reactionMetres = EXAMPLE_SPEED * EXAMPLE_REACTION
internal fun brakingMetres(grip: Float) = EXAMPLE_SPEED * EXAMPLE_SPEED / (2 * grip * GRAVITY)

private fun stoppingKeys(grip: Float, scale: Float): List<Key> {
    val speed = EXAMPLE_SPEED * scale
    return listOf(Key(0f, 0f, speed), Key(EXAMPLE_REACTION, reactionMetres * scale, speed),
        Key(EXAMPLE_REACTION + EXAMPLE_SPEED / (grip * GRAVITY), (reactionMetres + brakingMetres(grip)) * scale, 0f))
}

internal val lessonPlans: Map<String, LessonPlan> = buildList {
    crossroadsScenes()
    controllerScenes()
    turningScenes()
    laneScenes()
    overtakingScenes()
    passingScenes()
    stillScenes()
}.associateBy { it.id }

private fun MutableList<LessonPlan>.crossroadsScenes() {
    val south = From.SOUTH
    scene("equal-right", "Помеха справа", CROSS_HEIGHT, crossroads() + Mark.Sign(216f, 200f, "1.6"),
        listOf(
            car("А", From.EAST.straight(), steady(272f, 3f), 1),
            own(south.straight(), yielding(south.stop, 1.3f, 1.9f, 216f, 4.2f), 2, setOf("А")),
        ),
        "Перекрёсток равнозначных дорог. Вы подъезжаете снизу и едете прямо, машина А приближается справа и тоже едет прямо.",
        listOf("Машина А приближается к вам справа. Она едет первой.",
            "Вы останавливаетесь перед перекрёстком, пропускаете А и едете прямо."), "13.11")

    scene("equal-tram", "Трамвай на равнозначном перекрёстке", CROSS_HEIGHT,
        crossroads() + listOf(Mark.Rails(0f, CY + HALF, SCENE_WIDTH, CY + HALF), Mark.Sign(216f, 200f, "1.6")),
        listOf(
            Actor("tram", Body.TRAM, track(40f, CY + HALF, 0f).go(236f), steady(236f, 3.6f), "ТРАМВАЙ", order = 1),
            own(south.straight(), yielding(south.stop, 1.3f, 3f, 216f, 5.2f), 2, setOf("tram")),
        ),
        "Перекрёсток равнозначных дорог. Вы подъезжаете снизу, трамвай приближается слева. Оба едут прямо.",
        listOf("Трамвай едет первым, хотя он слева: на таком перекрёстке у него преимущество независимо от направления движения.",
            "Вы ждёте перед перекрёстком и едете после трамвая."), "13.11")

    scene("main-secondary", "Главная и второстепенная дорога", CROSS_HEIGHT,
        crossroads() + listOf(Mark.Main(track(0f, CY, 0f).go(SCENE_WIDTH)), Mark.Sign(216f, 200f, "2.4"),
            Mark.Sign(96f, 192f, "2.1"), Mark.Sign(224f, 72f, "2.1")),
        listOf(
            car("А", From.WEST.straight(), steady(272f, 3f), 1),
            car("Б", From.EAST.straight(), steady(272f, 3.4f), 1),
            own(south.straight(), yielding(south.stop, 1.3f, 2.1f, 216f, 4.4f), 2, setOf("А", "Б")),
        ),
        "Горизонтальная дорога главная, она выделена. По ней едут машины А и Б. Вы подъезжаете снизу по второстепенной дороге, перед вами знак «Уступите дорогу».",
        listOf("Машины А и Б едут по главной дороге первыми. Куда они поедут дальше, для вас не важно.",
            "Вы на второстепенной дороге: ждёте, пока обе проедут, затем едете."), "13.9")

    scene("main-turns", "Главная дорога меняет направление", CROSS_HEIGHT,
        crossroads() + listOf(Mark.Main(track(CX, CROSS_HEIGHT, -90f).go(CY - LANE).turn(-90f, LANE).go(CX - LANE)),
            Mark.Sign(212f, 190f, "2.1"), Mark.Sign(212f, 218f, "8.13")),
        listOf(
            own(south.left(), steady(south.left().length, 3.2f), 1),
            car("А", From.WEST.straight(), yielding(From.WEST.stop, 1.4f, 2.3f, 272f, 4.6f), 2, setOf("own")),
            car("Б", From.EAST.left(), yielding(From.EAST.stop, 1.5f, 3.8f, From.EAST.left().length, 6.2f), 3, setOf("own", "А")),
        ),
        "Главная дорога идёт снизу налево, она выделена. Вы на главной снизу и поворачиваете налево. Машина А на главной слева едет прямо. Машина Б справа, на второстепенной дороге, поворачивает налево.",
        listOf("Вы и А на главной, между собой действует правило помехи справа. Вы для А справа, поэтому вы едете первыми.",
            "Затем едет А: она на главной дороге.",
            "Машина Б едет последней. Она справа от вас, но на второстепенной дороге."), "13.9", "13.10", "13.11")

    scene("left-oncoming", "Поворот налево и встречная машина", CROSS_HEIGHT,
        crossroads(stopLines = true) + light(0f to Lamp.GREEN),
        listOf(
            car("А", From.NORTH.straight(), steady(216f, 2.6f), 1),
            own(south.left(), yielding(78f, 1.8f, 2f, south.left().length, 4.4f), 2, setOf("А")),
        ),
        "Перекрёсток со светофором, вам и встречной машине А горит зелёный. А едет прямо, вы поворачиваете налево.",
        listOf("Встречная машина А едет прямо первой. Так же вы уступаете встречной, которая поворачивает направо.",
            "Вы ждёте, не выезжая на полосу А, и поворачиваете после неё."), "13.4")

    val flat = south.flatLeft()
    scene("left-pair", "Обе машины поворачивают налево", CROSS_HEIGHT, crossroads(stopLines = true) + light(0f to Lamp.GREEN),
        listOf(own(flat, steady(flat.length, 3.4f), 1), car("А", From.NORTH.flatLeft(), steady(flat.length, 3.4f), 1)),
        "Перекрёсток со светофором, горит зелёный. Вы и встречная машина А поворачиваете налево по траекториям, которые не пересекаются.",
        listOf("Вы и А поворачиваете одновременно: уступать нужно встречным, которые едут прямо или направо, а здесь обе машины едут налево.",
            "Если места мало и траектории пересекаются, не спешите: убедитесь, что вас пропускают."), "13.4")

    val turn = south.waiting(ARM_Y).signal(Signal.RIGHT).go(63f).turn(90f, 28f).signal(Signal.NONE).go(43f)
    scene("arrow-section", "Стрелка вместе с красным сигналом", CROSS_HEIGHT,
        crossroads(stopLines = true) + light(0f to Lamp.RED, rightArrow = true),
        listOf(
            car("А", From.WEST.straight(), steady(272f, 2.8f), 1),
            own(turn, yielding(south.stop, 1.3f, 1.9f, turn.length, 4.2f), 2, setOf("А")),
        ),
        "На вашем светофоре горит красный и одновременно зелёная стрелка направо в дополнительной секции. Слева по пересекаемой дороге прямо едет машина А.",
        listOf("Машина А едет с другого направления. Она проезжает первой.",
            "Стрелка разрешает вам только поворот направо. Вы уступаете А и поворачиваете."), "6.3", "13.5")

    scene("yellow-light", "Жёлтый сигнал", CROSS_HEIGHT,
        crossroads(stopLines = true) + light(0f to Lamp.YELLOW, 1.9f to Lamp.RED),
        listOf(
            car("А", From.NORTH.straight(66f), steady(174f, 2.2f), 1),
            own(south.waiting(ARM_Y).go(south.stop), listOf(Key(0f, 0f, 2 * south.stop / 1.6f), Key(1.6f, south.stop, 0f), Key(2.8f, south.stop, 0f)), 2),
        ),
        "На светофоре загорелся жёлтый. Вы ещё не доехали до стоп-линии. Встречная машина А уже у самой линии.",
        listOf("Машина А не может остановиться без экстренного торможения. Ей разрешено проехать.",
            "Вы успеваете плавно затормозить. Жёлтый запрещает движение: остановитесь перед стоп-линией и ждите."), "6.2", "6.13", "6.14")
}

private fun MutableList<LessonPlan>.controllerScenes() {
    fun waiting(south: Float = WAIT) = listOf(own(From.WEST.waiting()), car("А", From.EAST.waiting()),
        car("Б", From.NORTH.waiting()), car("В", From.SOUTH.waiting(south)))
    val stopEast = Mark.Stop(CX + 32, CY - HALF)
    val stopNorth = Mark.Stop(CX - HALF, CY - 32)
    val stopSouth = Mark.Stop(CX + HALF, CY + 32)
    /** Arrows begin at the bumper, not under the car. */
    fun route(full: Track, own: Boolean = false) = Mark.Route(full, true, own)
    val nose = WAIT - 21

    scene("controller-side", "Регулировщик: руки в стороны или опущены", CROSS_HEIGHT,
        crossroads() + listOf(Mark.Officer(CX, CY, Gesture.SIDES), stopNorth, stopSouth,
            route(From.WEST.straight(nose), true), route(From.WEST.right(nose, 20f), true),
            route(From.EAST.straight(nose)), route(From.EAST.right(nose, 20f))),
        waiting(),
        "Регулировщик в центре стоит лицом к верхнему краю рисунка, руки вытянуты в стороны. Вы слева, у его левого бока, машина А — у правого. Б стоит перед грудью, В — за спиной.",
        listOf("Вы и А смотрите на регулировщика сбоку: можно прямо и направо, трамваю — только прямо.",
            "Б и В видят грудь или спину: движение запрещено.",
            "Опущенные руки означают то же самое. Пешеходам со стороны боков переходить дорогу разрешено."), "6.10")

    scene("controller-right-arm", "Регулировщик: правая рука вперёд", CROSS_HEIGHT,
        crossroads() + listOf(Mark.Zebra(CX - LANE, CY + 40, 2 * LANE, 18f, false), Mark.Officer(CX, CY, Gesture.FORWARD),
            stopEast, Mark.Stop(CX + HALF, CY + 49),
            route(From.WEST.straight(nose), true), route(From.WEST.right(nose, 20f), true), route(From.WEST.left(nose, 18f), true),
            route(From.NORTH.right(nose, 20f))),
        waiting(WAIT + 18) + Actor("walker", Body.PERSON, track(CX - LANE - 10, CY + 49, 0f), label = "пешеход"),
        "Регулировщик в центре стоит лицом к верхнему краю рисунка, правая рука вытянута вперёд. Вы слева, у его левого бока. Б стоит перед грудью, А — у правого бока, В — за спиной.",
        listOf("Вы со стороны левого бока: можно во всех направлениях, трамваю — только налево.",
            "Б со стороны груди: можно только направо.",
            "А и В со стороны правого бока и спины: движение запрещено.",
            "Пешеходам можно переходить за спиной регулировщика. Поворачивая туда, уступите им."), "6.10", "13.1")

    scene("controller-up", "Регулировщик: рука поднята вверх", CROSS_HEIGHT,
        crossroads() + listOf(Mark.Officer(CX, CY, Gesture.UP), Mark.Stop(CX - 32, CY + HALF), stopEast, stopNorth, stopSouth),
        waiting(),
        "Регулировщик в центре поднял руку вверх. Машины стоят со всех четырёх сторон.",
        listOf("Рука поднята: всем машинам и пешеходам со всех сторон движение запрещено.",
            "Исключение: если вы не можете остановиться без экстренного торможения, разрешается проехать дальше.",
            "Ждите следующего сигнала регулировщика."), "6.10", "6.14")
}

private fun MutableList<LessonPlan>.turningScenes() {
    // The entry is an arc that touches the ring, so the car never turns on the spot.
    val cy = 150f
    val bend = 52.1f
    val along = 55.24f
    val ring = track(CX + HALF, 272f, -90f).signal(Signal.RIGHT).go(272f - cy - along).turn(bend, 26f).signal(Signal.NONE)
        .turn(-52.1f, 44f).signal(Signal.RIGHT).turn(-52.1f, 44f).turn(bend, 26f).signal(Signal.NONE).go(66f)
    val circling = track(CX + 44 * cos(205 * RADIAN), cy + 44 * sin(205 * RADIAN), 115f).turn(-110f, 44f).signal(Signal.RIGHT)
        .turn(-57.1f, 44f).turn(bend, 26f).signal(Signal.NONE).go(80f)
    scene("roundabout", "Въезд на круговое движение", 300f,
        listOf(Mark.Road(0f, cy, SCENE_WIDTH, cy, 2 * LANE), Mark.Road(CX, 0f, CX, 300f, 2 * LANE), Mark.Ring(CX, cy, 66f, 23f),
            Mark.Line(0f, cy, 88f, cy, Stroke.DASHED), Mark.Line(232f, cy, SCENE_WIDTH, cy, Stroke.DASHED),
            Mark.Line(CX, 0f, CX, 78f, Stroke.DASHED), Mark.Line(CX, 222f, CX, 300f, Stroke.DASHED),
            Mark.Sign(216f, 238f, "2.4"), Mark.Sign(216f, 268f, "4.3")),
        listOf(
            car("А", circling, steady(circling.length, 3.1f), 1),
            own(ring, yielding(35f, 1.3f, 2f, ring.length, 4.8f), 2, setOf("А")),
        ),
        "Перекрёсток с круговым движением и знаком 4.3. Машина А уже едет по кругу против часовой стрелки. Вы подъезжаете снизу, перед вами знак «Уступите дорогу».",
        listOf("Машина А уже на круге. Она проезжает первой.",
            "Вы ждёте перед кругом, въезжаете после А и двигаетесь против часовой стрелки."), "13.11(1)")

    val right = From.SOUTH.right()
    scene("pedestrian-turn", "Поворот направо и пешеход", CROSS_HEIGHT,
        crossroads() + Mark.Zebra(236f, CY - LANE, 18f, 2 * LANE, true),
        listOf(
            walker(track(245f, 84f, 90f).go(96f), 3.4f),
            own(right, yielding(114f, 2f, 2.9f, right.length, 4.3f), 2, setOf("walker")),
        ),
        "Вы подъезжаете снизу и поворачиваете направо. Дорогу, на которую вы поворачиваете, переходит пешеход.",
        listOf("Пешеход переходит первым. Так же уступают велосипедисту и человеку на самокате.",
            "Вы начинаете поворот, останавливаетесь перед переходом и едете, когда путь свободен."), "13.1")

    scene("pedestrian-crossing", "Нерегулируемый пешеходный переход", 190f,
        street(95f) + listOf(Mark.Zebra(148f, 61f, 24f, 68f, true), Mark.Sign(122f, 156f, "5.19.1"), Mark.Sign(236f, 34f, "5.19.1")),
        listOf(
            walker(track(160f, 146f, -90f).go(108f), 3.6f),
            own(track(24f, 112f, 0f).go(272f), yielding(100f, 1.8f, 3.3f, 272f, 5.3f), 2, setOf("walker")),
            car("А", track(296f, 78f, 180f).go(272f), yielding(100f, 1.8f, 3.3f, 272f, 5.3f), 2, setOf("walker")),
        ),
        "Дорога с пешеходным переходом без светофора. Пешеход вступает на переход. Вы подъезжаете слева, машина А — справа.",
        listOf("Пешеход вступил на дорогу. Он идёт первым.",
            "Вы и А останавливаетесь перед переходом и едете, когда пешеход освободил путь."), "14.1")

    val bus = track(150f, 131f, 0f).signal(Signal.LEFT).shift(-LANE, 80f).signal(Signal.NONE).go(24f)
    scene("bus-leaves", "Автобус отъезжает от остановки", 190f,
        street(80f) + listOf(Mark.Bay(70f, 236f, 114f, 34f), Mark.Sign(256f, 150f, "5.16"), Mark.Note(153f, 166f, "остановка, населённый пункт")),
        listOf(
            Actor("bus", Body.BUS, bus, listOf(Key(0f, 0f, 0f), Key(1.2f, 0f, 0f), Key(3.9f, bus.length, 80f)), "АВТОБУС", order = 1),
            own(track(24f, 97f, 0f).go(166f), yielding(40f, 1.2f, 2.9f, 166f, 4.8f), 2, setOf("bus")),
        ),
        "Населённый пункт. Автобус стоит на обозначенной остановке справа и включил левый указатель поворота. Вы подъезжаете сзади по полосе.",
        listOf("Автобус начинает движение от остановки. Его водитель сначала убеждается, что ему уступают.",
            "Вы притормаживаете, пропускаете автобус и едете за ним."), "18.3")

    val yard = track(202f, 200f, -90f).signal(Signal.RIGHT).go(85f).turn(90f, 28f).signal(Signal.NONE).go(18f)
    scene("yard-exit", "Выезд со двора", 230f,
        street(70f) + listOf(Mark.Walk(0f, 104f, SCENE_WIDTH, 20f), Mark.Road(188f, 100f, 188f, 230f, 56f),
            Mark.Walk(160f, 106f, 56f, 16f), Mark.Note(80f, 190f, "двор"), Mark.Note(50f, 114f, "тротуар")),
        listOf(
            walker(track(262f, 114f, 180f).go(152f), 3.6f),
            car("А", track(24f, 87f, 0f).go(272f), steady(272f, 2.8f), 1),
            own(yard, yielding(52f, 1.4f, 2.2f, yard.length, 4f), 2, setOf("walker", "А")),
        ),
        "Вы выезжаете со двора снизу и поворачиваете направо. По тротуару идёт пешеход, по дороге слева приближается машина А.",
        listOf("Пешеход на тротуаре и машина А на дороге движутся первыми.",
            "Вы останавливаетесь перед тротуаром, пропускаете обоих и выезжаете."), "8.3")
}

private fun MutableList<LessonPlan>.laneScenes() {
    val change = track(100f, 99f, 0f).signal(Signal.LEFT).go(20f).shift(-LANE).signal(Signal.NONE).go(34f)
    scene("lane-change", "Перестроение в занятую полосу", 164f, street(82f),
        listOf(
            car("А", track(40f, 65f, 0f).go(256f), steady(256f, 2.6f), 1),
            own(change, listOf(Key(0f, 0f, 15f), Key(1.4f, 20f, 15f), Key(3.8f, change.length, 90f)), 2, setOf("А")),
        ),
        "Две полосы в одну сторону, слева направо. Вы в правой полосе и хотите перестроиться налево. В левой полосе прямо едет машина А.",
        listOf("Машина А едет по своей полосе, не меняя направления. Она проезжает первой.",
            "Вы включаете указатель поворота, пропускаете А и перестраиваетесь. Указатель преимущества не даёт."), "8.1", "8.2", "8.4")

    val leftward = track(76f, 126f, 0f).signal(Signal.LEFT).go(16f).shift(-LANE).signal(Signal.NONE).go(110f)
    val rightward = track(60f, 58f, 0f).signal(Signal.RIGHT).go(30f).shift(LANE).signal(Signal.NONE).go(30f)
    scene("lane-change-both", "Перестраиваются оба", 184f, street(92f, 3),
        listOf(
            car("А", leftward, steady(leftward.length, 2.8f), 1),
            own(rightward, listOf(Key(0f, 0f, 20f), Key(1.6f, 30f, 18f), Key(4.2f, rightward.length, 70f)), 2, setOf("А")),
        ),
        "Три полосы в одну сторону, слева направо. Вы в левой полосе, машина А в правой. Обе хотят в среднюю.",
        listOf("Машина А справа от вас. Она перестраивается первой.",
            "Вы остаётесь в своей полосе, пропускаете А и перестраиваетесь после неё."), "8.4")

    val wide = crossroads(2 * LANE, stopLines = true)
    val leftTurn = From.SOUTH.left()
    val rightTurn = track(CX + 1.5f * LANE, CY + ARM_Y, -90f).signal(Signal.RIGHT).go(63f).turn(90f, 28f).signal(Signal.NONE).go(57f)
    scene("turn-lanes", "Из каких полос поворачивают", CROSS_HEIGHT, wide + light(0f to Lamp.GREEN, x = 250f),
        listOf(own(leftTurn, steady(leftTurn.length, 3.4f), 1), car("А", rightTurn, steady(rightTurn.length, 2.8f), 2)),
        "На вашей дороге две полосы в каждую сторону. Вы в крайней левой полосе своего направления и поворачиваете налево. Машина А в крайней правой поворачивает направо. Встречных машин нет.",
        listOf("Налево и на разворот — из крайнего левого положения. Вы заняли его заранее.",
            "Направо — из крайнего правого положения, ближе к правому краю.",
            "Знаки или разметка могут задать другой порядок. Для кругового движения действует исключение."), "8.5", "8.6")

    val back = From.SOUTH.waiting(ARM_Y).signal(Signal.LEFT).go(94f).turn(-180f, LANE).signal(Signal.NONE).go(94f)
    scene("u-turn", "Разворот на перекрёстке", CROSS_HEIGHT, wide + light(0f to Lamp.GREEN, x = 250f),
        listOf(
            car("А", From.NORTH.straight(), steady(216f, 2.6f), 1),
            own(back, yielding(86f, 1.8f, 2f, back.length, 4.6f), 2, setOf("А")),
        ),
        "Перекрёсток со светофором, горит зелёный. Вы в крайней левой полосе и разворачиваетесь. Встречная машина А едет прямо.",
        listOf("Встречная машина А едет первой.",
            "Вы ждёте на перекрёстке, пропускаете А и разворачиваетесь. На пешеходном переходе разворот запрещён."), "8.5", "8.11", "13.4")
}

private fun MutableList<LessonPlan>.overtakingScenes() {
    val pass = track(28f, 99f, 0f).signal(Signal.LEFT).go(6f).shift(-LANE).signal(Signal.NONE).go(80f)
        .signal(Signal.RIGHT).shift(LANE).signal(Signal.NONE).go(14f)
    scene("overtake", "Обгон", 164f, street(82f),
        listOf(
            own(pass, steady(pass.length, 3.8f)),
            car("А", track(106f, 99f, 0f).go(50f), steady(50f, 3.8f)),
        ),
        "Дорога с одной полосой в каждую сторону и прерывистой линией. Вы обгоняете медленную машину А по свободной встречной полосе.",
        listOf("Убедитесь, что встречная полоса свободна на нужном расстоянии. Включите левый указатель и выезжайте.",
            "Проезжайте мимо А. Её водитель не должен мешать обгону и ускоряться.",
            "Включите правый указатель и вернитесь в свою полосу, не мешая А."), "8.1", "11.1", "11.2", "11.3")

    scene("overtake-oncoming", "Обгон нельзя: встречная машина", 164f,
        street(82f) + Mark.Route(track(62f, 95f, 0f).shift(-30f, 30f).go(24f), false),
        listOf(
            car("Б", track(296f, 65f, 180f).go(272f), steady(272f, 3.2f), 1),
            car("А", track(104f, 99f, 0f).go(120f), steady(120f, 3.2f)),
            own(track(40f, 99f, 0f).go(120f), steady(120f, 3.2f), 2, arrow = false),
        ),
        "Вы едете за машиной А. По встречной полосе приближается машина Б. Путь обгона перечёркнут.",
        listOf("Встречная полоса занята машиной Б. Начинать обгон нельзя.",
            "Вы остаётесь за А и держите дистанцию."), "9.10", "11.1")

    val first = track(84f, 99f, 0f).signal(Signal.LEFT).shift(-LANE).signal(Signal.NONE).go(36f)
        .signal(Signal.RIGHT).shift(LANE).signal(Signal.NONE).go(8f)
    scene("overtake-first", "Обгон нельзя: впереди уже обгоняют", 164f,
        street(82f) + Mark.Route(track(30f, 95f, 0f).shift(-30f, 24f), false),
        listOf(
            car("А", first, steady(first.length, 3.4f), 1),
            car("Б", track(154f, 99f, 0f).go(18f), steady(18f, 3.4f)),
            own(track(24f, 99f, 0f).go(56f), steady(56f, 3.4f), 2, arrow = false),
        ),
        "Вы едете за машиной А. Она уже выезжает на встречную полосу и обгоняет машину Б. Ваш путь обгона перечёркнут.",
        listOf("Машина А впереди вас уже обгоняет Б.",
            "Вы не начинаете обгон и остаётесь в своей полосе."), "11.2")

    scene("overtake-crossing", "Обгон нельзя: пешеходный переход", 176f,
        street(82f) + listOf(Mark.Zebra(206f, 48f, 24f, 68f, true), Mark.Sign(184f, 142f, "5.19.1"),
            Mark.Route(track(72f, 95f, 0f).shift(-30f, 30f).go(34f), false)),
        listOf(
            walker(track(218f, 134f, -90f).go(110f), 3.6f),
            car("А", track(112f, 99f, 0f).go(184f), yielding(70f, 1.6f, 3.3f, 184f, 5.2f), 2, setOf("walker")),
            own(track(48f, 99f, 0f).go(203f), yielding(82f, 1.8f, 3.5f, 203f, 5.6f), 3, setOf("walker"), arrow = false),
        ),
        "Впереди пешеходный переход, на него вступает пешеход. Машина А перед вами тормозит. Путь обгона перечёркнут.",
        listOf("Пешеход переходит дорогу первым.",
            "Машина А останавливается перед переходом.",
            "Вы тоже останавливаетесь. Обгон на переходе запрещён, а пешехода за машиной А может быть не видно."), "11.4", "14.1", "14.2")
}

private fun MutableList<LessonPlan>.passingScenes() {
    val around = track(24f, 99f, 0f).go(62f).signal(Signal.LEFT).shift(-26f, 30f).signal(Signal.NONE).go(72f)
        .signal(Signal.RIGHT).shift(26f, 30f).signal(Signal.NONE).go(8f)
    scene("narrow-pass", "Препятствие на вашей стороне", 170f, street(82f) + Mark.Sign(60f, 142f, "1.25"),
        listOf(
            car("А", track(296f, 65f, 180f).go(272f), steady(272f, 3f), 1),
            own(around, yielding(62f, 1.4f, 2.4f, around.length, 5f), 2, setOf("А")),
            Actor("barrier", Body.BARRIER, track(185f, 107f, 0f)),
        ),
        "На вашей полосе ограждение. Чтобы его объехать, нужно выехать на встречную полосу. Навстречу едет машина А, её полоса свободна.",
        listOf("Препятствие на вашей стороне, поэтому встречная машина А проезжает первой.",
            "Вы ждёте перед препятствием и объезжаете его после А."), "11.7")

    val climb = track(296f, 65f, 180f).signal(Signal.LEFT).shift(-26f, 30f).signal(Signal.NONE).go(58f)
        .signal(Signal.RIGHT).shift(26f, 30f).signal(Signal.NONE).go(92f)
    scene("slope-pass", "Препятствие на уклоне", 176f,
        street(82f) + listOf(Mark.Sign(36f, 144f, "1.13"), Mark.Note(110f, 144f, "вы: на спуск →"),
            Mark.Sign(284f, 24f, "1.14"), Mark.Note(214f, 24f, "← А: на подъём")),
        listOf(
            car("А", climb, steady(climb.length, 3.6f), 1),
            own(track(24f, 99f, 0f).go(272f), yielding(40f, 1.4f, 2.6f, 272f, 4.8f), 2, setOf("А")),
            Actor("barrier", Body.BARRIER, track(200f, 57f, 0f)),
        ),
        "Уклон обозначен знаками 1.13 и 1.14. Вы едете слева направо на спуск. Машина А поднимается навстречу и объезжает ограждение на своей полосе.",
        listOf("Машина А едет на подъём. Она проезжает первой, хотя препятствие на её стороне.",
            "Вы едете на спуск: останавливаетесь заранее и ждёте."), "11.7")

    scene("railway", "Железнодорожный переезд", 218f,
        street(90f) + listOf(Mark.Rails(236f, 0f, 236f, 218f), Mark.Size(148f, 228f, 142f, "не ближе 10 м"),
            Mark.Sign(92f, 152f, "1.2"), Mark.Sign(124f, 152f, "1.3.1")),
        listOf(
            Actor("train", Body.TRAIN, track(236f, 236f, -90f).go(324f), steady(324f, 3.4f), "ПОЕЗД", order = 1),
            own(track(24f, 107f, 0f).go(272f), yielding(101f, 1.6f, 3.2f, 272f, 5.2f), 2, setOf("train")),
        ),
        "Переезд без шлагбаума и светофора, один путь. Снизу приближается поезд. Вы подъезжаете слева.",
        listOf("Поезд проезжает первым.",
            "Вы останавливаетесь не ближе 10 м до ближайшего рельса: здесь нет стоп-линии, знака 2.5, светофора и шлагбаума.",
            "Убедитесь, что путь свободен с обеих сторон, и только потом проезжайте."), "15.1", "15.2", "15.3", "15.4")

    val aside = track(130f, 65f, 0f).signal(Signal.RIGHT).go(8f).shift(LANE).signal(Signal.NONE).go(26f)
    scene("emergency-vehicle", "Машина с маячком и сиреной", 164f, street(82f),
        listOf(
            own(aside, listOf(Key(0f, 0f, 70f), Key(1.5f, 98f, 40f), Key(3.6f, aside.length, 8f)), 1),
            Actor("ambulance", Body.AMBULANCE, track(34f, 65f, 0f).go(252f), steady(252f, 3.6f), "СКОРАЯ", order = 2),
        ),
        "Две полосы в одну сторону, слева направо. Сзади по вашей левой полосе приближается скорая с синим маячком и сиреной. Правая полоса свободна.",
        listOf("Вы включаете правый указатель и освобождаете полосу.",
            "Скорая проезжает без помех. Возвращайтесь в полосу, когда это безопасно."), "3.2")
}

private fun MutableList<LessonPlan>.stillScenes() {
    val scale = 4.6f
    val from = 44f
    val metres = { value: Float -> value.roundToInt() }
    fun row(y: Float, name: String, grip: Float): List<Mark> {
        val thought = from + reactionMetres * scale
        val end = thought + brakingMetres(grip) * scale
        return listOf(Mark.Note(CX, y - 28, "$name: всего ${metres(reactionMetres + brakingMetres(grip))} м"),
            Mark.Road(0f, y, SCENE_WIDTH, y, LANE), Mark.Size(from, thought, y + 28, "реакция ${metres(reactionMetres)} м"),
            Mark.Size(thought, end, y + 28, "торможение ${metres(brakingMetres(grip))} м"))
    }
    val dry = metres(reactionMetres + brakingMetres(DRY_GRIP))
    val wet = metres(reactionMetres + brakingMetres(WET_GRIP))
    scene("stopping-distance", "Остановочный путь", 210f, row(44f, "Сухая дорога", DRY_GRIP) + row(144f, "Мокрая дорога", WET_GRIP),
        listOf(DRY_GRIP to 44f, WET_GRIP to 144f).map { (grip, y) ->
            val keys = stoppingKeys(grip, scale)
            own(track(from - 19, y, 0f).go(keys.last().distance), keys, id = "own$grip", arrow = false)
        },
        "Две одинаковые машины начинают останавливаться со скорости $EXAMPLE_KMH км/ч. На сухой дороге путь около $dry м, на мокрой — около $wet м.",
        listOf("Пока водитель реагирует, машина едет с прежней скоростью: за ${EXAMPLE_REACTION.roundToInt()} с это ${metres(reactionMetres)} м.",
            "Потом она тормозит: ${metres(brakingMetres(DRY_GRIP))} м на сухой дороге и ${metres(brakingMetres(WET_GRIP))} м на мокрой.",
            "Это пример с допущениями, а не норма: скорость $EXAMPLE_KMH км/ч, реакция 1 с, сцепление 0,7 и 0,4, ровная дорога. " +
                "Тормозной путь = v² / (2 · 9,81 · сцепление). Размер машины условный."), "10.1")

    fun zone(left: Float, right: Float, y: Float) =
        Mark.Zone(listOf(left to y - HALF, right to y - HALF, right to y + HALF, left to y + HALF))
    fun lane(y: Float) = Mark.Road(0f, y, SCENE_WIDTH, y, LANE)
    scene("stop-distances", "Где нельзя останавливаться", 316f,
        listOf(Mark.Note(CX, 14f, "Пешеходный переход"), lane(42f), zone(160f, 230f, 42f), Mark.Zebra(200f, 25f, 30f, LANE, true),
            Mark.Size(160f, 200f, 70f, "5 м"),
            Mark.Note(CX, 108f, "Остановка автобуса"), lane(136f), zone(40f, 280f, 136f), Mark.Sign(CX, 170f, "5.16"),
            Mark.Size(40f, 146f, 164f, "15 м"), Mark.Size(174f, 280f, 164f, "15 м"),
            Mark.Road(CX, 216f, CX, 316f, 56f), lane(250f), Mark.Note(64f, 222f, "Перекрёсток"), zone(92f, 228f, 250f),
            Mark.Size(92f, 132f, 278f, "5 м"), Mark.Size(188f, 228f, 278f, "5 м")),
        listOf(own(track(134f, 42f, 0f)), Actor("bus", Body.BUS, track(CX, 136f, 0f), label = "АВТОБУС"), own(track(66f, 250f, 0f), id = "own2")),
        "Три участка дороги, запретные места закрашены полосами. Нельзя останавливаться на переходе и ближе 5 метров перед ним, ближе 15 метров от остановки автобуса, на перекрёстке и ближе 5 метров от края пересекаемой проезжей части.",
        listOf("Переход: нельзя на нём и ближе 5 м перед ним.",
            "Остановка автобуса: нельзя ближе 15 м от неё. Если разметки 1.17 нет, считают от указателя. Исключение — посадка и высадка пассажиров, если это не мешает автобусу.",
            "Перекрёсток: нельзя на нём и ближе 5 м от края пересекаемой проезжей части. Исключение — сторона напротив бокового проезда трёхстороннего перекрёстка со сплошной линией или разделительной полосой."), "12.4")

    fun warning(y: Float, name: String, distance: Int) = listOf(Mark.Note(CX, y - 28, name), lane(y),
        Mark.Triangle(265f - distance * 6f, y), Mark.Size(265f - distance * 6f, 265f, y + 28, "не менее $distance м"))
    fun stopped(id: String, y: Float) = own(track(284f, y, 0f).signal(Signal.HAZARD), id = id)
    scene("warning-triangle", "Знак аварийной остановки", 204f,
        warning(44f, "Населённый пункт", 15) + warning(142f, "Вне населённого пункта", 30),
        listOf(stopped("own", 44f), stopped("own2", 142f)),
        "Машина стоит с аварийной сигнализацией. Знак выставлен позади неё, навстречу подъезжающим: не менее 15 метров в населённом пункте и не менее 30 метров вне его.",
        listOf("Включите аварийную сигнализацию.",
            "Сразу выставьте знак: не менее 15 м в населённом пункте и 30 м вне его.",
            "Если место плохо видно, поставьте знак дальше: водители должны заметить опасность вовремя."), "7.1", "7.2")

    fun towed(y: Float, gap: Float, id: String) = listOf(
        own(track(100f, y, 0f).signal(Signal.HAZARD), id = "own$id"),
        Actor("А$id", Body.CAR, track(100f + 38 + gap, y, 0f), label = "А"))
    scene("towing", "Буксировка", 204f,
        listOf(Mark.Note(CX, 16f, "Гибкая сцепка"), lane(44f), Mark.Hitch(119f, 159f, 44f, false), Mark.Size(119f, 159f, 72f, "4–6 м"),
            Mark.Note(CX, 114f, "Жёсткая сцепка"), lane(142f), Mark.Hitch(119f, 147f, 142f, true), Mark.Size(119f, 147f, 170f, "не более 4 м")),
        towed(44f, 40f, "") + towed(142f, 28f, "2"),
        "Машина А буксирует вашу. На гибкой сцепке между ними от 4 до 6 метров, на жёсткой — не более 4 метров.",
        listOf("Гибкая сцепка: расстояние между машинами 4–6 м. Трос должен быть обозначен. В гололедицу так буксировать нельзя.",
            "Жёсткая сцепка: не более 4 м.",
            "На буксируемой машине включите аварийную сигнализацию. За её рулём должен быть водитель. " +
                "Исключение — жёсткая сцепка, которая сама ведёт машину по следу буксирующей."), "7.1", "20.1", "20.3", "20.4")

    fun line(y: Float, name: String, stroke: Stroke, allowed: Boolean) = listOf(Mark.Note(CX, y - 38, name),
        Mark.Road(0f, y, SCENE_WIDTH, y, 52f), Mark.Line(0f, y, SCENE_WIDTH, y, stroke),
        Mark.Route(track(82f, y + 13, 0f).shift(-26f, 30f).go(40f), allowed, true))
    val rows = listOf(50f, 134f, 218f, 302f)
    scene("markings-lines", "Линии разметки", 340f,
        line(rows[0], "Прерывистая", Stroke.DASHED, true) + line(rows[1], "Сплошная", Stroke.SOLID, false) +
            line(rows[2], "Двойная сплошная", Stroke.DOUBLE, false) + line(rows[3], "Сплошная ближе к вам", Stroke.SOLID_NEAR, false),
        rows.mapIndexed { index, y -> own(track(58f, y + 13, 0f), id = "own$index") },
        "Четыре дороги с двусторонним движением и разной линией посередине. Стрелка вашей машины пересекает только прерывистую линию, остальные три пути перечёркнуты.",
        listOf("Прерывистая: наезжать на неё можно только при перестроении. Остальные условия обгона тоже должны выполняться.",
            "Сплошная 1.1: ехать по встречной полосе за ней запрещено.",
            "Двойная сплошная 1.3: ехать по встречной полосе за ней запрещено.",
            "Линия 1.11 со сплошной ближе к вам, прерывистая слева: на встречную полосу нельзя."), "9.1(1)", "9.7")

    scene("blind-zone", "Слепые зоны", 230f,
        listOf(Mark.Road(CX, 0f, CX, 230f, 3 * LANE), Mark.Line(CX - HALF, 0f, CX - HALF, 230f, Stroke.DASHED),
            Mark.Line(CX + HALF, 0f, CX + HALF, 230f, Stroke.DASHED),
            Mark.Zone(listOf(149f to 98f, 111f to 108f, 111f to 172f, 149f to 126f)),
            Mark.Zone(listOf(171f to 98f, 209f to 108f, 209f to 172f, 171f to 126f)),
            Mark.Zone(listOf(151f to 122f, 169f to 122f, 174f to 158f, 146f to 158f)),
            Mark.Zone(listOf(151f to 80f, 169f to 80f, 173f to 62f, 147f to 62f)),
            Mark.Note(54f, 128f, "сбоку слева"), Mark.Note(266f, 128f, "сбоку справа"),
            Mark.Note(CX, 172f, "сзади", true), Mark.Note(CX, 50f, "спереди", true)),
        listOf(own(track(CX, 100f, -90f)), car("А", track(CX - LANE, 142f, -90f)),
            Actor("cyclist", Body.CYCLIST, track(CX + 38, 142f, -90f), label = "велосипед")),
        "Вы в средней полосе, вид сверху. Закрашены места, которые плохо видны с места водителя: сбоку слева и справа, сразу позади и перед капотом. В левой зоне машина А, в правой — велосипедист.",
        listOf("Перед перестроением посмотрите в зеркала и коротко поверните голову: машину или велосипед сбоку зеркало может не показать.",
            "Перед задним ходом проверьте место позади. Если не видно, попросите помочь.",
            "Границы зон условные: они зависят от машины, посадки и настройки зеркал. Это совет по безопасности. Правила требуют, чтобы манёвр не создавал опасности и помех."), "8.1", "8.12")
}
