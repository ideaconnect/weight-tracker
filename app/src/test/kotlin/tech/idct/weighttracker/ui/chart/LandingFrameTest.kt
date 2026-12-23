package tech.idct.weighttracker.ui.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.ChartScale
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.widget.WidgetPainter
import java.time.LocalDate

/**
 * One drawing, two surfaces. CLAUDE.md's rule is that the widget sparkline and the
 * home screen's chart are the same picture, and about the trend's landing they were
 * not: the widget cannot be panned, so it stretched its window to whatever day the
 * projection lands on, while the home chart framed the plan and let the dotted line
 * run off its right edge. On the failing fortnight the launcher named 07-21 as the
 * finish on a morning when the app named no date at all.
 *
 * Both now ask [ChartScale.framedEnd], so the question this pins is not which rule
 * each follows but that they follow one: on every morning of a plan, either both
 * frame the landing or neither does.
 */
class LandingFrameTest {

    private val start = LocalDate.of(2026, 7, 1)

    private fun plan(span: Int, startKg: Float, targetKg: Float) = Plan(
        startDate = start,
        startKg = startKg,
        targetKg = targetKg,
        mode = PlanMode.BY_DATE,
        targetDate = start.plusDays(span.toLong()),
        ratePerWeek = null,
    )

    /** Does the home chart's own window hold the trend's landing? */
    private fun appFramesLanding(stats: PlanStats): Boolean {
        val landing = stats.projectedFinish?.let { PlanMath.dayIndex(start, it) } ?: return false
        val today = stats.daysSinceStart
        val win = defaultWindow(
            ChartRange.PLAN,
            chartBounds(stats.spanDays, 0, today, landing),
            stats.spanDays,
            today,
            today,
            landing,
        )
        return landing.toFloat() in win.x0..win.x1
    }

    /** And the widget's, which is [WidgetPainter.xMaxDays] and cannot be panned. */
    private fun widgetFramesLanding(stats: PlanStats): Boolean {
        val landing = stats.projectedFinish?.let { PlanMath.dayIndex(start, it) } ?: return false
        return landing <= WidgetPainter.xMaxDays(stats)
    }

    /**
     * §5's worked example lived through at two paces a little slower than it asks for,
     * weighed every morning. One lands twelve days late, within the three weeks the
     * frame will reach for it; the other a month late, which runs off the edge until
     * the plan stops.
     */
    @Test
    fun `the app and the widget agree on every morning of a long plan`() {
        val p = plan(span = 152, startKg = 82.4f, targetKg = 75.0f)
        val framed = listOf(0.045f, 0.040f).map { perDay ->
            val entries = mutableListOf(WeightEntry(start, 82.4f, EntrySource.MANUAL))
            (1..152).mapNotNull { day ->
                entries.add(WeightEntry(start.plusDays(day.toLong()), 82.4f - day * perDay, EntrySource.MANUAL))
                val stats = PlanMath.stats(p, entries, start.plusDays(day.toLong()))
                val app = appFramesLanding(stats)
                assertEquals("$perDay, day $day", app, widgetFramesLanding(stats))
                app.takeIf { stats.projectedFinish != null }
            }
        }
        assertTrue("twelve days late is framed every morning", framed[0].isNotEmpty() && framed[0].all { it })
        assertTrue("a month late never is", framed[1].isNotEmpty() && framed[1].none { it })
    }

    /**
     * The failing fortnight from `TemporalTest#fifteenDaysThatRunOutOfTime`, morning
     * by morning: 82.0 kg towards 80.0 kg in thirteen days, and weights that stall
     * just above 81. This is the run the difference was found on.
     */
    @Test
    fun `the app and the widget agree through the failing fortnight`() {
        val weights = listOf(
            82.0f, 81.7f, 81.5f, 81.4f, 81.3f, 81.3f, 81.2f,
            81.2f, 81.1f, 81.1f, 81.0f, 81.0f, 80.9f, 80.9f,
        )
        val p = plan(span = 13, startKg = 82.0f, targetKg = 80.0f)
        val entries = mutableListOf<WeightEntry>()
        weights.forEachIndexed { day, kg ->
            entries.add(WeightEntry(start.plusDays(day.toLong()), kg, EntrySource.MANUAL))
            val stats = PlanMath.stats(p, entries, start.plusDays(day.toLong()))
            assertEquals("day $day", appFramesLanding(stats), widgetFramesLanding(stats))
        }
        // The morning after the deadline, with nothing logged: the plan is missed and
        // the two still agree about the date under the axis.
        val after = PlanMath.stats(p, entries, start.plusDays(14))
        assertTrue("the plan was missed", after.missed)
        assertEquals(appFramesLanding(after), widgetFramesLanding(after))

        // And the morning the launcher named 07-21 while the app named nothing: the
        // trend lands on day 20, seven days past a thirteen-day plan, and both now
        // frame it.
        val day9 = PlanMath.stats(p, entries.take(10), start.plusDays(9))
        assertEquals(start.plusDays(20), day9.projectedFinish)
        assertTrue("the app frames 07-21", appFramesLanding(day9))
        assertTrue("so does the widget", widgetFramesLanding(day9))
    }

    /**
     * The cap earns its place on the widget, which has no pan to fall back on: a
     * three-week plan whose weights have barely moved projects months out, and the
     * sparkline used to draw the whole plan as a stub in the left of the cell.
     */
    @Test
    fun `a hopeless projection does not squash the widget`() {
        val p = plan(span = 21, startKg = 90.0f, targetKg = 85.0f)
        val entries = listOf(
            WeightEntry(start, 90.0f, EntrySource.MANUAL),
            WeightEntry(start.plusDays(7), 89.8f, EntrySource.MANUAL),
        )
        // Day seven: far behind, but not yet for the week that stops a plan.
        val stats = PlanMath.stats(p, entries, start.plusDays(7))
        val landing = PlanMath.dayIndex(start, stats.projectedFinish!!)
        assertTrue("the projection is months out: day $landing", landing > 150)
        assertEquals("the widget frames the plan, not the projection", 21, WidgetPainter.xMaxDays(stats))
        assertTrue(!appFramesLanding(stats) && !widgetFramesLanding(stats))
    }

    /** An undated plan has no target date to compare a landing with, and draws none. */
    @Test
    fun `an open-ended plan frames neither`() {
        val p = Plan(
            startDate = start,
            startKg = 90.0f,
            targetKg = 85.0f,
            mode = PlanMode.NO_DEADLINE,
            targetDate = null,
            ratePerWeek = 0.5f,
        )
        val entries = listOf(
            WeightEntry(start, 90.0f, EntrySource.MANUAL),
            WeightEntry(start.plusDays(10), 89.0f, EntrySource.MANUAL),
        )
        val stats = PlanMath.stats(p, entries, start.plusDays(10))
        assertEquals("today is as far as it draws", 10, WidgetPainter.xMaxDays(stats))
    }
}
