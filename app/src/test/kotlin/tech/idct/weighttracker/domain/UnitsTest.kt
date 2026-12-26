package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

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

    /** A goal steps from half to half, or 77.4 never comes to 75.0. */
    @Test
    fun `a goal steps to the next half, up and down`() {
        for (unit in WeightUnit.entries) for (shown in every(unit).drop(10).dropLast(10)) {
            val tenths = (shown.toFloat() * 10).roundToInt()
            val kg = Units.fromDisplay(shown.toFloat(), unit)
            val halfBelow = (tenths - 1) / 5 * 5
            val halfAbove = (tenths / 5 + 1) * 5
            fun shown(tenths: Int) = String.format(Locale.US, "%.1f", tenths / 10f)
            assertEquals("$shown ${unit.label} down", shown(halfBelow), Units.format(Units.toNextHalf(kg, -1, unit), unit))
            assertEquals("$shown ${unit.label} up", shown(halfAbove), Units.format(Units.toNextHalf(kg, 1, unit), unit))
        }
    }

    @Test
    fun `77_4 comes to 75_0 in five taps`() {
        for (unit in WeightUnit.entries) {
            val goals = generateSequence(Units.fromDisplay(77.4f, unit)) { Units.toNextHalf(it, -1, unit) }
            assertEquals(
                listOf("77.4", "77.0", "76.5", "76.0", "75.5", "75.0"),
                goals.take(6).map { Units.format(it, unit) }.toList(),
            )
        }
    }

    @Test
    fun `steps stop at the weights the app accepts`() {
        assertEquals(400f, Units.stepped(400f, 1f, WeightUnit.LB), 0f)
        assertEquals(20f, Units.stepped(20f, -1f, WeightUnit.KG), 0f)
        assertEquals(400f, Units.toNextHalf(400f, 1, WeightUnit.KG), 0f)
        assertEquals(20f, Units.toNextHalf(20.2f, -1, WeightUnit.KG), 0f)
    }

    @Test
    fun `a goal set in one unit is reached at the same figure in the other`() {
        val wrong = WeightUnit.entries.flatMap { set ->
            val weighed = WeightUnit.entries.single { it != set }
            val tenths = if (set == WeightUnit.KG) 500..1200 else 1100..2650
            tenths.flatMap { goalMetWrongly(Units.fromDisplay(it / 10f, set), weighed) }
        }
        assertTrue(wrong.toString(), wrong.isEmpty())
    }

    /** What is wrong with a goal of [goalKg] for somebody weighing in [unit]: nothing, or what. */
    private fun goalMetWrongly(goalKg: Float, unit: WeightUnit): List<String> {
        val start = LocalDate.of(2026, 8, 27)
        val plan = PlanMath.newPlan(start, goalKg + 5f, goalKg, PlanMode.BY_DATE, start.plusDays(100), null)
        fun reachedAt(shown: Float): Boolean {
            val kg = Units.asShown(Units.fromDisplay(shown, unit), unit)
            val entries = listOf(WeightEntry(start.plusDays(50), kg, EntrySource.MANUAL))
            return PlanMath.stats(plan, entries, start.plusDays(50)).reached
        }
        val shown = Units.format(goalKg, unit).toFloat()
        return listOfNotNull(
            "$goalKg kg not met at $shown ${unit.label}".takeIf { !reachedAt(shown) },
            "$goalKg kg already met at ${shown + 0.1f} ${unit.label}".takeIf { reachedAt(shown + 0.1f) },
        )
    }

    /** The first morning of a plan to gain has gained nothing, and said "-0.0 kg". */
    @Test
    fun `nothing has no sign, and less than nothing has a proper one`() {
        assertEquals("0.0", Units.format(-0f, WeightUnit.KG))
        assertEquals("0.0", Units.format(-0.04f, WeightUnit.KG))
        assertEquals("0.0", Units.format(-0.02f, WeightUnit.LB))
        assertEquals("\u22121.2 kg", Units.formatWithUnit(-1.2f, WeightUnit.KG))
    }
}
