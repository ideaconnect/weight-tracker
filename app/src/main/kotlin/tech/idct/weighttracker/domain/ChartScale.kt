package tech.idct.weighttracker.domain

import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Axis ticks for the chart and the widget sparklines, in one place so they read
 * the same scale. Section 6 gives the chart weight labels in a left gutter and
 * dates underneath; a scale is only readable when its labels land on round
 * numbers and real calendar boundaries, not on whatever fraction of the range a
 * gridline happens to fall at.
 */
object ChartScale {

    /** Steps a weight axis may use, in the display unit. */
    private val WEIGHT_STEPS = floatArrayOf(0.1f, 0.2f, 0.5f, 1f, 2f, 5f, 10f, 20f, 50f, 100f)

    /**
     * A weight axis: where its bottom sits, and the weights to label going up from
     * there. [lo] is always the first tick, so the lowest label lands ON the axis
     * instead of floating above it.
     */
    class Axis(val lo: Float, val ticks: List<Float>)

    /** Gridlines closer together than this are noise rather than a scale. */
    private const val GRID_LIMIT = 12

    /** The most weights a plot names, however tall it is. */
    private const val MOST_LABELS = 6

    /** From one figure to the next, in heights of a figure: as they are counted, and at the least. */
    private const val LABEL_PITCH = 1.6f
    private const val LEAST_PITCH = 1.2f

    /**
     * The weights to print beside a plot from [lo] to [hi] that is as tall as [room] figures
     * are, one on top of the other. The [goal] has a figure of its own, so a weight that it
     * would touch is left to it. On a low plot that can be all of them, and one weight is no
     * scale: then the weight on the grid that is furthest from the goal goes with it, if there
     * is room.
     */
    fun labels(lo: Float, hi: Float, room: Float, goal: Float? = null): List<Float> {
        val apart = (hi - lo) / room * LEAST_PITCH
        val weights = axis(lo, hi, (room / LABEL_PITCH).toInt().coerceIn(2, MOST_LABELS), apart).ticks
        if (goal == null) return weights
        fun clear(kg: Float) = abs(kg - goal) >= apart
        return weights.filter(::clear).ifEmpty {
            listOfNotNull(axis(lo, hi, GRID_LIMIT).ticks.maxByOrNull { abs(it - goal) }?.takeIf(::clear))
        }
    }

    /**
     * The bottom of a plot whose lowest weight is [lo]. A weight that is one decimal in the
     * display unit is snapped to it, so that a whole kilogram is recognised as one; a goal set
     * in kilograms and read in pounds is not, and stays exactly where it is: floored to a
     * tenth, the axis said 176.3 under a goal of 176.4.
     */
    fun bottom(lo: Float): Float {
        val tenth = roundTo(lo, 0.1f)
        return if (abs(tenth - lo) < 1e-3f) tenth else lo
    }

    /**
     * The scale for a plot whose bottom edge is its axis.
     *
     * [niceTicks] finds round weights strictly inside the domain, which leaves the
     * lowest of them hanging above the bottom of the plot by however much padding the
     * domain happened to carry — a gridline a few pixels clear of the axis, which
     * reads as a mistake.
     *
     * So the bottom is [lo] itself: the lowest weight the chart draws, which on a loss
     * plan is the goal. Rounding the bottom down to a whole kilogram instead is what
     * left the plan line landing above the X axis while the projection's dot, drawn on
     * the axis by construction, sat correctly on it — the two marks are the same
     * finish, and a chart that puts them on different lines is wrong about its own
     * subject. A bottom that is already a round weight keeps the plain ladder it
     * always had; one that is not is a label in its own right, with the round weights
     * carrying the grid above it, and the first of those dropped when it would sit so
     * close to the bottom label that the two read as a smudge.
     *
     * The step is chosen for tightness — 74.4 stays 74.4 rather than becoming 70 —
     * and [maxTicks] only thins out which of those weights get printed. [apart] is the
     * least there has to be between two of them.
     */
    fun axis(lo: Float, hi: Float, maxTicks: Int, apart: Float = 0f): Axis {
        if (hi <= lo || maxTicks < 1) return Axis(lo, emptyList())
        val step = WEIGHT_STEPS.firstOrNull { s ->
            countFrom(floorTo(lo, s), hi, s) in 2..GRID_LIMIT
        } ?: return Axis(lo, emptyList())
        val bottom = bottom(lo)
        val count = countFrom(floorTo(bottom, step), hi, step)
        for (stride in 1..count) {
            val ticks = ladder(bottom, hi, step, step * stride, apart)
            val roomy = ticks.zipWithNext { a, b -> b - a }.all { it >= apart - 1e-3f }
            if (ticks.size <= maxTicks && roomy) return Axis(bottom, ticks)
        }
        return Axis(bottom, listOf(bottom))
    }

    /**
     * The labels for a bottom of [bottom] and a gridline every [grid]: the bottom
     * first, then the round weights above it. Anchored on the bottom when the bottom
     * is itself one of them, so an axis of whole kilograms stays whole kilograms.
     */
    private fun ladder(bottom: Float, hi: Float, step: Float, grid: Float, apart: Float): List<Float> {
        val onGrid = abs(bottom / step - Math.round(bottom / step)) < 1e-3f
        val ticks = ArrayList<Float>()
        val first: Float
        if (onGrid) {
            first = bottom
        } else {
            ticks.add(bottom)
            val above = ceilTo(bottom, grid)
            first = if (above - bottom < max(grid * 0.5f, apart)) above + grid else above
        }
        var i = 0
        while (first + i * grid <= hi + grid * 1e-3f) {
            ticks.add(roundTo(first + i * grid, step))
            i++
        }
        return ticks
    }

    private fun floorTo(value: Float, step: Float): Float =
        floor(value / step + 1e-3f) * step

    private fun ceilTo(value: Float, step: Float): Float =
        ceil(value / step - 1e-3f) * step

    private fun countFrom(bottom: Float, hi: Float, step: Float): Int =
        floor((hi - bottom) / step + 1e-3f).toInt() + 1

    /** Three weeks: past that a projection is a warning, not a date to compare. */
    const val PROJECTION_LEAD_DAYS = 21

    /**
     * How far past the plan a chart frames, so the trend's landing can be read
     * against the target date on the same picture.
     *
     * The home chart and the widget sparklines are meant to be one drawing, and
     * they were not: the widget cannot be panned, so it stretched its window to
     * whatever day the trend lands on, while the app framed the plan and let the
     * dotted line run off its right edge. On the same morning the launcher named a
     * date the app did not.
     *
     * Neither rule was right on its own. A landing a few days past the target is
     * the answer to "will I make it", and belongs on both. A landing months out is
     * a warning rather than a date to compare — the plan card already says so in
     * words — and reaching for it squashes the plan into the left of the plot.
     *
     * So a chart reaches past [planEnd] to [finishDay] while that is within
     * [PROJECTION_LEAD_DAYS] of it, and never further past it than the plan is
     * long, which keeps the plan itself filling at least half of the picture.
     * Past that the frame stays on the plan and the trend runs off the edge on
     * both surfaces.
     *
     * @param planEnd the last day the plan alone reaches: its target date, or today
     *   where that has run past it.
     * @param finishDay the trend's landing, as a day index from the plan's start;
     *   null when there is no projection.
     */
    fun framedEnd(planEnd: Int, finishDay: Int?): Int {
        if (finishDay == null || finishDay <= planEnd) return planEnd
        val lead = min(PROJECTION_LEAD_DAYS, max(0, planEnd))
        return if (finishDay <= planEnd + lead) finishDay else planEnd
    }

    /** "84.0", the one decimal every weight in the app carries. */
    fun label(value: Float): String = String.format(Locale.US, "%.1f", value)

    private fun roundTo(value: Float, step: Float): Float =
        if (step >= 1f) Math.round(value).toFloat() else Math.round(value * 10f) / 10f

    /**
     * Calendar-aligned date ticks for the window of day indices [x0, x1] relative
     * to [startDate]: every day, every other day, Mondays, alternate Mondays,
     * month starts, then coarser — the finest that fits [maxTicks] labels.
     *
     * The days of a window are counted and never listed: a pinch asks for this with every
     * step, and three years of days are a thousand.
     */
    fun dateTicks(startDate: LocalDate, x0: Float, x1: Float, maxTicks: Int): List<LocalDate> {
        val from = startDate.plusDays(ceil(x0).toLong())
        val to = startDate.plusDays(floor(x1).toLong())
        if (to.isBefore(from) || maxTicks < 1) return emptyList()
        for ((every, anchor) in DAY_STEPS) {
            val first = from.plusDays(Math.floorMod(anchor - from.toEpochDay(), every))
            if (Math.floorDiv(to.toEpochDay() - first.toEpochDay(), every) < maxTicks) {
                return upTo(to, first) { it.plusDays(every) }
            }
        }
        val firsts = upTo(to, from.minusDays(1).with(TemporalAdjusters.firstDayOfNextMonth())) { it.plusMonths(1) }
        for (every in MONTH_STEPS) {
            val ticks = firsts.filter { (it.monthValue - 1) % every == 0 }
            if (ticks.size <= maxTicks) return ticks
        }
        // Beyond a decade in one window: every Nth January.
        val januaries = firsts.filter { it.monthValue == 1 }
        val every = ceil(januaries.size / maxTicks.toFloat()).toInt()
        return januaries.filterIndexed { index, _ -> index % every == 0 }
    }

    private fun upTo(last: LocalDate, first: LocalDate, next: (LocalDate) -> LocalDate): List<LocalDate> =
        generateSequence(first, next).takeWhile { it <= last }.toList()

    /** A step in days, and a day it starts from: 1970-01-05 was a Monday, and epoch day 4. */
    private val DAY_STEPS = listOf(1L to 0L, 2L to 0L, 7L to 4L, 14L to 4L)
    private val MONTH_STEPS = listOf(1, 2, 3, 6, 12)
}
