package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanState
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/** What the editor opens on, and what starting it from a weight comes to. */
class PlanDraftTest {

    private val kg = WeightUnit.KG
    private val today = LocalDate.of(2026, 10, 1)

    private fun weighed(vararg weights: Pair<Int, Float>) =
        weights.map { (daysAgo, kg) -> WeightEntry(today.minusDays(daysAgo.toLong()), kg, EntrySource.MANUAL) }

    private fun by(date: LocalDate, targetKg: Float = 75f, fromKg: Float? = null) =
        PlanDraft(targetKg, PlanMode.BY_DATE, date, null, fromKg)

    private fun PlanStart.text() = notes(kg).joinToString(" ") { it.text }

    // ---- a plan somebody has set up -------------------------------------------

    @Test
    fun `a plan starts today from the weight confirmed`() {
        val start = by(today.plusDays(100), fromKg = 80f).startFrom(80.6f, old = null, emptyList(), today)
        assertEquals(PlanMath.newPlan(today, 80.6f, 75f, PlanMode.BY_DATE, today.plusDays(100), null), start.plan())
        assertEquals("nothing to add to a steady plan", emptyList<PlanNote>(), start.notes(kg))
        assertEquals("Start from 80.6 kg", start.action(80.6f, kg))
    }

    private fun PlanStart.plan(): Plan = (this as PlanStart.New).plan

    @Test
    fun `a weight on the other side of the goal names the plan it makes`() {
        val draft = by(today.plusDays(100), fromKg = 75.6f)
        val turned = draft.startFrom(74f, null, emptyList(), today)
        assertEquals("Your goal is 75.0 kg, so from 74.0 kg this is a plan to gain 1.0 kg.", turned.text())
        assertEquals("Start a plan to gain 1.0 kg", turned.action(74f, kg))
        val back = draft.startFrom(75.6f, null, emptyList(), today)
        assertEquals("stepped back over the goal it is the plan that was drawn up", "", back.text())
        assertEquals("Start from 75.6 kg", back.action(75.6f, kg))
    }

    @Test
    fun `a hard plan is said to be one before it starts`() {
        val start = by(today.plusDays(28), fromKg = 77f).startFrom(79f, null, emptyList(), today)
        assertEquals("one kilo a week", 1f, PlanMath.asked(start.plan()).planRatePerDay * 7, 0.001f)
        assertTrue(start.text(), "more than most guidance suggests" in start.text())
        assertTrue(start.notes(kg).single().warns)
    }

    @Test
    fun `an impossible weight is refused with the date that would work`() {
        val start = by(today.plusDays(20), fromKg = 77f).startFrom(82f, null, emptyList(), today)
        assertTrue("$start", start is PlanStart.Refused)
        assertTrue(start.text(), "The soonest date that would work is 2026-10-31." in start.text())
        assertTrue(start.notes(kg).single().warns)
        assertFalse(Format.aloud(start.text()).any { it in "≈−·" })
    }

    @Test
    fun `a plan cannot start where it ends`() {
        val start = by(today.plusDays(20), fromKg = 77f).startFrom(75f, null, emptyList(), today)
        assertEquals("Target is the same as your starting weight.", start.text())
        assertTrue(start is PlanStart.Refused)
    }

    /** Somebody new sets the goal first, and may weigh 141.7 kg: no date can be named before that. */
    @Test
    fun `without a weight the date is set by the first one, and the plan is named`() {
        val draft = PlanDraft(90.7f, PlanMode.BY_DATE, targetDate = null, ratePerWeek = null, fromKg = null)
        val far = draft.startFrom(141.7f, null, emptyList(), today)
        assertEquals("A plan to lose 51.0 kg by 2028-09-30.", far.text())
        assertEquals("near", "A plan to gain 0.7 kg by 2026-10-15.", draft.startFrom(90f, null, emptyList(), today).text())
        val again = draft.copy(targetKg = 75f, fromKg = 75f).startFrom(77.5f, null, emptyList(), today)
        assertEquals("the goal it was left at", "A plan to lose 2.5 kg by 2026-11-05.", again.text())
        val open = PlanDraft(90.7f, PlanMode.NO_DEADLINE, null, null, null).startFrom(141.7f, null, emptyList(), today)
        assertEquals("A plan to lose 51.0 kg.", open.text())
    }

    // ---- the plan suggested for a stopped one -----------------------------------

    /** 82.4 to 75.0 in 152 days, given up in its ninth week and last weighed a month later. */
    private val old = PlanMath.newPlan(
        today.minusDays(92), 82.4f, 75f, PlanMode.BY_DATE, today.plusDays(60), null,
    )
    private val history = weighed(92 to 82.4f, 60 to 81.5f, 30 to 80.9f)
    private val suggested by lazy {
        PlanMath.stats(old, history, today).also { assertEquals(PlanState.STOPPED, it.state) }.suggestion!!
    }

    @Test
    fun `the suggestion is worked out again from the weight confirmed`() {
        for (weight in listOf(80.9f, 82f, 84.5f, 79f)) {
            val start = suggested.toDraft().startFrom(weight, old, history, today) as PlanStart.New
            val expected = PlanMath.statsWith(weight, old, history, today).suggestion!!
            assertEquals("from $weight kg", expected, start.suggested)
            assertEquals(expected.plan, start.plan)
            assertEquals(weight, start.plan.startKg, 0f)
            assertTrue(start.text(), Format.suggestedGoal(expected, kg) in start.text())
            val pace = PlanMath.asked(start.plan).planRatePerDay
            assertTrue("never faster than the plan just lost", pace <= PlanMath.asked(old).planRatePerDay + 0.001f)
        }
    }

    /** With the old date a heavier weight would be 0.62 kg a week, where the card promises 0.25. */
    @Test
    fun `a heavier weight moves the date and not the pace`() {
        val promised = PlanMath.asked(suggested.plan).planRatePerDay
        val heavier = suggested.toDraft().startFrom(82f, old, history, today).plan()
        assertEquals(promised, PlanMath.asked(heavier).planRatePerDay, 0.002f)
        assertTrue(heavier.targetDate!! > suggested.plan.targetDate!!)
    }

    @Test
    fun `a weight back at the old line leaves the old plan running`() {
        val start = suggested.toDraft().startFrom(77.5f, old, history, today)
        assertTrue("$start", start is PlanStart.OldGoesOn)
        assertEquals("At 77.5 kg you are back within 0.6 kg of your plan's line, so that plan goes on.", start.text())
        assertEquals("Save 77.5 kg", start.action(77.5f, kg))
        val ahead = suggested.toDraft().startFrom(77f, old, history, today)
        assertEquals("At 77.0 kg you are 0.9 kg ahead of plan, so that plan goes on.", ahead.text())
        val changed = suggested.toDraft().copy(suggested = false).startFrom(77.5f, old, history, today)
        assertTrue("figures chosen in the editor are started", changed is PlanStart.New)
    }

    @Test
    fun `a weight at the goal has reached it`() {
        val start = suggested.toDraft().startFrom(74.8f, old, history, today)
        assertEquals("At 74.8 kg you have reached your goal of 75.0 kg.", start.text())
    }

    // ---- what the editor opens on -------------------------------------------------

    private fun state(plan: Plan?, entries: List<WeightEntry>, unit: WeightUnit = kg) =
        AppUiState(loading = false, entries = entries, plan = plan, settings = AppSettings(unit = unit), today = today)

    @Test
    fun `a first goal opens on a half, and leaves the date to the editor`() {
        assertEquals(PlanDraft(77.5f, PlanMode.BY_DATE, null, null, 82.4f), state(null, weighed(0 to 82.4f)).openingDraft(false))
        assertEquals("nothing is known", PlanDraft(75f, PlanMode.BY_DATE, null, null, null), state(null, emptyList()).openingDraft(false))
    }

    @Test
    fun `a plan that is running or being edited opens as it is`() {
        val running = state(old, weighed(0 to 78f))
        val asStored = PlanDraft(75f, PlanMode.BY_DATE, old.targetDate, null, 78f)
        assertEquals(asStored, running.openingDraft(restart = false))
        assertEquals(asStored, running.openingDraft(restart = true))
    }

    @Test
    fun `a stopped plan opens on the one suggested for it`() {
        assertEquals(suggested.toDraft().copy(suggested = false), state(old, history).openingDraft(restart = true))
    }

    /** With the goal just reached, 74.8 would make a plan to gain 0.2 kg. */
    @Test
    fun `a reached plan opens on the next goal the same way`() {
        val next = state(old, history + weighed(0 to 74.8f)).openingDraft(restart = true)
        assertEquals(73f, next.targetKg, 0f)
        assertNull("the old date has no say in it", next.targetDate)
        assertEquals(PlanMode.BY_DATE, next.mode)
    }

    // ---- an edit --------------------------------------------------------------------

    @Test
    fun `a saved plan is graded from its own first day`() {
        assertNull(refusal(old))
        val soon = old.edited(60f, PlanMode.BY_DATE, today, null)
        assertTrue(refusal(soon)!!.text, refusal(soon)!!.text.startsWith(Format.OUT_OF_REACH))
        assertEquals("Target is the same as your starting weight.", refusal(old.copy(targetKg = 82.4f))!!.text)
        assertNull("no date, nothing asked for", effort(old.edited(60f, PlanMode.NO_DEADLINE, null, null)))
    }
}
