package ru.p10.pdd.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.drawscope.Stroke as Outline

internal val lessonSceneIds: Set<String> = lessonPlans.keys

/** A road situation of the textbook. Movement starts only when the reader asks for it. An unknown [id] draws nothing. */
@Composable
internal fun LessonScene(id: String, modifier: Modifier = Modifier) {
    val plan = lessonPlans[id] ?: return
    key(id) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(plan.title, style = MaterialTheme.typography.titleMedium)
            if (plan.duration > 0f) MovingPicture(plan) else LessonPicture(plan, 0f)
            plan.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
            Text(plan.basis, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MovingPicture(plan: LessonPlan) {
    val time = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var still by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val scale = coroutineContext[MotionDurationScale] ?: return@LaunchedEffect
        snapshotFlow { scale.scaleFactor == 0f }.collect {
            still = it
            if (it) time.snapTo(0f)
        }
    }
    LessonPicture(plan, time.value)
    if (still) {
        Text("Анимация отключена в настройках телефона.")
        return
    }
    OutlinedButton(modifier = Modifier.heightIn(min = 48.dp), onClick = {
        scope.launch {
            if (time.isRunning) time.stop() else {
                time.snapTo(0f)
                time.animateTo(plan.duration, tween((plan.duration * 1000).roundToInt(), easing = LinearEasing))
            }
        }
    }) {
        Text(when {
            time.isRunning -> "Остановить"
            time.value > 0f -> "Повторить движение"
            else -> "Показать движение"
        })
    }
}

/** One frame: the still background, then the participants where they are at [time] seconds. */
@Composable
internal fun LessonPicture(plan: LessonPlan, time: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val ink = remember(colors) { SceneInk(colors) }
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer(cacheSize = 24)
    BoxWithConstraints(modifier.widthIn(max = 480.dp).fillMaxWidth().aspectRatio(SCENE_WIDTH / plan.height)
        .clip(RoundedCornerShape(12.dp)).semantics { contentDescription = plan.description; role = Role.Image }) {
        val unit = maxWidth / SCENE_WIDTH
        Canvas(Modifier.fillMaxSize()) {
            scale(size.width / SCENE_WIDTH, Offset.Zero) {
                drawRect(ink.ground, size = Size(SCENE_WIDTH, plan.height))
                val pen = ScenePen(this, ink, measurer, style, this@Canvas.size.width / SCENE_WIDTH)
                val (plans, still) = plan.marks.partition { it is Mark.Route || it is Mark.Stop }
                still.forEach { pen.mark(it, time) }
                if (time == 0f) {
                    plan.actors.filter { it.arrow }.forEach { pen.intent(it, plan.height) }
                    plans.forEach { pen.mark(it, time) }
                }
                plan.actors.forEach { pen.actor(it, time) }
                if (time == 0f) plan.actors.filter { it.order > 0 }.forEach { pen.order(it, plan.height) }
            }
        }
        for (sign in plan.marks.filterIsInstance<Mark.Sign>()) {
            SignPicture(sign.number, Modifier.offset(unit * (sign.x - SIGN / 2), unit * (sign.y - SIGN / 2)).size(unit * SIGN))
        }
    }
}

private const val SIGN = 28f

private val Dark = Color(0xff1d1914)
private val Teal = Color(0xff55bdb6)
private val Orange = Color(0xfff0a04b)
private val White = Color(0xfffaf6ee)
private val Red = Color(0xffc62828)
private val Amber = Color(0xffffc107)
private val Green = Color(0xff3fae49)
private val Blue = Color(0xff2f6fd0)

private class SceneInk(colors: ColorScheme) {
    private val night = colors.surface.luminance() < .3f
    val ground = colors.secondaryContainer
    val text = colors.onSecondaryContainer
    val road = if (night) lerp(colors.surface, Color.Black, .15f) else lerp(colors.onSurface, colors.surface, .32f)
    val walk = lerp(ground, colors.onSurface, .22f)
    val line = if (night) colors.onSurface else colors.surface
    val edge = colors.outline
    val main = if (night) Color(0x40ecc665) else Color(0x59f0c04a)
    val pill = colors.surface
    val pillText = colors.onSurface
}

private class ScenePen(private val scope: DrawScope, private val ink: SceneInk, private val measurer: TextMeasurer,
    private val style: TextStyle, private val unit: Float) {

    private fun poly(vararg points: Pair<Float, Float>) = Path().apply {
        points.forEachIndexed { index, (x, y) -> if (index == 0) moveTo(x, y) else lineTo(x, y) }
        close()
    }

    /** Text is laid out in real pixels, otherwise small letters lose their spacing. */
    private fun text(value: String, x: Float, y: Float, color: Color, size: Float = 11f, angle: Float = 0f, pill: Color? = null) = with(scope) {
        val line = measurer.measure(value, style.copy(color = color, fontSize = (size * unit).toSp(), lineHeight = (size * 1.2f * unit).toSp(),
            letterSpacing = 0f.toSp(), fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false)
        val width = line.size.width / unit
        val height = line.size.height / unit
        rotate(angle, Offset(x, y)) {
            if (pill != null) drawRoundRect(pill, Offset(x - width / 2 - 3, y - height / 2), Size(width + 6, height), CornerRadius(4f))
            translate(x - width / 2, y - height / 2) { scale(1 / unit, Offset.Zero) { drawText(line) } }
        }
    }

    private fun path(track: Track, from: Float, to: Float) = Path().apply {
        var at = from
        while (at < to) {
            track.at(at).let { if (at == from) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
            at += 3f
        }
        track.at(to).let { lineTo(it.x, it.y) }
    }

    private fun arrow(track: Track, from: Float, to: Float, color: Color, head: Boolean) = with(scope) {
        val line = path(track, from, to)
        val dashes = PathEffect.dashPathEffect(floatArrayOf(7f, 4f))
        drawPath(line, ink.road, style = Outline(5f, join = StrokeJoin.Round))
        drawPath(line, color, style = Outline(2.6f, pathEffect = dashes, join = StrokeJoin.Round))
        if (head) tip(track.at(to), color)
    }

    private fun tip(at: Pose, color: Color) = with(scope) {
        translate(at.x, at.y) {
            rotate(at.angle, Offset.Zero) {
                val head = poly(8f to 0f, -4f to -6f, -4f to 6f)
                drawPath(head, ink.road, style = Outline(3f))
                drawPath(head, color)
            }
        }
    }

    private fun stop(x: Float, y: Float) = with(scope) {
        val at = Offset(x, y)
        drawCircle(White, 9.5f, at)
        drawCircle(Red, 9.5f, at, style = Outline(1.5f))
        drawLine(Red, at + Offset(-4.5f, -4.5f), at + Offset(4.5f, 4.5f), 3f, StrokeCap.Round)
        drawLine(Red, at + Offset(-4.5f, 4.5f), at + Offset(4.5f, -4.5f), 3f, StrokeCap.Round)
    }

    // --- Participants

    private fun paint(actor: Actor) = when {
        actor.own -> Teal
        actor.body == Body.CAR -> Orange
        actor.body == Body.BUS -> Color(0xffe9d9a0)
        actor.body == Body.TRAM -> Color(0xffe58a86)
        actor.body == Body.TRAIN -> Color(0xffb9c0cc)
        else -> White
    }

    /** The last point of the track that is still inside the picture, so the arrowhead is visible. */
    private fun end(actor: Actor, height: Float): Float {
        var at = actor.track.length
        while (at > 0f && actor.track.at(at).let { it.x !in 12f..SCENE_WIDTH - 12 || it.y !in 12f..height - 12 }) at -= 2f
        return at
    }

    fun intent(actor: Actor, height: Float) {
        val from = actor.body.length / 2 + 2
        val to = end(actor, height)
        if (to > from) arrow(actor.track, from, to, paint(actor), true)
    }

    fun order(actor: Actor, height: Float) = with(scope) {
        // The number rides on the arrow; a participant without an arrow carries it at its corner.
        val at = if (actor.arrow) actor.track.at((end(actor, height) - 22).coerceAtLeast(actor.body.length / 2 + 10))
            else actor.track.start.let { it.copy(y = it.y + 20) }
        drawCircle(paint(actor), 8f, Offset(at.x, at.y))
        drawCircle(Dark, 8f, Offset(at.x, at.y), style = Outline(1.5f))
        text(actor.order.toString(), at.x, at.y, Dark, 11f)
    }

    fun actor(actor: Actor, time: Float) = with(scope) {
        val pose = actor.poseAt(time)
        val color = paint(actor)
        translate(pose.x, pose.y) {
            rotate(pose.angle, Offset.Zero) {
                when (actor.body) {
                    Body.PERSON -> person(color, time * 9)
                    Body.CYCLIST -> cyclist(color)
                    Body.BARRIER -> barrier(actor.body)
                    Body.CAR, Body.AMBULANCE -> car(actor, color, time)
                    else -> long(actor, color, time)
                }
            }
        }
        // The front carriage carries the name: the rest of the train may still be outside the picture.
        val ahead = if (actor.body == Body.TRAIN) 43f else 0f
        val turn = (pose.angle + 540) % 180
        val heading = pose.angle * PI.toFloat() / 180
        val upright = (pose.angle.roundToInt() % 180 + 180) % 180
        when {
            // People are recognisable without a label, and while they walk it would cover the cars.
            actor.label.isEmpty() || actor.body == Body.PERSON && time > 0f -> Unit
            actor.body == Body.PERSON -> if (upright == 90) text(actor.label, pose.x + 34, pose.y, ink.pillText, 10f, pill = ink.pill)
                else text(actor.label, pose.x, pose.y + 15, ink.pillText, 10f, pill = ink.pill)
            actor.body == Body.CYCLIST -> text(actor.label, pose.x + 46, pose.y + 14, ink.pillText, 10f, pill = ink.pill)
            actor.body == Body.CAR -> text(actor.label, pose.x - 2 * cos(heading), pose.y - sin(heading), Dark, 10.5f)
            else -> text(actor.label, pose.x + ahead * cos(heading), pose.y + ahead * sin(heading), Dark,
                if (actor.body == Body.AMBULANCE) 8.5f else 11f, if (turn > 90) turn - 180 else turn)
        }
    }

    private fun DrawScope.lamps(actor: Actor, length: Float, width: Float, time: Float) {
        for (side in listOf(-1f, 1f)) {
            drawCircle(Color(0xfffff3b0), 2f, Offset(length / 2 - 2.5f, side * (width / 2 - 3.5f)))
            drawCircle(Red, 1.6f, Offset(-length / 2 + 2f, side * (width / 2 - 3.5f)))
        }
        val signal = actor.signalAt(time)
        if (signal == Signal.NONE || (time * 3).toInt() % 2 == 1) return
        for (side in listOf(-1f, 1f)) {
            if (signal == Signal.LEFT && side > 0 || signal == Signal.RIGHT && side < 0) continue
            for (end in listOf(-1f, 1f)) {
                val at = Offset(end * (length / 2 - 3), side * width / 2)
                drawCircle(Dark, 3.8f, at)
                drawCircle(Amber, 2.9f, at)
            }
        }
    }

    private fun DrawScope.shell(length: Float, width: Float, color: Color, corner: Float) {
        val from = Offset(-length / 2, -width / 2)
        drawRoundRect(color, from, Size(length, width), CornerRadius(corner))
        drawRoundRect(Dark, from, Size(length, width), CornerRadius(corner), style = Outline(1.3f))
    }

    private fun DrawScope.car(actor: Actor, color: Color, time: Float) {
        val l = actor.body.length / 2
        val w = actor.body.width / 2
        for (side in listOf(-1f, 1f)) drawLine(Dark, Offset(5.5f, side * w), Offset(4f, side * (w + 2)), 2f)
        shell(2 * l, 2 * w, color, 6f)
        val glass = Color(0xff33434a)
        val front = if (actor.body == Body.AMBULANCE) l - 6 else 12f
        drawPath(poly(front to -w + 2.5f, front - 4 to -w + 3.5f, front - 4 to w - 3.5f, front to w - 2.5f), glass)
        if (actor.body == Body.CAR) drawPath(poly(-l + 4 to -w + 3f, -l + 7 to -w + 4f, -l + 7 to w - 4f, -l + 4 to w - 3f), glass)
        else {
            for (side in listOf(-1f, 1f)) drawLine(Red, Offset(-l + 2, side * (w - 2)), Offset(l - 11, side * (w - 2)), 2f)
            val flash = (time * 5).toInt() % 2 == 0
            drawRect(Blue, Offset(front - 9, -w + 3), Size(4f, 2 * w - 6))
            if (flash) drawCircle(Blue.copy(alpha = .45f), 9f, Offset(front - 7, 0f))
        }
        lamps(actor, 2 * l, 2 * w, time)
    }

    private fun DrawScope.long(actor: Actor, color: Color, time: Float) {
        val l = actor.body.length / 2
        val w = actor.body.width / 2
        val glass = Color(0xff33434a)
        if (actor.body == Body.BUS) shell(2 * l, 2 * w, color, 4f) else {
            // Rail vehicles have a pointed nose at both ends.
            val shape = poly(l to -w + 7, l to w - 7, l - 8 to w, -l + 8 to w, -l to w - 7, -l to -w + 7, -l + 8 to -w, l - 8 to -w)
            drawPath(shape, color)
            drawPath(shape, Dark, style = Outline(1.3f))
        }
        drawRect(glass, Offset(l - 6, -w + 6), Size(3f, 2 * w - 12))
        val cars = if (actor.body == Body.BUS) 1 else 2
        if (cars == 2) drawLine(Dark, Offset(-l / 3, -w), Offset(-l / 3, w), 2f)
        var x = -l + 9
        while (x < l - 14) {
            for (side in listOf(-1f, 1f)) drawLine(glass, Offset(x, side * (w - 2)), Offset(x + 6, side * (w - 2)), 2f)
            x += 9
        }
        lamps(actor, 2 * l, 2 * w, time)
    }

    private fun DrawScope.person(color: Color, step: Float) {
        val swing = 3f * sin(step)
        drawLine(Dark, Offset(-swing, -3f), Offset(swing + 3, -3f), 3.5f, StrokeCap.Round)
        drawLine(Dark, Offset(swing, 3f), Offset(3 - swing, 3f), 3.5f, StrokeCap.Round)
        drawOval(color, Offset(-4f, -7.5f), Size(8f, 15f))
        drawOval(Dark, Offset(-4f, -7.5f), Size(8f, 15f), style = Outline(1.3f))
        drawCircle(Color(0xff7a4a2a), 3.6f, Offset.Zero)
    }

    private fun DrawScope.cyclist(color: Color) {
        drawLine(color, Offset(-14f, 0f), Offset(14f, 0f), 6f, StrokeCap.Round)
        for (x in listOf(-9f, 9f)) drawLine(Dark, Offset(x - 5, 0f), Offset(x + 5, 0f), 3.4f, StrokeCap.Round)
        drawLine(color, Offset(6f, -6f), Offset(6f, 6f), 2f, StrokeCap.Round)
        person(color, 0f)
    }

    private fun DrawScope.barrier(body: Body) {
        val box = Path().apply { addRect(androidx.compose.ui.geometry.Rect(-body.length / 2, -body.width / 2, body.length / 2, body.width / 2)) }
        drawPath(box, White)
        clipPath(box) {
            var x = -body.length
            while (x < body.length) {
                drawLine(Red, Offset(x, body.width / 2), Offset(x + body.width, -body.width / 2), 5f)
                x += 13f
            }
        }
        drawPath(box, Dark, style = Outline(1.3f))
    }

    // --- Things that stand still

    fun mark(mark: Mark, time: Float) = with(scope) {
        when (mark) {
            is Mark.Road -> drawLine(ink.road, Offset(mark.x1, mark.y1), Offset(mark.x2, mark.y2), mark.width)
            is Mark.Corners -> for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                val x = mark.x + sx * mark.halfX
                val y = mark.y + sy * mark.halfY
                drawPath(Path().apply {
                    moveTo(x - sx, y + sy * 10); lineTo(x, y + sy * 10)
                    quadraticTo(x, y, x + sx * 10, y); lineTo(x + sx * 10, y - sy); lineTo(x - sx, y - sy); close()
                }, ink.road)
            }
            is Mark.Ring -> {
                val at = Offset(mark.x, mark.y)
                drawCircle(ink.road, mark.outer, at)
                drawCircle(ink.ground, mark.island, at)
                drawCircle(ink.line, mark.island, at, style = Outline(2f))
            }
            is Mark.Bay -> drawPath(poly(mark.left to mark.y - 1, mark.left + 22 to mark.y + mark.depth,
                mark.right - 22 to mark.y + mark.depth, mark.right to mark.y - 1), ink.road)
            is Mark.Walk -> drawRect(ink.walk, Offset(mark.x, mark.y), Size(mark.width, mark.height))
            is Mark.Main -> drawPath(path(mark.track, 0f, mark.track.length), ink.main, style = Outline(68f))
            is Mark.Line -> line(mark)
            is Mark.Zebra -> {
                val length = if (mark.across) mark.height else mark.width
                var at = 3f
                while (at < length - 3) {
                    if (mark.across) drawRect(ink.line, Offset(mark.x, mark.y + at), Size(mark.width, 5f))
                    else drawRect(ink.line, Offset(mark.x + at, mark.y), Size(5f, mark.height))
                    at += 9.6f
                }
            }
            is Mark.Rails -> {
                val a = Offset(mark.x1, mark.y1)
                val b = Offset(mark.x2, mark.y2)
                val side = if (mark.y1 == mark.y2) Offset(0f, 7f) else Offset(7f, 0f)
                drawLine(ink.edge.copy(alpha = .7f), a, b, 22f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 7f)))
                for (rail in listOf(a - side to b - side, a + side to b + side)) drawLine(ink.line, rail.first, rail.second, 2f)
            }
            is Mark.Zone -> {
                val shape = poly(*mark.points.toTypedArray())
                drawPath(shape, Red.copy(alpha = .35f))
                clipPath(shape) {
                    var x = mark.points.minOf { it.first } - 80
                    while (x < SCENE_WIDTH) {
                        drawLine(Color(0xffffb4ab), Offset(x, mark.points.maxOf { it.second }),
                            Offset(x + 80, mark.points.maxOf { it.second } - 80), 1.6f)
                        x += 9f
                    }
                }
                drawPath(shape, Color(0xffffb4ab), style = Outline(1.2f))
            }
            is Mark.Size -> {
                for (x in listOf(mark.from, mark.to)) drawLine(ink.text, Offset(x, mark.y - 7), Offset(x, mark.y + 4), 1.4f)
                drawLine(ink.text, Offset(mark.from, mark.y), Offset(mark.to, mark.y), 1.4f)
                for ((x, way) in listOf(mark.from to 4f, mark.to to -4f)) {
                    drawPath(poly(x to mark.y, x + way to mark.y - 3, x + way to mark.y + 3), ink.text)
                }
                text(mark.text, (mark.from + mark.to) / 2, mark.y + 11, ink.text, 10.5f)
            }
            is Mark.Note -> text(mark.text, mark.x, mark.y, if (mark.onRoad) ink.line else ink.text, 11.5f, pill = if (mark.onRoad) ink.road else null)
            is Mark.Light -> light(mark, time)
            is Mark.Sign -> Unit
            is Mark.Officer -> officer(mark)
            is Mark.Route -> {
                arrow(mark.track, 0f, mark.track.length, if (!mark.allowed) Color(0xffffb4ab) else if (mark.own) Teal else Orange, mark.allowed)
                if (!mark.allowed) mark.track.at(mark.track.length).let { stop(it.x, it.y) }
            }
            is Mark.Stop -> stop(mark.x, mark.y)
            is Mark.Triangle -> {
                val shape = poly(mark.x to mark.y - 9, mark.x + 10 to mark.y + 8, mark.x - 10 to mark.y + 8)
                drawPath(shape, White)
                drawPath(shape, Red, style = Outline(4f, join = StrokeJoin.Round))
            }
            is Mark.Hitch -> {
                drawLine(if (mark.rigid) ink.line else White, Offset(mark.x1, mark.y), Offset(mark.x2, mark.y), if (mark.rigid) 4f else 1.8f)
                if (!mark.rigid) for (part in listOf(.33f, .67f)) {
                    val x = mark.x1 + (mark.x2 - mark.x1) * part
                    drawRect(White, Offset(x - 5, mark.y - 5), Size(10f, 10f))
                    clipPath(poly(x - 5 to mark.y - 5, x + 5 to mark.y - 5, x + 5 to mark.y + 5, x - 5 to mark.y + 5)) {
                        drawLine(Red, Offset(x - 6, mark.y + 6), Offset(x + 6, mark.y - 6), 4f)
                    }
                }
            }
        }
    }

    private fun DrawScope.line(mark: Mark.Line) {
        val a = Offset(mark.x1, mark.y1)
        val b = Offset(mark.x2, mark.y2)
        val dashes = PathEffect.dashPathEffect(floatArrayOf(11f, 8f))
        val side = if (mark.y1 == mark.y2) Offset(0f, 2.4f) else Offset(2.4f, 0f)
        when (mark.stroke) {
            Stroke.SOLID -> drawLine(ink.line, a, b, 2f)
            Stroke.DASHED -> drawLine(ink.line, a, b, 2f, pathEffect = dashes)
            Stroke.STOP -> drawLine(ink.line, a, b, 4f)
            Stroke.DOUBLE -> for (way in listOf(-1f, 1f)) drawLine(ink.line, a + side * way, b + side * way, 1.8f)
            Stroke.SOLID_NEAR -> {
                drawLine(ink.line, a - side, b - side, 1.8f, pathEffect = dashes)
                drawLine(ink.line, a + side, b + side, 1.8f)
            }
        }
    }

    private fun DrawScope.light(mark: Mark.Light, time: Float) {
        val lit = mark.phases.last { it.first <= time }.second
        val box = Color(0xff24211d)
        fun panel(x: Float, y: Float, width: Float, height: Float) {
            drawRoundRect(box, Offset(x, y), Size(width, height), CornerRadius(5f))
            drawRoundRect(White, Offset(x, y), Size(width, height), CornerRadius(5f), style = Outline(1f))
        }
        panel(mark.x - 10, mark.y - 28, 20f, 56f)
        Lamp.entries.forEachIndexed { index, lamp ->
            val at = Offset(mark.x, mark.y + (index - 1) * 17)
            val color = when (lamp) { Lamp.RED -> Color(0xfff04438); Lamp.YELLOW -> Amber; Lamp.GREEN -> Green }
            drawCircle(if (lamp == lit) color else lerp(color, box, .8f), 6.8f, at)
            if (lamp == lit) drawCircle(White, 7.4f, at, style = Outline(1.4f))
        }
        if (mark.rightArrow) {
            val y = mark.y + 17
            panel(mark.x + 11, y - 10, 20f, 20f)
            drawLine(Green, Offset(mark.x + 15, y), Offset(mark.x + 22, y), 3f)
            drawPath(poly(mark.x + 28 to y, mark.x + 20 to y - 6, mark.x + 20 to y + 6), Green)
        }
        val name = when (lit) { Lamp.RED -> "красный"; Lamp.YELLOW -> "жёлтый"; Lamp.GREEN -> "зелёный" }
        text(name, mark.x + if (mark.rightArrow) 10 else 0, mark.y + 38, ink.text, 11f)
    }

    /** The officer from above looks up the picture; the figure in the corner shows the same gesture from the side of the reader. */
    private fun DrawScope.officer(mark: Mark.Officer) {
        val coat = Color(0xffd9ec4a)
        fun limb(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = 5f, color: Color = coat) {
            drawLine(Dark, Offset(x1, y1), Offset(x2, y2), width + 2, StrokeCap.Round)
            drawLine(color, Offset(x1, y1), Offset(x2, y2), width, StrokeCap.Round)
        }
        translate(mark.x, mark.y) {
            when (mark.gesture) {
                Gesture.SIDES -> { limb(-8f, 0f, -24f, 0f); limb(8f, 0f, 24f, 0f) }
                Gesture.FORWARD -> limb(8f, 0f, 8f, -24f)
                Gesture.UP -> Unit
            }
            drawOval(Dark, Offset(-12f, -7f), Size(24f, 14f))
            drawOval(coat, Offset(-11f, -6f), Size(22f, 12f))
            drawArc(Dark, 200f, 140f, true, Offset(-5.5f, -9f), Size(11f, 11f))
            drawCircle(Color(0xff2b3a55), 5f, Offset(0f, -1f))
            if (mark.gesture == Gesture.UP) {
                limb(8f, 0f, 9f, -1f)
                drawCircle(White, 4f, Offset(9f, -1f)); drawCircle(Dark, 4f, Offset(9f, -1f), style = Outline(1.2f))
            }
        }
        // The corner figure
        translate(34f, 50f) {
            val skin = Color(0xffe2b48c)
            limb(-4f, 12f, -5f, 34f, 5f, Color(0xff2b3a55)); limb(4f, 12f, 5f, 34f, 5f, Color(0xff2b3a55))
            when (mark.gesture) {
                Gesture.SIDES -> { limb(-7f, -9f, -26f, -9f, 4f); limb(7f, -9f, 26f, -9f, 4f) }
                Gesture.FORWARD -> { limb(-6f, -8f, -8f, 9f, 4f); limb(4f, -9f, 28f, -9f, 4f) }
                Gesture.UP -> { limb(-7f, -8f, -9f, 9f, 4f); limb(7f, -9f, 9f, -32f, 4f) }
            }
            drawRoundRect(Dark, Offset(-9f, -13f), Size(18f, 27f), CornerRadius(4f))
            drawRoundRect(coat, Offset(-8f, -12f), Size(16f, 25f), CornerRadius(4f))
            drawLine(White, Offset(-8f, 3f), Offset(8f, 3f), 2.5f)
            drawCircle(skin, 6f, Offset(0f, -20f))
            drawRoundRect(Color(0xff2b3a55), Offset(-7f, -28f), Size(14f, 6f), CornerRadius(3f))
            if (mark.gesture == Gesture.FORWARD) drawLine(Color(0xff2b3a55), Offset(3f, -23f), Offset(11f, -22f), 2.5f)
        }
    }
}
