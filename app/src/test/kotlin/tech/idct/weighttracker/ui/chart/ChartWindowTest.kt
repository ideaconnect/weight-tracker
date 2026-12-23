package tech.idct.weighttracker.ui.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.ChartScale
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.Win
import java.time.LocalDate

/**
 * Which days a chart shows, and which it opens on.
 *
 * The §5 worked example unless a test says otherwise: 82.4 kg to 75.0 kg in 152 days,
 * today day 57, weighed every morning and on the line.
 */
class ChartWindowTest {

    private val start = LocalDate.of(2026, 7, 2)
    private val span = 152
    private val today = 57

    private fun frame(
        today: Int = this.today,
        span: Int = this.span,
        startKg: Float = 82.4f,
        targetKg: Float = 75.0f,
        /** The day the trend lands on; null for none. */
        finish: Int? = null,
        /** Readings besides the daily ones, as day to weight. */
        extra: List<Pair<Int, Float>> = emptyList(),
        /** An undated plan loses this much a day. */
        perDay: Float? = null,
    ): ChartFrame {
        val dated = perDay == null
        val plan = Plan(
            startDate = start,
            startKg = startKg,
            targetKg = targetKg,
            mode = if (dated) PlanMode.BY_DATE else PlanMode.NO_DEADLINE,
            targetDate = if (dated) start.plusDays(span.toLong()) else null,
            ratePerWeek = null,
        )
        val daily = (0..today).map { day ->
            day to if (dated) PlanMath.planKgAt(plan, day) else startKg - day * perDay!!
        }
        val entries = (daily + extra).sortedBy { it.first }.map { (day, kg) ->
            WeightEntry(start.plusDays(day.toLong()), kg, EntrySource.MANUAL)
        }
        val stats = PlanMath.stats(plan, entries, start.plusDays(today.toLong()))
        return ChartFrame(
            stats.copy(projectedFinish = finish?.let { start.plusDays(it.toLong()) }),
            entries,
        )
    }

    private fun ChartFrame.plan() = window(ChartRange.PLAN)

    // ---- the whole plan -----------------------------------------------------

    /**
     * The plan chip frames the plan, start to finish. It used to open on the road ahead
     * — today at the left edge — which made a chart that never appeared to move.
     */
    @Test
    fun `the plan chip shows the whole plan`() {
        val win = frame().plan()
        assertEquals("the plan's first day is in view", -2f, win.x0, 0.001f)
        assertTrue("the target date is in view", win.x1 >= span)
        assertTrue("with a margin, not welded to the edge", win.x1 <= span + 8f)
    }

    /** And today is inside it, which is what the status-coloured marker needs. */
    @Test
    fun `today is inside the plan window on every day of the plan`() {
        for (day in 0..span) assertTrue("day $day", day in frame(today = day).plan())
    }

    /** The window is the same one every day, so the marker moving is the change. */
    @Test
    fun `the window does not move while the plan runs`() {
        assertEquals(frame(today = 10).plan(), frame(today = 100).plan())
    }

    /** A plan whose deadline has gone by still shows where it got to. */
    @Test
    fun `a lapsed plan keeps today in view`() {
        val win = frame(today = span + 30).plan()
        assertTrue(span + 30 in win)
        assertEquals(-2f, win.x0, 0.001f)
    }

    /** Pre-plan history is not framed, but it is still reachable by panning. */
    @Test
    fun `history from before the plan is outside the window and inside the bounds`() {
        val frame = frame(extra = listOf(-40 to 84f))
        assertTrue("the bounds reach back", -40 in frame.bounds)
        assertFalse("the window does not", -40 in frame.plan())
    }

    /** An undated plan has no finish to reach, so it keeps the bounds' right edge. */
    @Test
    fun `an open-ended plan runs to the edge of its bounds`() {
        val frame = frame(perDay = 0.05f)
        assertEquals(frame.bounds.x1, frame.plan().x1, 0.001f)
    }

    /**
     * One row stamped 2036, by a phone that booted before the network gave it the time,
     * used to stretch the bounds over ten years.
     */
    @Test
    fun `a reading from the future is no part of the picture`() {
        val clean = frame()
        val dirty = frame(extra = listOf(3500 to 60f))
        assertEquals(clean.bounds, dirty.bounds)
        assertEquals(today, dirty.readings.last().first)
        assertEquals(clean.weights(clean.plan()), dirty.weights(dirty.plan()))
    }

    // ---- what it opens on ---------------------------------------------------

    /** Up to twelve kilograms the whole plan can be read, on every day of it. */
    @Test
    fun `a plan that fits is opened whole`() {
        for (day in 0..span) assertEquals("day $day", ChartRange.PLAN, frame(today = day).opening)
        assertEquals(ChartRange.PLAN, frame(startKg = 87f, targetKg = 75f).opening)
    }

    /** From 30 kg away the band is two pixels tall, so the chart opens on what is near. */
    @Test
    fun `a far goal is opened on the last ninety days`() {
        val frame = frame(today = 120, span = 365, startKg = 110f, targetKg = 80f)
        assertEquals(ChartRange.D90, frame.opening)
        val win = frame.window(frame.opening)
        assertTrue("today is in view", 120 in win)
        assertFalse("the goal is not", frame.weights(win).goal)
        assertTrue("and the whole plan is one chip away", 365 in frame.plan())
        assertTrue(frame.weights(frame.plan()).goal)
    }

    /** A steep plan covers too many kilograms in ninety days as well. */
    @Test
    fun `a steep far goal is opened on the last thirty days`() {
        assertEquals(ChartRange.D30, frame(today = 60, span = 180, startKg = 120f, targetKg = 90f).opening)
    }

    /** The first weeks of a year-long plan are a dot in the corner of it. */
    @Test
    fun `a long light plan is opened whole once enough of it has gone by`() {
        fun on(day: Int) = frame(today = day, span = 365, startKg = 85f, targetKg = 77f).opening
        assertEquals(ChartRange.D90, on(20))
        assertEquals(ChartRange.PLAN, on(120))
    }

    /**
     * What the rule is for, said in the figure it protects: whichever window a plan
     * opens on, the 1.2 kg the band spans is at least a fifteenth of its height.
     */
    @Test
    fun `the band is still a band on whatever a plan opens on`() {
        for (kg in 2..60) for (weeks in 4..150 step 7) {
            val days = weeks * 7
            // The steepest plan the editor accepts.
            if (kg * PlanMath.KCAL_PER_KG / days > PlanMath.MAX_ACTIONABLE_KCAL) continue
            for (day in listOf(0, days / 5, days / 2, days)) {
                val frame = frame(today = day, span = days, startKg = 70f + kg, targetKg = 70f)
                val weights = frame.weights(frame.window(frame.opening))
                val share = 2 * PlanMath.TOLERANCE_KG / (weights.hi - weights.lo)
                assertTrue("$kg kg in $weeks weeks, day $day: $share", share >= 1f / 15f)
            }
        }
    }

    /** The launcher and the app open on the same days, the margins apart. */
    @Test
    fun `a widget draws the window the app opens on`() {
        val near = frame()
        assertEquals(Win(0f, span.toFloat()), near.sparkline)
        val far = frame(today = 120, span = 365, startKg = 110f, targetKg = 80f)
        assertEquals(far.window(ChartRange.D90), far.sparkline)
    }

    // ---- the day chips ------------------------------------------------------

    /**
     * N days back from today, with a short lead, and never further back than there is
     * anything to draw: "90d" on day 57 opens on 59 days, not on a month of empty plot.
     */
    @Test
    fun `the day chips end just after today`() {
        val frame = frame()
        listOf(ChartRange.D7, ChartRange.D30, ChartRange.D90).forEach { range ->
            val win = frame.window(range)
            assertTrue("${range.label} must show today", today in win)
            assertTrue("${range.label} must lead past today", win.x1 > today)
            assertTrue("${range.label} is too wide", win.width <= range.days!! + 0.001f)
            assertTrue("${range.label} must not reach before the plan", win.x0 >= frame.bounds.x0)
        }
        // A young plan cannot fill a long range; an old one can.
        assertEquals(90f, frame(today = 140).window(ChartRange.D90).width, 0.001f)
    }

    // ---- the trend's landing ------------------------------------------------
    //
    // §6's two answers are the target date and the date the weights are actually
    // heading for, and the chart exists to put them side by side. How far it reaches
    // for the second is ChartScale.framedEnd's rule: see ChartScaleTest.

    /** A landing a fortnight past the target is inside the window, with room to label it. */
    @Test
    fun `a landing near the target date is framed`() {
        val win = frame(finish = span + 14).plan()
        assertTrue("with a margin, not welded to the edge", win.x1 >= span + 14 + 2f)
        assertEquals("and the plan's first day has not moved", -2f, win.x0, 0.001f)
    }

    /** One past the cap is not, and the plan keeps the frame it had. */
    @Test
    fun `a landing beyond the cap is left to run off the edge`() {
        val far = span + ChartScale.PROJECTION_LEAD_DAYS + 1
        assertFalse("the landing is out of view", far in frame(finish = far).plan())
        assertEquals("the frame is the plan's own", frame().plan(), frame(finish = far).plan())
    }

    /** The bounds are the pan limits, so a window past them would be clamped back. */
    @Test
    fun `the bounds hold every framed landing`() {
        for (finish in span..(span + ChartScale.PROJECTION_LEAD_DAYS + 10)) {
            val frame = frame(finish = finish)
            assertTrue("finish $finish", frame.plan().x1 <= frame.bounds.x1 + 0.001f)
        }
    }

    /** A short plan cannot afford three weeks: it must still fill half the picture. */
    @Test
    fun `a short plan does not stretch to a far landing`() {
        val short = 14
        assertEquals(
            "the frame is the plan's own",
            frame(today = 7, span = short).plan(),
            frame(today = 7, span = short, finish = short + 70).plan(),
        )
        assertTrue("ten days out is framed", short + 10 in frame(today = 7, span = short, finish = short + 10).plan())
    }

    /** Past the deadline the reach is measured from today, the end the plan now has. */
    @Test
    fun `a lapsed plan frames a landing ahead of today`() {
        val late = span + 30
        val win = frame(today = late, finish = late + 10).plan()
        assertEquals(-2f, win.x0, 0.001f)
        assertTrue("today is still in view", late in win)
        assertTrue("and so is the landing", late + 10 in win)
        val far = frame(today = late, finish = late + ChartScale.PROJECTION_LEAD_DAYS + 1)
        assertEquals("beyond it the frame is the plan's own", frame(today = late).plan(), far.plan())
    }

    /** Day chips frame the days they name; the landing is the Plan chip's business. */
    @Test
    fun `the day chips are unmoved by the landing`() {
        listOf(ChartRange.D7, ChartRange.D30, ChartRange.D90).forEach { range ->
            assertEquals(range.label, frame().window(range), frame(finish = span + 7).window(range))
        }
    }

    /** The dotted line ends on the goal's level, so that level has to be on the scale. */
    @Test
    fun `a trend that lands early brings the goal's weight into view`() {
        val frame = frame(today = 140, finish = 142)
        val win = frame.window(ChartRange.D30)
        assertFalse("the target date is out of view", span in win)
        assertEquals(75.0f, frame.weights(win).lo, 0.001f)
        assertFalse("and so is the finish", frame.weights(win).goal)
    }

    // ---- the weights --------------------------------------------------------

    /** On a whole loss plan the goal is the floor, so it sits on the axis. */
    @Test
    fun `the floor is the lowest weight drawn`() {
        val frame = frame()
        val weights = frame.weights(frame.plan())
        assertEquals(75.0f, weights.lo, 0.001f)
        assertEquals(82.4f + PlanMath.TOLERANCE_KG, weights.hi, 0.001f)
        assertTrue(weights.goal)
    }

    /**
     * Ahead of a loss plan the trend runs under the readings and the plan line both. Left
     * off the scale it was clipped at the axis, on the home chart and on every widget.
     */
    @Test
    fun `the trend is on the scale of a window that stops short of the goal`() {
        // Losing 0.1 kg a day against a plan that asks for 0.082.
        val plan = Plan(start, 110f, 80f, PlanMode.BY_DATE, start.plusDays(365), null)
        val entries = (0..120).map { WeightEntry(start.plusDays(it.toLong()), 110f - it * 0.1f, EntrySource.MANUAL) }
        val frame = ChartFrame(PlanMath.stats(plan, entries, start.plusDays(120)), entries)
        val win = frame.sparkline
        assertFalse("the goal is out of view", frame.weights(win).goal)
        assertEquals("98.0 kg today and 11 days further on", 96.9f, frame.weights(win).lo, 0.05f)
        assertEquals("the floor is the lowest line", frame.lines(win).start, frame.weights(win).lo, 0.001f)
    }

    /** Past the target date it said "75.0 goal →" over a plan line already lying on 75.0. */
    @Test
    fun `a goal behind today is not further on`() {
        val frame = frame(today = span + 30)
        val win = frame.window(ChartRange.D7)
        assertFalse("the target date is out of view", span in win)
        assertTrue(frame.weights(win).goal)
    }

    /** An undated goal has no day to be out of view on, so weight decides. */
    @Test
    fun `an undated goal is shown while the readings can still be read beside it`() {
        fun goal(target: Float) = frame(startKg = 100f, targetKg = target, perDay = 0.05f)
            .let { it.weights(it.window(it.opening)).goal }
        assertTrue(goal(92f))
        assertFalse(goal(60f))
    }

    // ---- the line and the edges ---------------------------------------------

    /** The line reaches both edges, and its height there is on the scale. */
    @Test
    fun `a window between two readings still holds the line`() {
        val plan = Plan(start, 82.4f, 75.0f, PlanMode.BY_DATE, start.plusDays(152), null)
        val entries = listOf(0 to 95f, 40 to 85f).map { (day, kg) ->
            WeightEntry(start.plusDays(day.toLong()), kg, EntrySource.MANUAL)
        }
        val frame = ChartFrame(PlanMath.stats(plan, entries, start.plusDays(41)), entries)
        val win = Win(10f, 20f)
        assertEquals(listOf(0, 40), frame.readingsAround(win).map { it.first })
        assertEquals("95 kg falling 0.25 kg a day, on day 10", 92.5f, frame.weights(win).hi, 0.001f)
    }

    /** What the goal's label stands clear of: it used to cover the last reading. */
    @Test
    fun `the lines a label must clear are the readings, the plan and the trend`() {
        // On the plan's line all the way to day 140, and a trend that lands early.
        val frame = frame(today = 140, finish = 146)
        val plan = PlanMath.planKgAt(Plan(start, 82.4f, 75.0f, PlanMode.BY_DATE, start.plusDays(152), null), 135)
        val lines = frame.lines(Win(135f, 154f))
        assertEquals("the plan and the readings at the left edge", plan, lines.endInclusive, 0.06f)
        assertEquals("the trend and the plan on the goal", 75.0f, lines.start, 0.001f)
        // Past the last reading only the plan and the trend are left.
        assertTrue(frame.lines(Win(143f, 154f)).endInclusive < 75.5f)
    }

    /** A window is never wider than the bounds, nor narrower than three days. */
    @Test
    fun `clamping keeps a window inside the bounds`() {
        val frame = frame()
        val limits = frame.bounds
        assertEquals(limits, frame.clamp(Win(-500f, 500f)))
        assertEquals(ChartFrame.MIN_WINDOW_DAYS, frame.clamp(Win(20f, 20.5f)).width, 0.001f)
        assertEquals(limits.x1, frame.clamp(Win(limits.x1 - 1f, limits.x1 + 9f)).x1, 0.001f)
    }
}
