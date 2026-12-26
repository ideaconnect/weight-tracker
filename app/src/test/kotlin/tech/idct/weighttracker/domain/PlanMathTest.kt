package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * The worked example from §5 of the build specification:
 * start 82.4 kg on 2026-07-01, target 75.0 kg by 2026-11-30 — a 152-day span,
 * 0.049 kg/day. At day 57 (2026-08-27) the plan wants 79.6 kg; the user is at
 * 79.2 kg, so 0.4 kg ahead, 43% complete, 0.044 kg/day needed for the remaining
 * 95 days, projected finish 2026-11-10.
 */
class PlanMathTest {

    private val start = LocalDate.of(2026, 7, 1)
    private val today = LocalDate.of(2026, 8, 27)

    private val samplePlan = Plan(
        startDate = start,
        startKg = 82.4f,
        targetKg = 75.0f,
        mode = PlanMode.BY_DATE,
        targetDate = LocalDate.of(2026, 11, 30),
        ratePerWeek = null,
    )

    /** The prototype's sample history: a straight 82.4 → 79.2 over 57 days. */
    private val sampleEntries = listOf(
        WeightEntry(start, 82.4f, EntrySource.MANUAL),
        WeightEntry(today, 79.2f, EntrySource.MANUAL),
    )

    @Test
    fun `span is 152 days`() {
        assertEquals(152, PlanMath.spanDays(samplePlan))
    }

    @Test
    fun `plan rate is 0_049 kg per day`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, today)
        assertEquals(0.049f, stats.planRatePerDay, 0.0005f)
    }

    @Test
    fun `plan wants 79_6 kg on day 57`() {
        assertEquals(79.6f, PlanMath.planKgAt(samplePlan, 57), 0.05f)
    }

    @Test
    fun `user is 0_4 kg ahead and not behind`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, today)
        assertEquals(0.4f, stats.aheadKg, 0.05f)
        assertFalse(stats.behind)
    }

    @Test
    fun `progress is 43 percent`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, today)
        assertEquals(43, (stats.progress * 100).roundToInt())
    }

    @Test
    fun `0_044 kg per day needed over the remaining 95 days`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, today)
        assertEquals(95, stats.spanDays - stats.daysSinceStart)
        assertEquals(0.044f, stats.neededPerDay, 0.0005f)
    }

    @Test
    fun `the worked example needs about a 370 kcal daily deficit`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, today)
        // 0.0442 kg/day × 8400 kcal/kg = 371.4 kcal, shown to the nearest 10.
        assertEquals(371.4f, stats.neededKcalPerDay, 1.0f)
        assertEquals(370, stats.neededKcalRounded)
        assertTrue(stats.hasKcal)
    }

    @Test
    fun `a gain plan turns the kcal figure into a surplus, still positive`() {
        val gain = samplePlan.copy(startKg = 60f, targetKg = 68f)
        val entries = listOf(
            WeightEntry(start, 60f, EntrySource.MANUAL),
            WeightEntry(today, 64f, EntrySource.MANUAL),
        )
        val stats = PlanMath.stats(gain, entries, today)
        // 4 kg left over 95 days × 8400 = 353.7 kcal a day; the sign convention
        // stays "positive is progress" and the direction field words it.
        assertEquals(-1f, stats.direction, 0f)
        assertEquals(353.7f, stats.neededKcalPerDay, 1.0f)
        assertEquals(350, stats.neededKcalRounded)
    }

    @Test
    fun `no rate means no kcal figure`() {
        val open = PlanMath.stats(
            samplePlan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null),
            sampleEntries,
            today,
        )
        assertEquals(0, open.neededKcalRounded)
        assertFalse(open.hasKcal)

        val lapsed = PlanMath.stats(samplePlan, sampleEntries, LocalDate.of(2027, 1, 1))
        assertEquals(0, lapsed.neededKcalRounded)
        assertFalse(lapsed.hasKcal)

        // Target reached: a rate still exists but there is nothing left to convert.
        val reached = PlanMath.stats(
            samplePlan,
            sampleEntries + WeightEntry(today.plusDays(1), 75.0f, EntrySource.MANUAL),
            today.plusDays(1),
        )
        assertEquals(0, reached.neededKcalRounded)
        assertFalse(reached.hasKcal)
    }

    @Test
    fun `projected finish at the current pace is 2026-11-10`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, today)
        assertEquals(LocalDate.of(2026, 11, 10), stats.projectedFinish)
    }

    @Test
    fun `behind the plan line by more than 0_05 kg turns the status amber`() {
        val entries = listOf(
            WeightEntry(start, 82.4f, EntrySource.MANUAL),
            WeightEntry(today, 79.7f, EntrySource.MANUAL),
        )
        val stats = PlanMath.stats(samplePlan, entries, today)
        assertTrue(stats.behind)
        assertTrue(stats.aheadKg < -PlanMath.BEHIND_THRESHOLD_KG)
    }

    // §13 edge cases -------------------------------------------------------

    @Test
    fun `a gain plan keeps ahead meaning the good side of the plan line`() {
        val gain = samplePlan.copy(startKg = 60f, targetKg = 68f)
        // Gaining faster than the plan asks is ahead, not behind.
        val entries = listOf(
            WeightEntry(start, 60f, EntrySource.MANUAL),
            WeightEntry(today, 64f, EntrySource.MANUAL),
        )
        val stats = PlanMath.stats(gain, entries, today)
        assertEquals(-1f, stats.direction, 0f)
        assertTrue("gaining ahead of plan should not read as behind", stats.aheadKg > 0)
        assertFalse(stats.behind)
        assertTrue(stats.progress > 0f && stats.progress <= 1f)
    }

    @Test
    fun `no deadline derives nothing`() {
        val open = samplePlan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        val stats = PlanMath.stats(open, sampleEntries, today)
        assertFalse(stats.dated)
        assertEquals(0f, stats.neededPerDay, 0f)
        assertEquals(0f, stats.aheadKg, 0f)
        assertFalse(stats.behind)
        assertNull(PlanMath.targetDate(open))
    }

    @Test
    fun `at pace derives the target date`() {
        val paced = samplePlan.copy(
            mode = PlanMode.AT_PACE,
            targetDate = null,
            ratePerWeek = 0.34f,
        )
        // 7.4 kg at 0.34 kg a week is 152.4 days.
        assertEquals(152, PlanMath.spanDays(paced))
        assertEquals(LocalDate.of(2026, 11, 30), PlanMath.targetDate(paced))
    }

    @Test
    fun `a target date in the past suppresses the daily rate`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, LocalDate.of(2027, 1, 1))
        assertTrue(stats.targetDatePassed)
        assertFalse(stats.hasRate)
        assertEquals(0f, stats.neededPerDay, 0f)
    }

    @Test
    fun `the target date itself has not passed`() {
        val kept = mornings(152) { 82.6f - it * 0.0487f }
        val onTheDay = PlanMath.stats(samplePlan, kept, LocalDate.of(2026, 11, 30))
        assertFalse("the deadline day is still the deadline", onTheDay.targetDatePassed)
        assertTrue(onTheDay.hasRate)

        val dayAfter = PlanMath.stats(samplePlan, kept, LocalDate.of(2026, 12, 1))
        assertTrue(dayAfter.targetDatePassed)
        assertFalse(dayAfter.hasRate)
    }

    // "Last 7 days" -------------------------------------------------------

    @Test
    fun `the weekly change spans about a week`() {
        val entries = listOf(
            WeightEntry(today.minusDays(8), 80.0f, EntrySource.MANUAL),
            WeightEntry(today, 79.2f, EntrySource.MANUAL),
        )
        // 0.8 kg over eight days is 0.7 kg over seven, which is what the card says.
        val stats = PlanMath.stats(samplePlan, entries, today)
        assertEquals(0.7f, stats.weekChangeKg!!, 0.001f)
    }

    @Test
    fun `one heavy morning does not turn a good week around`() {
        // Losing 0.05 kg a day, then 0.8 kg of dinner this morning. Morning against
        // morning that was a gain; week against week it is still a loss.
        val steady = (0..20).map {
            WeightEntry(today.minusDays(20L - it), 80f - it * 0.05f, EntrySource.MANUAL)
        }
        val heavy = steady.dropLast(1) + WeightEntry(today, 79.8f, EntrySource.MANUAL)
        assertEquals(0.35f, PlanMath.weekChange(steady, 1f, today)!!, 0.001f)
        assertEquals(0.24f, PlanMath.weekChange(heavy, 1f, today)!!, 0.01f)
    }

    @Test
    fun `a logging gap does not masquerade as a week`() {
        // 26 days apart. Reporting this as a week would overstate it by more than
        // three times.
        val entries = listOf(
            WeightEntry(today.minusDays(26), 82.0f, EntrySource.MANUAL),
            WeightEntry(today, 79.2f, EntrySource.MANUAL),
        )
        assertNull(PlanMath.stats(samplePlan, entries, today).weekChangeKg)
    }

    @Test
    fun `a stale history reports no weekly change at all`() {
        // Logged daily, then stopped seventeen days ago.
        val entries = (0..7).map {
            WeightEntry(today.minusDays(24L - it), 81.0f - it * 0.1f, EntrySource.MANUAL)
        }
        assertNull(PlanMath.stats(samplePlan, entries, today).weekChangeKg)
    }

    @Test
    fun `the at-pace preview date is the date the plan derives`() {
        // The edit screen asks PlanMath for this, so the two can no longer disagree.
        val plan = PlanMath.newPlan(today, 82.4f, 75.0f, PlanMode.AT_PACE, null, 0.34f)
        assertEquals(PlanMath.targetDate(plan), today.plusDays(PlanMath.spanDays(plan).toLong()))
    }

    @Test
    fun `the plan line stops at the target after the target date`() {
        assertEquals(75.0f, PlanMath.planKgAt(samplePlan, 300), 0.001f)
    }

    @Test
    fun `a projection needs two entries and a trend in the right direction`() {
        val oneEntry = listOf(WeightEntry(today, 79.2f, EntrySource.MANUAL))
        assertNull(PlanMath.stats(samplePlan, oneEntry, today).projectedFinish)

        val wrongWay = listOf(
            WeightEntry(start, 79.0f, EntrySource.MANUAL),
            WeightEntry(today, 82.0f, EntrySource.MANUAL),
        )
        assertNull(PlanMath.stats(samplePlan, wrongWay, today).projectedFinish)
    }

    @Test
    fun `the trend is the pace since the plan began, not the whole history`() {
        // A year of slow gain before the plan, then the worked example's loss.
        val prehistory = (1..12).map {
            WeightEntry(start.minusMonths(13L - it), 78f + it * 0.35f, EntrySource.MANUAL)
        }
        val withHistory = prehistory + sampleEntries
        val stats = PlanMath.stats(samplePlan, withHistory, today)
        assertEquals(0.0561f, stats.trendPerDay, 0.0005f)
        assertEquals(LocalDate.of(2026, 11, 10), stats.projectedFinish)

        // Without the plan boundary the same history reads as a gain: no projection.
        assertTrue(PlanMath.trend(withHistory, 1f, since = withHistory.first().date)!!.perDay < 0f)
    }

    /** The §5 plan weighed every morning at its own pace, up to [day]. */
    private fun mornings(day: Int, kg: (Int) -> Float = { 82.4f - it * 0.05f }) =
        (0..day).map { WeightEntry(start.plusDays(it.toLong()), kg(it), EntrySource.MANUAL) }

    @Test
    fun `one odd morning barely moves the projected finish`() {
        val steady = mornings(57)
        val finish = PlanMath.stats(samplePlan, steady, today).projectedFinish!!
        val odd = steady.dropLast(1) + steady.last().let { it.copy(kg = it.kg + 1f) }
        val moved = PlanMath.stats(samplePlan, odd, today).projectedFinish!!
        // First reading to last, the same kilo pushed the finish out by 80 days.
        assertTrue("moved ${PlanMath.dayIndex(finish, moved)} days", PlanMath.dayIndex(finish, moved) in 0..14)
    }

    @Test
    fun `a stall shows in the pace while it is happening`() {
        // Seven weeks at 0.07 kg a day, then five weeks of nothing.
        val stalled = mornings(84) { 82.4f - minOf(it, 49) * 0.07f }
        val stats = PlanMath.stats(samplePlan, stalled, start.plusDays(84))
        assertTrue("pace ${stats.trendPerDay}", stats.trendPerDay < 0.01f)
    }

    @Test
    fun `an occasional weigh-in still measures the whole plan`() {
        // The last two mornings are all that six weeks hold, and a line through those
        // two would call this a gain.
        val sparse = listOf(
            WeightEntry(start, 82.4f, EntrySource.MANUAL),
            WeightEntry(start.plusDays(10), 81.9f, EntrySource.MANUAL),
            WeightEntry(today.minusDays(1), 79.2f, EntrySource.MANUAL),
            WeightEntry(today, 79.4f, EntrySource.MANUAL),
        )
        assertEquals(0.055f, PlanMath.stats(samplePlan, sparse, today).trendPerDay, 0.003f)
    }

    @Test
    fun `a projection waits for a week, or for a quarter of a short plan`() {
        fun projectedOn(day: Int, plan: Plan) =
            PlanMath.stats(plan, mornings(day), start.plusDays(day.toLong())).projectedFinish

        assertNull(projectedOn(6, samplePlan))
        assertTrue(projectedOn(7, samplePlan) != null)

        val fortnight = samplePlan.copy(targetKg = 81.4f, targetDate = start.plusDays(14))
        assertNull(projectedOn(2, fortnight))
        assertTrue(projectedOn(3, fortnight) != null)
    }

    @Test
    fun `one entry since the plan began is not yet a trend`() {
        val entries = listOf(
            WeightEntry(start.minusDays(20), 84.0f, EntrySource.MANUAL),
            WeightEntry(start.minusDays(10), 83.0f, EntrySource.MANUAL),
            WeightEntry(today, 79.2f, EntrySource.MANUAL),
        )
        assertNull(PlanMath.stats(samplePlan, entries, today).projectedFinish)
    }

    @Test
    fun `the plan line is continuous between whole days`() {
        val atDay = PlanMath.planKgAt(samplePlan, 57)
        val between = PlanMath.planKgAt(samplePlan, 57.5f)
        val next = PlanMath.planKgAt(samplePlan, 58)
        assertTrue(between < atDay && between > next)
        assertEquals(75.0f, PlanMath.planKgAt(samplePlan, 152.5f), 0.001f)
        assertEquals(82.4f, PlanMath.planKgAt(samplePlan, -1.5f), 0.001f)
    }

    // §3: "pinned when the plan is created" ---------------------------------

    @Test
    fun `a plan created today starts today, not at the last entry`() {
        // The user last weighed in five days ago and sets a goal now.
        val lastWeighIn = today.minusDays(5)
        val entries = listOf(
            WeightEntry(today.minusDays(30), 84.0f, EntrySource.MANUAL),
            WeightEntry(lastWeighIn, 82.4f, EntrySource.MANUAL),
        )
        val plan = PlanMath.newPlan(
            today = today,
            startKg = 82.4f,
            targetKg = 75.0f,
            mode = PlanMode.BY_DATE,
            targetDate = today.plusDays(90),
            ratePerWeek = null,
        )

        assertEquals(today, plan.startDate)

        // Day one must be neither ahead nor behind: nothing has happened yet.
        val stats = PlanMath.stats(plan, entries, today)
        assertEquals(0, stats.daysSinceStart)
        assertEquals(82.4f, stats.planKgToday, 0.001f)
        assertEquals(0f, stats.aheadKg, 0.001f)
        assertFalse("a brand new plan cannot already be behind", stats.behind)
        assertEquals(0f, stats.progress, 0.001f)
    }

    @Test
    fun `pinning the start to an old entry would report the user behind on day one`() {
        // Guards the regression: the same plan anchored five days back.
        val lastWeighIn = today.minusDays(5)
        val entries = listOf(WeightEntry(lastWeighIn, 82.4f, EntrySource.MANUAL))
        val anchoredToEntry = Plan(
            startDate = lastWeighIn,
            startKg = 82.4f,
            targetKg = 75.0f,
            mode = PlanMode.BY_DATE,
            targetDate = today.plusDays(90),
            ratePerWeek = null,
        )
        val wrong = PlanMath.stats(anchoredToEntry, entries, today)
        assertTrue("this is the behaviour newPlan exists to avoid", wrong.behind)

        val right = PlanMath.stats(
            PlanMath.newPlan(today, 82.4f, 75.0f, PlanMode.BY_DATE, today.plusDays(90), null),
            entries,
            today,
        )
        assertFalse(right.behind)
    }

    @Test
    fun `the schedule only starts asking from the day after the start`() {
        val plan = PlanMath.newPlan(
            today, 82.4f, 75.0f, PlanMode.BY_DATE, today.plusDays(90), null,
        )

        // Day zero takes today's weight as the baseline, whatever it is. Even a reading
        // above the pinned start cannot make a plan set this morning read as behind.
        val dayZero = PlanMath.stats(
            plan,
            listOf(WeightEntry(today, 83.0f, EntrySource.MANUAL)),
            today,
        )
        assertFalse("day zero is the baseline, not a day of the schedule", dayZero.scheduleStarted)
        assertEquals(0f, dayZero.aheadKg, 0f)
        assertFalse(dayZero.behind)

        // From the next day the schedule is live and measures normally.
        val dayOne = PlanMath.stats(
            plan,
            listOf(
                WeightEntry(today, 82.4f, EntrySource.MANUAL),
                WeightEntry(today.plusDays(1), 82.4f, EntrySource.MANUAL),
            ),
            today.plusDays(1),
        )
        assertTrue(dayOne.scheduleStarted)
        // One day of a 7.4 kg / 90 day plan is 0.082 kg, so standing still is behind.
        assertEquals(-0.082f, dayOne.aheadKg, 0.002f)
        assertTrue(dayOne.behind)
    }

    @Test
    fun `an open-ended plan never reports a schedule`() {
        val open = PlanMath.newPlan(today, 82.4f, 75.0f, PlanMode.NO_DEADLINE, null, null)
        val stats = PlanMath.stats(open, sampleEntries, today.plusDays(10))
        assertFalse(stats.scheduleStarted)
        assertFalse(stats.behind)
    }

    @Test
    fun `an at-pace plan created today also starts today`() {
        val plan = PlanMath.newPlan(
            today = today,
            startKg = 82.4f,
            targetKg = 75.0f,
            mode = PlanMode.AT_PACE,
            targetDate = null,
            ratePerWeek = 0.5f,
        )
        assertEquals(today, plan.startDate)
        assertNull("AT_PACE derives its date rather than storing one", plan.targetDate)
        assertEquals(today.plusDays(104), PlanMath.targetDate(plan))
    }

    @Test
    fun `the finish line is crossing the target, not the date`() {
        val notThere = PlanMath.stats(samplePlan, sampleEntries, today)
        assertFalse(notThere.reached)

        val crossed = sampleEntries + WeightEntry(today.plusDays(1), 75.0f, EntrySource.MANUAL)
        assertTrue(PlanMath.stats(samplePlan, crossed, today.plusDays(1)).reached)

        val past = sampleEntries + WeightEntry(today.plusDays(1), 74.6f, EntrySource.MANUAL)
        assertTrue("overshooting still counts", PlanMath.stats(samplePlan, past, today.plusDays(1)).reached)
    }

    @Test
    fun `a gain plan finishes upward`() {
        val gain = samplePlan.copy(startKg = 60f, targetKg = 65f)
        val below = listOf(WeightEntry(today, 64.5f, EntrySource.MANUAL))
        assertFalse(PlanMath.stats(gain, below, today).reached)
        val there = listOf(WeightEntry(today, 65.0f, EntrySource.MANUAL))
        assertTrue(PlanMath.stats(gain, there, today).reached)
    }

    @Test
    fun `a goal met before the plan began does not finish the plan`() {
        // Somebody who was 74.8 last winter, put it back on, and starts for 75 again.
        val history = listOf(
            WeightEntry(start.minusDays(180), 74.8f, EntrySource.MANUAL),
            WeightEntry(start.minusDays(90), 78.5f, EntrySource.HEALTH_CONNECT),
        ) + sampleEntries
        val dayOne = PlanMath.stats(samplePlan, history, start)
        assertFalse(dayOne.reached)
        assertNull(dayOne.reachedOn)
        assertEquals(0f, dayOne.progress, 0f)

        val later = PlanMath.stats(samplePlan, history, today)
        assertFalse(later.reached)
        assertEquals(43, (later.progress * 100).roundToInt())
        assertEquals(LocalDate.of(2026, 11, 10), later.projectedFinish)

        // Meeting it again inside the plan does, and from that day rather than
        // from the winter.
        val again = history + WeightEntry(today.plusDays(1), 74.9f, EntrySource.MANUAL)
        assertEquals(today.plusDays(1), PlanMath.stats(samplePlan, again, today.plusDays(9)).reachedOn)
    }

    @Test
    fun `no entries means no finish, whatever the numbers say`() {
        val generous = samplePlan.copy(startKg = 74f)
        assertFalse(PlanMath.stats(generous, emptyList(), today).reached)
    }

    // ---- the two endings ---------------------------------------------------

    @Test
    fun `a deadline that goes by unmet is a missed plan`() {
        // Followed to the end and 0.4 kg short on the day.
        val nearly = mornings(152) { 82.8f - it * 0.0487f }
        val stats = PlanMath.stats(samplePlan, nearly, LocalDate.of(2026, 12, 1))
        assertTrue(stats.targetDatePassed)
        assertTrue(stats.missed)
        assertFalse(stats.reached)
    }

    @Test
    fun `a plan cannot be missed and reached at once`() {
        val lapsed = samplePlan.copy(targetDate = LocalDate.of(2026, 8, 1))
        val arrived = sampleEntries.dropLast(1) + WeightEntry(today, 74.8f, EntrySource.MANUAL)
        val stats = PlanMath.stats(lapsed, arrived, today)
        assertTrue("late is still reached", stats.reached)
        assertFalse(stats.missed)
    }

    @Test
    fun `a live deadline is not missed, and neither is an open-ended plan`() {
        assertFalse(PlanMath.stats(samplePlan, sampleEntries, today).missed)
        val open = samplePlan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        assertFalse(PlanMath.stats(open, sampleEntries, today).missed)
    }

    @Test
    fun `the deadline day itself has not been missed`() {
        val nearly = mornings(152) { 82.8f - it * 0.0487f }
        val ends = samplePlan.targetDate!!
        assertFalse(PlanMath.stats(samplePlan, nearly, ends).missed)
        assertTrue(PlanMath.stats(samplePlan, nearly, ends.plusDays(1)).missed)
    }

    @Test
    fun `a plan with nothing logged against it lapses without an outcome`() {
        val lapsed = samplePlan.copy(targetDate = LocalDate.of(2026, 8, 1))
        val stats = PlanMath.stats(lapsed, emptyList(), today)
        assertTrue(stats.targetDatePassed)
        assertFalse("no data is not a failure", stats.missed)
    }

    // ---- starting a plan ---------------------------------------------------

    @Test
    fun `a plan cannot start until today has a weight`() {
        assertEquals(StartWeightNeed.ASK, PlanMath.startWeightNeed(emptyList(), today))
        val yesterdayOnly = listOf(WeightEntry(today.minusDays(1), 79.2f, EntrySource.MANUAL))
        assertEquals(StartWeightNeed.ASK, PlanMath.startWeightNeed(yesterdayOnly, today))
    }

    @Test
    fun `a weight entered by hand today starts the plan without a question`() {
        assertEquals(StartWeightNeed.READY, PlanMath.startWeightNeed(sampleEntries, today))
    }

    /**
     * The reported bug, in the domain: a record Health Connect supplied is not the
     * user saying what they weigh. It may be this morning's scale reading or another
     * app echoing a figure from weeks ago, so it is confirmed rather than assumed.
     */
    @Test
    fun `a synced weight for today is offered for confirmation, not taken`() {
        val synced = listOf(WeightEntry(today, 79.2f, EntrySource.HEALTH_CONNECT))
        assertEquals(StartWeightNeed.CONFIRM_SYNCED, PlanMath.startWeightNeed(synced, today))
        assertEquals(79.2f, PlanMath.todaysEntry(synced, today)!!.kg, 0.001f)
    }

    @Test
    fun `todays entry is only todays`() {
        assertNull(PlanMath.todaysEntry(sampleEntries, today.plusDays(1)))
        assertEquals(79.2f, PlanMath.todaysEntry(sampleEntries, today)!!.kg, 0.001f)
    }

    @Test
    fun `unit conversion rounds to one decimal in both units`() {
        assertEquals("79.2", Units.format(79.2f, WeightUnit.KG))
        assertEquals("174.6", Units.format(79.2f, WeightUnit.LB))
        assertEquals(79.2f, Units.fromDisplay(Units.toDisplay(79.2f, WeightUnit.LB), WeightUnit.LB), 0.01f)
    }

    // ---- how hard a plan asks somebody to work -----------------------------
    //
    // PLAN/03: the app used to accept a one-kilo week without comment and only
    // speak up on day five, once the *catch-up* rate had run past
    // MAX_ACTIONABLE_KCAL. The plan's own rate says the same thing on the morning
    // it is drawn, and does not move afterwards.

    private fun draft(kgToLose: Float, days: Long) = PlanMath.draftStats(
        today = start,
        startKg = 82.0f,
        targetKg = 82.0f - kgToLose,
        mode = PlanMode.BY_DATE,
        targetDate = start.plusDays(days),
        ratePerWeek = null,
    )

    /**
     * §5's own example, which must not be scolded. 7.4 kg over 152 days is about
     * 410 kcal a day — and note that this is *not* the 370 the home screen prints on
     * day 57. That one is [PlanStats.neededKcalRounded], the catch-up rate over the
     * 95 days left, and the two figures being different is the whole reason this
     * grade is measured on the plan's own rate: a draft has no catch-up to do.
     */
    @Test
    fun `the worked example is a steady pace`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, today)
        assertEquals("the plan's own rate", 410, stats.planKcalRounded)
        assertEquals("the catch-up rate, which Home prints", 370, stats.neededKcalRounded)
        assertEquals(PlanPace.STEADY, stats.pace)
    }

    /**
     * On the morning a plan is created the two figures are the same one, which is
     * what lets the editor quote a number the home screen will repeat that day:
     * nothing has been lost yet, so what is left over the days left *is* the plan's
     * own pace. They part company afterwards, and should.
     */
    @Test
    fun `the editor quotes the figure Home prints that morning`() {
        val draft = draft(kgToLose = 3f, days = 60)
        assertEquals(draft.planKcalRounded, draft.neededKcalRounded)
        assertTrue("and there is a figure to print", draft.hasKcal)
    }

    /** A kilo a week is about 1200 kcal a day, which is the case the ticket names. */
    @Test
    fun `a one-kilo week is steep from its first morning`() {
        val stats = draft(kgToLose = 1f, days = 7)
        assertEquals(1200, stats.planKcalRounded)
        assertEquals(PlanPace.STEEP, stats.pace)
        // And it says so on day zero, before anything has been logged against it.
        assertEquals(0, stats.daysSinceStart)
    }

    /** The plan's own rate does not move; the catch-up rate is what runs away. */
    @Test
    fun `the plan rate is the same figure on day one and day one hundred`() {
        val early = PlanMath.stats(samplePlan, sampleEntries, start.plusDays(1))
        // Half a kilo off the line all along: inside the band, so still running.
        val trailing = mornings(100) { 82.9f - it * 0.0487f }
        val late = PlanMath.stats(samplePlan, trailing, start.plusDays(100))
        assertEquals(early.planKcalRounded, late.planKcalRounded)
        assertTrue("the catch-up rate does move", late.neededKcalRounded > early.neededKcalRounded)
    }

    /** Both thresholds, from just under to just over. */
    @Test
    fun `the two thresholds are where PlanMath says they are`() {
        assertEquals(PlanPace.STEADY, PlanMath.pace(PlanMath.STEEP_KCAL))
        assertEquals(PlanPace.STEEP, PlanMath.pace(PlanMath.STEEP_KCAL + 10))
        assertEquals(PlanPace.STEEP, PlanMath.pace(PlanMath.MAX_ACTIONABLE_KCAL))
        assertEquals(PlanPace.OUT_OF_REACH, PlanMath.pace(PlanMath.MAX_ACTIONABLE_KCAL + 10))
    }

    /** Two kilos in three days is 5600 kcal a day: refused, not merely warned about. */
    @Test
    fun `a plan nobody could keep is out of reach`() {
        assertEquals(PlanPace.OUT_OF_REACH, draft(kgToLose = 2f, days = 3).pace)
    }

    /** An undated plan asks for no daily rate, so there is nothing to grade. */
    @Test
    fun `an open-ended plan is never steep`() {
        val stats = PlanMath.draftStats(
            today = start,
            startKg = 82.0f,
            targetKg = 70.0f,
            mode = PlanMode.NO_DEADLINE,
            targetDate = null,
            ratePerWeek = 0.5f,
        )
        assertEquals(0, stats.planKcalRounded)
        assertEquals(PlanPace.STEADY, stats.pace)
    }

    /**
     * The way out the editor offers has to actually work, or it is worse than no
     * suggestion at all: taking it must leave the plan inside the threshold.
     */
    @Test
    fun `the earliest workable date really is workable`() {
        listOf(0.5f, 1f, 2f, 5f, 7.4f, 20f).forEach { kg ->
            val date = PlanMath.earliestActionableDate(82.0f, 82.0f - kg, start)
            assertTrue("$kg kg: $date is not after the start", date.isAfter(start))
            val onIt = PlanMath.draftStats(
                today = start,
                startKg = 82.0f,
                targetKg = 82.0f - kg,
                mode = PlanMode.BY_DATE,
                targetDate = date,
                ratePerWeek = null,
            )
            assertNotEquals("$kg kg on $date is still refused", PlanPace.OUT_OF_REACH, onIt.pace)
            // And it is the *earliest*: a day sooner is not workable. (Where the
            // suggestion is the very next day the plan was never out of reach at
            // all, so there is nothing to be earlier than.)
            if (date.isAfter(start.plusDays(1))) {
                val dayBefore = PlanMath.draftStats(
                    today = start,
                    startKg = 82.0f,
                    targetKg = 82.0f - kg,
                    mode = PlanMode.BY_DATE,
                    targetDate = date.minusDays(1),
                    ratePerWeek = null,
                )
                assertEquals(
                    "$kg kg: ${date.minusDays(1)} would have done, so the suggestion is late",
                    PlanPace.OUT_OF_REACH,
                    dayBefore.pace,
                )
            }
        }
    }

    @Test
    fun `plausibility follows the 20 to 400 kg equivalent range`() {
        assertTrue(Units.isPlausible(79.2f, WeightUnit.KG))
        assertFalse(Units.isPlausible(19f, WeightUnit.KG))
        assertFalse(Units.isPlausible(401f, WeightUnit.KG))
        assertTrue(Units.isPlausible(174.6f, WeightUnit.LB))
        assertFalse(Units.isPlausible(40f, WeightUnit.LB))
    }

    // ---- the plan that replaces a stopped one ------------------------------

    private fun stoppedOn(day: Int, plan: Plan = samplePlan, kg: (Int) -> Float): PlanStats {
        val stats = PlanMath.stats(plan, mornings(day, kg), start.plusDays(day.toLong()))
        assertTrue("the fixture is a stopped plan", stats.stopped)
        return stats
    }

    @Test
    fun `the band and the week are both exact`() {
        fun off(kg: Float, days: Int) = PlanMath.stats(
            samplePlan,
            // On the line until day 50, then [kg] over it.
            mornings(50 + days) { PlanMath.planKgAt(samplePlan, it) + if (it > 50) kg else 0f },
            start.plusDays(50L + days),
        ).state
        assertEquals("on the edge of the band is inside it", PlanState.RUNNING, off(0.6f, 20))
        assertEquals("six days are not a week", PlanState.RUNNING, off(0.7f, 6))
        assertEquals(PlanState.STOPPED, off(0.7f, 7))
        assertEquals("far ahead is not lost", PlanState.RUNNING, off(-3f, 20))
    }

    @Test
    fun `one morning inside the band picks a stopped plan up again`() {
        val far = mornings(60) { PlanMath.planKgAt(samplePlan, it) + if (it > 40) 1f else 0f }
        val day61 = start.plusDays(61)
        assertTrue(PlanMath.stats(samplePlan, far, day61).stopped)
        val back = far + WeightEntry(day61, PlanMath.planKgAt(samplePlan, 61) + 0.5f, EntrySource.MANUAL)
        val stats = PlanMath.stats(samplePlan, back, day61)
        assertEquals(PlanState.RUNNING, stats.state)
        assertTrue(stats.hasRate)
    }

    @Test
    fun `an open-ended plan has no line to lose`() {
        val open = samplePlan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        assertEquals(PlanState.RUNNING, PlanMath.stats(open, mornings(90) { 84f }, start.plusDays(90)).state)
    }

    @Test
    fun `a gain plan stops on its own wrong side`() {
        val gain = samplePlan.copy(startKg = 60f, targetKg = 67.4f)
        assertTrue(PlanMath.stats(gain, mornings(40) { 60f }, start.plusDays(40)).stopped)
        assertFalse(PlanMath.stats(gain, mornings(40) { 60f + it * 0.1f }, start.plusDays(40)).stopped)
    }

    @Test
    fun `the suggestion keeps the goal and starts from here`() {
        val stats = stoppedOn(57) { 82.4f - it * 0.036f }
        val next = stats.suggestion!!
        assertEquals(today, next.plan.startDate)
        assertEquals(stats.currentKg, next.plan.startKg, 0f)
        assertEquals(75.0f, next.plan.targetKg, 0f)
        assertEquals(PlanMode.BY_DATE, next.plan.mode)
        assertEquals("their own quarter of a kilo a week", PaceBasis.OWN, next.basis)
        assertEquals(0.25f, PlanMath.stats(next.plan, emptyList(), today).planRatePerDay * 7f, 0.01f)
    }

    @Test
    fun `the suggestion is never steep, never faster than before and never endless`() {
        // Nothing lost at all: a gentle pace rather than a projection of zero.
        val stalled = stoppedOn(40) { 82.4f }.suggestion!!
        assertEquals(PaceBasis.GENTLER, stalled.basis)
        assertEquals(0.25f, PlanMath.stats(stalled.plan, emptyList(), today).planRatePerDay * 7f, 0.01f)

        // A plan of a kilo and a half a week, kept at 1.2: slower than was asked and
        // still steep, so the offer comes down to where steep begins.
        val crash = samplePlan.copy(targetDate = start.plusDays(35))
        val steep = stoppedOn(30, crash) { 82.4f - it * 0.171f }.suggestion!!
        val graded = PlanMath.stats(steep.plan, emptyList(), steep.plan.startDate)
        assertEquals(PlanPace.STEADY, graded.pace)

        // A plan already slower than the gentle pace is not sped up.
        val slow = samplePlan.copy(targetKg = 78.4f, targetDate = start.plusDays(200))
        val same = stoppedOn(60, slow) { 82.4f }.suggestion!!
        assertEquals(PaceBasis.SAME, same.basis)
        assertEquals(0.14f, PlanMath.stats(same.plan, emptyList(), today).planRatePerDay * 7f, 0.01f)
    }

    @Test
    fun `a plan fixed by its pace is offered another one fixed by its pace`() {
        val paced = samplePlan.copy(mode = PlanMode.AT_PACE, targetDate = null, ratePerWeek = 0.5f)
        val next = stoppedOn(57, paced) { 82.4f - it * 0.05f }.suggestion!!.plan
        assertEquals(PlanMode.AT_PACE, next.mode)
        assertNull(next.targetDate)
        assertEquals(0.35f, next.ratePerWeek!!, 0.001f)
    }

    // ---- figures that follow the state ---------------------------------------

    /**
     * Past its date with the fitted line across the goal and the readings short of it,
     * a missed plan said "On pace: tomorrow", every day.
     */
    @Test
    fun `a missed plan projects no finish`() {
        val entries = (0..50).map { WeightEntry(start.plusDays(it.toLong()), 82.4f - it * 0.14f, EntrySource.MANUAL) }
        val plan = samplePlan.copy(targetDate = start.plusDays(50))
        assertNotNull(PlanMath.stats(plan, entries, start.plusDays(49)).projectedFinish)
        val missed = PlanMath.stats(plan, entries, start.plusDays(57))
        assertEquals(PlanState.MISSED, missed.state)
        assertNull(missed.projectedFinish)
    }

    @Test
    fun `a second weigh-in on the first day moves the start`() {
        assertEquals(82.9f, PlanMath.startedFrom(samplePlan, 82.9f)!!.startKg, 0.001f)
    }

    /** 74.8 over 75.5 turned a plan down to 75.0 into a plan to gain 0.2 kg. */
    @Test
    fun `a second weigh-in never makes it a different plan`() {
        val nearly = samplePlan.copy(startKg = 75.5f)
        assertNull("past the goal", PlanMath.startedFrom(nearly, 74.8f))
        assertNull("on the goal", PlanMath.startedFrom(nearly, 75.0f))
        val month = samplePlan.copy(targetDate = start.plusDays(35))
        assertNull("out of reach by the date", PlanMath.startedFrom(month, 84.4f))
    }

    /** An edit keeps the first day, so the new line runs through weeks already lived. */
    @Test
    fun `an edit that would end the plan on the spot is noticed`() {
        val daily = (0..57).map { WeightEntry(start.plusDays(it.toLong()), 82.4f - it * 0.056f, EntrySource.MANUAL) }
        fun over(plan: Plan) = PlanMath.overOnceSaved(plan, samplePlan, daily, today)
        assertFalse("half a kilo further is the same plan", over(samplePlan.copy(targetKg = 74.5f)))
        assertTrue("eight weeks short of 65.0's line", over(samplePlan.copy(targetKg = 65f)))
        val pace = samplePlan.edited(80f, PlanMode.AT_PACE, samplePlan.targetDate, 0.5f)
        assertNull("a pace has no date of its own", pace.targetDate)
        assertTrue("2.4 kg at half a kilo a week ended on day 34", over(pace.copy(targetKg = 79f)))
    }

    /** One light morning, and a goal eased to it: saved, it showed the trophy. */
    @Test
    fun `an edit to a goal already touched starts again from today`() {
        val eased = samplePlan.copy(targetKg = 79f)
        fun over(vararg kg: Pair<Int, Float>) = PlanMath.overOnceSaved(
            eased, samplePlan, kg.map { (day, at) -> WeightEntry(start.plusDays(day.toLong()), at, EntrySource.MANUAL) }, today,
        )
        assertTrue("touched on day 50 and over it again", over(50 to 78.9f, 57 to 79.2f))
        assertFalse("never touched", over(50 to 79.3f, 57 to 79.2f))
        assertFalse("met today, so the trophy is right", over(50 to 79.3f, 57 to 78.9f))
    }

    /** At 76.4 on a plan from 75.6 down to 75.0, 76.0 is a goal to lose to, not one gained. */
    @Test
    fun `an edit that turns the plan round into a goal met starts again from today`() {
        val before = samplePlan.copy(startKg = 75.6f, startDate = today.minusDays(5))
        fun over(target: Float, kg: Float) = PlanMath.overOnceSaved(
            before.copy(targetKg = target), before, listOf(WeightEntry(today, kg, EntrySource.MANUAL)), today,
        )
        assertTrue(over(76f, 76.4f))
        assertFalse("a gain still to make", over(78f, 76.4f))
        assertFalse("the same way, and met", over(75.2f, 75.1f))
    }

    /** The last weight known was 75.6, and this morning is 74.7: no longer a plan to lose. */
    @Test
    fun `a plan started from the other side of its goal is noticed`() {
        assertFalse(PlanMath.turnsRound(75.6f, 75.4f, 75f))
        assertTrue("past it", PlanMath.turnsRound(75.6f, 74.7f, 75f))
        assertTrue("back over an old goal", PlanMath.turnsRound(74.8f, 77.5f, 75f))
        assertFalse("asked, and tapped again", PlanMath.turnsRound(77.5f, 77.5f, 75f))
        assertFalse("no weight was known", PlanMath.turnsRound(null, 90f, 85f))
    }

    /** The card names the day the plan ran to, so the figure beside it is that day's. */
    @Test
    fun `how short a plan ended does not change with what is weighed later`() {
        val end = samplePlan.targetDate!!
        fun short(vararg after: Pair<Long, Float>) = PlanMath.stats(
            samplePlan,
            listOf(WeightEntry(end.minusDays(1), 75.5f, EntrySource.MANUAL)) +
                after.map { (days, kg) -> WeightEntry(end.plusDays(days), kg, EntrySource.MANUAL) },
            end.plusDays(19),
        )
        assertEquals(PlanState.MISSED, short().state)
        assertEquals(0.5f, short().endedShortKg, 0.001f)
        assertEquals(0.5f, short(19L to 76.4f).endedShortKg, 0.001f)
        assertEquals("what is left is today's", 1.4f, short(19L to 76.4f).leftKg, 0.001f)
    }

    // ---- the weekly change --------------------------------------------------

    @Test
    fun `the first weekly changes are not scaled up`() {
        // One heavy morning, then a kilogram less on every one after it.
        fun changeOn(day: Int) = PlanMath.stats(
            samplePlan, mornings(day) { if (it == 0) 82.4f else 81.4f }, start.plusDays(day.toLong()),
        ).weekChangeKg

        assertNull("no week before this one yet", changeOn(6))
        assertEquals("no more than was ever lost", 1.0f, changeOn(7)!!, 0.001f)
        assertEquals(0.5f, changeOn(8)!!, 0.001f)
    }

    @Test
    fun `weeks further apart than a week are scaled down to one`() {
        val sparse = listOf(
            WeightEntry(today.minusDays(10), 80.2f, EntrySource.MANUAL),
            WeightEntry(today, 79.2f, EntrySource.MANUAL),
        )
        assertEquals(0.7f, PlanMath.stats(samplePlan, sparse, today).weekChangeKg!!, 0.001f)
    }

    /** Two averages turn about half a week after the weight does, which is why it is "vs last week". */
    @Test
    fun `a turn shows in the weekly change after a few days`() {
        fun changeOn(day: Int) = PlanMath.stats(
            samplePlan, mornings(day) { if (it <= 20) 82.4f - it * 0.1f else 80.4f + (it - 20) * 0.1f },
            start.plusDays(day.toLong()),
        ).weekChangeKg!!

        assertEquals(0.7f, changeOn(20), 0.001f)
        assertTrue("three days on, still a loss: ${changeOn(23)}", changeOn(23) > 0f)
        assertTrue("a week on, a gain: ${changeOn(28)}", changeOn(28) < 0f)
        assertEquals(-0.7f, changeOn(33), 0.001f)
    }

    // ---- what a plan needs, and where it lands ------------------------------

    @Test
    fun `a week needs seven times a day`() {
        val stats = PlanMath.stats(samplePlan, sampleEntries, today)
        assertEquals(4.2f / 95 * 7, stats.neededPerWeek, 0.0005f)
        assertEquals(stats.neededPerDay * 7, stats.neededPerWeek, 1e-6f)
        assertEquals("over", 0f, PlanMath.stats(samplePlan, sampleEntries, start.plusDays(120)).neededPerWeek, 0f)
    }

    /** 60.0 to 68.0 kg over the same days: the line is at 63.0 kg on day 57. */
    private val gainPlan = samplePlan.copy(startKg = 60f, targetKg = 68f)

    private fun gain(kg: Float) = listOf(
        WeightEntry(start, 60f, EntrySource.MANUAL),
        WeightEntry(today, kg, EntrySource.MANUAL),
    )

    @Test
    fun `a gain plan is projected like one to lose`() {
        // 4.0 kg in 57 days and 4.0 kg to go.
        val stats = PlanMath.stats(gainPlan, gain(64f), today)
        assertEquals(today.plusDays(57), stats.projectedFinish)
        val losing = PlanMath.stats(gainPlan, mornings(8) { 60f - it * 0.02f }, start.plusDays(8))
        assertEquals(Outlook.MOVING_AWAY, losing.outlook)
    }

    @Test
    fun `a gain plan that stopped is offered a slower gain`() {
        val behind = PlanMath.stats(gainPlan, mornings(57) { 60f + it * 0.038f }, today)
        assertTrue(behind.stopped)
        val suggested = behind.suggestion!!
        assertEquals("the goal is theirs", 68f, suggested.plan.targetKg, 0f)
        assertEquals("from today's weight", 62.166f, suggested.plan.startKg, 0.001f)
        assertEquals(PaceBasis.OWN, suggested.basis)
        assertEquals("5.83 kg at 0.27 a week", today.plusDays(152), PlanMath.targetDate(suggested.plan))
    }

    @Test
    fun `an undated plan has a projected finish too`() {
        val open = samplePlan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        assertEquals(LocalDate.of(2026, 11, 10), PlanMath.stats(open, sampleEntries, today).projectedFinish)
    }

    @Test
    fun `a finish more than ten years away is not a date`() {
        val open = samplePlan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        fun lost(kg: Float) = PlanMath.stats(
            open, listOf(sampleEntries.first(), WeightEntry(today, 82.4f - kg, EntrySource.MANUAL)), today,
        )
        // 7.28 kg at 0.0021 a day is 3458 days, 7.32 kg at 0.0014 a day is 5216.
        assertEquals(Outlook.LANDS, lost(0.12f).outlook)
        assertEquals(Outlook.TOO_FAR, lost(0.08f).outlook)
        assertNull(lost(0.08f).projectedFinish)
    }

    @Test
    fun `why there is no projected finish`() {
        fun outlook(day: Int, kg: (Int) -> Float) =
            PlanMath.stats(samplePlan, mornings(day, kg), start.plusDays(day.toLong())).outlook

        assertEquals("1.8 kg in four days", Outlook.TOO_FEW_READINGS, outlook(4) { 82.4f - it * 0.45f })
        assertEquals(Outlook.STANDING_STILL, outlook(10) { 82.4f })
        assertEquals("50 g a week is not a direction", Outlook.STANDING_STILL, outlook(10) { 82.4f + it * 0.005f })
        assertEquals(Outlook.MOVING_AWAY, outlook(8) { 82.4f + it * 0.05f })
        assertEquals(Outlook.LANDS, outlook(8) { 82.4f - it * 0.05f })
        assertEquals("stopped", Outlook.OVER, outlook(30) { 82.4f })
        assertEquals("reached", Outlook.OVER, outlook(8) { 82.4f - it })
    }

    /** All of it is on LocalDate, which has no hours to lose. This says so. */
    @Test
    fun `a leap day and the change of the clocks are days like any other`() {
        fun plan(from: String, to: String) =
            samplePlan.copy(startDate = LocalDate.parse(from), targetDate = LocalDate.parse(to))
        assertEquals("2028 has a 29 February", 3, PlanMath.spanDays(plan("2028-02-27", "2028-03-01")))
        assertEquals("2027 has not", 2, PlanMath.spanDays(plan("2027-02-27", "2027-03-01")))
        val leap = plan("2028-02-27", "2028-03-02")
        assertEquals("a quarter of the way", 80.55f, PlanMath.planKgAt(leap, 1), 0.001f)
        assertEquals("half way on the leap day", 78.7f, PlanMath.stats(leap, emptyList(), LocalDate.of(2028, 2, 29)).planKgToday, 0.001f)
        // Europe puts the clocks back on 2026-10-25 and forward on 2027-03-28.
        assertEquals(2, PlanMath.spanDays(plan("2026-10-24", "2026-10-26")))
        assertEquals(2, PlanMath.spanDays(plan("2027-03-27", "2027-03-29")))
    }

    // ---- what is left of an ending ------------------------------------------

    @Test
    fun `the days a goal took end on the day it was met`() {
        val met = sampleEntries.take(1) + WeightEntry(today, 75f, EntrySource.MANUAL)
        assertEquals(57, PlanMath.stats(samplePlan, met, today).daysToReach)
        assertEquals("opened ten days later", 57, PlanMath.stats(samplePlan, met, today.plusDays(10)).daysToReach)
        assertNull(PlanMath.stats(samplePlan, sampleEntries, today).daysToReach)
        val atOnce = listOf(WeightEntry(start, 74.9f, EntrySource.MANUAL))
        assertEquals("a day at least", 1, PlanMath.stats(samplePlan, atOnce, start).daysToReach)
    }

    @Test
    fun `an ending that did not happen after all is forgotten`() {
        val shown = AppSettings(celebratedPlanKey = samplePlan.key, missedPlanKey = samplePlan.key)
        fun after(kg: Float, on: LocalDate) = shown.withoutEndingsUndone(
            PlanMath.stats(samplePlan, sampleEntries.take(1) + WeightEntry(today, kg, EntrySource.MANUAL), on),
        )
        // 62.0 kg was somebody else's, and the day was corrected to 79.2.
        assertNull(after(79.2f, today).celebratedPlanKey)
        assertEquals("still reached", samplePlan.key, after(74.8f, today).celebratedPlanKey)
        // "Time is up" on a phone whose clock had run ahead.
        assertNull(after(79.2f, today).missedPlanKey)
        assertEquals("told once is enough", samplePlan.key, after(79.2f, start.plusDays(160)).missedPlanKey)
    }

    @Test
    fun `an ending of another plan is left alone`() {
        val older = samplePlan.copy(startDate = start.minusYears(1)).key
        val shown = AppSettings(celebratedPlanKey = older, missedPlanKey = older)
        assertEquals(shown, shown.withoutEndingsUndone(PlanMath.stats(samplePlan, sampleEntries, today)))
    }

    @Test
    fun `a goal the weight has left by more than the band is not being held`() {
        fun now(kg: Float) = PlanMath.stats(
            samplePlan,
            listOf(
                sampleEntries.first(),
                WeightEntry(today, 75f, EntrySource.MANUAL),
                WeightEntry(today.plusDays(1), kg, EntrySource.MANUAL),
            ),
            today.plusDays(1),
        )
        assertFalse(now(74f).regained)
        assertFalse(now(75.4f).regained)
        assertFalse("0.6 kg is still in the band", now(75.6f).regained)
        assertTrue(now(75.7f).regained)
        assertTrue("and it was reached all the same", now(81f).reached)
    }
}
