package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.HistoryRow
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.widget.WidgetKind
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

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
        assertEquals("a plan to lose 2.5 kg", Format.planAim(77.5f, 75f, kg))
        assertEquals("a plan to gain 0.3 kg", Format.planAim(74.7f, 75f, kg))
    }

    @Test
    fun `on the line is on plan, in the card and the chip alike`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.6f))
        assertTrue(s.onPlan)
        assertFalse(s.behind)
        assertEquals("On plan", Format.aheadLine(s, kg))
        assertEquals("0.0 vs plan", Format.aheadChip(s, kg))
    }

    @Test
    fun `a hair under the line is still on plan, not zero behind`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.66f))
        assertTrue(s.onPlan)
        assertFalse(s.behind)
        assertEquals("On plan", Format.aheadLine(s, kg))
        assertEquals("0.0 vs plan", Format.aheadChip(s, kg))
    }

    @Test
    fun `past the threshold the words come back with the number`() {
        val behind = stats(entry(start, 82.4f), entry(day57, 79.7f))
        assertTrue(behind.behind)
        assertFalse(behind.onPlan)
        assertEquals("0.1 kg behind", Format.aheadLine(behind, kg))
        assertEquals("+0.1 vs plan", Format.aheadChip(behind, kg))

        val ahead = stats(entry(start, 82.4f), entry(day57, 79.2f))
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
        val later = stats(entry(start, 82.4f), entry(day57, 74.9f), entry(afterTheDate, 74.9f), today = afterTheDate)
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
            entry(start, 82.4f), entry(day57, 75.0f), entry(day57.plusDays(days), 75.0f),
            today = day57.plusDays(days),
        )
        assertFalse(held(0).readyForANewGoal)
        assertFalse(held(13).readyForANewGoal)
        assertTrue(held(14).readyForANewGoal)
        assertEquals("Held for 2 weeks", Format.heldHeadline(held(14)))
        assertEquals("Held for over 2 weeks", Format.heldHeadline(held(16)))
        assertEquals("Held for 3 weeks", Format.heldHeadline(held(21)))
        assertEquals(
            "You reached 75.0 kg on 2026-08-27. You're right on it today. A new goal starts from where you are now.",
            Format.heldNote(held(14), kg),
        )
    }

    /** Nobody knows whether a goal is held when nobody has weighed in for weeks. */
    @Test
    fun `a goal is not called held on an old weight`() {
        fun later(days: Long) = stats(
            entry(start, 82.4f), entry(day57, 75.0f), entry(day57.plusDays(14), 75.2f),
            today = day57.plusDays(14 + days),
        )
        assertEquals("a week without a weight is no news", "Held for over 2 weeks", Format.heldHeadline(later(6)))
        assertEquals("Holding 75.0 kg", Format.rateNeeded(later(6), kg))

        val old = later(7)
        assertEquals("Reached 3 weeks ago", Format.heldHeadline(old))
        assertEquals("Reached on 2026-08-27", Format.rateNeeded(old, kg))
        assertEquals("Goal" to "75.0", Format.targetCard(old, kg))
        assertEquals(
            "You reached 75.0 kg on 2026-08-27. Your last weight was 75.2 kg on 2026-09-10. " +
                "A new goal starts from where you are now.",
            Format.heldNote(old, kg),
        )
        assertEquals(
            "You reached your goal of 75.0 kg on 2026-08-27. Your last weight was 75.2 kg on 2026-09-10. " +
                "Set a new goal whenever you're ready.",
            Format.planNote(old, kg),
        )
        assertTrue("yesterday's weight still speaks for today", "it today." in Format.heldNote(later(1), kg))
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
        // 0.55 kg off the line two days before the date: 0.65 kg to go is 2720 kcal a
        // day. Any further off for a week and the plan would have stopped.
        val near = LocalDate.of(2026, 11, 28)
        val s = stats(entry(start, 82.4f), *lastWeek(0.55f, near), today = near)
        assertTrue(s.kcalOutOfReach)
        assertFalse(s.reached)
        assertFalse(s.missed)
        val note = Format.planNote(s, kg)
        assertTrue(
            note,
            note.startsWith("Catching up in the days left would take more than anybody can do, so the rates above are arithmetic rather than advice. Your own pace is"),
        )

        // And without the runaway the note is the plain comparison it always was.
        val calm = stats(entry(start, 82.4f), entry(day57, 79.2f))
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
        val onLine = stats(entry(start, 82.4f), entry(day57, 79.6f))
        assertEquals("On plan", Format.aheadLine(onLine, kg))
        assertEquals("on plan", Format.planVerdict(onLine, kg))

        val ahead = stats(entry(start, 82.4f), entry(day57, 79.2f))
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
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f))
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

    @Test
    fun `a chart of weights without a goal is described as one`() {
        val from = LocalDate.of(2026, 7, 1)
        assertEquals(
            "Weight chart, 2026-07-01 to 2026-08-27, today 2026-08-27, no goal set",
            Format.chartDescription(null, kg, from, day57, day57),
        )
    }

    /** Panned to weeks nobody weighed in on, it was a band and a line and no word about it. */
    @Test
    fun `a chart with no weight in view says so`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals(
            "Weight chart, 2026-07-10 to 2026-07-20, no weights in these days, 0.4 kg ahead of plan",
            Format.chartDescription(
                s, kg, LocalDate.of(2026, 7, 10), LocalDate.of(2026, 7, 20), today = null, weighedIn = false,
            ),
        )
    }

    // ---- the day under the finger ----------------------------------------------

    @Test
    fun `a day is held against the plan's line on that day`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals(Against("−0.4 vs plan", "0.4 kg ahead of plan", Tone.GOOD), Format.against(s, entry(day57, 79.2f), kg))
        assertEquals(Against("+0.4 vs plan", "0.4 kg behind plan", Tone.BAD), Format.against(s, entry(day57, 80.0f), kg))
        assertEquals("−0.9 vs plan", Format.against(s, entry(day57, 79.2f), WeightUnit.LB)?.text)
        // The line stood at 81.0 kg on day 29.
        assertEquals("+1.0 vs plan", Format.against(s, entry(start.plusDays(29), 82.0f), kg)?.text)
    }

    /** "−0.0" in green stood under a header that said "0.0 vs plan". */
    @Test
    fun `a day on the line is on plan, and has no colour`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.6f))
        assertEquals(Against("0.0 vs plan", "on plan", Tone.NEUTRAL), Format.against(s, entry(day57, 79.6f), kg))
        assertEquals("the header says the same", Format.aheadChip(s, kg), Format.against(s, entry(day57, 79.6f), kg)?.text)
    }

    @Test
    fun `a day that nothing was asked of is a weight and no more`() {
        val s = stats(entry(start.minusDays(20), 86f), entry(start, 82.4f), entry(day57, 79.6f))
        assertNull("before the plan", Format.against(s, entry(start.minusDays(20), 86f), kg))
        assertNull("the day it began", Format.against(s, entry(start, 82.4f), kg))
        assertNull("without a deadline", Format.against(undatedAt(80.3f), entry(day57, 80.3f), kg))
        assertNull("without a goal", Format.against(null, entry(day57, 80.3f), kg))
    }

    /** "−4.0" in green stood under a header that said "+0.6 vs goal" in amber. */
    @Test
    fun `from the day the goal was reached a day is held against the goal`() {
        val weights = arrayOf(entry(start, 82.4f), entry(day57.minusDays(3), 79f), entry(day57.minusDays(2), 75f), entry(day57, 75.6f))
        val s = stats(*weights)
        assertEquals(Against("+0.6 vs goal", "0.6 kg over the goal", Tone.BAD), Format.against(s, weights[3], kg))
        assertEquals("the header says the same", Format.aheadChip(s, kg), Format.against(s, weights[3], kg)?.text)
        assertEquals(Against("0.0 vs goal", "at the goal", Tone.NEUTRAL), Format.against(s, weights[2], kg))
        assertEquals("the day before it was still on its way", "−0.8 vs plan", Format.against(s, weights[1], kg)?.text)
        val undated = PlanMath.stats(undated, weights.toList(), day57)
        assertEquals("and a goal without a date is one too", "+0.6 vs goal", Format.against(undated, weights[3], kg)?.text)
    }

    @Test
    fun `the legend says what the colour of the readings means`() {
        assertEquals("Actual", Format.actualLine(stats(entry(start, 82.4f), entry(day57, 79.2f))))
        assertEquals("Actual · behind", Format.actualLine(stats(entry(start, 82.4f), entry(day57, 80.4f))))
        val held = entry(start, 82.4f) to entry(day57.minusDays(1), 75f)
        assertEquals("Actual", Format.actualLine(stats(held.first, held.second, entry(day57, 74.8f))))
        assertEquals("Actual · over goal", Format.actualLine(stats(held.first, held.second, entry(day57, 75.6f))))
        assertEquals("no deadline, nothing to be behind of", "Actual", Format.actualLine(undatedAt(83f)))
        assertEquals("Actual", Format.actualLine(null))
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
        assertEquals("0.7 kg down on last week", Format.spokenWeekChange(down, kg))

        val up = stats(
            entry(start, 82.4f),
            entry(day57.minusDays(7), 79.2f),
            entry(day57, 79.9f),
        )
        assertEquals("+0.7", Format.weekChange(up, kg))
        assertEquals("0.7 kg up on last week", Format.spokenWeekChange(up, kg))

        val flat = stats(
            entry(start, 82.4f),
            entry(day57.minusDays(7), 79.2f),
            entry(day57, 79.2f),
        )
        assertEquals("0.0", Format.weekChange(flat, kg))
        assertEquals("no change on last week", Format.spokenWeekChange(flat, kg))

        // Too small to print is no direction either: it used to say "−0.0".
        val still = flat.copy(weekChangeKg = 0.04f)
        assertEquals("0.0", Format.weekChange(still, kg))
        assertEquals("no change on last week", Format.spokenWeekChange(still, kg))
        assertEquals("−0.1", Format.weekChange(still, WeightUnit.LB))
        assertEquals("0.1 lb down on last week", Format.spokenWeekChange(still, WeightUnit.LB))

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
        val delta = Units.changeShown(lb(174.4f), today.kg, WeightUnit.LB)
        assertEquals("+0.1", Units.formatSigned(delta, WeightUnit.LB))
        assertTrue("0.1 lb up" in Format.spokenEntry(HistoryRow(today, delta), WeightUnit.LB))
        assertTrue("no change" in Format.spokenEntry(HistoryRow(today, 0f), WeightUnit.LB))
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
        val steep = stats(entry(start, 82.4f), *lastWeek(0.55f, near), today = near)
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

    /** A widget keeps the room of the figure for the words that replace it, and no more. */
    @Test
    fun `out of reach takes no more room than the figure it replaces`() {
        val figure = "−${PlanMath.MAX_ACTIONABLE_KCAL.toInt() - 20} kcal / day"
        assertEquals("−1980 kcal / day", figure)
        assertTrue(Format.OUT_OF_REACH.length <= figure.length)

        val near = LocalDate.of(2026, 11, 28)
        val steep = stats(entry(start, 82.4f), *lastWeek(0.55f, near), today = near)
        assertEquals("Out of reach", Format.kcalCompact(steep))
        assertEquals("Out of reach", Format.kcalNeeded(steep))
    }

    @Test
    fun `a day a year away or more is given with its year`() {
        fun short(date: String) = Format.shortDate(LocalDate.parse(date), day57)
        assertEquals("11-10", short("2026-11-10"))
        assertEquals("the same day of next year is still ahead", "08-26", short("2027-08-26"))
        assertEquals("2027-08", short("2027-08-27"))
        assertEquals("2029-02", short("2029-02-14"))
        assertEquals("an old one is not a date to come", "06-01", short("2026-06-01"))
    }

    // ---- the 4x4's three figures ---------------------------------------------

    private fun tiles(stats: PlanStats) = Format.tiles(stats, kg).map { it.label to it.value }

    @Test
    fun `a running plan has what is left, a day's share and its finish`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals(listOf("Left" to "4.2 kg", "Per day" to "0.04", "On pace" to "11-10"), tiles(s))
        val (left, perDay, pace) = Format.tiles(s, kg)
        assertEquals("4.2", left.short)
        assertNull("nothing about the plan in it", left.tone)
        assertTrue(perDay.spoken, perDay.spoken.endsWith(" a day"))
        assertEquals("with its year, for whoever hears it", "2026-11-10", pace.spoken)
        assertEquals(Tone.GOOD, pace.tone)

        val slow = s.copy(projectedFinish = LocalDate.of(2029, 2, 14))
        assertEquals("On pace" to "2029-02", tiles(slow).last())
        assertEquals("2029-02-14", Format.tiles(slow, kg).last().spoken)
        assertEquals("no finish date yet", Format.tiles(s.copy(projectedFinish = null), kg).last().spoken)

        val behind = stats(entry(start, 82.4f), entry(day57, 80.3f))
        assertEquals("section 6 lists the projected finish", Tone.BAD, Format.tiles(behind, kg).last().tone)
    }

    /** It had "—" under "Per day" and under "On pace" for as long as the goal was held. */
    @Test
    fun `a reached plan says how the week went and how long the goal is held`() {
        fun held(days: Long, now: Float = 75.0f) = stats(
            entry(start, 82.4f), entry(day57, 75.0f), entry(day57.plusDays(days), now),
            today = day57.plusDays(days),
        )
        assertEquals("Reached" to "today", tiles(held(0)).last())
        assertEquals("Held for" to "1 day", tiles(held(1)).last())
        assertEquals(
            listOf("Goal" to "75.0 kg", "vs last week" to "+0.2", "Held for" to "9 days"),
            tiles(held(9, now = 75.2f).copy(weekChangeKg = -0.2f)),
        )
        assertEquals(
            "a weight that went back up is not held", "Since goal" to "9 days", tiles(held(9, now = 79f)).last(),
        )
    }

    @Test
    fun `a plan without a date has the week in place of a day's share`() {
        val s = PlanMath.stats(
            undated,
            listOf(entry(start, 82.4f), entry(day57.minusDays(7), 79.9f), entry(day57, 79.2f)), day57,
        )
        assertEquals(listOf("Left", "vs last week", "On pace"), tiles(s).map { it.first })
        val week = Format.tiles(s, kg)[1]
        assertEquals("−0.7", week.value)
        assertEquals("0.7 kg down on last week", week.spoken)
        assertEquals("the same colour as on Home", Format.weekTone(s, kg), week.tone)
    }

    /** Only the phone's maker decides whether a lock screen takes a widget. */
    @Test
    fun `the lock screen is offered only as far as the phone allows it`() {
        assertTrue("if your phone" in Format.LOCK_SCREEN_OFFER)
        assertTrue("on phones that" in Format.LOCK_SCREEN_NOTE)
        WidgetKind.entries.forEach { kind ->
            assertFalse(kind.title, "lock" in kind.title.lowercase())
            assertFalse(kind.sizeLabel, "lock" in kind.sizeLabel.lowercase())
        }
        assertEquals("4×1 · Glance", WidgetKind.GLANCE.sizeLabel)
        assertEquals("2×1 · Glance", WidgetKind.GLANCE_COMPACT.sizeLabel)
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
        assertEquals("about 280 kcal a day deficit — a steady pace.", Format.aloud(Format.draftEnergy(steady)!!))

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
        val stillGoing = (0L..153L).map { entry(start.plusDays(it), 82.4f - it * 0.0072f) }
        val late = stats(*stillGoing.toTypedArray(), today = afterTheDate)
        assertTrue("stopped before its date, so not also missed", late.stopped)
        assertEquals(
            "You were more than 0.6 kg behind it for the week before its date, 2026-11-30. " +
                "You are at 81.3 kg.",
            Format.stoppedNote(late, kg),
        )
    }

    /** A plan also stops when nobody weighs in, and then nobody knows where the reader is. */
    @Test
    fun `without a recent weight the note says what the last one was`() {
        val day86 = start.plusDays(86)
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f), today = day86)
        assertTrue(s.stopped)
        assertEquals(
            "Your last weight was 79.2 kg on 2026-08-27. The plan's line is at 78.2 kg today. " +
                "A weight within 0.6 kg of it picks the plan up again.",
            Format.stoppedNote(s, kg),
        )
        assertEquals(
            "The plan has stopped. The suggested plan keeps the goal and starts from what you weigh today.",
            Format.planNote(s, kg),
        )
        val late = stats(entry(start, 82.4f), entry(day57, 79.2f), today = afterTheDate)
        assertEquals(
            "It stopped before its date, 2026-11-30. Your last weight was 79.2 kg on 2026-08-27.",
            Format.stoppedNote(late, kg),
        )

        // Yesterday's is recent enough to say where the reader is.
        val yesterday = stats(*stalled.toTypedArray(), today = day57.plusDays(1))
        assertTrue(Format.stoppedNote(yesterday, kg).contains("you are at 81.3 kg"))
        assertEquals(
            "The plan has stopped, because its line has been out of reach for a week. " +
                "The suggested plan keeps the goal and starts from what you weigh today.",
            Format.planNote(yesterday, kg),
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

    // ---- the header ----------------------------------------------------------

    @Test
    fun `the greeting names the day and its part`() {
        fun at(hour: Int, minute: Int = 0) = Format.greeting(LocalTime.of(hour, minute), day57)
        assertEquals("Thursday morning", at(0))
        assertEquals("Thursday morning", at(11, 59))
        assertEquals("Thursday afternoon", at(12))
        assertEquals("Thursday afternoon", at(17, 59))
        assertEquals("Thursday evening", at(18))
        assertEquals("Thursday evening", at(23, 59))
    }

    @Test
    fun `the greeting is in one language on every phone`() {
        val before = Locale.getDefault()
        try {
            listOf("pl-PL", "de-DE", "ar-EG").forEach { tag ->
                Locale.setDefault(Locale.forLanguageTag(tag))
                assertEquals(tag, "Thursday afternoon", Format.greeting(LocalTime.of(15, 0), day57))
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `a weight that is not from today says when it is from`() {
        fun header(lastLogged: LocalDate?) = Format.greeting(LocalTime.of(8, 0), day57, lastLogged)
        assertEquals("Thursday morning", header(day57))
        assertEquals("Thursday morning", header(null))
        assertEquals("Thursday morning, last logged yesterday", header(day57.minusDays(1)))
        assertEquals("Thursday morning, last logged 2026-08-25", header(day57.minusDays(2)))
    }

    // ---- the first card ------------------------------------------------------

    private val undated = plan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)

    private fun undatedAt(weight: Float) =
        PlanMath.stats(undated, listOf(entry(start, 82.4f), entry(day57, weight)), day57)

    @Test
    fun `only a plan with a line for today has a target for today`() {
        assertEquals("Today's target" to "79.6", Format.targetCard(stats(entry(start, 82.4f), entry(day57, 79.2f)), kg))
        assertEquals("To the goal" to "4.2", Format.targetCard(undatedAt(79.2f), kg))
        assertEquals("To the goal" to "6.3", Format.targetCard(stats(*stalled.toTypedArray()), kg))

        val missed = stats(entry(start, 82.4f), *lastWeek(0.5f), today = afterTheDate)
        assertEquals("To the goal" to "0.5", Format.targetCard(missed, kg))
        assertEquals("Target date passed", Format.aheadLine(missed, kg))
        // The week card beside it has something else to say.
        assertEquals("Plan asked 0.34 / week", Format.weekPace(missed, kg))
        assertEquals("the plan asked 0.34 kg a week", Format.spokenWeekPace(missed, kg))

        val held = stats(entry(start, 82.4f), entry(day57, 75f))
        assertEquals("Holding" to "75.0", Format.targetCard(held, kg))
    }

    @Test
    fun `a lapsed plan with nothing logged does not start today`() {
        val s = stats(today = afterTheDate)
        assertEquals("Target date passed", Format.aheadLine(s, kg))
        assertEquals("target date passed, 7.4 kg to go", Format.planVerdict(s, kg))
    }

    @Test
    fun `a plan without a deadline says what it is and what is left`() {
        val s = undatedAt(79.2f)
        assertEquals("No deadline set", Format.aheadLine(s, kg))
        assertEquals("Open-ended goal", Format.weekPace(s, kg))
        assertEquals("open-ended goal", Format.spokenWeekPace(s, kg))
        assertEquals("Target 75.0 kg", Format.planHeadline(s, kg))
        assertEquals("No daily rate — no date set", Format.rateNeeded(s, kg))
        assertEquals("no daily rate, no date set", Format.spokenRateNeeded(s, kg))
        assertEquals("—", Format.neededPerDay(s, kg))
        assertEquals("—", Format.neededPerWeek(s, kg))
        assertEquals("4.2 kg to the goal", Format.planVerdict(s, kg))
        assertEquals(
            "Without a date there is no daily rate and no plan line — just your weight and the goal.",
            Format.planNote(s, kg),
        )
    }

    @Test
    fun `a goal without a deadline can be reached too`() {
        val s = undatedAt(75f)
        assertEquals("Holding" to "75.0", Format.targetCard(s, kg))
        assertEquals("On target", Format.aheadLine(s, kg))
        assertEquals("Goal reached", Format.weekPace(s, kg))
        assertEquals(
            "You reached your goal of 75.0 kg on 2026-08-27. You're holding it. " +
                "Set a new goal whenever you're ready.",
            Format.planNote(s, kg),
        )
    }

    // ---- the week ------------------------------------------------------------

    /** The colour is about the week and is judged on the figure beside it. */
    @Test
    fun `a week is good, bad or neither by the figure printed`() {
        val s = stats(entry(start, 82.4f), entry(day57, 80f))
        fun tone(change: Float?, unit: WeightUnit = kg) = Format.weekTone(s.copy(weekChangeKg = change), unit)

        assertTrue("on a plan that is behind", s.behind)
        assertEquals("a good week is good all the same", Tone.GOOD, tone(0.5f))
        assertEquals(Tone.BAD, tone(-0.5f))
        assertEquals("nothing to compare", Tone.NEUTRAL, tone(null))
        assertEquals("0.0", Format.weekChange(s.copy(weekChangeKg = -0.03f), kg))
        assertEquals("and 0.0 is no warning", Tone.NEUTRAL, tone(-0.03f))
        assertEquals("the same weight is 0.1 lb", Tone.BAD, tone(-0.03f, WeightUnit.LB))
    }

    @Test
    fun `the week is named for what it is compared with`() {
        val s = stats(entry(start, 82.4f), entry(day57.minusDays(7), 79.9f), entry(day57, 79.2f))
        assertEquals("−0.7 vs last week", Format.weekLine(s, kg))
        assertEquals("— vs last week", Format.weekLine(s.copy(weekChangeKg = null), kg))
    }

    // ---- the last stretch ----------------------------------------------------

    @Test
    fun `only a goal that was reached is 100 percent`() {
        fun percent(from: Float, to: Float, now: Float) = Format.percent(
            PlanMath.stats(
                plan.copy(startKg = from, targetKg = to), listOf(entry(start, from), entry(day57, now)), day57,
            )
        )
        assertEquals("99%", percent(100f, 75f, 75.1f))
        assertEquals("100%", percent(100f, 75f, 75f))
        assertEquals("0%", percent(100f, 75f, 100f))
        fun lb(shown: Float) = Units.asShown(Units.fromDisplay(shown, WeightUnit.LB), WeightUnit.LB)
        assertEquals("0.5 lb to go", "99%", percent(lb(312.4f), lb(200f), lb(200.5f)))
        // And it stays there: the way to the goal was made, whatever came after it.
        assertEquals("100%", Format.percent(stats(entry(start, 82.4f), entry(day57.minusDays(9), 75f), entry(day57, 79f))))
    }

    /** 0.4 kg over 95 days. "0.00 kg / day" stood beside an energy figure for the same thing. */
    @Test
    fun `a day's share too small to print is given by the week`() {
        val s = stats(entry(start, 82.4f), entry(day57, 75.4f))
        assertEquals("≈40 kcal / day deficit needed", Format.kcalNeeded(s))
        assertEquals("0.03 kg / week needed", Format.rateNeeded(s, kg))
        assertEquals("0.03 kg a week needed", Format.spokenRateNeeded(s, kg))
        assertEquals("under 0.01 kg", Format.neededPerDay(s, kg))
        assertEquals("0.03 kg", Format.neededPerWeek(s, kg))
        assertEquals("Per week" to "0.03", Format.rateTile(s, kg))
        assertEquals("0.03 kg a week", Format.spokenRateTile(s, kg))
        assertEquals("in pounds it is still a figure", "0.01 lb / day needed", Format.rateNeeded(s, WeightUnit.LB))
        assertEquals("0.03 kg per week from today", Format.rateFromToday(s.neededPerDay, kg))

        val less = stats(entry(start, 82.4f), entry(day57, 75.05f))
        assertFalse(less.reached)
        assertEquals("under 0.01 kg / week needed", Format.rateNeeded(less, kg))
        assertEquals("Per week" to "<0.01", Format.rateTile(less, kg))
        assertEquals("under 0.01 kg a week", Format.spokenRateTile(less, kg))
        assertEquals("under 0.01 kg per week from today", Format.rateFromToday(less.neededPerDay, kg))
    }

    @Test
    fun `an ordinary rate is given by the day, on every surface`() {
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals("0.04 kg / day needed", Format.rateNeeded(s, kg))
        assertEquals("0.04 kg a day needed", Format.spokenRateNeeded(s, kg))
        assertEquals("0.04 kg per day from today", Format.rateFromToday(s.neededPerDay, kg))
        assertEquals("0.04 kg", Format.neededPerDay(s, kg))
        assertEquals("0.31 kg", Format.neededPerWeek(s, kg))
        assertEquals("Per day" to "0.04", Format.rateTile(s, kg))
        assertEquals("0.04 kg a day", Format.spokenRateTile(s, kg))
        val over = stats(*stalled.toTypedArray())
        assertEquals("Per day" to "—", Format.rateTile(over, kg))
        assertEquals("no daily rate", Format.spokenRateTile(over, kg))
    }

    // ---- the note on the Plan screen -----------------------------------------

    /** Against what is still needed: the row above it, and what decides the date. */
    @Test
    fun `the note compares the reader's pace with the one still needed`() {
        fun note(now: Float) = Format.planNote(stats(entry(start, 82.4f), entry(day57, now)), kg)
        val lands = "The dotted line on the home chart projects where your pace lands you."
        assertEquals("Your own pace is 0.39 kg a week, faster than the 0.31 kg a week still needed. $lands", note(79.2f))
        assertEquals("Your own pace is 0.37 kg a week, a little faster than the 0.32 kg a week still needed. $lands", note(79.4f))
        assertEquals("Your own pace is 0.34 kg a week, almost exactly the 0.34 kg a week still needed. $lands", note(79.62f))
        assertEquals("Your own pace is 0.32 kg a week, a little slower than the 0.35 kg a week still needed. $lands", note(79.8f))
        assertEquals("Your own pace is 0.27 kg a week, slower than the 0.38 kg a week still needed. $lands", note(80.2f))
    }

    /** Half a kilo behind with a fortnight left, at the very pace the plan began with. */
    @Test
    fun `keeping the plan's own pace is not enough for somebody behind`() {
        val day138 = start.plusDays(138)
        val s = stats(*(0L..138L).map { entry(start.plusDays(it), PlanMath.planKgAt(plan, it.toInt()) + 0.5f) }.toTypedArray(), today = day138)
        assertTrue("and it misses the date", s.projectedFinish!! > plan.targetDate!!)
        assertTrue(Format.planNote(s, kg), "0.34 kg a week, slower than the 0.59 kg a week" in Format.planNote(s, kg))
    }

    @Test
    fun `without a finish date the note says why`() {
        fun note(day: Long, plan: Plan = this.plan, weight: (Long) -> Float) = Format.planNote(
            PlanMath.stats(plan, (0..day).map { entry(start.plusDays(it), weight(it)) }, start.plusDays(day)), kg,
        )
        val line = " The dashed line on the home chart is what the plan asks for."
        // 1.8 kg in four days is a lot of movement, and too few mornings.
        assertEquals("A week of weights is needed to project a finish date.$line", note(4) { 82.4f - it * 0.45f })
        assertEquals("There is not enough movement yet to project a finish date.$line", note(10) { 82.4f })
        assertEquals(
            "Your weight is moving away from the goal, so there is no finish date.$line",
            note(8) { 82.4f + it * 0.05f },
        )
        val fortnight = plan.copy(targetKg = 81.4f, targetDate = start.plusDays(14))
        assertEquals("3 days of weights are needed to project a finish date.$line", note(1, fortnight) { 82.4f })
        val fourDays = plan.copy(targetKg = 82.0f, targetDate = start.plusDays(4))
        assertEquals("One more day of weights is needed to project a finish date.$line", note(0, fourDays) { 82.4f })
        val fifteenYears = plan.copy(targetDate = start.plusYears(15))
        assertEquals("At your own pace the goal is more than ten years away.$line", note(40, fifteenYears) { 82.4f - it * 0.0015f })
    }

    @Test
    fun `a finish date that has gone by asks for the next weight`() {
        val s = stats(entry(start, 82.4f), entry(start.plusDays(10), 76f), today = start.plusDays(15))
        assertEquals(
            "The finish date your pace pointed at has gone by. Your next weight gives a new one. " +
                "The dashed line on the home chart is what the plan asks for.",
            Format.planNote(s, kg),
        )
    }

    // ---- a goal the weight has come back from --------------------------------

    @Test
    fun `a goal somebody has moved away from is not called held`() {
        fun now(weight: Float) = stats(
            entry(start, 82.4f), entry(day57, 75f), entry(day57.plusDays(93), weight), today = day57.plusDays(93),
        )
        val back = now(81f)
        assertEquals("Reached over 13 weeks ago", Format.heldHeadline(back))
        assertEquals("Reached on 2026-08-27", Format.rateNeeded(back, kg))
        assertEquals("reached on 2026-08-27", Format.spokenRateNeeded(back, kg))
        assertEquals("Goal" to "75.0", Format.targetCard(back, kg))
        assertEquals("6.0 kg over", Format.aheadLine(back, kg))
        assertEquals("+6.0 vs goal", Format.aheadChip(back, kg))
        assertEquals(
            "You reached 75.0 kg on 2026-08-27. You're 6.0 kg over it today. " +
                "A new goal starts from where you are now.",
            Format.heldNote(back, kg),
        )
        assertEquals("Reached 13 weeks ago", Format.heldHeadline(back.copy(todayDate = day57.plusDays(91))))

        // Inside the band it is still being held.
        val near = now(75.6f)
        assertEquals("Held for over 13 weeks", Format.heldHeadline(near))
        assertEquals("Holding 75.0 kg", Format.rateNeeded(near, kg))
        assertEquals("Holding" to "75.0", Format.targetCard(near, kg))
    }

    // ---- pounds --------------------------------------------------------------

    @Test
    fun `the plan's sentences in pounds`() {
        val lb = WeightUnit.LB
        val s = stats(entry(start, 82.4f), entry(day57, 79.2f))
        assertEquals("−0.9 vs plan", Format.aheadChip(s, lb))
        assertEquals("0.9 lb ahead", Format.aheadLine(s, lb))
        assertEquals("0.9 lb ahead of plan", Format.planVerdict(s, lb))
        assertEquals("Today's target" to "175.5", Format.targetCard(s, lb))
        assertEquals("9.3 lb to go", Format.planHeadline(s, lb))
        assertEquals("0.10 lb / day needed", Format.rateNeeded(s, lb))
        assertEquals("0.10 lb", Format.neededPerDay(s, lb))
        assertEquals("0.68 lb", Format.neededPerWeek(s, lb))
        assertEquals("Plan asks 0.75 / week", Format.weekPace(s, lb))
        assertTrue(Format.planNote(s, lb), Format.planNote(s, lb).startsWith("Your own pace is 0.87 lb a week, faster than the 0.68 lb a week"))

        val stopped = stats(*stalled.toTypedArray())
        assertEquals(
            "You have been more than 1.3 lb behind it for a week: its line is at 175.5 lb today " +
                "and you are at 179.2 lb. A weight within 1.3 lb of the line picks it up again.",
            Format.stoppedNote(stopped, lb),
        )
        val reached = stats(entry(start, 82.4f), entry(day57, 74.5f))
        assertEquals("1.1 lb under", Format.aheadLine(reached, lb))
        assertEquals(
            "You reached your goal of 165.3 lb on 2026-08-27. You're 1.1 lb under it today. " +
                "Set a new goal whenever you're ready.",
            Format.planNote(reached, lb),
        )
    }

    // ---- the scrub card ------------------------------------------------------

    @Test
    fun `a distance has the sign of the weight, and none within the threshold`() {
        assertEquals("−0.4", Format.distance(-0.4f, kg))
        assertEquals("+1.0", Format.distance(1f, kg))
        assertEquals("0.0", Format.distance(0.04f, kg))
        assertEquals("0.0", Format.distance(-0.05f, kg))
        assertEquals("+2.2", Format.distance(1f, WeightUnit.LB))
    }
}
