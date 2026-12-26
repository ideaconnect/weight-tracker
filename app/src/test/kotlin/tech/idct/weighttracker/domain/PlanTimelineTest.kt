package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.ui.Format
import java.time.LocalDate

/**
 * A plan's whole life, one day at a time.
 *
 * The E2E temporal scenarios move a real clock and prove the app follows it, but
 * they can only afford to stop on a handful of days. This walks every day of the
 * §5 worked example — from the morning it was created to a month past its
 * deadline — and asserts the rules that must hold on *all* of them. A rule that
 * only holds on the days somebody thought to sample is not a rule.
 *
 * The history never changes after day 57. Everything that moves below moves
 * because the date did, which is the whole point.
 */
class PlanTimelineTest {

    private val start = LocalDate.of(2026, 7, 1)
    private val target = LocalDate.of(2026, 11, 30)
    private val span = 152
    private val past = span + 30

    private val plan = Plan(
        startDate = start,
        startKg = 82.4f,
        targetKg = 75.0f,
        mode = PlanMode.BY_DATE,
        targetDate = target,
        ratePerWeek = null,
    )

    /** §5's history: the start, and one weigh-in on day 57. Nothing after. */
    private val history = listOf(
        WeightEntry(start, 82.4f, EntrySource.MANUAL),
        WeightEntry(start.plusDays(57), 79.2f, EntrySource.MANUAL),
    )

    /**
     * Weighed every morning, a third of a kilo off the line all the way: inside the
     * band, so the plan runs to its date, and short on the day.
     */
    private val kept = (0..span).map {
        WeightEntry(start.plusDays(it.toLong()), PlanMath.planKgAt(plan, it) + 0.3f, EntrySource.MANUAL)
    }

    private fun on(day: Int, entries: List<WeightEntry> = history) =
        PlanMath.stats(plan, entries, start.plusDays(day.toLong()))

    private fun days(entries: List<WeightEntry> = history) =
        (0..past).map { it to on(it, entries) }

    // ---- what the calendar must never touch --------------------------------

    /** §3: the origin is pinned when the plan is created, and time does not move it. */
    @Test
    fun `the pinned origin is the same on every day of the plan`() {
        days().forEach { (day, stats) ->
            assertEquals("day $day", start, stats.startDate)
            assertEquals("day $day", 82.4f, stats.startKg, 0.001f)
            assertEquals("day $day", 75.0f, stats.targetKg, 0.001f)
            assertEquals("day $day", span, stats.spanDays)
            assertEquals("day $day", target, stats.targetDate)
        }
    }

    /**
     * What has been achieved is a fact about the weights, not about the date: over
     * a stretch with no weigh-in in it, progress and the ground covered do not
     * move at all. Measured from day 57, which is the last reading in the fixture.
     */
    @Test
    fun `progress and the ground covered do not move while nobody logs`() {
        val first = on(57)
        days().filter { it.first >= 57 }.forEach { (day, stats) ->
            assertEquals("day $day", first.progress, stats.progress, 0.0001f)
            assertEquals("day $day", first.lostKg, stats.lostKg, 0.001f)
            assertEquals("day $day", first.leftKg, stats.leftKg, 0.001f)
            assertEquals("day $day", first.currentKg, stats.currentKg, 0.001f)
        }
    }

    /**
     * And it is a fact about the weights *so far*. A reading dated after today is
     * not "now" — which is not a hypothetical: entries are stamped with the
     * device's own date, so a phone that boots with a wrong future date before NTP
     * corrects it, or a backup restored onto a phone whose clock is behind the one
     * that wrote it, leaves rows in the future. Reading the last row regardless
     * reported one of them as the current weight for the rest of the plan: on day
     * one of this very fixture the app said "3.15 kg ahead" off a weigh-in eight
     * weeks away, and went on saying it until the calendar caught up.
     */
    @Test
    fun `a reading dated in the future is not todays weight`() {
        // Day 1, with day 57's weigh-in already in the table.
        val early = on(1)
        assertEquals("the start weight is still the only reading so far", 82.4f, early.currentKg, 0.001f)
        assertTrue("so the margin is a day's worth, not eight weeks' of it", early.aheadKg < 0.1f)

        // A row from years away cannot make a plan finished, or move the trend.
        val bogus = history + WeightEntry(start.plusYears(10), 60.0f, EntrySource.MANUAL)
        val stats = PlanMath.stats(plan, bogus, start.plusDays(57))
        assertEquals("today's weight is today's", 79.2f, stats.currentKg, 0.001f)
        assertFalse("and the goal is not reached by a row from 2036", stats.reached)
        assertEquals(
            "the projection is unmoved by it",
            on(57).projectedFinish,
            stats.projectedFinish,
        )

        // Once the clock really gets there, it counts like any other reading.
        val arrived = PlanMath.stats(plan, bogus, start.plusYears(10))
        assertEquals(60.0f, arrived.currentKg, 0.001f)
        assertTrue(arrived.reached)
    }

    // ---- what the calendar must move ---------------------------------------

    /** §5's plan line: it falls every day until the target date, then it is flat. */
    @Test
    fun `the plan line falls to the target and then stays there`() {
        var previous = Float.MAX_VALUE
        days().forEach { (day, stats) ->
            assertTrue("day $day rose to ${stats.planKgToday}", stats.planKgToday <= previous + 1e-4f)
            previous = stats.planKgToday
            if (day >= span) {
                assertEquals("day $day is past the target date", 75.0f, stats.planKgToday, 0.001f)
            }
        }
        assertEquals("the line reaches the target exactly on its date", 75.0f, on(span).planKgToday, 0.001f)
    }

    /**
     * §5: day zero is the baseline. The plan takes today's weight as its starting
     * point and only begins asking for progress tomorrow, so nobody can be behind
     * on the morning they set a goal — and from day one the schedule is running.
     */
    @Test
    fun `the schedule begins on day one, not day zero`() {
        days().forEach { (day, stats) ->
            assertEquals("day $day", day > 0, stats.scheduleStarted)
        }
        assertEquals("nothing to be ahead or behind of on day zero", 0f, on(0).aheadKg, 0.0001f)
        assertFalse("and therefore never amber", on(0).behind)
    }

    /**
     * The same weigh-in, read against a falling line: the margin only ever
     * shrinks, it crosses zero exactly once, and once the status has turned it
     * does not turn back on its own.
     *
     * From day 57, the last reading in the fixture. Before it the walk crosses a
     * weigh-in, and a weigh-in is allowed to move the margin the other way — that
     * is the one thing that can, and the reason this is scoped rather than run
     * over the whole life.
     */
    @Test
    fun `a static weight goes from ahead to behind exactly once`() {
        val walk = days().filter { it.first >= 57 }
        var previous = Float.MAX_VALUE
        var crossings = 0
        var wasBehind = false
        walk.forEach { (day, stats) ->
            assertTrue("day $day: the margin grew", stats.aheadKg <= previous + 1e-4f)
            if (previous > 0f && stats.aheadKg <= 0f) crossings++
            previous = stats.aheadKg
            assertEquals("day $day", stats.aheadKg < -PlanMath.BEHIND_THRESHOLD_KG, stats.behind)
            assertFalse("day $day went back to green on its own", wasBehind && !stats.behind)
            wasBehind = wasBehind || stats.behind
        }
        assertEquals("the plan line crosses the reader once", 1, crossings)

        // The days §5 and the temporal scenarios name, to the decimal.
        assertEquals(0.4f, on(57).aheadKg, 0.05f)
        assertEquals(0.1f, on(64).aheadKg, 0.05f)
        assertEquals(-0.3f, on(71).aheadKg, 0.05f)
        assertEquals(-1.3f, on(92).aheadKg, 0.05f)
    }

    /**
     * §13: the target date has not passed on the target date. The rate is asked
     * for right up to the end of it, climbs as the days run out, and is gone the
     * morning after.
     */
    @Test
    fun `the deadline turns over the day after the target date`() {
        days(kept).forEach { (day, stats) ->
            assertEquals("day $day", day > span, stats.targetDatePassed)
            assertEquals("day $day", day <= span, stats.hasRate)
        }
        assertFalse("the target date itself has not passed", on(span, kept).targetDatePassed)
        assertTrue("the morning after has", on(span + 1, kept).targetDatePassed)
    }

    /** And the rate the plan asks for climbs every day nobody logs, then stops. */
    @Test
    fun `the daily rate climbs while the days run out and is gone after`() {
        var previous = 0f
        // Again from the last reading: logging a lower weight rightly lowers the
        // rate, so only a stretch with no weigh-in in it can be monotone. It ends
        // where the plan does, on day 86, after a week outside the band.
        days().filter { it.first in 57..85 }.forEach { (day, stats) ->
            assertTrue("day $day: the rate fell to ${stats.neededPerDay}", stats.neededPerDay >= previous - 1e-5f)
            previous = stats.neededPerDay
        }
        days().filter { it.first > 85 }.forEach { (day, stats) ->
            assertEquals("day $day still quotes a rate", 0f, stats.neededPerDay, 1e-6f)
        }
        // §5's own figure is 0.044 kg a day on day 57; four weeks of silence make it 0.063.
        assertEquals(0.044f, on(57).neededPerDay, 0.0005f)
        assertEquals(0.063f, on(85).neededPerDay, 0.0005f)
    }

    /**
     * §13's projection counts from the last weigh-in: a pace that has not changed names
     * the same day tomorrow. Once that day has come without a new weight there is no
     * answer left in the readings, and none is given.
     */
    @Test
    fun `the projected finish does not move while nobody logs`() {
        assertEquals("§5's projected finish on day 57", LocalDate.of(2026, 11, 10), on(57).projectedFinish)
        days().filter { it.first in 57..85 }.forEach { (day, stats) ->
            assertEquals("day $day", LocalDate.of(2026, 11, 10), stats.projectedFinish)
            assertEquals("day $day", Outlook.LANDS, stats.outlook)
        }
    }

    @Test
    fun `a projected finish that has gone by is not projected again without a weight`() {
        // Far ahead of the line, so the plan is still running when that day comes.
        val quick = history.take(1) + WeightEntry(start.plusDays(10), 76.0f, EntrySource.MANUAL)
        assertEquals("1.0 kg left at 0.64 a day", start.plusDays(12), on(10, quick).projectedFinish)
        assertEquals(start.plusDays(12), on(11, quick).projectedFinish)
        assertEquals("the day itself has not gone by", start.plusDays(12), on(12, quick).projectedFinish)
        (13..20).forEach { day ->
            assertNull("day $day", on(day, quick).projectedFinish)
            assertEquals("day $day", Outlook.GONE_BY, on(day, quick).outlook)
        }
        val weighed = quick + WeightEntry(start.plusDays(20), 75.8f, EntrySource.MANUAL)
        assertTrue("the next weight gives a new day", on(20, weighed).projectedFinish!! > start.plusDays(20))
    }

    /**
     * Somebody exactly on the line every day is on plan every morning, on the scale or
     * not yet. The line goes down overnight, and at a steady pace that was enough to call
     * them behind on seven mornings in ten.
     */
    @Test
    fun `a plan walked on its own line is on plan before the weigh-in and after it`() {
        listOf(0.34f, 0.5f, 0.7f, 1f).forEach { pace ->
            val steady = PlanMath.newPlan(start, 82.4f, 75.0f, PlanMode.AT_PACE, null, pace)
            val walked = (0 until PlanMath.spanDays(steady)).map {
                WeightEntry(start.plusDays(it.toLong()), PlanMath.planKgAt(steady, it), EntrySource.MANUAL)
            }
            (1 until walked.size).forEach { day ->
                val today = start.plusDays(day.toLong())
                val before = PlanMath.stats(steady, walked.take(day), today)
                val after = PlanMath.stats(steady, walked.take(day + 1), today)
                assertTrue("$pace kg a week, day $day before the scale", before.onPlan && !before.behind)
                assertTrue("$pace kg a week, day $day after it", after.onPlan && !after.behind)
            }
        }
    }

    /** From the second day without a weight it is today's line again. */
    @Test
    fun `yesterday's weight is judged on yesterday's line, an older one on today's`() {
        val rate = on(57).planRatePerDay
        assertEquals("on the morning after", on(57).aheadKg, on(58).aheadKg, 1e-4f)
        assertEquals("two days after", on(57).aheadKg - 2 * rate, on(59).aheadKg, 1e-4f)
        assertEquals("three days after", on(57).aheadKg - 3 * rate, on(60).aheadKg, 1e-4f)
        assertEquals("the target for today is always today's", PlanMath.planKgAt(plan, 58), on(58).planKgToday, 1e-4f)
    }

    /**
     * The catch-up rate runs away as the deadline closes, and past the point where
     * a daily deficit is something a person could act on the app stops printing a
     * number. This is the fifteen-day arc that found it, to the day: an ordinary
     * 2 kg plan, weights that stall around 81 kg, and a home-screen widget asking
     * for a 2800 kcal deficit with three days to go.
     */
    @Test
    fun `the energy figure gives way to words once it is out of reach`() {
        val short = plan.copy(targetKg = 80.0f, startKg = 82.0f, targetDate = start.plusDays(13))
        val stalled = listOf(
            82.0f, 81.7f, 81.5f, 81.4f, 81.3f, 81.3f, 81.2f,
            81.2f, 81.1f, 81.1f, 81.0f, 81.0f, 80.9f, 80.9f,
        ).mapIndexed { day, kg -> WeightEntry(start.plusDays(day.toLong()), kg, EntrySource.MANUAL) }

        fun day(d: Int) = PlanMath.stats(short, stalled.take(d + 1), start.plusDays(d.toLong()))

        // Early on the figure is large but real, and printed.
        assertFalse("day 5 is still a figure", day(5).kcalOutOfReach)
        assertEquals("≈1370 kcal / day deficit needed", Format.kcalNeeded(day(5)))

        // It crosses the ceiling once too little time is left to do what is left.
        // Day 9: 1.1 kg still to go with four days left is 2310 kcal a day.
        assertFalse("day 8 is still a figure", day(8).kcalOutOfReach)
        val crossing = (0..13).first { day(it).kcalOutOfReach }
        assertEquals("the day it stops being advice", 9, crossing)
        assertTrue("2800 kcal on a home screen", day(10).neededKcalRounded > 2000)
        assertEquals(Format.OUT_OF_REACH, Format.kcalNeeded(day(10)))
        assertEquals("the widget says the same words", Format.OUT_OF_REACH, Format.kcalCompact(day(10)))

        // The weight the plan asks for is untouched, so the sentence never stands
        // on its own: the screen still carries a number that explains it.
        assertEquals("0.33 kg / day needed", Format.rateNeeded(day(10), WeightUnit.KG))

        // And past the deadline there is no rate at all, so no sentence either.
        assertFalse(day(14).hasKcal)
        assertFalse(day(14).kcalOutOfReach)
        assertNull(Format.kcalNeeded(day(14)))
    }

    /**
     * What is left in the last days can be less than a body moves overnight, and a small
     * number over one day is a large rate. 0.3 kg is neither impossible nor 2520 kcal.
     */
    @Test
    fun `no energy line for a remainder smaller than the band`() {
        fun left(kg: Float, daysToGo: Int): PlanStats {
            val today = target.minusDays(daysToGo.toLong())
            // On the line until yesterday, so the plan has not stopped.
            val kept = kept.filter { it.date < today }
            return PlanMath.stats(plan, kept + WeightEntry(today, 75f + kg, EntrySource.MANUAL), today)
        }
        val small = left(0.3f, daysToGo = 1)
        assertEquals(2520, small.neededKcalRounded)
        assertFalse(small.kcalOutOfReach)
        assertNull(Format.kcalNeeded(small))
        assertNull(Format.kcalCompact(small))
        assertNull(Format.spokenKcal(small))
        assertEquals("the weight is still asked for", "0.30 kg / day needed", Format.rateNeeded(small, WeightUnit.KG))

        assertFalse("0.6 kg is still inside the band", left(0.6f, daysToGo = 1).hasKcal)
        assertEquals(Format.OUT_OF_REACH, Format.kcalNeeded(left(0.7f, daysToGo = 1)))
        assertEquals("a small rest with time for it", "≈420 kcal / day deficit needed", Format.kcalNeeded(left(0.3f, 6)))
    }

    // ---- how a plan ends ----------------------------------------------------

    /**
     * §13: a deadline that goes by unmet is a missed plan from that morning on, and
     * not a day before it.
     */
    @Test
    fun `a plan kept to its date is running until the deadline and missed after it`() {
        days(kept).forEach { (day, stats) ->
            assertEquals("day $day", if (day > span) PlanState.MISSED else PlanState.RUNNING, stats.state)
        }
    }

    /**
     * The owner's rule: seven days in a row more than 0.6 kg behind the line, on the
     * last weight known, and the plan stops. Walked over the fixture that logs on day
     * 0 and on day 57 and never again, the line leaves 82.4 kg behind on day 13 and
     * 79.2 kg on day 79.
     */
    @Test
    fun `a week outside the band stops the plan, and a weigh-in inside it resumes it`() {
        val stopped = days().filter { it.second.stopped }.map { it.first }
        assertEquals("from the morning after the seventh day", 20, stopped.first())
        assertEquals("day 57's weigh-in is 0.4 kg ahead and picks it up again", 56, stopped[36])
        assertEquals("then a week outside the band again", 86, stopped[37])
        assertEquals("and it is still stopped a month past its date, never missed", past, stopped.last())
        assertEquals((20..56) + (86..past), stopped)
    }

    /** A stopped plan asks for nothing and projects nothing, on every day of it. */
    @Test
    fun `a stopped plan leaves no figure behind that belongs to a running one`() {
        days().filter { it.second.stopped }.forEach { (day, stats) ->
            assertFalse("day $day has a rate", stats.hasRate)
            assertFalse("day $day has an energy figure", stats.hasKcal)
            assertNull("day $day projects a finish", stats.projectedFinish)
            assertTrue("day $day is amber", stats.behind)
            assertNotNull("day $day suggests nothing", stats.suggestion)
        }
        days().filter { !it.second.stopped }.forEach { (day, stats) ->
            assertNull("day $day suggests a plan nobody needs", stats.suggestion)
        }
    }

    /**
     * The other way out: crossing the target makes the deadline irrelevant, from
     * the day the crossing is logged and not a day earlier.
     */
    @Test
    fun `a reached goal is never a missed plan, however long the clock runs`() {
        val arrived = history + WeightEntry(start.plusDays(60), 74.8f, EntrySource.MANUAL)
        days(arrived).forEach { (day, stats) ->
            assertEquals("day $day", day >= 60, stats.reached)
            assertFalse("day $day", stats.missed)
        }
        assertTrue("still reached a month past the deadline", on(past, arrived).reached)
    }

    // ---- what a plan does after it is reached ------------------------------

    /**
     * PLAN/04. Reaching a goal is something that happened, and a heavy morning
     * cannot un-happen it. It used to be read off the current weight alone, so a
     * reading 0.4 kg over the goal the day after touching it took the plan back to
     * "behind plan" — and, past the target date, all the way to `missed`, turning
     * "You did it" into "Time is up" over 400 grams.
     */
    @Test
    fun `a bounce over the goal does not un-reach the plan`() {
        val bounced = history +
            WeightEntry(start.plusDays(60), 74.8f, EntrySource.MANUAL) +
            WeightEntry(start.plusDays(61), 75.6f, EntrySource.MANUAL)
        (61..past).forEach { day ->
            val stats = on(day, bounced)
            assertTrue("day $day is still reached", stats.reached)
            assertFalse("day $day was never missed", stats.missed)
        }
    }

    /**
     * And the margin it is measured by flips to the goal, at §6's own threshold, so
     * the colour follows the reader rather than a line they have already left.
     */
    @Test
    fun `the margin flips colour when the weight bounces over the goal`() {
        val held = history + WeightEntry(start.plusDays(60), 75.0f, EntrySource.MANUAL)
        val over = held + WeightEntry(start.plusDays(61), 75.4f, EntrySource.MANUAL)
        val under = held + WeightEntry(start.plusDays(61), 74.6f, EntrySource.MANUAL)

        assertTrue("on the goal is not amber", on(61, held).holdingSteady)
        assertFalse(on(61, held).behind)
        assertTrue("over it is", on(61, over).overGoal)
        assertTrue(on(61, over).behind)
        assertTrue("under it is not", on(61, under).overGoalKg < 0)
        assertFalse(on(61, under).behind)
    }

    /**
     * A reached plan has nothing left to project towards, and used to name the day
     * it was reached as the finish — for ever, on Home and on the 4x4's own tile.
     */
    @Test
    fun `a reached plan projects nothing, on every day after it`() {
        val arrived = history + WeightEntry(start.plusDays(60), 74.8f, EntrySource.MANUAL)
        (60..past).forEach { day ->
            assertNull("day $day still projected a finish", on(day, arrived).projectedFinish)
        }
        // And its bar stays full rather than falling back as the weight drifts.
        val drifted = arrived + WeightEntry(start.plusDays(70), 76.0f, EntrySource.MANUAL)
        assertEquals("day 70", 1f, on(70, drifted).progress, 0.001f)
    }

    /**
     * The offer of a new goal counts from the *first* crossing, so a fortnight of
     * holding is not restarted by one good morning in the middle of it.
     */
    @Test
    fun `the new-goal offer counts from the day the goal was first met`() {
        val arrived = history +
            WeightEntry(start.plusDays(60), 74.8f, EntrySource.MANUAL) +
            WeightEntry(start.plusDays(68), 74.6f, EntrySource.MANUAL)
        assertEquals(start.plusDays(60), on(70, arrived).reachedOn)
        assertFalse("day 73 is thirteen days in", on(73, arrived).readyForANewGoal)
        assertTrue("day 74 is a fortnight", on(74, arrived).readyForANewGoal)
    }

    /**
     * And a plan with nothing logged against it has no outcome either way: the
     * date can go by without the app declaring anything about a diet that never
     * produced a number.
     */
    @Test
    fun `a plan with no history lapses without an ending`() {
        days(emptyList()).forEach { (day, stats) ->
            assertFalse("day $day", stats.reached)
            assertFalse("day $day", stats.missed)
            assertFalse("day $day", stats.scheduleStarted)
        }
        assertTrue("the date still passes", on(span + 1, emptyList()).targetDatePassed)
    }

    // ---- the chart's own window --------------------------------------------

    /**
     * §6: the chart frames the plan and today walks across it. Checked on every
     * day rather than the three the E2E stops on — the frame must be the same
     * picture all the way to the deadline, and today must never fall out of it.
     */
    @Test
    fun `the chart frames the plan on every day of it, with today inside`() {
        var frame: Win? = null
        for (day in 0..span) {
            val window = planWindowOn(day)
            assertTrue("day $day is outside ${window.x0}..${window.x1}", day in window)
            if (frame == null) frame = window else assertEquals("day $day moved the frame", frame, window)
        }
        // Past the deadline the far edge follows today, so the plan still shows
        // where it got to; the near edge is still the plan's first day.
        val late = planWindowOn(past)
        assertEquals(frame!!.x0, late.x0, 0.001f)
        assertTrue("the frame did not follow today past the deadline", late.x1 > frame.x1)
        assertTrue(past in late)
    }

    private fun planWindowOn(day: Int): Win =
        on(day, emptyList()).let { ChartFrame(it, emptyList(), it.todayDate, 300).window(ChartRange.PLAN) }
}
