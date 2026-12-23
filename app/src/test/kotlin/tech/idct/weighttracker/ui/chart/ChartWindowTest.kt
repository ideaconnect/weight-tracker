package tech.idct.weighttracker.ui.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.ChartScale

/**
 * Which days the chart opens on. Pure arithmetic over day indices counted from the
 * plan's start, so it can be pinned here rather than read off a screenshot.
 *
 * The §5 worked example throughout: a 152-day plan, today day 57.
 */
class ChartWindowTest {

    private val span = 152
    private val today = 57

    private fun bounds(firstDay: Int = 0, lastDay: Int = today) =
        chartBounds(span, firstDay, lastDay)

    private fun plan(
        todayIndex: Int = today,
        lastEntryDay: Int = todayIndex,
        span: Int = this.span,
        firstDay: Int = 0,
        finishDay: Int? = null,
    ): Win = defaultWindow(
        ChartRange.PLAN,
        chartBounds(span, firstDay, maxOf(todayIndex, lastEntryDay), finishDay),
        span,
        todayIndex,
        lastEntryDay,
        finishDay,
    )

    /**
     * The point of the change: the plan chip frames the plan, start to finish. It
     * used to open on the road ahead — today at the left edge — which made a chart
     * that never appeared to move, because the only thing that changed from one day
     * to the next was which day the window was pinned to.
     */
    @Test
    fun `the plan chip opens on the whole plan`() {
        val win = plan()
        assertEquals("the plan's first day is in view", -2f, win.x0, 0.001f)
        assertTrue("the target date is in view", win.x1 >= span)
        assertTrue("with a margin, not welded to the edge", win.x1 <= span + 8f)
    }

    /** And today is inside it, which is what the status-coloured marker needs. */
    @Test
    fun `today is inside the plan window on every day of the plan`() {
        for (day in 0..span) {
            val win = plan(todayIndex = day)
            assertTrue("day $day fell outside ${win.x0}..${win.x1}", day.toFloat() in win.x0..win.x1)
        }
    }

    /** The window is the same one every day, so the marker moving is the change. */
    @Test
    fun `the window does not move while the plan runs`() {
        assertEquals(plan(todayIndex = 10), plan(todayIndex = 100))
    }

    /**
     * A plan whose deadline has gone by still shows where it got to; the window
     * follows today rather than stopping at a date in the past.
     */
    @Test
    fun `a lapsed plan keeps today in view`() {
        val win = plan(todayIndex = span + 30)
        assertTrue(win.x1 >= span + 30)
        assertEquals(-2f, win.x0, 0.001f)
    }

    /** Pre-plan history is not framed, but it is still reachable by panning. */
    @Test
    fun `history from before the plan is outside the window and inside the bounds`() {
        val limits = bounds(firstDay = -40)
        val win = plan(firstDay = -40)
        assertTrue("the bounds reach back", limits.x0 <= -40f)
        assertTrue("the window does not", win.x0 > -40f)
    }

    /** An undated plan has no finish to reach, so it keeps the bounds' right edge. */
    @Test
    fun `an open-ended plan runs to the edge of its bounds`() {
        val limits = chartBounds(0, 0, today)
        val win = plan(span = 0)
        assertEquals(limits.x1, win.x1, 0.001f)
    }

    /**
     * The day ranges are unchanged: N days back from today, with a short lead, and
     * never further back than the plan itself — "90d" on a day-57 plan opens on 59
     * days rather than on a month of empty plot.
     */
    @Test
    fun `the day chips still end just after today`() {
        listOf(ChartRange.D7 to 7, ChartRange.D30 to 30, ChartRange.D90 to 90).forEach { (range, days) ->
            val win = defaultWindow(range, bounds(), span, today, today)
            assertTrue("${range.label} must show today", today.toFloat() in win.x0..win.x1)
            assertTrue("${range.label} must lead past today", win.x1 > today)
            assertTrue("${range.label} spans at most $days days", win.width <= days + 0.001f)
            assertTrue("${range.label} must not reach before the plan", win.x0 >= bounds().x0)
        }
        // A young plan cannot fill a long range; an old one can.
        assertEquals(90f, defaultWindow(ChartRange.D90, bounds(0, 200), span, 200, 200).width, 0.001f)
    }

    // ---- the trend's landing ------------------------------------------------
    //
    // §6's two answers are the target date and the date the weights are actually
    // heading for, and the chart exists to put them side by side. The widget
    // sparkline always framed the landing and the app never did, so on the same
    // morning the launcher named a date the app left running off its right edge.
    // Both now ask ChartScale.framedEnd. See ChartScaleTest for the rule itself.

    /** A landing a fortnight past the target is inside the window, with room to label it. */
    @Test
    fun `a landing near the target date is framed`() {
        val win = plan(finishDay = span + 14)
        assertTrue("the landing is in view", (span + 14).toFloat() in win.x0..win.x1)
        assertTrue("with a margin, not welded to the edge", win.x1 >= span + 14 + 2f)
        assertEquals("and the plan's first day has not moved", -2f, win.x0, 0.001f)
    }

    /** One past the cap is not, and the plan keeps the frame it had. */
    @Test
    fun `a landing beyond the cap is left to run off the edge`() {
        val far = span + ChartScale.PROJECTION_LEAD_DAYS + 1
        val win = plan(finishDay = far)
        assertTrue("the landing is out of view", far.toFloat() > win.x1)
        assertEquals("the frame is the plan's own", plan(), win)
    }

    /**
     * The bounds hold whatever the window shows. They are the pan limits, so a
     * window reaching past them would be clamped back and the landing lost again.
     */
    @Test
    fun `the bounds hold every framed landing`() {
        for (finish in span..(span + ChartScale.PROJECTION_LEAD_DAYS + 10)) {
            val limits = chartBounds(span, 0, today, finish)
            val win = plan(finishDay = finish)
            assertTrue("finish $finish: ${win.x1} > ${limits.x1}", win.x1 <= limits.x1 + 0.001f)
        }
    }

    /**
     * A short plan cannot afford three weeks: the landing is framed only while the
     * plan still fills half the picture. A fortnight's plan projected to land ten
     * weeks out would otherwise be drawn as a stub on the left.
     */
    @Test
    fun `a short plan does not stretch to a far landing`() {
        val short = 14
        assertEquals(
            "the frame is the plan's own",
            plan(todayIndex = 7, span = short),
            plan(todayIndex = 7, span = short, finishDay = short + 70),
        )
        val near = plan(todayIndex = 7, span = short, finishDay = short + 10)
        assertTrue("but ten days out is still framed", (short + 10).toFloat() in near.x0..near.x1)
    }

    /**
     * A lapsed plan measures the reach from where it now ends, which is today: the
     * deadline is behind it and the landing that matters is the one ahead. The near
     * edge is still the plan's first day.
     */
    @Test
    fun `a lapsed plan frames a landing ahead of today`() {
        val late = span + 30
        val win = plan(todayIndex = late, finishDay = late + 10)
        assertEquals(-2f, win.x0, 0.001f)
        assertTrue("today is still in view", late.toFloat() in win.x0..win.x1)
        assertTrue("and so is the landing", (late + 10).toFloat() in win.x0..win.x1)
        // Three weeks past today is the limit here too.
        val far = plan(todayIndex = late, finishDay = late + ChartScale.PROJECTION_LEAD_DAYS + 1)
        assertEquals("beyond it the frame is the plan's own", plan(todayIndex = late), far)
    }

    /** Day chips frame the days they name; the landing is the Plan chip's business. */
    @Test
    fun `the day chips are unmoved by the landing`() {
        listOf(ChartRange.D7, ChartRange.D30, ChartRange.D90).forEach { range ->
            val finish = span + 7
            assertEquals(
                range.label,
                defaultWindow(range, chartBounds(span, 0, today, finish), span, today, today),
                defaultWindow(range, chartBounds(span, 0, today, finish), span, today, today, finish),
            )
        }
    }

    /** A window is never wider than the bounds, nor narrower than three days. */
    @Test
    fun `clamping keeps a window inside the bounds`() {
        val limits = bounds()
        assertEquals(limits, clampWindow(Win(-500f, 500f), limits))
        val narrow = clampWindow(Win(20f, 20.5f), limits)
        assertEquals(MIN_WINDOW_DAYS, narrow.width, 0.001f)
        val pushed = clampWindow(Win(limits.x1 - 1f, limits.x1 + 9f), limits)
        assertEquals(limits.x1, pushed.x1, 0.001f)
    }
}
