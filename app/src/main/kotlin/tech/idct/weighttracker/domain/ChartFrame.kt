package tech.idct.weighttracker.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Range chips: 7d / 30d / 90d of history, or the whole plan. */
enum class ChartRange(val label: String, val spoken: String, val days: Int?) {
    D7("7d", "last 7 days", 7),
    D30("30d", "last 30 days", 30),
    D90("90d", "last 90 days", 90),
    PLAN("Plan", "the whole plan", null),
}

/** A window of day indices, counted from the plan's start date. */
data class Win(val x0: Float, val x1: Float) {
    val width: Float get() = x1 - x0
    operator fun contains(day: Int): Boolean = day.toFloat() in x0..x1
}

/** The weights a window has to hold, and whether the goal's own level is in view. */
data class WeightSpan(val lo: Float, val hi: Float, val goal: Boolean)

/**
 * Which part of a plan a chart shows, and on what scale: the one answer for the home
 * chart and the widget sparklines, which are meant to be the same drawing.
 *
 * A reading dated after today is no part of any of it: one row stamped 2036 by a phone
 * whose clock was wrong would stretch the frame over ten years, and pull a line across
 * the plot from this morning's weight.
 */
class ChartFrame(private val stats: PlanStats, entries: List<WeightEntry>) {

    private val span = stats.spanDays
    private val today = stats.daysSinceStart

    /** Every reading up to today with its day index, oldest first. */
    val readings: List<Pair<Int, WeightEntry>> = entries
        .map { PlanMath.dayIndex(stats.startDate, it.date) to it }
        .filter { (day, _) -> day <= today }

    /** The trend's landing, where the plan has a date to compare it with. */
    private val finishDay: Int? =
        if (stats.dated) stats.projectedFinish?.let { PlanMath.dayIndex(stats.startDate, it) } else null

    /** The last day of the whole-plan view: the plan's own end, or the landing just past it. */
    private val planEnd = ChartScale.framedEnd(max(span, today), finishDay)

    /** How far a window may be panned or zoomed out: everything there is, and a margin. */
    val bounds = Win(
        min(0, readings.firstOrNull()?.first ?: 0) - 2f,
        max(planEnd, today + 4) + 6f,
    )

    /**
     * What a chart opens on: the whole plan for as long as that can be read.
     *
     * A plan of [LEGIBLE_KG] or less fits a plot with its band and its daily readings
     * still visible. From 30 kg away the same plot gives the 0.6 kg band two pixels, and
     * the readings are a smear along the plan line: nobody could see whether they were
     * ahead or behind, which is what the chart is for. And the first weeks of a plan
     * longer than half a year are a dot in the corner however light the goal. Both open
     * on the last 90 days instead, or 30 where even 90 cover too many kilograms. The
     * whole plan is one tap away on its own chip.
     */
    val opening: ChartRange = run {
        val end = if (stats.dated) stats.targetKg else stats.currentKg
        val planKg = abs(stats.startKg - end)
        val perDay = when {
            stats.dated -> stats.planRatePerDay
            today > 0 -> planKg / today
            else -> 0f
        }
        val barelyBegun = span > HALF_YEAR && today < span / 4
        when {
            planKg <= LEGIBLE_KG && !barelyBegun -> ChartRange.PLAN
            perDay * ChartRange.D90.days!! <= LEGIBLE_KG -> ChartRange.D90
            else -> ChartRange.D30
        }
    }

    /**
     * The window a range chip shows. [ChartRange.PLAN] is the plan from its first day to
     * its last, with a margin, so that the frame stays put and today's marker is what
     * moves through it. The others are the last N days up to today and a short lead for
     * the trend, never further back than there is anything to draw.
     */
    fun window(range: ChartRange): Win {
        val days = range.days ?: return clamp(
            // An undated plan has no finish to reach, so it keeps the bounds' own edge.
            Win(-2f, if (span > 0) planEnd + 4f else bounds.x1),
        )
        val lead = max(1f, (days * 0.12f).roundToInt().toFloat())
        val x1 = min(bounds.x1, today + lead)
        return Win(max(bounds.x0, x1 - days), x1)
    }

    /**
     * The opening window as a widget draws it. The whole plan goes without its margins,
     * which a plot a third the size cannot spare.
     */
    val sparkline: Win = when (opening) {
        ChartRange.PLAN -> Win(0f, max(1, planEnd).toFloat())
        else -> window(opening)
    }

    /** Keep a pinched or panned window inside the bounds without changing its width. */
    fun clamp(win: Win): Win {
        val width = win.width.coerceIn(MIN_WINDOW_DAYS, bounds.width)
        val x0 = win.x0.coerceIn(bounds.x0, bounds.x1 - width)
        return Win(x0, x0 + width)
    }

    /** The readings in [win], and the one just beyond each edge so the line reaches it. */
    fun readingsAround(win: Win): List<Pair<Int, WeightEntry>> {
        val before = readings.indexOfLast { (day, _) -> day < win.x0 }
        val after = readings.indexOfFirst { (day, _) -> day > win.x1 }
        return readings.subList(max(0, before), if (after < 0) readings.size else after + 1)
    }

    /**
     * The weights [win] has to hold.
     *
     * The floor is the lowest weight drawn and nothing under it: on a whole loss plan
     * that is the goal, which therefore sits on the axis instead of hovering over it.
     * Only the top of the band widens the span; its underside is clipped by the plot.
     *
     * A goal without a date has no day to be out of view on, so it is left out by weight:
     * once holding it would flatten the readings, it is named at the edge instead.
     */
    fun weights(win: Win): WeightSpan {
        val drawn = readingsAcross(win).toMutableList()
        if (stats.dated) {
            val atStart = PlanMath.planKgAt(stats.plan, win.x0)
            val atEnd = PlanMath.planKgAt(stats.plan, win.x1)
            drawn += listOf(atStart, atEnd, max(atStart, atEnd) + PlanMath.TOLERANCE_KG)
            // Ahead of a loss plan the trend runs lower than anything else in the window,
            // and can land in it before the target date.
            drawn += trendAcross(win)
        } else if (drawn.isEmpty()) {
            drawn += stats.currentKg
        }
        // Once the date has gone by the plan line runs on at the goal, so the goal is there.
        val goal = if (stats.dated) span <= win.x1 else {
            max(drawn.max(), stats.targetKg) - min(drawn.min(), stats.targetKg) <= LEGIBLE_KG
        }
        if (goal) drawn += stats.targetKg
        return WeightSpan(drawn.min(), drawn.max(), goal)
    }

    /** The readings' line in [win]: every reading, and its height where it crosses an edge. */
    private fun readingsAcross(win: Win): List<Float> {
        val around = readingsAround(win)
        val inside = around.filter { (day, _) -> day in win }.map { (_, entry) -> entry.kg }
        val atEdges = around.zipWithNext { (day, entry), (nextDay, next) ->
            listOf(win.x0, win.x1).filter { it > day && it < nextDay }.map { edge ->
                entry.kg + (next.kg - entry.kg) * (edge - day) / (nextDay - day)
            }
        }
        return inside + atEdges.flatten()
    }

    /**
     * The weights the readings, the plan line and the trend run between in [win], for a
     * label that has to stand clear of all three.
     */
    fun lines(win: Win): ClosedFloatingPointRange<Float> {
        val drawn = readingsAcross(win) +
            PlanMath.planKgAt(stats.plan, win.x0) + PlanMath.planKgAt(stats.plan, win.x1) +
            trendAcross(win)
        return drawn.min()..drawn.max()
    }

    /** The trend's height at both ends of the part of it in [win], or nothing. */
    private fun trendAcross(win: Win): List<Float> {
        val from = readings.lastOrNull()?.first
        if (finishDay == null || from == null || finishDay <= from) return emptyList()
        val (start, end) = max(win.x0, from.toFloat()) to min(win.x1, finishDay.toFloat())
        if (start > end) return emptyList()
        return listOf(start, end).map {
            stats.currentKg + (stats.targetKg - stats.currentKg) * (it - from) / (finishDay - from)
        }
    }

    /**
     * Where a goal that is out of view is named: the corner the lines leave empty. A
     * dated one is further along, so it stands at the right edge, opposite the end the
     * plan line runs to. An undated one is further down, or up on a gain plan, and
     * stands on the left, which the readings are moving away from.
     */
    val goalLabelRight: Boolean = stats.dated
    val goalLabelTop: Boolean = stats.dated == (stats.direction > 0f)

    companion object {
        /** The most kilograms a plot can hold with the 0.6 kg band still a band. */
        const val LEGIBLE_KG = 12f

        /** Up to this many days a plan is short enough to show whole from its first. */
        private const val HALF_YEAR = 183

        /** Narrower than three days and a daily series is a single dot. */
        const val MIN_WINDOW_DAYS = 3f
    }
}
