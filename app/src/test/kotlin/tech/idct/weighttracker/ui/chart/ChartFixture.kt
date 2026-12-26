package tech.idct.weighttracker.ui.chart

import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.Win
import java.time.LocalDate
import kotlin.math.max

/** The plans the chart's tests draw, all from the same first day. */
internal val firstDay: LocalDate = LocalDate.of(2026, 7, 2)

internal fun readingsOf(vararg days: Pair<Int, Float>) = days.sortedBy { it.first }.map { (day, kg) ->
    WeightEntry(firstDay.plusDays(day.toLong()), kg, EntrySource.MANUAL)
}

/**
 * The §5 worked example unless a test says otherwise: 82.4 kg to 75.0 kg in 152 days, today
 * day 57, weighed every morning and on the line.
 */
internal fun frameOf(
    today: Int = 57,
    /** Null for a plan without a date. */
    span: Int? = 152,
    startKg: Float = 82.4f,
    targetKg: Float = 75.0f,
    /** The day the trend lands on; null for none. */
    finish: Int? = null,
    /** Every reading; the default is one each morning, on the line. */
    readings: List<Pair<Int, Float>>? = null,
    windowDp: Float = 411f,
): ChartFrame {
    val plan = Plan(
        startDate = firstDay,
        startKg = startKg,
        targetKg = targetKg,
        mode = if (span == null) PlanMode.NO_DEADLINE else PlanMode.BY_DATE,
        targetDate = span?.let { firstDay.plusDays(it.toLong()) },
        ratePerWeek = null,
    )
    val entries = readingsOf(*(readings ?: (0..today).map { it to PlanMath.planKgAt(plan, it) }).toTypedArray())
    val date = firstDay.plusDays(today.toLong())
    val stats = PlanMath.stats(plan, entries, date)
        .copy(projectedFinish = finish?.let { firstDay.plusDays(it.toLong()) })
    return ChartFrame(stats, entries, date, readableDays(windowDp))
}

/** Weights and no goal. */
internal fun frameWithoutPlan(vararg readings: Pair<Int, Float>, today: Int = readings.maxOf { it.first }) =
    ChartFrame(null, readingsOf(*readings), firstDay.plusDays(today.toLong()), readableDays(411f))

/** [ChartFrame] on a plot of so many dp, with the headroom that the home chart gives it. */
internal fun plotOf(frame: ChartFrame, win: Win, width: Float = 314f, height: Float = 164f): Plot {
    val weights = frame.weights(win)
    val hi = weights.hi + max(0.7f, (weights.hi - weights.lo) * 0.14f)
    return Plot(left = 37f, top = 15f, width = width, height = height, win = win, lo = weights.lo, hi = hi)
}
