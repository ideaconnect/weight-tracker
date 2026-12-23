package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/**
 * The plan's sentences on the home and Plan screens, state by state, on §5's
 * worked example: 82.4 kg on 2026-07-01 → 75.0 by 2026-11-30, with the plan line
 * at 79.6 kg on day 57.
 */
class FormatPlanCopyTest {

    private val start = LocalDate.of(2026, 7, 1)
    private val day57 = LocalDate.of(2026, 8, 27)
    private val afterTheDate = LocalDate.of(2026, 12, 1)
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

    /** The last week of a plan that was kept: [off] over the line every morning. */
    private fun lastWeek(off: Float, until: LocalDate = plan.targetDate!!) = (0L..7L).map {
        val day = until.minusDays(7 - it)
        entry(day, PlanMath.planKgAt(plan, PlanMath.dayIndex(start, day)) + off)
    }.toTypedArray()

    private fun stats(vararg entries: WeightEntry, today: LocalDate = day57) =
        PlanMath.stats(plan, entries.toList(), today)

    @Test
    fun `a plan turned round says what it is now`() {
        assertEquals(
            "From 77.5 kg this is a plan to lose 2.5 kg. Tap again to start it.", Format.turnedRound(77.5f, 75f, kg),
        )
        assertEquals(
            "From 74.7 kg this is a plan to gain 0.3 kg. Tap again to start it.", Format.turnedRound(74.7f, 75f, kg),
        )
    }

    @Test
    fun `on the line is on plan, in the card and the chip alike`() {
        val s = stats(entry(start, 82.4f), entry(day57.minusDays(1), 79.6f))
        assertTrue(s.onPlan)
        assertFalse(s.behind)
        assertEquals("On plan", Format.aheadLine(s, kg))
        assertEquals("0.0 vs plan", Format.aheadChip(s, kg))
    }

    @Test
    fun `a hair under the line is still on plan, not zero behind`() {
        val s = stats(entry(start, 82.4f), entry(day57.minusDays(1), 79.66f))
        assertTrue(s.onPlan)
        assertFalse(s.behind)
        assertEquals("On plan", Format.aheadLine(s, kg))
        assertEquals("0.0 vs plan", Format.aheadChip(s, kg))
    }

    @Test
    fun `past the threshold the words come back with the number`() {
        val behind = stats(entry(start, 82.4f), entry(day57.minusDays(1), 79.7f))
        assertTrue(behind.behind)
        assertFalse(behind.onPlan)
        assertEquals("0.1 kg behind", Format.aheadLine(behind, kg))
        assertEquals("+0.1 vs plan", Format.aheadChip(behind, kg))

        val ahead = stats(entry(start, 82.4f), entry(day57.minusDays(1), 79.2f))
        assertFalse(ahead.onPlan)
        assertEquals("0.4 kg ahead", Format.aheadLine(ahead, kg))
        assertEquals("−0.4 vs plan", Format.aheadChip(ahead, kg))
    }

    @Test
    fun `day zero is the baseline, not on plan`() {
        val s = stats(entry(start, 82.4f), today = start)
        assertFalse(s.onPlan)
        assertEquals("Starts from today", Format.aheadLine(s, kg))
    }

    @Test
    fun `a reached plan is a level to hold, not a race that was won`() {
        val onTheDay = stats(entry(start, 82.4f), entry(day57, 74.9f))
        assertTrue(onTheDay.reached)
        assertEquals("Holding 75.0 kg", Format.rateNeeded(onTheDay, kg))
        assertEquals(
            "You reached your goal of 75.0 kg on 2026-08-27. You're 0.1 kg under it today. " +
                "Set a new goal whenever you're ready.",
            Format.planNote(onTheDay, kg),
        )

        // The morning after its date a reached plan is still a reached plan.
        val later = stats(entry(start, 82.4f), entry(day57, 74.9f), today = afterTheDate)
        assertTrue(later.reached)
        assertFalse(later.missed)
        assertEquals("Holding 75.0 kg", Format.rateNeeded(later, kg))
    }

    /**
     * PLAN/04: the card that used to say "Goal reached" for ever now says where the
     * goal stands today, and the status colour follows it at the same threshold the
     * plan line uses. The sign belongs to the weight: "+0.4 vs goal" is 0.4 kg over.
     */
    @Test
    fun `after the goal, the margin is measured against the goal`() {
        val steady = stats(entry(start, 82.4f), entry(day57, 75.0f))
        assertTrue(steady.holdingSteady)
        assertEquals("On target", Format.aheadLine(steady, kg))
        assertEquals("0.0 vs goal", Format.aheadChip(steady, kg))
        assertFalse("holding is not amber", steady.behind)

        // The morning after, one day further on — a reading dated tomorrow is not
        // today's weight, so the clock has to move with the entry.
        val over = stats(
            entry(start, 82.4f), entry(day57, 75.0f), entry(day57.plusDays(1), 75.4f),
            today = day57.plusDays(1),
        )
        assertTrue("still reached — it happened", over.reached)
        assertTrue(over.overGoal)
        assertEquals("0.4 kg over", Format.aheadLine(over, kg))
        assertEquals("+0.4 vs goal", Format.aheadChip(over, kg))
        assertTrue("§6's amber", over.behind)

        val under = stats(
            entry(start, 82.4f), entry(day57, 75.0f), entry(day57.plusDays(1), 74.8f),
            today = day57.plusDays(1),
        )
        assertTrue(under.underGoal)
        assertEquals("0.2 kg under", Format.aheadLine(under, kg))
        assertEquals("−0.2 vs goal", Format.aheadChip(under, kg))

        // And the widget says it too. It kept a private copy of this rule — a
        // function whose own comment said "Mirrors Format.aheadChip" — which drifted
        // the moment a reached plan started being measured against its goal: the app
        // read "+0.4 vs goal" and the 4x4 read "+0.4 vs plan" about the same
        // morning. There is no copy now, and this is the pin that says so.
        assertEquals("goal", Format.aheadChip(over, kg).substringAfterLast(" "))
        assertFalse("further progress is not amber", under.behind)
    }

    /**
     * The offer of a new goal, which arrives after a fortnight and not before, and
     * counts in the units a person would.
     */
    @Test
    fun `a held goal is offered a successor after a fortnight`() {
        fun held(days: Long) = stats(
            entry(start, 82.4f), entry(day57, 75.0f),
            today = day57.plusDays(days),
        )
        assertFalse(held(0).readyForANewGoal)
        assertFalse(held(13).readyForANewGoal)
        assertTrue(held(14).readyForANewGoal)
        assertEquals("Held for 2 weeks", Format.heldHeadline(held(14)))
        assertEquals("Held for over 2 weeks", Format.heldHeadline(held(16)))
        assertEquals("Held for 3 weeks", Format.heldHeadline(held(21)))
        assertTrue(
            Format.heldNote(held(14), kg),
            Format.heldNote(held(14), kg).startsWith("You reached 75.0 kg on 2026-08-27."),
        )
    }

    @Test
    fun `a missed plan's note defers to the card, never to editing`() {
        val s = stats(entry(start, 82.4f), *lastWeek(0.5f), today = afterTheDate)
        assertTrue(s.missed)
        assertEquals("Target date has passed", Format.rateNeeded(s, kg))
        assertEquals(
            "The target date has passed, so there is no daily rate left to ask for. " +
                "A new plan keeps the goal and starts from today.",
            Format.planNote(s, kg),
        )
    }

    @Test
    fun `a rate that has run out of reach is called arithmetic, not advice`() {
        // Half a kilo off the line two days before the date: 0.6 kg to go is 2520
        // kcal a day. Any further off for a week and the plan would have stopped.
        val near = LocalDate.of(2026, 11, 28)
        val s = stats(entry(start, 82.4f), *lastWeek(0.5f, near), today = near)
        assertTrue(s.kcalOutOfReach)
        assertFalse(s.reached)
        assertFalse(s.missed)
        val note = Format.planNote(s, kg)
        assertTrue(
            note,
            note.startsWith("Catching up in the days left would take more than anybody can do, so the rates above are arithmetic rather than advice. Your own pace is"),
        )

        // And without the runaway the note is the plain comparison it always was.
        val calm = stats(entry(start, 82.4f), entry(day57.minusDays(1), 79.2f))
        assertFalse(calm.kcalOutOfReach)
        assertTrue(Format.planNote(calm, kg).startsWith("Your own pace is"))
    }

    // ---- what the chart says to somebody who cannot see it -------------------

    /**
     * The verdict clause and the card's label are two renderings of one state, so
     * they are checked together: a chart that said "behind" under a card saying
     * "on plan" would be the drawing and the words disagreeing about the same
     * morning.
     */
    @Test
    fun `the verdict clause and the card agree, state for state`() {
        val onLine = stats(entry(start, 82.4f), entry(day57.minusDays(1), 79.6f))
        assertEquals("On plan", Format.aheadLine(onLine, kg))
        assertEquals("on plan", Format.planVerdict(onLine, kg))

        val ahead = stats(entry(start, 82.4f), entry(day57.minusDays(1), 79.2f))
        assertEquals("0.4 kg ahead", Format.aheadLine(ahead, kg))
        assertEquals("0.4 kg ahead of plan", Format.planVerdict(ahead, kg))

        val behind = stats(entry(start, 82.4f), entry(day57.minusDays(7), 80.3f))
        assertEquals("0.7 kg behind", Format.aheadLine(behind, kg))
        assertEquals("0.7 kg behind plan", Format.planVerdict(behind, kg))

        val dayZero = stats(entry(start, 82.4f), today = start)
        assertEquals("Starts from today", Format.aheadLine(dayZero, kg))
        assertEquals("starting from today", Format.planVerdict(dayZero, kg))
    }

    /** The two endings the colour cannot carry are named outright. */
    @Test
    fun `the verdict clause names both endings`() {
        val reached = stats(entry(start, 82.4f), entry(day57, 74.9f))
        assertTrue(reached.reached)
        assertEquals("goal reached, 0.1 kg under it", Format.planVerdict(reached, kg))
        // A chart cannot show the margin over a goal, so the words carry it.
        assertEquals(
            "goal reached, holding 75.0 kg",
            Format.planVerdict(stats(entry(start, 82.4f), entry(day57, 75.0f)), kg),
        )

        val missed = stats(entry(start, 82.4f), *lastWeek(0.5f), today = afterTheDate)
        assertTrue(missed.missed)
        assertEquals("target date passed, 0.5 kg to go", Format.planVerdict(missed, kg))
    }

    @Test
    fun `the chart describes its window, today and the verdict`() {
        val s = stats(entry(start, 82.4f), entry(day57.minusDays(1), 79.2f))
        assertEquals(
            "Weight chart, 2026-06-29 to 2026-11-30, today 2026-08-27, 0.4 kg ahead of plan",
            Format.chartDescription(s, kg, LocalDate.of(2026, 6, 29), plan.targetDate!!, day57),
        )
        // Panned so that today is off the end, it is not described as visible — but
        // the verdict is still the reader's answer to "how is this going".
        assertEquals(
            "Weight chart, 2026-06-29 to 2026-07-29, 0.4 kg ahead of plan",
            Format.chartDescription(
                s, kg, LocalDate.of(2026, 6, 29), LocalDate.of(2026, 7, 29), null,
            ),
        )
    }

    // ---- the widget headers, said aloud --------------------------------------

    @Test
    fun `the week change is a direction and a size, not a sign`() {
        // The fixture's own week: 79.9 kg seven days before 79.2 kg today.
        val down = stats(
            entry(start, 82.4f),
            entry(day57.minusDays(7), 79.9f),
            entry(day57, 79.2f),
        )
        assertEquals("−0.7", Format.weekChange(down, kg))
        assertEquals("0.7 kg down over seven days", Format.spokenWeekChange(down, kg))

        val up = stats(
            entry(start, 82.4f),
            entry(day57.minusDays(7), 79.2f),
            entry(day57, 79.9f),
        )
        assertEquals("+0.7", Format.weekChange(up, kg))
        assertEquals("0.7 kg up over seven days", Format.spokenWeekChange(up, kg))

        val flat = stats(
            entry(start, 82.4f),
            entry(day57.minusDays(7), 79.2f),
            entry(day57, 79.2f),
        )
        assertEquals("0.0", Format.weekChange(flat, kg))
        assertEquals("no change over seven days", Format.spokenWeekChange(flat, kg))

        // Too small to print is no direction either: it used to say "−0.0".
        val still = flat.copy(weekChangeKg = 0.04f)
        assertEquals("0.0", Format.weekChange(still, kg))
        assertEquals("no change over seven days", Format.spokenWeekChange(still, kg))
        assertEquals("−0.1", Format.weekChange(still, WeightUnit.LB))
        assertEquals("0.1 lb down over seven days", Format.spokenWeekChange(still, WeightUnit.LB))

        // Nothing to compare against is not a change of zero.
        val alone = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals("—", Format.weekChange(alone, kg))
        assertEquals("not enough recent readings for a weekly change", Format.spokenWeekChange(alone, kg))
    }

    /** 0.1 lb is 0.045 kg, and was judged in kilograms: the row said "+0.1" and "no change". */
    @Test
    fun `a history row reads the change it prints`() {
        fun lb(shown: Float) = Units.asShown(Units.fromDisplay(shown, WeightUnit.LB), WeightUnit.LB)
        val today = entry(day57, lb(174.5f))
        val delta = today.kg - lb(174.4f)
        assertEquals("+0.1", Units.formatSigned(delta, WeightUnit.LB))
        assertTrue("0.1 lb up" in Format.spokenEntry(today, delta, WeightUnit.LB))
        assertTrue("no change" in Format.spokenEntry(today, 0f, WeightUnit.LB))
    }

    /** "0.6 kg left" stood beside a full 100%. */
    @Test
    fun `nothing is left of a goal already reached`() {
        val over = stats(entry(start, 82.4f), entry(day57.minusDays(3), 74.9f), entry(day57, 75.6f))
        assertEquals("0.6 kg over", Format.remaining(over, kg))
        assertEquals("Goal" to "75.0 kg", Format.remainingTile(over, kg))
        val running = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals("4.2 kg left", Format.remaining(running, kg))
        assertEquals("Left" to "4.2 kg", Format.remainingTile(running, kg))
    }

    @Test
    fun `the goal, the progress and the energy figure are read as words`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals("goal 75.0 kg", Format.spokenGoal(s, kg))
        assertEquals("43% of plan", Format.spokenProgress(s))
        assertEquals("≈370 kcal / day deficit needed", Format.kcalNeeded(s))
        assertEquals("about 370 kcal a day deficit needed", Format.spokenKcal(s))

        // Out of reach, the sentence is already words and stands as it is.
        val near = LocalDate.of(2026, 11, 28)
        val steep = stats(entry(start, 82.4f), *lastWeek(0.5f, near), today = near)
        assertTrue(steep.kcalOutOfReach)
        assertEquals(Format.OUT_OF_REACH, Format.spokenKcal(steep))

        // And a reached plan asks for nothing aloud either.
        val reached = stats(entry(start, 82.4f), entry(day57, 74.9f))
        assertNull(Format.spokenKcal(reached))
    }

    /**
     * One name for the projected finish. It had three for one field — Home's "On
     * pace", the Plan screen's "At current pace" and the 4x4's "Finish" — so the
     * same date on the launcher and in the app read as three different answers.
     * The label is [Format.ON_PACE] and every surface prints that constant, which
     * is what this pins: the sentence Home builds from it, and its length, because
     * the widget's tile is a third of the cell on one line and a phrase it cannot
     * fit is a phrase the widget keeps a private word for.
     */
    @Test
    fun `the projected finish is named once and fits the widget`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals(LocalDate.of(2026, 11, 10), s.projectedFinish)
        assertEquals("On pace", Format.ON_PACE)
        assertEquals("On pace: 2026-11-10", Format.projection(s))
        assertTrue(
            "\"${Format.ON_PACE}\" must be no longer than the tile label beside it",
            Format.ON_PACE.length <= "Per day".length,
        )
        // No projection, no sentence: the line is hidden rather than left hanging
        // on a label with nothing after it.
        assertEquals("", Format.projection(stats(entry(start, 82.4f))))
    }

    /**
     * PLAN/03's three grades, in the words the editor prints and the words a screen
     * reader is given. Both, because the written form spends "≈" and a spaced slash
     * on being short and `ScreenSpeechTest` refuses to let either be read aloud as
     * written — which it did, on this very line, the first time it shipped.
     */
    @Test
    fun `a draft is graded in words, and the words can be read out`() {
        fun draft(kg: Float, days: Long) = PlanMath.draftStats(
            today = start,
            startKg = 82.0f,
            targetKg = 82.0f - kg,
            mode = PlanMode.BY_DATE,
            targetDate = start.plusDays(days),
            ratePerWeek = null,
        )

        val steady = draft(kg = 3f, days = 90)
        assertEquals("≈280 kcal / day deficit — a steady pace.", Format.draftEnergy(steady))
        assertEquals("about 280 kcal a day deficit — a steady pace.", Format.spokenDraftEnergy(steady))

        val steep = draft(kg = 1f, days = 7)
        assertEquals(
            "≈1200 kcal / day deficit, which is more than most guidance suggests. " +
                "A later date or a lighter goal would ease it.",
            Format.draftEnergy(steep),
        )

        // The refusal carries its own way out, because it also has to work as a toast.
        val hopeless = draft(kg = 2f, days = 3)
        val refusal = Format.draftEnergy(hopeless)!!
        assertTrue(refusal, refusal.startsWith(Format.OUT_OF_REACH))
        assertTrue(refusal, refusal.contains("The soonest date that would work is"))

        // A gain plan is the same arithmetic with the other word.
        val gain = PlanMath.draftStats(
            today = start,
            startKg = 60.0f,
            targetKg = 63.0f,
            mode = PlanMode.BY_DATE,
            targetDate = start.plusDays(90),
            ratePerWeek = null,
        )
        assertEquals("≈280 kcal / day surplus — a steady pace.", Format.draftEnergy(gain))

        // Nothing to grade without a deadline, so nothing is said.
        assertNull(
            Format.draftEnergy(
                PlanMath.draftStats(start, 82.0f, 70.0f, PlanMode.NO_DEADLINE, null, 0.5f)
            )
        )
    }

    // ---- a plan that has stopped ---------------------------------------------

    /** 82.4 kg in July, 81.3 kg eight weeks later, where the line is at 79.6. */
    private val stalled = (0L..57L).map { entry(start.plusDays(it), 82.4f - it * 0.0193f) }

    @Test
    fun `a stopped plan says so in every place that used to give a margin or a rate`() {
        val s = stats(*stalled.toTypedArray())
        assertTrue(s.stopped)
        assertEquals("Plan stopped", Format.aheadChip(s, kg))
        assertEquals("Plan stopped", Format.aheadLine(s, kg))
        assertEquals("Plan asked 0.34 / week", Format.weekPace(s, kg))
        assertEquals("the plan asked 0.34 kg a week", Format.spokenWeekPace(s, kg))
        assertEquals("No daily rate — plan stopped", Format.rateNeeded(s, kg))
        assertEquals("no daily rate, plan stopped", Format.spokenRateNeeded(s, kg))
        assertEquals("plan stopped, 1.7 kg behind it", Format.planVerdict(s, kg))
        assertEquals("", Format.projection(s))
        assertNull(Format.kcalNeeded(s))
        assertNull(Format.kcalCompact(s))
    }

    @Test
    fun `the note gives both weights, the rule and the way back`() {
        val s = stats(*stalled.toTypedArray())
        assertEquals(
            "You have been more than 0.6 kg behind it for a week: its line is at 79.6 kg today " +
                "and you are at 81.3 kg. A weight within 0.6 kg of the line picks it up again.",
            Format.stoppedNote(s, kg),
        )
        val late = stats(*stalled.toTypedArray(), today = afterTheDate)
        assertTrue("stopped before its date, so not also missed", late.stopped)
        assertEquals(
            "You were more than 0.6 kg behind it for the week before its date, 2026-11-30. " +
                "You are at 81.3 kg.",
            Format.stoppedNote(late, kg),
        )
    }

    @Test
    fun `the suggested plan is described by its goal, its date and its pace`() {
        val gentle = stats(*stalled.toTypedArray()).suggestion!!
        // 6.3 kg at a quarter of a kilo a week is 177 days from 2026-08-27.
        assertEquals("75.0 kg by 2027-02-20", Format.suggestedGoal(gentle, kg))
        assertEquals("0.25 kg a week from 81.3 kg, gentler than before.", Format.suggestedPace(gentle, kg))
        // Nothing in either needs a spoken form of its own.
        listOf(Format.suggestedGoal(gentle, kg), Format.suggestedPace(gentle, kg))
            .forEach { assertFalse(it, it.any { c -> c in "−≈·±×%" }) }

        // Somebody who kept a real pace, only slower than the plan's, is offered theirs.
        val slower = (0L..57L).map { entry(start.plusDays(it), 82.4f - it * 0.036f) }
        val own = stats(*slower.toTypedArray())
        assertTrue(own.stopped)
        assertTrue(Format.suggestedPace(own.suggestion!!, kg).endsWith("the pace you have kept so far."))
    }

    @Test
    fun `a lapsed plan nobody logged against may still be edited`() {
        val s = stats(today = afterTheDate)
        assertFalse(s.missed)
        assertFalse(s.reached)
        assertEquals(
            "The target date has passed. Edit the plan to set a new one, or switch to no deadline.",
            Format.planNote(s, kg),
        )
    }
}
