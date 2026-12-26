package tech.idct.weighttracker.widget

import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate
import kotlin.math.sin

/**
 * Section 5's worked example on its day 57, for the pictures of a widget that are not of the
 * reader's own plan: the launcher's list, and the gallery while there is no plan to show.
 */
object SamplePlan {

    private const val DAY = 57L
    private const val DAYS = 152L

    fun plan(today: LocalDate): Plan {
        val start = today.minusDays(DAY)
        return Plan(
            startDate = start,
            startKg = 82.4f,
            targetKg = 75.0f,
            mode = PlanMode.BY_DATE,
            targetDate = start.plusDays(DAYS),
            ratePerWeek = null,
        )
    }

    /** A reading most mornings, with a body's own noise in them, ending 0.4 kg ahead. */
    fun entries(today: LocalDate): List<WeightEntry> {
        val plan = plan(today)
        return (0..DAY.toInt()).filter { it % 7 != 3 }.map { day ->
            val noise = if (day == 0) 0f else 0.32f * sin(day * 1.7f) + 0.18f * sin(day * 0.55f)
            val kg = if (day == DAY.toInt()) PlanMath.planKgAt(plan, day) - 0.4f
            else plan.startKg - 0.056f * day + noise
            WeightEntry(plan.startDate.plusDays(day.toLong()), Units.asShown(kg, WeightUnit.KG), EntrySource.MANUAL)
        }
    }

    /** What a placed widget would be given: unlocked, or it would be a picture of the lock. */
    fun data(today: LocalDate, unit: WeightUnit = WeightUnit.KG, dark: Boolean = false): WidgetData {
        val plan = plan(today)
        val entries = entries(today)
        return WidgetData(
            unlocked = true,
            unit = unit,
            dark = dark,
            plan = plan,
            stats = PlanMath.stats(plan, entries, today),
            entries = entries,
            today = today,
        )
    }
}
