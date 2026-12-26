package tech.idct.weighttracker.ui.chart

import androidx.compose.ui.unit.dp
import tech.idct.weighttracker.domain.Win
import tech.idct.weighttracker.ui.theme.WtDimens
import kotlin.math.floor
import kotlin.math.min

/**
 * Where days and weights stand in the picture of a chart, in pixels. The home chart and the
 * widgets both draw on one, so what is placed by it is placed alike on both.
 */
class Plot(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val win: Win,
    private val lo: Float,
    private val hi: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height

    fun x(day: Float): Float = left + (day - win.x0) / win.width * width
    fun y(kg: Float): Float = top + (hi - kg) / (hi - lo) * height

    /** How far across the plot [px] is, from 0 to 1. */
    fun across(px: Float): Float = (px - left) / width

    fun dayAt(px: Float): Float = win.x0 + across(px) * win.width

    /** The days between two places across the plot. */
    fun days(from: Float, to: Float): Win = Win(dayAt(from), dayAt(to))

    /** The same plot from [newTop] down. */
    fun startingAt(newTop: Float): Plot = Plot(left, newTop, width, bottom - newTop, win, lo, hi)
}

/** The prototype lays the chart out in these units, and the plot has what its margins leave. */
internal object ChartDesign {
    const val WIDTH = 331f
    const val HEIGHT = 206f
    const val GUTTER = 34f
    const val PLOT_END = 320f
    const val PLOT_TOP = 14f
    const val PLOT_HEIGHT = 150f

    /** Between the chart and the edge of its card on Home. */
    val cardPadding = 8.dp
}

/**
 * How many days the home chart can show in a window [windowDp] wide and still give each of
 * them a dp. A widget asks for the phone it is on, not for its own cell: see
 * [tech.idct.weighttracker.domain.ChartFrame]. Whole dp count, because a widget is told no
 * others: 411.4 and 411 opened the two on different days.
 */
fun readableDays(windowDp: Float): Int {
    val page = min(floor(windowDp), WtDimens.contentWidth.value)
    val chart = page - 2 * (WtDimens.screenPadding + ChartDesign.cardPadding).value
    return (chart * (ChartDesign.PLOT_END - ChartDesign.GUTTER) / ChartDesign.WIDTH).toInt()
}
