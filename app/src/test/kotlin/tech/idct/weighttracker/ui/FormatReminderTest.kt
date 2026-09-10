package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/**
 * Section 9 body, state by state. The plan is §5's worked example: 82.4 kg on
 * 2026-07-01 → 75.0 by 2026-11-30; on day 57 the plan line is at 79.6 kg.
 */
class FormatReminderTest {

    private val start = LocalDate.of(2026, 7, 1)
    private val today = LocalDate.of(2026, 8, 27)
    private val kg = WeightUnit.KG

    private val plan = Plan(
        startDate = start,
        startKg = 82.4f,
        targetKg = 75.0f,
        mode = PlanMode.BY_DATE,
        targetDate = LocalDate.of(2026, 11, 30),
        ratePerWeek = null,
    )

    private fun entry(date: LocalDate, weight: Float) = WeightEntry(date, weight, EntrySource.MANUAL)

    private fun body(entries: List<WeightEntry>, plan: Plan? = this.plan) =
        Format.reminderBody(entries, plan, kg, today)

    @Test
    fun `no entries at all`() {
        assertEquals("Log today's weight to start the chart.", body(emptyList()))
        assertEquals("Log today's weight to start the chart.", body(emptyList(), plan = null))
    }

    @Test
    fun `the worked example, logged yesterday`() {
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.2f))
        assertEquals("You're 0.4 kg ahead of plan. Yesterday you were 79.2 kg.", body(entries))
    }

    @Test
    fun `behind`() {
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 80.3f))
        assertEquals("You're 0.7 kg behind plan. Yesterday you were 80.3 kg.", body(entries))
    }

    /**
     * Within the 0.05 kg that decides "behind", on either side of the line, the
     * margin is not a verdict. The line is at 79.6 kg on day 57; a hair under it
     * used to read "You're 0.0 kg behind plan." — the wrong word over a number
     * that says nothing, on most mornings of a plan going exactly to plan.
     */
    @Test
    fun `on the line is on plan, not zero behind`() {
        assertEquals(
            "You're on plan. Yesterday you were 79.6 kg.",
            body(listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.6f))),
        )
        assertEquals(
            "You're on plan. Yesterday you were 79.7 kg.",
            body(listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.66f))),
        )
        // And past the threshold the words come back, with the number.
        assertEquals(
            "You're 0.1 kg behind plan. Yesterday you were 79.7 kg.",
            body(listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.7f))),
        )
    }

    @Test
    fun `a week-old entry is not yesterday`() {
        val entries = listOf(entry(start, 82.4f), entry(LocalDate.of(2026, 8, 20), 81.0f))
        assertEquals("You're 1.4 kg behind plan. Last logged 81.0 kg on 2026-08-20.", body(entries))
    }

    @Test
    fun `already logged today`() {
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.4f), entry(today, 79.2f))
        assertEquals("Already logged today: 79.2 kg. You're 0.4 kg ahead of plan.", body(entries))
    }

    /**
     * The reported bug: the reminder said the weight had already been provided on a
     * morning when it had not been. What it had was a Health Connect record for
     * today — sync fills the gaps (§4), and the reminder syncs before it posts — so
     * the app was reporting somebody else's figure as the user's own answer. The
     * record is still worth stating; it is stated as what it is.
     */
    @Test
    fun `a synced weight for today is attributed, not claimed as the users own`() {
        val entries = listOf(
            entry(start, 82.4f),
            WeightEntry(today, 79.2f, EntrySource.HEALTH_CONNECT),
        )
        assertEquals(
            "Health Connect has 79.2 kg for today. You're 0.4 kg ahead of plan.",
            body(entries),
        )
    }

    /** And the inline Log field stays, so the real number can go in over it. */
    @Test
    fun `only an entry made by hand counts as having logged today`() {
        assertFalse(Format.loggedByHandToday(emptyList(), today))
        assertFalse(
            Format.loggedByHandToday(
                listOf(WeightEntry(today, 79.2f, EntrySource.HEALTH_CONNECT)), today,
            )
        )
        assertFalse(
            "yesterday is not today",
            Format.loggedByHandToday(listOf(entry(today.minusDays(1), 79.2f)), today),
        )
        assertTrue(Format.loggedByHandToday(listOf(entry(today, 79.2f)), today))
    }

    /** Logging over a synced figure turns it into the user's own, and says so. */
    @Test
    fun `logging by hand over a synced day takes the sentence back`() {
        val entries = listOf(entry(start, 82.4f), entry(today, 79.2f))
        assertEquals("Already logged today: 79.2 kg. You're 0.4 kg ahead of plan.", body(entries))
        assertTrue(Format.loggedByHandToday(entries, today))
    }

    @Test
    fun `day zero of a plan is not zero ahead`() {
        val fresh = plan.copy(startDate = today, targetDate = today.plusDays(152))
        assertEquals("Your plan starts from today. Yesterday you were 82.4 kg.", body(listOf(entry(today.minusDays(1), 82.4f)), fresh))
    }

    @Test
    fun `no deadline`() {
        val open = plan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.2f))
        assertEquals("4.2 kg to your goal. Yesterday you were 79.2 kg.", body(entries, open))
    }

    @Test
    fun `target date passed`() {
        val lapsed = plan.copy(targetDate = LocalDate.of(2026, 8, 1))
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.2f))
        assertEquals(
            "The target date has passed — 4.2 kg to your goal. Yesterday you were 79.2 kg.",
            body(entries, lapsed),
        )
    }

    @Test
    fun `goal reached`() {
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 74.9f))
        assertEquals("You're holding 75.0 kg. Yesterday you were 74.9 kg.", body(entries))
    }

    /**
     * PLAN/04: §9's card follows the plan's state, and a reached plan's state is a
     * level being held. Drift back over it and the card says so, in the same words
     * and at the same threshold the rest of the app uses.
     */
    @Test
    fun `over the goal after reaching it`() {
        val entries = listOf(
            entry(start, 82.4f),
            entry(today.minusDays(2), 74.9f),
            entry(today.minusDays(1), 75.6f),
        )
        assertEquals(
            "You're 0.6 kg over your goal of 75.0 kg. Yesterday you were 75.6 kg.",
            body(entries),
        )
    }

    @Test
    fun `no plan, only the last weigh-in`() {
        assertEquals("Yesterday you were 79.2 kg.", body(listOf(entry(today.minusDays(1), 79.2f)), plan = null))
    }

    @Test
    fun `pounds`() {
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.2f))
        assertEquals(
            "You're 0.9 lb ahead of plan. Yesterday you were 174.6 lb.",
            Format.reminderBody(entries, plan, WeightUnit.LB, today),
        )
    }

    @Test
    fun `last weigh-in helper`() {
        assertNull(Format.lastWeighIn(emptyList(), today, kg))
        assertNull(Format.lastWeighIn(listOf(entry(today, 79.2f)), today, kg))
        assertEquals("Yesterday you were 79.2 kg", Format.lastWeighIn(listOf(entry(today.minusDays(1), 79.2f)), today, kg))
        assertEquals(
            "Last logged 79.2 kg on 2026-08-01",
            Format.lastWeighIn(listOf(entry(LocalDate.of(2026, 8, 1), 79.2f)), today, kg),
        )
    }

    @Test
    fun `rejected reply`() {
        assertEquals("Not saved — enter a weight between 20 and 400 kg.", Format.rejectedWeight(kg))
    }
}
