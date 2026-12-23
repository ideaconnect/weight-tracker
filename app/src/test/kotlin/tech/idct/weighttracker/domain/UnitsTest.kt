package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** What is typed is what is kept, in either unit. */
class UnitsTest {

    /** Every weight the app accepts, in tenths of [unit]. */
    private fun every(unit: WeightUnit): List<String> {
        val tenths = if (unit == WeightUnit.KG) 201..3999 else 442..8817
        return tenths.map { String.format(Locale.US, "%.1f", it / 10f) }
    }

    @Test
    fun `every weight typed comes back as typed`() {
        for (unit in WeightUnit.entries) for (typed in every(unit)) {
            val stored = Units.asShown(Units.fromDisplay(typed.toFloat(), unit), unit)
            assertEquals(typed, Units.format(stored, unit))
            assertEquals("storing it twice changes nothing", stored, Units.asShown(stored, unit), 0f)
        }
    }

    @Test
    fun `a step moves the figure on screen by exactly that step`() {
        for (unit in WeightUnit.entries) for (by in listOf(-1f, -0.5f, -0.1f, 0.1f, 0.5f, 1f)) {
            for (shown in every(unit).drop(10).dropLast(10)) {
                val moved = Units.stepped(Units.fromDisplay(shown.toFloat(), unit), by, unit)
                assertEquals(
                    "$shown ${unit.label} moved by $by",
                    String.format(Locale.US, "%.1f", shown.toFloat() + by), Units.format(moved, unit),
                )
            }
        }
    }

    @Test
    fun `steps stop at the weights the app accepts`() {
        assertEquals(400f, Units.stepped(400f, 1f, WeightUnit.LB), 0f)
        assertEquals(20f, Units.stepped(20f, -1f, WeightUnit.KG), 0f)
    }

    @Test
    fun `a goal set in one unit is reached at the same figure in the other`() {
        val start = LocalDate.of(2026, 8, 27)
        val missed = mutableListOf<String>()
        for (tenth in 500..1200) {
            val goal = tenth / 10f
            val plan = PlanMath.newPlan(start, goal + 5f, goal, PlanMode.BY_DATE, start.plusDays(100), null)
            fun reachedAt(shownLb: Float) = PlanMath.stats(
                plan,
                listOf(
                    WeightEntry(
                        start.plusDays(50),
                        Units.asShown(Units.fromDisplay(shownLb, WeightUnit.LB), WeightUnit.LB),
                        EntrySource.MANUAL,
                    )
                ),
                start.plusDays(50),
            )!!.reached
            val shown = Units.format(goal, WeightUnit.LB).toFloat()
            if (!reachedAt(shown)) missed += "$goal kg at $shown lb"
            if (reachedAt(shown + 0.1f)) missed += "$goal kg already at ${shown + 0.1f} lb"
        }
        assertTrue(missed.toString(), missed.isEmpty())
    }
}
