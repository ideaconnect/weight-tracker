package tech.idct.weighttracker.ui.chart

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.ChartLayer
import tech.idct.weighttracker.domain.ChartScale
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.Point
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.domain.Win
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtColors
import kotlin.math.max
import kotlin.math.min

/** What the chart is painted with. */
internal data class ChartInks(val colors: WtColors, val status: Color)

/**
 * The home chart, for one window on its days. Everything but the finger's mark is placed once
 * for a size and kept, so following a finger measures no text and builds no path again.
 *
 * The margins are the prototype's shares of the picture until the figures in them need more:
 * those are in sp and the shares are not, and at twice the text size the gutter printed "83.0"
 * as "33.0" and the second row of dates fell off the bottom.
 */
internal class ChartPainter(
    private val frame: ChartFrame,
    private val win: Win,
    private val stats: PlanStats?,
    private val unit: WeightUnit,
    private val inks: ChartInks,
    private val measurer: TextMeasurer,
    density: Density,
) {
    /** The pixels in a dp, and in a figure of the axes. */
    private val dp = density.density
    private val figurePx = with(density) { FIGURE.toPx() }

    private val colors = inks.colors
    private val layers = frame.layers(win)
    private val visible = frame.readingsAround(win)

    // ---- the scale -----------------------------------------------------------

    private val weights = frame.weights(win)
    private val goalKg = frame.goalKg?.takeIf { weights.goal }

    // Headroom above only: the floor is the lowest weight the chart draws, and it is found in
    // the reader's unit, because it is also a figure on the axis.
    private val hi = weights.hi + max(0.7f, (weights.hi - weights.lo) * 0.14f)
    private val lo = Units.fromDisplay(ChartScale.bottom(Units.toDisplay(weights.lo, unit)), unit)

    // ---- the texts -----------------------------------------------------------

    private val figureStyle = TextStyle(fontFamily = RobotoMono, fontSize = FIGURE, color = colors.muted)
    private val goalStyle = figureStyle.copy(fontWeight = FontWeight.Medium, color = colors.onSurface)

    private fun text(text: String, style: TextStyle) = measurer.measure(text, style)

    private val dateSize = text("00-00", figureStyle).size
    private val goalFigure = goalKg?.let { text(Units.format(it, unit), goalStyle) }
    private val pointer =
        if (stats != null && !weights.goal) text(Format.goalPointer(stats, unit), goalStyle) else null

    // Every figure is a monospaced one, so none is wider than the highest weight or the goal.
    private val gutter = 8f * dp +
        max(text(Units.format(hi, unit), figureStyle).size.width, goalFigure?.size?.width ?: 0)
    private val dateStrip = 5f * dp + dateSize.height * 2.1f

    // ---- the picture ---------------------------------------------------------

    private class PlacedText(val text: TextLayoutResult, val at: Offset)

    private class Picture(
        val size: Size,
        val plot: Plot,
        /** The heights of the grid, one for each figure beside the plot. */
        val grid: List<Float>,
        val figures: List<PlacedText>,
        val dates: List<PlacedText>,
        /** The goal's name, on a patch of its own. */
        val goal: PlacedText?,
        val readings: Path,
        /** The days whose dots on the axis or on the goal have a date to go with them. */
        val named: Set<Int>,
    )

    private var last: Picture? = null

    private fun picture(size: Size): Picture =
        last?.takeIf { it.size == size } ?: place(size).also { last = it }

    /** Where the plot is in a picture of [size]. */
    fun plot(size: Size): Plot = picture(size).plot

    private fun place(size: Size): Picture {
        val left = max(size.width * ChartDesign.GUTTER / ChartDesign.WIDTH, gutter)
        val top = size.height * ChartDesign.PLOT_TOP / ChartDesign.HEIGHT
        val whole = Plot(
            left = left,
            top = top,
            width = size.width * ChartDesign.PLOT_END / ChartDesign.WIDTH - left,
            height = min(size.height * ChartDesign.PLOT_HEIGHT / ChartDesign.HEIGHT, size.height - top - dateStrip),
            win = win, lo = lo, hi = hi,
        )
        val way = pointer?.let { placePointer(frame, whole, it.sizeInPixels, dp) }
        val plot = way?.plot ?: whole
        val figures = figures(plot)
        val dates = dates(plot, size)
        return Picture(
            size = size,
            plot = plot,
            grid = figures.map { it.at.y + it.text.size.height / 2f },
            figures = figures,
            dates = dates.map { (label, text) -> PlacedText(text, Offset(label.left, dateRow(plot, label.row))) },
            goal = if (way != null) PlacedText(pointer, way.at) else goalOnPlot(plot),
            readings = path(visible.map { (day, entry) -> Point(day.toFloat(), entry.kg) }, plot),
            named = dates.map { (label, _) -> label.day }.toSet(),
        )
    }

    /** Round weights in the reader's unit, and the goal in bold wherever its level is in view. */
    private fun figures(plot: Plot): List<PlacedText> {
        val rounds = ChartScale
            .labels(
                Units.toDisplay(lo, unit), Units.toDisplay(hi, unit),
                room = plot.height / figurePx,
                goal = goalKg?.let { Units.toDisplay(it, unit) },
            )
            .map { Units.fromDisplay(it, unit) to text(ChartScale.label(it), figureStyle) }
        return (rounds + listOfNotNull(goalFigure?.let { goalKg!! to it })).map { (kg, figure) ->
            PlacedText(figure, Offset(plot.left - figure.size.width - 5f * dp, plot.y(kg) - figure.size.height / 2f))
        }
    }

    private fun dates(plot: Plot, size: Size): List<Pair<DateLabel, TextLayoutResult>> =
        dateLabels(frame, plot, rows = 2, size.width, gap = 4f * dp) { text(it, figureStyle).size.width.toFloat() }
            .map { it to text(it.text, figureStyle.copy(color = colorOf(it.kind))) }

    private fun colorOf(kind: DateKind) = when (kind) {
        DateKind.TODAY -> inks.status
        DateKind.LANDING -> colors.trend
        DateKind.TARGET, DateKind.CALENDAR -> colors.muted
    }

    private fun dateRow(plot: Plot, row: Int) = plot.bottom + 5f * dp + row * dateSize.height * 1.1f

    private fun goalOnPlot(plot: Plot): PlacedText? {
        val label = text(Format.goalLabel(goalKg ?: return null, unit), goalStyle)
        return goalLabel(frame, plot, label.sizeInPixels, dp)?.let { PlacedText(label, it) }
    }

    private val TextLayoutResult.sizeInPixels get() = Size(size.width.toFloat(), size.height.toFloat())

    private fun path(points: List<Point>, plot: Plot) = Path().apply {
        points.forEachIndexed { i, (day, kg) ->
            if (i == 0) moveTo(plot.x(day), plot.y(kg)) else lineTo(plot.x(day), plot.y(kg))
        }
    }

    // ---- the layers, from the back -------------------------------------------

    /**
     * Section 6's five layers in its order, and what stands around them. [scrubbed] is the
     * reading under the finger. The geometry comes from the size being drawn on and not from
     * one that was measured, or the first frame has none.
     */
    fun DrawScope.paint(scrubbed: Pair<Int, WeightEntry>?) {
        if (size.width <= 0f || size.height <= 0f) return
        val picture = picture(size)
        val plot = picture.plot
        grid(picture)
        // The band and the plan line run past both edges of a zoomed window, and the band
        // under the axis: the gutter and the dates are not for them.
        clipRect(plot.left - dp, 0f, plot.right + dp, plot.bottom) {
            band(plot)
            today(plot)
            planLine(plot)
            trend(plot)
            drawPath(picture.readings, inks.status, style = Stroke(2.2f * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
            scrubbed?.let { (day, _) ->
                val x = plot.x(day.toFloat())
                drawLine(colors.onSurface, Offset(x, plot.top), Offset(x, plot.bottom), strokeWidth = 1f, alpha = 0.45f)
            }
        }
        // A point on the axis is a whole one: the lowest reading lies there by definition.
        clipRect(plot.left - dp, 0f, plot.right + dp, plot.bottom + 5f * dp) {
            readings(plot)
            scrubbed?.let { (day, entry) ->
                val at = Offset(plot.x(day.toFloat()), plot.y(entry.kg))
                drawCircle(colors.background, 5f * dp, at)
                drawCircle(inks.status, 5f * dp, at, style = Stroke(2f * dp))
            }
        }
        goal(picture)
        landings(picture)
        (picture.figures + picture.dates).forEach { drawText(it.text, topLeft = it.at) }
    }

    /** The round weights' lines, and the two axes that they and the dates are read against. */
    private fun DrawScope.grid(picture: Picture) {
        val plot = picture.plot
        picture.grid.forEach { y ->
            drawLine(colors.grid, Offset(plot.left, y), Offset(plot.right, y), strokeWidth = 1f)
        }
        val corner = Offset(plot.left, plot.bottom)
        val axis = colors.muted.copy(alpha = 0.45f)
        drawLine(axis, Offset(plot.left, plot.top), corner, strokeWidth = 1.2f * dp)
        drawLine(axis, corner, Offset(plot.right, plot.bottom), strokeWidth = 1.2f * dp)
    }

    /** The plan line and 0.6 kg on either side of it, at 9% in the status colour. */
    private fun DrawScope.band(plot: Plot) {
        if (ChartLayer.BAND !in layers) return
        val line = frame.planLine(win)
        fun edge(kg: Float) = line.map { it.copy(kg = it.kg + kg) }
        val outline = edge(PlanMath.TOLERANCE_KG) + edge(-PlanMath.TOLERANCE_KG).asReversed()
        drawPath(path(outline, plot).apply { close() }, inks.status, alpha = 0.09f)
    }

    /**
     * It divides the drawn half of the plan from the half still to come, and moves through the
     * window by itself. Dashed and under the data: a marker and not another series.
     */
    private fun DrawScope.today(plot: Plot) {
        if (ChartLayer.TODAY !in layers) return
        val x = plot.x(frame.today.toFloat())
        drawLine(
            inks.status, Offset(x, plot.top), Offset(x, plot.bottom),
            strokeWidth = 1.4f * dp, pathEffect = dashes(3.5f, 3.5f), alpha = 0.8f,
        )
    }

    /** Dashed and grey; the goal's level alone on a plan without a date. */
    private fun DrawScope.planLine(plot: Plot) {
        if (ChartLayer.PLAN !in layers && ChartLayer.GOAL !in layers) return
        drawPath(
            path(frame.planLine(win), plot), colors.muted,
            style = Stroke(1.4f * dp, pathEffect = dashes(2.4f, 2.4f)), alpha = 0.85f,
        )
    }

    /** Dotted, and blue: section 6 spends amber on one thing, and this is not it. */
    private fun DrawScope.trend(plot: Plot) {
        if (ChartLayer.TREND !in layers) return
        drawPath(
            path(frame.trendLine(win), plot), colors.trend,
            style = Stroke(1.6f * dp, pathEffect = dashes(1.5f, 3f)),
        )
    }

    /** A dot for each once they stand apart, and a large one for the latest, on its own day. */
    private fun DrawScope.readings(plot: Plot) {
        fun dot(reading: Pair<Int, WeightEntry>, radius: Float) =
            drawCircle(inks.status, radius * dp, Offset(plot.x(reading.first.toFloat()), plot.y(reading.second.kg)))
        if (plot.width / win.width >= 6f * dp) visible.forEach { dot(it, 2.2f) }
        frame.readings.lastOrNull()?.let { dot(it, 4f) }
    }

    /** A hollow ring where the plan ends, and the goal's name or the way to it. */
    private fun DrawScope.goal(picture: Picture) {
        val plot = picture.plot
        frame.targetDay?.takeIf { it in win }?.let { day ->
            drawCircle(
                colors.onSurface, 3.5f * dp, Offset(plot.x(day.toFloat()), plot.y(frame.goalKg!!)),
                style = Stroke(1.4f * dp),
            )
        }
        picture.goal?.let { label ->
            drawRoundRect(
                colors.surface,
                topLeft = label.at - Offset(3f * dp, dp),
                size = Size(label.text.size.width + 6f * dp, label.text.size.height + 2f * dp),
                cornerRadius = CornerRadius(3f * dp),
            )
            drawText(label.text, topLeft = label.at)
        }
    }

    /**
     * Where the trend ends, on the goal's own level: the axis on a loss plan, the top of the
     * plot on a gain plan. And where today's line meets the axis.
     */
    private fun DrawScope.landings(picture: Picture) {
        val plot = picture.plot
        frame.landingDay?.takeIf { it in picture.named }?.let { day ->
            drawCircle(colors.trend, 2.6f * dp, Offset(plot.x(day.toFloat()), plot.y(frame.goalKg!!)))
        }
        frame.today.takeIf { it in picture.named }?.let { day ->
            drawCircle(inks.status, 2.6f * dp, Offset(plot.x(day.toFloat()), plot.bottom))
        }
    }

    private fun dashes(on: Float, off: Float) = PathEffect.dashPathEffect(floatArrayOf(on * dp, off * dp))

    private companion object {
        /** The size of every figure on the chart, as the prototype has it. */
        val FIGURE = 9.5.sp
    }
}
