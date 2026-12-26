package tech.idct.weighttracker.ui.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.ChartLayer.BAND
import tech.idct.weighttracker.domain.ChartLayer.GOAL
import tech.idct.weighttracker.domain.ChartLayer.PLAN
import tech.idct.weighttracker.domain.ChartLayer.TODAY
import tech.idct.weighttracker.domain.ChartLayer.TREND
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.ChartScale
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.Point
import tech.idct.weighttracker.domain.WeightSpan
import tech.idct.weighttracker.domain.Win

/** Which days a chart shows, which it opens on, and what it has to hold there. */
class ChartWindowTest {

    private val start = firstDay
    private val span = 152
    private val today = 57

    private fun frame(
        today: Int = this.today,
        span: Int = this.span,
        startKg: Float = 82.4f,
        targetKg: Float = 75.0f,
        finish: Int? = null,
        windowDp: Float = 411f,
    ) = frameOf(today, span, startKg, targetKg, finish, windowDp = windowDp)

    /** A plan without a date that loses [perDay], weighed every morning. */
    private fun undated(today: Int, startKg: Float, targetKg: Float, perDay: Float) =
        frameOf(today, span = null, startKg, targetKg, readings = (0..today).map { it to startKg - it * perDay })

    private fun onTheLine(day: Int) =
        PlanMath.planKgAt(Plan(start, 82.4f, 75.0f, PlanMode.BY_DATE, start.plusDays(152), null), day)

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
        val frame = frameOf(readings = listOf(-40 to 84f) + (0..today).map { it to onTheLine(it) })
        assertTrue("the bounds reach back", -40 in frame.bounds)
        assertFalse("the window does not", -40 in frame.plan())
    }

    /** An undated plan has no finish to reach, so it keeps the bounds' right edge. */
    @Test
    fun `an open-ended plan runs to the edge of its bounds`() {
        val frame = undated(today, 82.4f, 75.0f, perDay = 0.05f)
        assertEquals(frame.bounds.x1, frame.plan().x1, 0.001f)
    }

    /**
     * One row stamped 2036, by a phone that booted before the network gave it the time,
     * used to stretch the bounds over ten years.
     */
    @Test
    fun `a reading from the future is no part of the picture`() {
        val clean = frame()
        val dirty = frameOf(readings = (0..today).map { it to onTheLine(it) } + (3500 to 60f))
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
        fun on(day: Int) = frame(today = day, span = 250, startKg = 85f, targetKg = 77f).opening
        assertEquals(ChartRange.D90, on(20))
        assertEquals(ChartRange.PLAN, on(120))
    }

    /**
     * Under a dp a day the readings are thinner than the line that is drawn through them, and
     * a year of mornings is one thick stripe over the band and over the last weeks.
     */
    @Test
    fun `a chart does not open on more days than it can tell apart`() {
        // Fast enough that ninety days of it would be 15 kg, if it had gone on.
        val held = frameOf(today = 425, span = 60, startKg = 85f, targetKg = 75f, readings = (0..425).map {
            it to maxOf(75f, 85f - it / 6f)
        })
        mapOf(
            "no deadline, two years on" to undated(730, 90f, 80f, perDay = 6f / 730),
            "a 60-day plan reached and held for a year" to held,
            "10 kg in two years, day 400" to frame(today = 400, span = 730, startKg = 90f, targetKg = 80f),
        ).forEach { (name, frame) ->
            assertEquals(name, ChartRange.D90, frame.opening)
            assertEquals("the widget too: $name", frame.window(ChartRange.D90), frame.sparkline)
            assertTrue("and the whole of it is one tap away: $name", 0 in frame.plan())
        }
        assertEquals("the worked example has two dp a day", ChartRange.PLAN, frame().opening)
    }

    /** How many days that is depends on the phone, and a tablet's chart is wider. */
    @Test
    fun `a wider chart opens on more days`() {
        fun on(windowDp: Float) = frame(today = 200, span = 280, startKg = 82f, targetKg = 74f, windowDp = windowDp).opening
        assertEquals(ChartRange.D90, on(320f))
        assertEquals(ChartRange.PLAN, on(411f))
        assertEquals("a dp a day", 313, readableDays(411f))
        assertEquals("a widget is told 411 dp of the same phone", readableDays(411f), readableDays(1080 / 2.625f))
        assertEquals(235, readableDays(320f))
        assertEquals("the page stops growing at 600 dp", readableDays(600f), readableDays(1280f))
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

    /** After a week without the scale "7d" showed a band, a plan line and no weight. */
    @Test
    fun `every range holds the last reading`() {
        for (since in 0..200) for (planned in listOf(true, false)) {
            val today = 40 + since
            val readings = (0..40).map { it to 82.4f - it * 0.05f }.toTypedArray()
            val frame = if (planned) frameOf(today, readings = readings.toList())
            else frameWithoutPlan(*readings, today = today)
            ChartRange.entries.forEach { range ->
                val win = frame.window(range)
                assertTrue("${range.label}, $since days after it, planned: $planned", 40 in win)
                assertTrue("with a margin", win.x0 <= 39f)
                assertTrue("and today", today in win)
            }
            assertTrue("a widget too", 40 in frame.sparkline)
        }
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
        val entries = readingsOf(*(0..120).map { it to 110f - it * 0.1f }.toTypedArray())
        val frame = ChartFrame(PlanMath.stats(plan, entries, start.plusDays(120)), entries, start.plusDays(120), 313)
        val win = frame.sparkline
        assertFalse("the goal is out of view", frame.weights(win).goal)
        assertEquals("98.0 kg today and 11 days further on", 96.9f, frame.weights(win).lo, 0.05f)
        assertEquals("the floor is the lowest line", frame.lines(win)!!.start, frame.weights(win).lo, 0.001f)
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
        fun goal(target: Float) = undated(today, startKg = 100f, targetKg = target, perDay = 0.05f)
            .let { it.weights(it.window(it.opening)).goal }
        assertTrue(goal(92f))
        assertFalse(goal(60f))
    }

    // ---- the line and the edges ---------------------------------------------

    /** The line reaches both edges, and its height there is on the scale. */
    @Test
    fun `a window between two readings still holds the line`() {
        val frame = frameOf(today = 41, readings = listOf(0 to 95f, 40 to 85f))
        val win = Win(10f, 20f)
        assertEquals(listOf(0, 40), frame.readingsAround(win).map { it.first })
        assertEquals("95 kg falling 0.25 kg a day, on day 10", 92.5f, frame.weights(win).hi, 0.001f)
    }

    /** What the goal's label stands clear of: it used to cover the last reading. */
    @Test
    fun `the lines a label must clear are the readings, the plan and the trend`() {
        // On the plan's line all the way to day 140, and a trend that lands early.
        val frame = frame(today = 140, finish = 146)
        val lines = frame.lines(Win(135f, 154f))!!
        assertEquals("the plan and the readings at the left edge", onTheLine(135), lines.endInclusive, 0.06f)
        assertEquals("the trend and the plan on the goal", 75.0f, lines.start, 0.001f)
        // Past the last reading only the plan and the trend are left.
        assertTrue(frame.lines(Win(143f, 154f))!!.endInclusive < 75.5f)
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

    /** The day between two fingers stays between them: that is the pinch and the pan. */
    @Test
    fun `a pinch keeps the day that is between the fingers`() {
        val frame = frame()
        val before = Win(20f, 120f)
        fun Win.at(across: Float) = x0 + across * width
        val closer = frame.pinched(before, from = 0.3f, to = 0.3f, spread = 2f)
        assertEquals("twice as far apart", 50f, closer.width, 0.001f)
        assertEquals(before.at(0.3f), closer.at(0.3f), 0.001f)
        val moved = frame.pinched(before, from = 0.3f, to = 0.4f, spread = 1f)
        assertEquals("a pan alone", 100f, moved.width, 0.001f)
        assertEquals(before.at(0.3f), moved.at(0.4f), 0.001f)
        assertEquals("never past what there is", frame.bounds, frame.pinched(before, 0.5f, 0.5f, spread = 0.01f))
    }

    @Test
    fun `the finger finds the nearest reading in the window`() {
        val frame = frameOf(today = 57, readings = listOf(0 to 82.4f, 30 to 81f, 50 to 80f, 57 to 79.6f))
        val win = Win(25f, 57f)
        assertEquals(30, frame.nearest(-5f, win)?.first)
        assertEquals(30, frame.nearest(39f, win)?.first)
        assertEquals(50, frame.nearest(41f, win)?.first)
        assertEquals(57, frame.nearest(90f, win)?.first)
        assertNull("none is fetched from outside it", frame.nearest(10f, Win(5f, 25f)))
    }

    // ---- what is drawn --------------------------------------------------------

    /** §5: down or up to the goal, and level from the target date on. */
    @Test
    fun `the plan line runs from the first day to the goal and stays there`() {
        assertEquals(listOf(Point(0f, 82.4f), Point(152f, 75f), Point(156f, 75f)), frame().planLine(Win(-2f, 156f)))
        val part = frame().planLine(Win(50f, 60f))
        assertEquals(listOf(50f, 60f), part.map { it.day })
        assertEquals("§5's day 57 is on it", 79.625f, part[0].kg + (part[1].kg - part[0].kg) * 0.7f, 0.001f)
        assertTrue("there is none before the plan began", frame().planLine(Win(-40f, 0f)).isEmpty())
    }

    @Test
    fun `the trend runs from the last reading to the goal on its landing day`() {
        val frame = frame(finish = 146)
        assertEquals(
            listOf(Point(57f, frame.readings.last().second.kg), Point(146f, 75f)), frame.trendLine(frame.plan()),
        )
        assertEquals("cut off at the edge", 60f, frame.trendLine(Win(40f, 60f)).last().day, 0f)
        assertTrue(frame.trendLine(Win(0f, 50f)).isEmpty())
        assertTrue("without a landing there is none", frame().trendLine(frame.plan()).isEmpty())
    }

    /** The legend named a trend on plans that have none, and a plan line that was not drawn. */
    @Test
    fun `only what is drawn is named`() {
        val all = frame(finish = 146)
        assertEquals(setOf(PLAN, BAND, TREND, TODAY), all.layers(all.plan()))
        assertEquals("moved to before today", setOf(PLAN, BAND), all.layers(Win(10f, 40f)))
        assertEquals("the first week", setOf(PLAN, BAND, TODAY), frame(today = 3).let { it.layers(it.plan()) })
        fun openEnded(target: Float) = undated(today, startKg = 100f, targetKg = target, perDay = 0.05f)
            .let { it.layers(it.plan()) }
        assertEquals("a goal without a date is a level", setOf(GOAL, TODAY), openEnded(92f))
        assertEquals("and one out of view is not drawn", setOf(TODAY), openEnded(60f))
        assertEquals(setOf(TODAY), frameWithoutPlan(0 to 82f, 9 to 81f).let { it.layers(it.plan()) })
    }

    // ---- weights without a goal -----------------------------------------------

    @Test
    fun `weights without a goal are a chart as well`() {
        val frame = frameWithoutPlan(0 to 83f, 5 to 82f, 39 to 80f, today = 40)
        assertEquals("day 0 is the first weight", firstDay, frame.startDate)
        assertEquals(ChartRange.PLAN, frame.opening)
        val win = frame.plan()
        assertTrue("all of them", 0 in win && 39 in win && 40 in win)
        assertEquals(WeightSpan(80f, 83f, goal = false), frame.weights(win))
        assertTrue(frame.planLine(win).isEmpty() && frame.trendLine(win).isEmpty())
        assertNull(frame.targetDay)
        assertEquals("a long history opens on what can be read", ChartRange.D90, frameWithoutPlan(0 to 83f, 700 to 80f).opening)
    }

    /** On the axis it would be one with the dot that marks today there. */
    @Test
    fun `a single weight stands clear of the axis`() {
        val frame = frameWithoutPlan(0 to 82.4f)
        val weights = frame.weights(frame.plan())
        assertTrue("$weights", weights.lo < 82f && weights.hi >= 82.4f)
        assertEquals("a level week too", 81.4f, frameWithoutPlan(*(0..6).map { it to 82.4f }.toTypedArray()).let {
            it.weights(it.window(ChartRange.D7)).lo
        }, 0.001f)
        assertEquals("a goal is still the floor", 75f, frameOf(today = 0).let { it.weights(it.plan()).lo }, 0.001f)
    }
}
