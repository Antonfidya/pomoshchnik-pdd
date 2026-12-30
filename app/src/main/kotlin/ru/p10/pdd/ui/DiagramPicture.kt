package ru.p10.pdd.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.p10.pdd.core.CarPhase
import ru.p10.pdd.core.DiagramState
import ru.p10.pdd.core.MarkKind
import ru.p10.pdd.core.RoadTemplate

internal val DIAGRAM_INSET = 24.dp

/** The same drawing serves the examples and the editor. */
@Composable
internal fun DiagramPicture(diagram: DiagramState, description: String, modifier: Modifier = Modifier,
    height: Dp = 260.dp, selectedId: String? = null) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        drawDiagram(diagram, colors, style, measurer, selectedId)
    }
}

internal fun diagramPoint(x: Float, y: Float, size: Size, inset: Float) =
    Offset(inset + x * (size.width - 2 * inset), inset + y * (size.height - 2 * inset))

private fun DrawScope.drawDiagram(diagram: DiagramState, colors: ColorScheme, style: TextStyle, measurer: TextMeasurer, selectedId: String?) {
    drawRect(colors.secondaryContainer)
    drawRoad(diagram.template, colors)
    val small = style.copy(color = colors.onSurface)
    fun words(text: String, at: Offset, room: Float) {
        if (text.isBlank()) return
        val line = measurer.measure(text, small, maxLines = 1, overflow = TextOverflow.Ellipsis,
            constraints = androidx.compose.ui.unit.Constraints(maxWidth = room.toInt().coerceAtLeast(1)))
        drawText(line, topLeft = at)
    }
    words(diagram.mainStreet, Offset(8.dp.toPx(), 6.dp.toPx()), size.width / 2 - 44.dp.toPx())
    if (diagram.crossStreet.isNotBlank()) {
        words("↕ " + diagram.crossStreet, Offset(size.width / 2 + 38.dp.toPx(), 6.dp.toPx()), size.width / 2 - 44.dp.toPx())
    }
    val inset = DIAGRAM_INSET.toPx()
    diagram.marks.forEach { mark ->
        val at = diagramPoint(mark.x, mark.y, size, inset)
        if (mark.id == selectedId) drawCircle(colors.primary, 17.dp.toPx(), at, style = Stroke(2.dp.toPx()))
        drawMark(mark.kind, at, colors)
    }
    diagram.cars.sortedBy { it.phase == CarPhase.IMPACT }.forEach { car ->
        val at = diagramPoint(car.x, car.y, size, inset)
        val chosen = car.id == selectedId
        val solid = car.phase == CarPhase.IMPACT
        val body = Size(38.dp.toPx(), 20.dp.toPx())
        val corner = CornerRadius(5.dp.toPx())
        val start = at - Offset(body.width / 2, body.height / 2)
        val fill = if (chosen) colors.primary else colors.surface
        val ink = if (chosen) colors.onPrimary else colors.onSurface
        val outline = if (chosen) colors.primary else colors.onSurface
        rotate(car.angle.toFloat(), at) {
            drawRoundRect(if (solid || chosen) fill else fill.copy(alpha = .55f), start, body, corner)
            drawRoundRect(outline, start, body, corner, style = Stroke(1.5.dp.toPx(),
                pathEffect = if (solid) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            val nose = at + Offset(body.width / 2, 0f)
            val tip = nose + Offset(12.dp.toPx(), 0f)
            drawLine(outline, nose, tip, 2.dp.toPx())
            drawLine(outline, tip, tip + Offset(-5.dp.toPx(), 4.dp.toPx()), 2.dp.toPx())
            drawLine(outline, tip, tip + Offset(-5.dp.toPx(), -4.dp.toPx()), 2.dp.toPx())
        }
        val number = when (car.phase) { CarPhase.BEFORE -> "1"; CarPhase.IMPACT -> ""; CarPhase.FINAL -> "3" }
        val label = measurer.measure(car.label + number, style.copy(color = ink), maxLines = 1)
        drawText(label, topLeft = at - Offset(label.size.width / 2f, label.size.height / 2f))
    }
}

private fun DrawScope.drawRoad(template: RoadTemplate, colors: ColorScheme) {
    val road = colors.onSurfaceVariant.copy(alpha = .40f)
    val line = colors.surface
    val mid = center
    fun horizontal(width: Dp = 64.dp) {
        drawLine(road, Offset(0f, mid.y), Offset(size.width, mid.y), width.toPx())
        drawLine(line, Offset(0f, mid.y), Offset(size.width, mid.y), 2.dp.toPx())
    }
    when (template) {
        RoadTemplate.BLANK -> Unit
        RoadTemplate.STRAIGHT -> horizontal()
        RoadTemplate.INTERSECTION -> {
            val half = 32.dp.toPx()
            drawRect(road, Offset(0f, mid.y - half), Size(size.width, 2 * half))
            drawRect(road, Offset(mid.x - half, 0f), Size(2 * half, mid.y - half))
            drawRect(road, Offset(mid.x - half, mid.y + half), Size(2 * half, mid.y - half))
            val thick = 2.dp.toPx()
            drawLine(line, Offset(0f, mid.y), Offset(mid.x - half, mid.y), thick)
            drawLine(line, Offset(mid.x + half, mid.y), Offset(size.width, mid.y), thick)
            drawLine(line, Offset(mid.x, 0f), Offset(mid.x, mid.y - half), thick)
            drawLine(line, Offset(mid.x, mid.y + half), Offset(mid.x, size.height), thick)
        }
        RoadTemplate.ROUNDABOUT -> drawCircle(road, size.minDimension / 3, style = Stroke(36.dp.toPx()))
        RoadTemplate.PARKING -> {
            horizontal()
            for (space in 1..5) {
                val x = size.width * space / 6
                drawLine(road, Offset(x, mid.y + 32.dp.toPx()), Offset(x, mid.y + 65.dp.toPx()), 2.dp.toPx())
            }
        }
        RoadTemplate.YARD -> {
            horizontal()
            drawLine(road, mid + Offset(0f, 32.dp.toPx()), Offset(mid.x, size.height), 36.dp.toPx())
        }
        RoadTemplate.MULTILANE -> {
            horizontal(96.dp)
            val dashes = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 8.dp.toPx()))
            for (lane in listOf(-24, 24)) {
                val y = mid.y + lane.dp.toPx()
                drawLine(line, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), pathEffect = dashes)
            }
        }
    }
}

private fun DrawScope.drawMark(kind: MarkKind, at: Offset, colors: ColorScheme) {
    val r = 11.dp.toPx()
    val thin = Stroke(2.dp.toPx())
    val red = Color(0xffc62828)
    val white = Color.White
    fun shape(vararg points: Pair<Float, Float>) = Path().apply {
        points.forEachIndexed { index, (x, y) -> if (index == 0) moveTo(at.x + x * r, at.y + y * r) else lineTo(at.x + x * r, at.y + y * r) }
        close()
    }
    when (kind) {
        MarkKind.STOP -> {
            val octagon = shape(-.4f to -1f, .4f to -1f, 1f to -.4f, 1f to .4f, .4f to 1f, -.4f to 1f, -1f to .4f, -1f to -.4f)
            drawPath(octagon, red, style = Fill)
            drawLine(white, at - Offset(r * .6f, 0f), at + Offset(r * .6f, 0f), 3.dp.toPx())
        }
        MarkKind.GIVE_WAY -> shape(-1f to -.8f, 1f to -.8f, 0f to 1f).let { drawPath(it, white); drawPath(it, red, style = Stroke(3.dp.toPx())) }
        MarkKind.MAIN_ROAD -> shape(0f to -1f, 1f to 0f, 0f to 1f, -1f to 0f).let {
            drawPath(it, Color(0xffffc107)); drawPath(it, white, style = Stroke(3.dp.toPx())); drawPath(it, Color(0xff3b3b3b), style = Stroke(1.dp.toPx()))
        }
        MarkKind.TRAFFIC_LIGHT -> {
            drawRoundRect(Color(0xff2b2b2b), at - Offset(r * .55f, r * 1.3f), Size(r * 1.1f, r * 2.6f), CornerRadius(r * .3f))
            listOf(red, Color(0xffffc107), Color(0xff2e7d32)).forEachIndexed { index, light ->
                drawCircle(light, r * .33f, at + Offset(0f, (index - 1) * r * .8f))
            }
        }
        MarkKind.CROSSING -> for (stripe in -2..2) {
            drawRect(white, at + Offset(stripe * r * .55f - r * .15f, -r), Size(r * .3f, 2 * r))
        }
        MarkKind.SKID -> for (side in listOf(-1, 1)) {
            val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 3.dp.toPx()))
            drawLine(colors.onSurface, at + Offset(-2 * r, side * r * .5f), at + Offset(2 * r, side * r * .5f), 2.dp.toPx(), pathEffect = dashes)
        }
        MarkKind.DEBRIS -> {
            for ((x, y) in listOf(-.7f to -.3f, .1f to -.8f, .7f to -.1f, -.2f to .3f, .5f to .7f, -.8f to .8f)) {
                drawCircle(colors.error, r * .18f, at + Offset(x * r, y * r))
            }
            drawCircle(colors.error, r * 1.2f, at, style = thin)
        }
    }
}
