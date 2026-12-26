package tech.idct.weighttracker.e2e

import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate
import kotlin.math.sin

/** A history to draw, with the plan it is measured against or without one. */
internal class ChartCase(
    val name: String,
    val entries: List<WeightEntry>,
    val stats: PlanStats?,
    val unit: WeightUnit = WeightUnit.KG,
    /** The range tapped in the app; null leaves the chart as it opens. */
    val chip: ChartRange? = null,
) {
    companion object {
        val today: LocalDate = LocalDate.of(2026, 8, 27)

        /**
         * A plan of [span] days from [from] to [to] kg, seen on [day] with the readings
         * [offKg] behind its line by now (negative is ahead). A [span] of zero has no date, and
         * the weight goes [perDay] kilograms towards the goal every day.
         */
        fun plan(
            name: String,
            from: Float,
            to: Float,
            span: Int,
            day: Int,
            offKg: Float = -0.2f,
            every: Int = 1,
            unit: WeightUnit = WeightUnit.KG,
            /** Days of history from before the plan, coming down from this much heavier. */
            before: Int = 0,
            beforeKg: Float = 0f,
            chip: ChartRange? = null,
            perDay: Float = 0.05f,
            /** The last days, on which nobody stood on the scale. */
            silent: Int = 0,
        ): ChartCase {
            val start = today.minusDays(day.toLong())
            val dated = span > 0
            val plan = Plan(
                startDate = start,
                startKg = from,
                targetKg = to,
                mode = if (dated) PlanMode.BY_DATE else PlanMode.NO_DEADLINE,
                targetDate = if (dated) start.plusDays(span.toLong()) else null,
                ratePerWeek = null,
            )
            val direction = if (to > from) -1f else 1f
            fun line(d: Int) = if (dated) PlanMath.planKgAt(plan, d) else from - direction * perDay * d
            val own = (0..day - silent).filter { it % every == 0 || it == day }.map { d ->
                val drift = if (day == 0) 0f else offKg * d / day
                entry(start.plusDays(d.toLong()), line(d) + direction * drift + noise(d))
            }
            val earlier = (before downTo 1).filter { it % 3 == 0 }.map { d ->
                entry(start.minusDays(d.toLong()), from + beforeKg * d / before)
            }
            val entries = earlier + own
            return ChartCase(name, entries, PlanMath.stats(plan, entries, today), unit, chip)
        }

        /** Weights and no goal, over [days] up to today. */
        fun weights(
            name: String,
            days: Int,
            from: Float = 82f,
            perDay: Float = 0.03f,
            every: Int = 1,
            chip: ChartRange? = null,
        ) = ChartCase(
            name,
            (0..days step every).map { entry(today.minusDays((days - it).toLong()), from - perDay * it + noise(it)) },
            stats = null,
            chip = chip,
        )

        /** What a body does from one morning to the next, and nothing on the first. */
        private fun noise(day: Int) = if (day == 0) 0f else 0.32f * sin(day * 1.7f) + 0.18f * sin(day * 0.55f)

        private fun entry(date: LocalDate, kg: Float) =
            WeightEntry(date, Units.asShown(kg, WeightUnit.KG), EntrySource.MANUAL)
    }
}
