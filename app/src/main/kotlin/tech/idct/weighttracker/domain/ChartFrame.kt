package tech.idct.weighttracker.domain

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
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

/** A point of a line on a chart: a day, or a part of one, and a weight. */
data class Point(val day: Float, val kg: Float)

/** What a chart can have in it besides the readings. */
enum class ChartLayer { PLAN, GOAL, TREND, TODAY, BAND }

/**
 * Which part of a history a chart shows, on what scale, and what it draws there: the one
 * answer for the home chart and the widget sparklines, which are meant to be the same drawing.
 *
 * Without a plan ([stats] is null) it is the readings alone, and day 0 is the first of them.
 *
 * A reading dated after today is no part of any of it: one row stamped 2036 by a phone
 * whose clock was wrong would stretch the frame over ten years, and pull a line across
 * the plot from this morning's weight.
 */
class ChartFrame(
    private val stats: PlanStats?,
    entries: List<WeightEntry>,
    todayDate: LocalDate,
    /**
     * The most days the home chart of this phone can show and still give each of them a dp.
     * The widgets are given the same number, or they would open on other days than the app.
     */
    private val readableDays: Int,
) {

    val startDate: LocalDate = stats?.startDate
        ?: entries.map { it.date }.filter { it <= todayDate }.minOrNull()
        ?: todayDate

    val today: Int = PlanMath.dayIndex(startDate, todayDate)

    /** Every reading up to today with its day index, oldest first. */
    val readings: List<Pair<Int, WeightEntry>> = entries
        .map { PlanMath.dayIndex(startDate, it.date) to it }
        .filter { (day, _) -> day <= today }

    private val dated = stats?.dated == true
    private val span = stats?.spanDays ?: 0
    private val lastDay = readings.lastOrNull()?.first ?: today
    private val lastKg = readings.lastOrNull()?.second?.kg ?: stats?.currentKg ?: 0f

    val goalKg: Float? = stats?.targetKg

    /** The day the goal's ring stands on. A goal without a date has none, and no ring. */
    val targetDay: Int? = span.takeIf { dated && it > 0 }

    /** The day the trend lands on, where the plan has a date to compare it with. */
    val landingDay: Int? =
        if (dated) stats?.projectedFinish?.let { PlanMath.dayIndex(startDate, it) } else null

    /** The last day of the whole-plan view: the plan's own end, or the landing just past it. */
    private val planEnd = ChartScale.framedEnd(max(span, today), landingDay)

    /** How far a window may be panned or zoomed out: everything there is, and a margin. */
    val bounds = Win(
        min(0, readings.firstOrNull()?.first ?: 0) - 2f,
        max(planEnd, today + 4) + 6f,
    )

    fun dateOf(day: Int): LocalDate = startDate.plusDays(day.toLong())

    /** The first and the last whole day in [win]. */
    fun firstDate(win: Win): LocalDate = dateOf(ceil(win.x0).toInt())
    fun lastDate(win: Win): LocalDate = dateOf(floor(win.x1).toInt())

    /**
     * What a chart opens on: the whole plan for as long as that can be read.
     *
     * A plan of [LEGIBLE_KG] or less fits a plot with its band and its daily readings
     * still visible. From 30 kg away the same plot gives the 0.6 kg band two pixels, and
     * the readings are a smear along the plan line: nobody could see whether they were
     * ahead or behind, which is what the chart is for. The first weeks of a plan longer
     * than half a year are a dot in the corner however light the goal. And with more than
     * [readableDays] in it a day is thinner than the line, and a year of mornings is one
     * thick stripe. All three open on the last 90 days instead, or 30 where even 90 cover
     * too many kilograms. The whole plan is one tap away on its own chip.
     */
    val opening: ChartRange = run {
        val startKg = stats?.startKg ?: readings.firstOrNull()?.second?.kg ?: lastKg
        val planKg = abs(startKg - if (dated) stats!!.targetKg else lastKg)
        val d90 = ChartRange.D90.days!!
        val kgIn90 = when {
            // The plan is over, and how fast it once was says nothing about a goal held since.
            dated && today > span -> weights(window(ChartRange.D90)).run { hi - lo }
            dated -> stats!!.planRatePerDay * d90
            today > 0 -> planKg / today * d90
            else -> 0f
        }
        val barelyBegun = span > HALF_YEAR && today < span / 4
        val crowded = window(ChartRange.PLAN).width > readableDays
        when {
            planKg <= LEGIBLE_KG && !barelyBegun && !crowded -> ChartRange.PLAN
            kgIn90 <= LEGIBLE_KG -> ChartRange.D90
            else -> ChartRange.D30
        }
    }

    /**
     * The window a range chip shows. [ChartRange.PLAN] is the plan from its first day to
     * its last, with a margin, so that the frame stays put and today's marker is what
     * moves through it. The others are the last N days up to today and a short lead for
     * the trend, never further back than there is anything to draw.
     *
     * Every one of them reaches back to the last reading, however long ago that was: a week
     * without the scale left "7d" with nothing in it.
     */
    fun window(range: ChartRange): Win {
        fun from(x0: Float) = min(x0, lastDay - 1f)
        val days = range.days ?: return clamp(
            // Without a date there is no finish to reach, so it keeps the bounds' own edge.
            Win(from(-2f), if (span > 0) planEnd + 4f else bounds.x1),
        )
        val lead = max(1f, (days * 0.12f).roundToInt().toFloat())
        val x1 = min(bounds.x1, today + lead)
        return Win(max(bounds.x0, from(x1 - days)), x1)
    }

    /**
     * The opening window as a widget draws it. The whole plan goes without its margins,
     * which a plot a third the size cannot spare.
     */
    val sparkline: Win = when (opening) {
        ChartRange.PLAN -> Win(min(0, lastDay).toFloat(), max(1, planEnd).toFloat())
        else -> window(opening)
    }

    /** Keep a pinched or panned window inside the bounds without changing its width. */
    fun clamp(win: Win): Win {
        val width = win.width.coerceIn(MIN_WINDOW_DAYS, bounds.width)
        val x0 = win.x0.coerceIn(bounds.x0, bounds.x1 - width)
        return Win(x0, x0 + width)
    }

    /**
     * [win] after two fingers moved: the day that was between them, [from] of the way across
     * the plot, is now [to] of the way across it, and they are [spread] times as far apart.
     * That is the pinch and the pan in one rule.
     */
    fun pinched(win: Win, from: Float, to: Float, spread: Float): Win {
        val day = win.x0 + from * win.width
        val width = (win.width / spread).coerceIn(MIN_WINDOW_DAYS, bounds.width)
        val x0 = day - to * width
        return clamp(Win(x0, x0 + width))
    }

    /**
     * The reading nearest to [day] of those in [win]: never one off-screen, which would put
     * the marker weeks away at the edge of a narrow window.
     */
    fun nearest(day: Float, win: Win): Pair<Int, WeightEntry>? =
        readings.filter { it.first in win }.minByOrNull { abs(it.first - day) }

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
        val plan = if (dated) planLine(win).map { it.kg } else emptyList()
        val drawn = readingsAcross(win).toMutableList()
        drawn += plan
        plan.maxOrNull()?.let { drawn += it + PlanMath.TOLERANCE_KG }
        // Ahead of a loss plan the trend runs lower than anything else in the window,
        // and can land in it before the target date.
        drawn += trendLine(win).map { it.kg }
        if (drawn.isEmpty()) drawn += lastKg
        val goal = goalKg != null && if (dated) {
            // Once the date has gone by the plan line runs on at the goal, so the goal is there.
            span <= win.x1
        } else {
            max(drawn.max(), goalKg) - min(drawn.min(), goalKg) <= LEGIBLE_KG
        }
        if (goal) drawn += goalKg!!
        // Readings and nothing else: one of them, or a level week, would lie on the axis.
        val lo = if (dated || goal) drawn.min() else min(drawn.min(), drawn.max() - LEAST_KG)
        return WeightSpan(lo, drawn.max(), goal)
    }

    /** The readings' line in [win]: every reading, and its height where it crosses an edge. */
    private fun readingsAcross(win: Win): List<Float> =
        readings.filter { (day, _) -> day in win }.map { (_, entry) -> entry.kg } +
            listOfNotNull(readingsAt(win.x0), readingsAt(win.x1))

    /** How high the readings' line is on [day], or null before the first of them and after the last. */
    private fun readingsAt(day: Float): Float? {
        val after = readings.indexOfFirst { it.first > day }
        if (after <= 0) return null
        val (from, entry) = readings[after - 1]
        val (to, next) = readings[after]
        return entry.kg + (next.kg - entry.kg) * (day - from) / (to - from)
    }

    /**
     * The plan line in [win]: from the plan's first day down or up to the goal, and level
     * from there on. Without a date it is the goal alone, right across, and without a plan
     * there is none.
     */
    fun planLine(win: Win): List<Point> {
        val plan = stats?.plan ?: return emptyList()
        val from = if (dated) max(0f, win.x0) else win.x0
        if (from >= win.x1) return emptyList()
        val days = listOfNotNull(from, targetDay?.toFloat()?.takeIf { it > from && it < win.x1 }, win.x1)
        return days.map { Point(it, PlanMath.planKgAt(plan, it)) }
    }

    /** The trend in [win]: from the last reading towards its landing, or nothing. */
    fun trendLine(win: Win): List<Point> {
        if (stats == null || landingDay == null || readings.isEmpty() || landingDay <= lastDay) return emptyList()
        val (start, end) = max(win.x0, lastDay.toFloat()) to min(win.x1, landingDay.toFloat())
        if (start > end) return emptyList()
        return listOf(start, end).map {
            val done = (it - lastDay) / (landingDay - lastDay)
            Point(it, stats.currentKg + (stats.targetKg - stats.currentKg) * done)
        }
    }

    /**
     * The weights that the readings, a sloping plan line and the trend run between in [win],
     * for a label that has to stand clear of all three. Null where there is none of them.
     */
    fun lines(win: Win): ClosedFloatingPointRange<Float>? {
        val plan = if (dated) planLine(win).map { it.kg } else emptyList()
        val drawn = readingsAcross(win) + plan + trendLine(win).map { it.kg }
        return if (drawn.isEmpty()) null else drawn.min()..drawn.max()
    }

    /** What [win] has in it, for the legend and for whoever draws it. */
    fun layers(win: Win): Set<ChartLayer> = buildSet {
        if (dated && planLine(win).isNotEmpty()) addAll(listOf(ChartLayer.PLAN, ChartLayer.BAND))
        if (stats != null && !dated && weights(win).goal) add(ChartLayer.GOAL)
        if (trendLine(win).isNotEmpty()) add(ChartLayer.TREND)
        if (today in win) add(ChartLayer.TODAY)
    }

    /**
     * Where a goal that is out of view is named, if the lines leave it free. A dated one is
     * further along, so it stands at the right edge, opposite the end the plan line runs to.
     * An undated one is further down, or up on a gain plan, and stands on the left, which
     * the readings are moving away from.
     */
    val pointerRight: Boolean = dated
    val pointerTop: Boolean = dated == ((stats?.direction ?: 1f) > 0f)

    companion object {
        /** The most kilograms a plot can hold with the 0.6 kg band still a band. */
        const val LEGIBLE_KG = 12f

        /** And the least, where nothing but readings is drawn. */
        private const val LEAST_KG = 1f

        /** Up to this many days a plan is short enough to show whole from its first. */
        private const val HALF_YEAR = 183

        /** Narrower than three days and a daily series is a single dot. */
        const val MIN_WINDOW_DAYS = 3f
    }
}
