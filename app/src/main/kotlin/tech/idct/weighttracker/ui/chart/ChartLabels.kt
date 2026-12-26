package tech.idct.weighttracker.ui.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.ChartScale
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.Win
import tech.idct.weighttracker.ui.Format
import kotlin.math.max
import kotlin.math.min

// Where the texts of a chart go. The home chart and the widgets ask the same functions, with
// `dp` as the number of pixels in one.

/** What a label keeps between itself and a line, whose dots are 4 dp in radius. */
private const val CLEAR_DP = 7f

/**
 * Where "75.0 goal" stands beside its ring, by its upper left corner. Null where the lines
 * leave it no place within its own height of the goal: further away it names whatever it
 * stands beside. The gutter has the goal's figure in any case.
 */
fun goalLabel(frame: ChartFrame, plot: Plot, size: Size, dp: Float): Offset? {
    val day = frame.targetDay?.takeIf { it in plot.win } ?: return null
    val goal = plot.y(frame.goalKg ?: return null)
    val left = max(plot.left + 6f * dp, min(plot.x(day.toFloat()) + CLEAR_DP * dp, plot.right - size.width))
    val lines = frame.lines(plot.days(left - 4f * dp, left + size.width + 4f * dp)) ?: return null
    val above = plot.y(lines.endInclusive) - CLEAR_DP * dp - size.height
    val below = plot.y(lines.start) + CLEAR_DP * dp
    fun fromGoal(top: Float) = max(goal - (top + size.height), top - goal)
    return listOf(above, below)
        .filter { it >= plot.top && it + size.height <= plot.bottom && fromGoal(it) <= size.height }
        .minByOrNull(::fromGoal)
        ?.let { Offset(left, it) }
}

/** The way to a goal that is out of view: where it is written, and the plot that leaves it room. */
class Pointer(val plot: Plot, val at: Offset)

/**
 * "80.0 goal →" goes in a corner of the plot that no line comes near. Where there is none it
 * has a row of its own above the plot, because it may never stand on a reading.
 */
fun placePointer(frame: ChartFrame, plot: Plot, size: Size, dp: Float): Pointer {
    val left = if (frame.pointerRight) plot.right - size.width else plot.left + 6f * dp
    val lines = frame.lines(plot.days(left - 4f * dp, left + size.width + 4f * dp))
    fun isFree(top: Float) = lines == null ||
        top + size.height + CLEAR_DP * dp <= plot.y(lines.endInclusive) ||
        top - CLEAR_DP * dp >= plot.y(lines.start)
    val corners = listOf(plot.top, plot.bottom - size.height - 5f * dp)
    val corner = (if (frame.pointerTop) corners else corners.asReversed()).firstOrNull(::isFree)
    if (corner != null) return Pointer(plot, Offset(left, corner))
    val lower = plot.startingAt(max(plot.top, size.height + 2f * dp))
    return Pointer(lower, Offset(left, lower.top - size.height - dp))
}

/** What a date under the plot is there for. All but the calendar mark a day of the plan. */
enum class DateKind { TODAY, LANDING, TARGET, CALENDAR }

/** A date under the plot, the row it is in and the place its text takes there. */
class DateLabel(val day: Int, val kind: DateKind, val text: String, val row: Int, val left: Float, val width: Float) {
    val right: Float get() = left + width
}

/** A window this long can hold one day of the year twice, so its dates have their year. */
private const val YEAR_NAMED_FROM_DAYS = 330f

/**
 * The dates under the plot, in up to [rows] rows.
 *
 * Today is always among them, because its line would otherwise be a line without a name. The
 * day the trend lands on comes next and then the target date, which has the goal's ring to mark
 * it. Those two take the first row that has room, so that a fortnight between them costs
 * neither its date; today stands in the row below, with the calendar around it. Without either
 * of the two there is only one row. No day is named twice.
 */
fun dateLabels(
    frame: ChartFrame,
    plot: Plot,
    rows: Int,
    /** The width of the whole picture: a date at an edge is moved in, and not cut. */
    pictureWidth: Float,
    gap: Float,
    widthOf: (String) -> Float,
): List<DateLabel> {
    val withYear = plot.win.width > YEAR_NAMED_FROM_DAYS
    val dayFormat = if (withYear) Format.isoDate else Format.monthDay
    // A window that long is ticked at the first of a month, never at a day within one.
    val tickFormat = if (withYear) Format.yearMonth else Format.monthDay
    val placed = mutableListOf<DateLabel>()

    fun place(day: Int, kind: DateKind, text: String, inRows: IntRange) {
        if (placed.any { it.day == day }) return
        val width = widthOf(text)
        val left = (plot.x(day.toFloat()) - width / 2f).coerceIn(0f, max(0f, pictureWidth - width))
        fun touches(other: DateLabel) = left < other.right + gap && other.left < left + width + gap
        // A calendar date keeps clear of the others in both rows: three days from the target
        // and right under it, it is clutter.
        val row = inRows.firstOrNull { row ->
            placed.none { touches(it) && (it.row == row || kind == DateKind.CALENDAR) }
        } ?: return
        placed += DateLabel(day, kind, text, row, left, width)
    }

    val calendarRow = if (ends(frame, plot.win).isEmpty()) 0 else rows - 1
    marks(frame, plot.win).forEach { (kind, day) ->
        val inRows = if (kind == DateKind.TODAY) calendarRow..calendarRow else 0 until rows
        place(day, kind, frame.dateOf(day).format(dayFormat), inRows)
    }
    val budget = (plot.width / (widthOf(if (withYear) "0000-00" else "00-00") * 1.7f)).toInt().coerceIn(2, 8)
    ChartScale.dateTicks(frame.startDate, plot.win.x0, plot.win.x1, budget).forEach { date ->
        val day = PlanMath.dayIndex(frame.startDate, date)
        place(day, DateKind.CALENDAR, date.format(tickFormat), calendarRow..calendarRow)
    }
    return placed
}

/** Whether one row of dates would leave a day of the plan without its date. */
fun needsTwoDateRows(frame: ChartFrame, plot: Plot, pictureWidth: Float, gap: Float, widthOf: (String) -> Float): Boolean {
    val named = dateLabels(frame, plot, 1, pictureWidth, gap, widthOf).map { it.day }
    return marks(frame, plot.win).any { (_, day) -> day !in named }
}

/** Where the two lines reach the goal, if that is in view. */
private fun ends(frame: ChartFrame, win: Win): List<Pair<DateKind, Int>> = listOfNotNull(
    frame.landingDay?.let { DateKind.LANDING to it },
    frame.targetDay?.let { DateKind.TARGET to it },
).filter { (_, day) -> day in win }

/** The days of the plan that are in view, the one that must have its date first. */
private fun marks(frame: ChartFrame, win: Win): List<Pair<DateKind, Int>> =
    listOf(DateKind.TODAY to frame.today).filter { (_, day) -> day in win } + ends(frame, win)
