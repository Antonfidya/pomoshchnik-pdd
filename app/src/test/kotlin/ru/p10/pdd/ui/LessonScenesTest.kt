package ru.p10.pdd.ui

import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.p10.pdd.core.LawBook

class LessonScenesTest {
    private val step = 0.04f

    private fun LessonPlan.moments() = generateSequence(0f) { it + step }.takeWhile { it < duration } + duration

    /** Four corners of a participant; [gap] keeps it from passing a hair's breadth away. */
    private fun corners(body: Body, pose: Pose, gap: Float): List<Pair<Float, Float>> {
        val a = Math.toRadians(pose.angle.toDouble())
        val l = body.length / 2 + gap
        val w = body.width / 2 + gap
        return listOf(l to w, l to -w, -l to -w, -l to w).map { (x, y) ->
            (pose.x + x * cos(a) - y * sin(a)).toFloat() to (pose.y + x * sin(a) + y * cos(a)).toFloat()
        }
    }

    private fun overlap(first: Actor, a: Pose, second: Actor, b: Pose, gap: Float = 1f): Boolean {
        val one = corners(first.body, a, gap)
        val two = corners(second.body, b, gap)
        return listOf(a.angle, a.angle + 90, b.angle, b.angle + 90).all { angle ->
            val x = cos(Math.toRadians(angle.toDouble()))
            val y = sin(Math.toRadians(angle.toDouble()))
            val p = one.map { it.first * x + it.second * y }
            val q = two.map { it.first * x + it.second * y }
            p.min() < q.max() && q.min() < p.max()
        }
    }

    @Test
    fun scenesMatchTheTextbookList() {
        val listed = File("../docs/TEXTBOOK.md").readText().substringAfter("## Сцены")
            .lines().mapNotNull { Regex("^- `([a-z-]+)`").find(it)?.groupValues?.get(1) }
        assertEquals(34, listed.size)
        assertEquals(listed.toSet(), lessonSceneIds)
    }

    @Test
    fun overlapSeesRotatedBodies() {
        val car = Actor("x", Body.CAR, Track(Pose(0f, 0f, 0f)))
        assertTrue(overlap(car, Pose(0f, 0f, 0f), car, Pose(25f, 0f, 90f)))
        assertFalse(overlap(car, Pose(0f, 0f, 0f), car, Pose(32f, 0f, 90f)))
        assertFalse(overlap(car, Pose(0f, 0f, 45f), car, Pose(17f, -17f, 45f)))
    }

    @Test
    fun nobodyCollides() {
        for (plan in lessonPlans.values) for (time in plan.moments()) {
            for ((index, a) in plan.actors.withIndex()) for (b in plan.actors.drop(index + 1)) {
                assertFalse("${plan.id}: ${a.id} и ${b.id}, $time с", overlap(a, a.poseAt(time), b, b.poseAt(time)))
            }
        }
    }

    @Test
    fun whoYieldsPassesTheSharedPlaceLater() {
        var checked = 0
        for (plan in lessonPlans.values) for (actor in plan.actors) for (id in actor.yieldsTo) {
            val first = plan.actors.single { it.id == id }
            var shared = false
            for (late in plan.moments()) for (early in plan.moments()) {
                if (!overlap(actor, actor.poseAt(late), first, first.poseAt(early), 0f)) continue
                shared = true
                assertTrue("${plan.id}: ${actor.id} на месте $id в $late с, а тот там в $early с", early < late)
            }
            assertTrue("${plan.id}: пути ${actor.id} и $id не пересекаются", shared)
            assertTrue("${plan.id}: порядок в подписи", first.order in 1 until actor.order)
            checked++
        }
        assertTrue(checked >= 20)
    }

    @Test
    fun everybodyMovesForwardSmoothlyAndStaysOnTheTrack() {
        for (plan in lessonPlans.values) for (actor in plan.actors.filter { it.keys.isNotEmpty() }) {
            val name = "${plan.id}: ${actor.id}"
            assertTrue(name, actor.keys.last().distance <= actor.track.length + .01f)
            assertTrue(name, actor.keys.zipWithNext().all { (a, b) -> a.time < b.time })
            val moments = plan.moments().toList()
            for ((a, b) in moments.zipWithNext()) {
                val moved = actor.distanceAt(b) - actor.distanceAt(a)
                assertTrue("$name едет назад в $a с", moved >= -.01f)
                assertTrue("$name прыгает в $a с", moved < 12f)
                val from = actor.poseAt(a)
                val to = actor.poseAt(b)
                assertTrue("$name резко поворачивается в $a с", abs(to.angle - from.angle) < 25f)
                if (moved > .5f) {
                    // The nose looks where the participant goes.
                    val angle = Math.toRadians(((from.angle + to.angle) / 2).toDouble())
                    val forward = (to.x - from.x) * cos(angle) + (to.y - from.y) * sin(angle)
                    assertTrue("$name едет боком в $a с", forward > moved * .97f)
                }
            }
        }
    }

    @Test
    fun everySceneIsExplainedInWords() {
        val law = Json { ignoreUnknownKeys = true }
            .decodeFromString<LawBook>(File("src/main/assets/reference/law-pdd.json").readText()).items.map { it.id }.toSet()
        for (plan in lessonPlans.values) {
            assertTrue(plan.id, plan.title.isNotBlank() && plan.picture.length > 40)
            assertTrue(plan.id, plan.title in plan.description && plan.points.all { it in plan.description })
            assertTrue(plan.id, plan.steps.size in 2..4 && plan.steps.all { it.isNotBlank() })
            assertTrue("${plan.id}: ${plan.points}", plan.points.isNotEmpty() && law.containsAll(plan.points))
            assertTrue(plan.id, plan.actors.map { it.id }.toSet().size == plan.actors.size)
            assertTrue("${plan.id}: номер без шага", plan.actors.all { it.order <= plan.steps.size })
            for (sign in plan.marks.filterIsInstance<Mark.Sign>()) {
                assertTrue(sign.number, File("src/main/assets/reference/signs/${sign.number}.webp").exists())
            }
        }
    }

    @Test
    fun stillPicturesHaveNoMovement() {
        val still = setOf("controller-side", "controller-right-arm", "controller-up", "stop-distances", "warning-triangle",
            "towing", "markings-lines", "blind-zone")
        assertEquals(still, lessonPlans.values.filter { it.duration == 0f }.map { it.id }.toSet())
    }

    @Test
    fun stoppingDistanceFollowsTheFormula() {
        assertEquals(16.67f, reactionMetres, .01f)
        assertEquals(20.22f, brakingMetres(DRY_GRIP), .05f)
        assertEquals(35.4f, brakingMetres(WET_GRIP), .05f)
        val cars = lessonPlans.getValue("stopping-distance").actors
        val scale = 4.6f
        assertEquals(36.9f * scale, cars[0].distanceAt(10f), .5f)
        assertEquals(52.1f * scale, cars[1].distanceAt(10f), .5f)
        assertEquals(reactionMetres * scale, cars[1].distanceAt(EXAMPLE_REACTION), .01f)
    }
}
