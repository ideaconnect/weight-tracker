package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/**
 * Every sentence and sign about a plan to gain: 60.0 kg on 2026-07-01, 68.0 by
 * 2026-11-30, with the plan line at 63.0 kg on day 57.
 *
 * The good side of the line is over it here. The sign and the words "over" and "under"
 * are about the weight, and only the colour is about the plan.
 */
class FormatGainPlanTest {

    private val start = LocalDate.of(2026, 7, 1)
    private val day57 = LocalDate.of(2026, 8, 27)
    private val kg = WeightUnit.KG

    private val plan = Plan(
        startDate = start,
        startKg = 60f,
        targetKg = 68f,
        mode = PlanMode.BY_DATE,
        targetDate = LocalDate.of(2026, 11, 30),
        ratePerWeek = null,
    )

    private fun entry(date: LocalDate, weight: Float) = WeightEntry(date, weight, EntrySource.MANUAL)

    private fun at(weight: Float) = PlanMath.stats(plan, listOf(entry(start, 60f), entry(day57, weight)), day57)

    /** The goal met on day 57, and [weight] the morning after. */
    private fun afterTheGoal(weight: Float) = listOf(
        entry(start, 60f), entry(day57, 68f), entry(day57.plusDays(1), weight),
    )

    private fun reached(weight: Float) = PlanMath.stats(plan, afterTheGoal(weight), day57.plusDays(1))

    @Test
    fun `over the line is ahead, and has a plus`() {
        val s = at(64f)
        assertFalse(s.behind)
        assertEquals("+1.0 vs plan", Format.aheadChip(s, kg))
        assertEquals("+2.2 vs plan", Format.aheadChip(s, WeightUnit.LB))
        assertEquals("1.0 kg ahead", Format.aheadLine(s, kg))
        assertEquals("1.0 kg ahead of plan", Format.planVerdict(s, kg))
    }

    @Test
    fun `under the line is behind, and has a minus`() {
        val s = at(62.6f)
        assertTrue(s.behind)
        assertEquals("−0.4 vs plan", Format.aheadChip(s, kg))
        assertEquals("0.4 kg behind", Format.aheadLine(s, kg))
        assertEquals("0.4 kg behind plan", Format.planVerdict(s, kg))
    }

    @Test
    fun `slipping back from the goal is under it, and amber`() {
        val s = reached(67.6f)
        assertTrue(s.behind)
        assertEquals("−0.4 vs goal", Format.aheadChip(s, kg))
        assertEquals("0.4 kg under", Format.aheadLine(s, kg))
        assertEquals("0.4 kg under", Format.remaining(s, kg))
        assertEquals("goal reached, 0.4 kg under it", Format.planVerdict(s, kg))
        assertEquals(
            "You reached 68.0 kg on 2026-08-27. You're 0.4 kg under it today. " +
                "A new goal starts from where you are now.",
            Format.heldNote(s, kg),
        )
        assertEquals(
            "You reached your goal of 68.0 kg on 2026-08-27. You're 0.4 kg under it today. " +
                "Set a new goal whenever you're ready.",
            Format.planNote(s, kg),
        )
    }

    @Test
    fun `further gain is over the goal, and green`() {
        val s = reached(69f)
        assertFalse(s.behind)
        assertEquals("+1.0 vs goal", Format.aheadChip(s, kg))
        assertEquals("1.0 kg over", Format.aheadLine(s, kg))
        assertEquals("goal reached, 1.0 kg over it", Format.planVerdict(s, kg))
        assertTrue(Format.heldNote(s, kg), "You're 1.0 kg over it today." in Format.heldNote(s, kg))
        assertTrue(Format.planNote(s, kg), "You're 1.0 kg over it today." in Format.planNote(s, kg))
    }

    @Test
    fun `on the goal is on the goal`() {
        val s = reached(68f)
        assertEquals("0.0 vs goal", Format.aheadChip(s, kg))
        assertEquals("On target", Format.aheadLine(s, kg))
        assertEquals("Holding" to "68.0", Format.targetCard(s, kg))
        assertEquals("Holding 68.0 kg", Format.rateNeeded(s, kg))
        assertEquals("goal reached, holding 68.0 kg", Format.planVerdict(s, kg))
        assertTrue(Format.heldNote(s, kg), "You're right on it today." in Format.heldNote(s, kg))
    }

    /** A day on the chart, under a finger: the sign is the weight's and the colour the plan's. */
    @Test
    fun `a day over the line is ahead, and one under it behind`() {
        val s = at(64f)
        assertEquals(Against("+1.0 vs plan", "1.0 kg ahead of plan", Tone.GOOD), Format.against(s, entry(day57, 64f), kg))
        assertEquals(Against("−0.4 vs plan", "0.4 kg behind plan", Tone.BAD), Format.against(s, entry(day57, 62.6f), kg))
        val slipped = reached(67.6f)
        assertEquals(
            Against("−0.4 vs goal", "0.4 kg under the goal", Tone.BAD),
            Format.against(slipped, entry(day57.plusDays(1), 67.6f), kg),
        )
        assertEquals("Actual · under goal", Format.actualLine(slipped))
        assertEquals("Actual · behind", Format.actualLine(at(62.6f)))
    }

    @Test
    fun `a chart of a plan to gain ends on the same verdict`() {
        fun spoken(weight: Float) = Format.chartDescription(at(weight), kg, start, plan.targetDate!!, day57)
        assertTrue(spoken(64f), spoken(64f).endsWith(", 1.0 kg ahead of plan"))
        assertTrue(spoken(62.6f), spoken(62.6f).endsWith(", 0.4 kg behind plan"))
    }

    @Test
    fun `a goal lost by more than the band is not held`() {
        val s = reached(64f)
        assertFalse(s.held)
        assertEquals("Goal" to "68.0", Format.targetCard(s, kg))
        assertEquals("Reached on 2026-08-27", Format.rateNeeded(s, kg))
        assertEquals("4.0 kg under", Format.aheadLine(s, kg))
    }

    @Test
    fun `the reminder names the side of the goal the weight is on`() {
        fun body(weight: Float) = Format.reminderBody(afterTheGoal(weight), plan, kg, day57.plusDays(2))
        assertEquals("You're 0.4 kg under your goal of 68.0 kg. Yesterday you were 67.6 kg.", body(67.6f))
        assertEquals("You're 1.0 kg over your goal of 68.0 kg. Yesterday you were 69.0 kg.", body(69f))
        assertEquals("You're holding 68.0 kg. Yesterday you were 68.0 kg.", body(68f))
    }

    @Test
    fun `a week of gaining has a plus, and is a good one`() {
        fun week(from: Float, to: Float) = PlanMath.stats(
            plan, listOf(entry(start, 60f), entry(day57.minusDays(7), from), entry(day57, to)), day57,
        )
        val gained = week(62.6f, 63f)
        assertEquals("+0.4 vs last week", Format.weekLine(gained, kg))
        assertEquals("0.4 kg up on last week", Format.spokenWeekChange(gained, kg))
        assertEquals(Tone.GOOD, Format.weekTone(gained, kg))

        val lost = week(63.4f, 63f)
        assertEquals("−0.4 vs last week", Format.weekLine(lost, kg))
        assertEquals("0.4 kg down on last week", Format.spokenWeekChange(lost, kg))
        assertEquals(Tone.BAD, Format.weekTone(lost, kg))
    }

    @Test
    fun `energy is a surplus`() {
        val s = at(64f)
        assertEquals("≈350 kcal / day surplus needed", Format.kcalNeeded(s))
        assertEquals("+350 kcal / day", Format.kcalCompact(s))
        assertEquals("about 350 kcal a day surplus needed", Format.spokenKcal(s))
    }

    @Test
    fun `the note compares the pace of the gain`() {
        // 4.0 kg in 57 days, 4.0 kg to go in 95.
        val note = Format.planNote(at(64f), kg)
        assertTrue(note, note.startsWith("Your own pace is 0.49 kg a week, faster than the 0.29 kg a week still needed."))
    }

    @Test
    fun `a stopped plan is behind by what is missing`() {
        val slow = (0L..57L).map { entry(start.plusDays(it), 60f + it * 0.038f) }
        val s = PlanMath.stats(plan, slow, day57)
        assertTrue(s.stopped)
        assertEquals("plan stopped, 0.8 kg behind it", Format.planVerdict(s, kg))
        assertEquals("68.0 kg by 2027-01-26", Format.suggestedGoal(s.suggestion!!, kg))
        assertEquals(
            "0.27 kg a week from 62.2 kg, the pace you have kept so far.",
            Format.suggestedPace(s.suggestion!!, kg),
        )
    }
}
