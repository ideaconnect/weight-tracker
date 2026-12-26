package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the editor offers by itself: the goal it opens on, and the dates to reach it by. */
class PlanOffersTest {

    private val today = LocalDate.of(2026, 12, 26)

    private fun fresh(startKg: Float, targetKg: Float, today: LocalDate = this.today) =
        PlanMath.dateOptions(today, startKg, startKg, targetKg, today)

    private fun Plan.dueOn(date: LocalDate) = PlanMath.asked(edited(targetKg, PlanMode.BY_DATE, date, null))

    @Test
    fun `every date offered can be kept without a hard plan, whatever the distance`() {
        val tenths = (1..1200 step 7) + (-600..-1 step 7)
        for (tenth in tenths) for (day in listOf(0L, 5L, 33L, 64L, 200L)) {
            val on = today.plusDays(day)
            val targetKg = 160f - tenth / 10f
            val dates = fresh(160f, targetKg, on)
            assertEquals("four of them to $targetKg", 4, dates.distinct().size)
            assertEquals("the soonest first", dates.sorted(), dates)
            for (date in dates) {
                val asked = PlanMath.draftStats(on, 160f, targetKg, PlanMode.BY_DATE, date, null)
                assertEquals("160.0 to $targetKg by $date", PlanPace.STEADY, asked.pace)
                assertRound(on, date)
            }
        }
    }

    /** Whole weeks while they can be counted, and the end of a month after that. */
    private fun assertRound(from: LocalDate, date: LocalDate) {
        val days = ChronoUnit.DAYS.between(from, date)
        val round = if (days <= 56) days % 7 == 0L else date.plusDays(1).dayOfMonth == 1
        assertTrue("$date, $days days from $from", round)
    }

    @Test
    fun `half a kilo is not offered months for`() {
        assertEquals((1L..4L).map(today::plusWeeks), fresh(75.5f, 75.0f))
    }

    /** From 312.4 lb to 200 lb: any date within a year would be refused or steep. */
    @Test
    fun `a far goal is offered years`() {
        assertEquals(
            listOf("2028-05-31", "2028-12-31", "2029-11-30", "2030-11-30"),
            fresh(141.7f, 90.7f).map(LocalDate::toString),
        )
    }

    /** The plan line begins at the first day, and what is left has to be lost from today. */
    @Test
    fun `an edit is offered dates that fit both what is left and the line`() {
        for (daysAgo in listOf(10L, 100L)) for (currentKg in listOf(83f, 80f, 76f)) {
            val started = today.minusDays(daysAgo)
            val plan = PlanMath.newPlan(started, 82f, 75f, PlanMode.BY_DATE, today.plusDays(30), null)
            for (date in PlanMath.dateOptions(started, 82f, currentKg, 75f, today)) {
                assertTrue("$date is over", date > today)
                assertEquals("the line by $date", PlanPace.STEADY, plan.dueOn(date).pace)
                val left = PlanMath.draftStats(today, currentKg, 75f, PlanMode.BY_DATE, date, null)
                assertEquals("from $currentKg by $date", PlanPace.STEADY, left.pace)
            }
        }
    }

    /** Nothing was ever weighed, or the goal is still where the weight is. */
    @Test
    fun `without a distance the dates are those of a first plan`() {
        assertEquals(fresh(80f, 75f), fresh(75f, 75f))
    }

    @Test
    fun `a first goal is on a half, whatever the weight ends in`() {
        for (tenth in 500..1500) {
            assertOnHalf(PlanMath.firstGoal(tenth / 10f, WeightUnit.KG), WeightUnit.KG)
            assertOnHalf(PlanMath.firstGoal(tenth / 10f, WeightUnit.LB), WeightUnit.LB)
        }
        assertEquals(77.5f, PlanMath.firstGoal(82.4f, WeightUnit.KG), 0f)
        assertEquals("nobody aims below what the app accepts", 20f, PlanMath.firstGoal(22f, WeightUnit.KG), 0f)
    }

    private fun assertOnHalf(kg: Float, unit: WeightUnit) {
        val shown = Units.format(kg, unit)
        assertTrue("$shown ${unit.label}", shown.endsWith(".0") || shown.endsWith(".5"))
    }

    private fun reached(startKg: Float, targetKg: Float, nowKg: Float): PlanStats {
        val plan = PlanMath.newPlan(today.minusDays(60), startKg, targetKg, PlanMode.BY_DATE, today.plusDays(9), null)
        val entries = listOf(
            WeightEntry(today.minusDays(1), targetKg, EntrySource.MANUAL),
            WeightEntry(today, nowKg, EntrySource.MANUAL),
        )
        return PlanMath.stats(plan, entries, today).also { assertTrue(it.reached) }
    }

    @Test
    fun `the goal after a reached one is a little further the same way`() {
        val kg = WeightUnit.KG
        assertEquals(73f, PlanMath.nextGoal(reached(82f, 75f, 75f), kg), 0f)
        assertEquals("from below the goal", 72.5f, PlanMath.nextGoal(reached(82f, 75f, 74.6f), kg), 0f)
        assertEquals("back over it", 73f, PlanMath.nextGoal(reached(82f, 75f, 75.8f), kg), 0f)
        assertEquals("a plan to gain", 64f, PlanMath.nextGoal(reached(57f, 62f, 62f), kg), 0f)
        assertEquals("already past it", 64.5f, PlanMath.nextGoal(reached(57f, 62f, 62.4f), kg), 0f)
        assertEquals("165.3 lb less 5", "160.5", Units.format(PlanMath.nextGoal(reached(82f, 75f, 75f), WeightUnit.LB), WeightUnit.LB))
    }

    /** With today's weight counted in, a plan is read as it will be once that is saved. */
    @Test
    fun `a weight for today replaces the one there was`() {
        val plan = PlanMath.newPlan(today.minusDays(10), 80f, 75f, PlanMode.BY_DATE, today.plusDays(90), null)
        val synced = listOf(
            WeightEntry(today.minusDays(1), 79.5f, EntrySource.MANUAL),
            WeightEntry(today, 88f, EntrySource.HEALTH_CONNECT),
        )
        val stats = PlanMath.statsWith(79.4f, plan, synced, today)
        assertEquals(79.4f, stats.currentKg, 0f)
        assertFalse(stats.behind)
    }
}
