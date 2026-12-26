package tech.idct.weighttracker.e2e

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.chart.ChartDesign
import tech.idct.weighttracker.ui.chart.WeightChart
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.sin

/**
 * Section 6: the chart's ranges, and its gestures. One finger scrubs, two zoom about the day
 * between them and pan, and one that goes up or down is the page's. The visible window is read
 * back from the chart's own accessibility description, so the assertions are about days on the
 * axis rather than pixels on a screenshot.
 */
class ChartTest : E2eTestBase() {

    @Test
    fun rangesZoomAndPan() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        val wholePlan = chartWindow()
        screenshot("chart-plan")

        val first = runBlocking { repo.entries() }.minOf { it.date }
        mapOf(ChartRange.D90 to 90L, ChartRange.D30 to 30L, ChartRange.D7 to 7L).forEach { (range, days) ->
            choose(range)
            val (from, to) = chartWindow()
            // No further back than there is anything to draw, and two days of margin.
            assertEquals("${range.label} up to $to", maxOf(to.minusDays(days), first.minusDays(2)), from)
            assertTrue("${range.label} ends just after today: $to", to in today.plusDays(1)..today.plusDays(11))
            screenshot("chart-${range.label}")
        }

        // Back to the whole plan, then two fingers apart: the window narrows about the day that
        // is between them, and the hint says how far and how to undo it.
        choose(ChartRange.PLAN)
        assertEquals(wholePlan, chartWindow())
        val between = dayAt(0.5f)
        onChart {
            pinch(
                start0 = at(0.4f), end0 = at(0.2f),
                start1 = at(0.6f), end1 = at(0.8f),
            )
        }
        waitFor("× · two fingers pan · tap a range to reset", substring = true)
        val zoomed = chartWindow()
        assertTrue("$zoomed is narrower than $wholePlan", width(zoomed) < width(wholePlan) / 2)
        assertEquals("days that the middle has moved", 0f, dayAt(0.5f) - between, 2f)
        screenshot("chart-pinched")

        // Two fingers moving together pan towards the plan's start.
        onChart {
            down(0, at(0.3f))
            down(1, at(0.5f))
            repeat(12) {
                updatePointerBy(0, Offset(width * 0.03f, 0f))
                updatePointerBy(1, Offset(width * 0.03f, 0f))
                move()
            }
            up(0)
            up(1)
        }
        compose.waitForIdle()
        val panned = chartWindow()
        assertNotEquals(zoomed, panned)
        assertTrue("panning right must move the window earlier", panned.first < zoomed.first)
        assertEquals("and only move it", width(zoomed).toFloat(), width(panned).toFloat(), 1f)
        screenshot("chart-panned")

        choose(ChartRange.PLAN)
        assertEquals("a chip takes all of it back", wholePlan, chartWindow())
        waitFor("drag to scrub · pinch to zoom")
    }

    /** A finger on a day shows that day's own weight, how it stood, and nothing once it is gone. */
    @Test
    fun aHeldFingerReadsADay() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        choose(ChartRange.D30)
        val entries = runBlocking { repo.entries() }.associateBy { it.date }
        assertTrue("no card before a finger is down", cards().isEmpty())

        val first = today.minusDays(20)
        val second = today.minusDays(9)
        onChart { down(at(acrossOf(first))) }
        assertCard(first, Units.formatWithUnit(entries.getValue(first).kg, WeightUnit.KG), "vs plan")
        screenshot("chart-held")
        onChart { moveTo(at(acrossOf(second))) }
        assertCard(second, Units.formatWithUnit(entries.getValue(second).kg, WeightUnit.KG), "vs plan")
        // The nearest day there is, for a finger past the last of them.
        onChart { moveTo(at(1f)) }
        assertCard(today, "79.2 kg", "−0.4 vs plan")
        assertEquals("said aloud", "$today, 79.2 kg, 0.4 kg ahead of plan", cards().single().name())
        assertEquals("ahead is green", colours.onTrack, colourOf("−0.4 vs plan"))
        screenshot("chart-scrub")
        onChart { up() }
        compose.waitUntil(5_000) { cards().isEmpty() }

        // Two fingers are not asking about a day.
        onChart {
            down(0, at(0.3f))
            down(1, at(0.6f))
            moveBy(1, Offset(width * 0.05f, 0f))
        }
        compose.waitForIdle()
        assertTrue("no card under a pinch", cards().isEmpty())
        onChart {
            up(0)
            up(1)
        }
    }

    /**
     * On a phone this size the chart is half of what can be seen, and a thumb that began on it
     * moved nothing.
     */
    @Test
    fun aSwipeUpOnTheChartScrollsThePage() {
        resetApp(seed = true)
        showApp(360.dp, 640.dp, 1f)
        waitForHome()
        assertEquals("the page is at its top", 0f, scrolled(), 0f)
        // The page's own width is far enough, and it is measured the same however much of the
        // chart is still in sight.
        onChart { swipe(center, center - Offset(0f, width / 2f), durationMillis = 400) }
        compose.waitForIdle()
        val after = scrolled()
        assertTrue("the page has moved: $after px", after > 60f)
        assertTrue("and nobody asked about a day", cards().isEmpty())
        screenshot("chart-swiped-away")

        onChart { swipe(center, center + Offset(0f, width * 1f), durationMillis = 400) }
        compose.waitForIdle()
        assertEquals("down again", 0f, scrolled(), 0f)
        onChart {
            down(at(0.5f))
            moveBy(Offset(-width * 0.2f, height * 0.1f))
        }
        compose.waitUntil(5_000) { cards().isNotEmpty() }
        // It is the chart's now, whatever way it goes.
        onChart { moveBy(Offset(0f, -height * 0.5f)) }
        compose.waitForIdle()
        assertEquals("the page stays", 0f, scrolled(), 0f)
        assertTrue("and the card too", cards().isNotEmpty())
        onChart { up() }
    }

    /** Somebody who looks at 30 days does so every morning. A pinch is for once. */
    @Test
    fun theChosenRangeIsKept() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        val wholePlan = chartWindow()
        choose(ChartRange.D30)
        val month = chartWindow()
        assertNotEquals(wholePlan, month)

        tapTab("History")
        waitFor("History")
        tapTab("Home")
        waitForHome()
        assertEquals("after a visit to another tab", month, chartWindow())
        rebuildScreen()
        waitForHome()
        assertEquals("after a change of theme or text size", month, chartWindow())

        onChart { pinch(start0 = at(0.4f), end0 = at(0.2f), start1 = at(0.6f), end1 = at(0.8f)) }
        waitFor("tap a range to reset", substring = true)
        tapTab("History")
        waitFor("History")
        tapTab("Home")
        waitForHome()
        assertEquals("the pinch is not kept", month, chartWindow())

        // A new goal is another chart.
        runBlocking { repo.savePlan(repo.plan()!!.copy(targetKg = 76f)) }
        compose.waitUntil(10_000) { chartWindow() != month }
        assertTrue("it opens on the plan", chartWindow().second >= wholePlan.second)
    }

    /** The first screen promises a chart after one number, with or without a goal. */
    @Test
    fun weightsWithoutAGoalAreAChart() {
        resetApp()
        runBlocking { repo.saveManualEntry(today, 82.4f) }
        launchApp()
        waitFor("No goal yet")
        assertTrue(chartDescription(), chartDescription().endsWith("today $today, no goal set"))
        assertTrue("today is in it", today in chartWindow().first..chartWindow().second)
        assertEquals(listOf("Actual", "Today"), legend())
        assertTrue("the chip is for all there is", shows("All"))
        onChart { down(at(0.5f)) }
        assertCard(today, "82.4 kg", null)
        screenshot("chart-one-weight")
        onChart { up() }

        runBlocking { (1..40L).forEach { repo.saveManualEntry(today.minusDays(it), 82.4f + it * 0.03f) } }
        val first = today.minusDays(40)
        compose.waitUntil(10_000) { chartWindow().first <= first }
        choose(ChartRange.D7)
        assertEquals(7L, width(chartWindow()))
        choose(ChartRange.PLAN)
        assertTrue("all of them again", chartWindow().first <= first)
        screenshot("chart-no-goal")

        // The first day is another one now, and the fingers still move the chart they began on.
        val all = width(chartWindow())
        onChart { pinch(start0 = at(0.4f), end0 = at(0.2f), start1 = at(0.6f), end1 = at(0.8f)) }
        waitFor("tap a range to reset", substring = true)
        assertTrue("pinched: ${chartWindow()}", width(chartWindow()) < all)
    }

    /** The legend said "behind" of a goal that was reached, and named lines that were not there. */
    @Test
    fun theLegendNamesWhatIsDrawn() {
        fun drawn(case: ChartCase): List<String> {
            show { WeightChart(case.entries, case.stats, case.unit, ChartCase.today) }
            return legend()
        }
        val plan = listOf("Plan", "Trend", "Today", "±0.6 band")
        assertEquals(
            "on its way", listOf("Actual") + plan,
            drawn(ChartCase.plan("ahead", 82.4f, 75f, 152, 57)),
        )
        assertEquals(
            "behind", listOf("Actual · behind") + plan,
            drawn(ChartCase.plan("behind", 82.4f, 75f, 152, 57, offKg = 1f)),
        )
        val held = ChartCase.plan("held", 78f, 75f, 60, 90, offKg = 0.4f)
        assertTrue(held.stats!!.overGoal)
        assertEquals("a goal that has slipped", listOf("Actual · over goal", "Plan", "Today", "±0.6 band"), drawn(held))
        assertEquals(
            "a goal without a date is a level", listOf("Actual", "Goal", "Today"),
            drawn(ChartCase.plan("no deadline", 82f, 78f, 0, 40)),
        )
        assertEquals(
            "and out of view it is not drawn", listOf("Actual", "Today"),
            drawn(ChartCase.plan("no deadline, far", 120f, 72f, 0, 40)),
        )
    }

    /**
     * The chart opens on the plan, start to finish, with today marked between them.
     *
     * It used to open on the road ahead — today at the left edge — which is what
     * made it look as though the chart never moved: the drawing was the same every
     * morning because the window walked along with the day. Framed on the plan the
     * window is fixed and today's marker is what advances, which is both a chart
     * that visibly moves and an answer to "where am I in this".
     */
    @Test
    fun theChartFramesThePlanAndMarksToday() {
        resetApp(seed = true)
        launchApp()
        waitFor("79.2", substring = true)

        val plan = runBlocking { repo.plan()!! }
        val (from, to) = chartWindow()
        // The plan's first day, plus the couple of days of lead the bounds carry so
        // the first reading is not welded to the weight gutter.
        assertEquals(
            "the window opens on the plan's first day: $from",
            plan.startDate.minusDays(2),
            from,
        )
        assertTrue(
            "and reaches the target date: $to",
            !to.isBefore(plan.targetDate!!),
        )
        assertTrue("today is inside it", from <= LocalDate.now())
        assertTrue("today is inside it", to >= LocalDate.now())

        // Today's marker is drawn on the canvas; the legend is what names it, and
        // is a real node, so it is what the test can hold on to.
        waitFor("Today")
        screenshot("chart-frames-the-plan")
    }

    /**
     * From 30 kg away the whole plan cannot be read: the band is two pixels tall and the
     * readings are a smear along the line. So the chart opens on the last 90 days and
     * says where the goal is, and the Plan chip still shows all of it.
     */
    @Test
    fun aFarGoalOpensOnTheDaysThatCanBeRead() {
        resetApp(seed = true)
        val plan = runBlocking { repo.plan()!! }.copy(
            startDate = today.minusDays(120),
            startKg = 110f,
            targetKg = 80f,
            targetDate = today.plusDays(245),
        )
        val entries = (0..120).map { day ->
            // Half a kilo of noise around the line, and today just ahead of it.
            val noise = if (day == 120) -0.3f else 0.4f * sin(day * 1.7f)
            WeightEntry(
                date = plan.startDate.plusDays(day.toLong()),
                kg = Units.asShown(PlanMath.planKgAt(plan, day) + noise, WeightUnit.KG),
                source = EntrySource.MANUAL,
            )
        }
        runBlocking { repo.replaceAllFromBackup(entries, emptyList(), plan, null) }

        launchApp()
        waitFor("99.8", substring = true)
        val (from, to) = chartWindow()
        assertEquals("ninety days wide", 90L, ChronoUnit.DAYS.between(from, to))
        assertTrue("today is inside it", today in from..to)
        assertTrue(chartDescription(), "goal of 80.0 kg further on" in chartDescription())
        screenshot("chart-far-goal")

        compose.onNodeWithTag("range-PLAN").performClick()
        compose.waitForIdle()
        assertTrue("the whole plan is one tap away", chartWindow().second >= plan.targetDate!!)
        assertFalse(chartDescription(), "further on" in chartDescription())
        screenshot("chart-far-goal-whole-plan")
    }

    // ---- the chart, as a finger and a screen reader have it ------------------

    private val today = LocalDate.now()

    private fun onChart(touch: TouchInjectionScope.() -> Unit) = compose.onNodeWithTag("chart").performTouchInput(touch)

    /** A point of the plot, as its share of the way across it. */
    private fun TouchInjectionScope.at(across: Float, down: Float = 0.5f): Offset {
        val plot = (ChartDesign.GUTTER + across * (ChartDesign.PLOT_END - ChartDesign.GUTTER)) / ChartDesign.WIDTH
        return Offset(width * plot, height * down)
    }

    /** How far across the plot [day] stands in the window that is shown. */
    private fun acrossOf(day: LocalDate): Float =
        chartWindow().let { (from, _) -> ChronoUnit.DAYS.between(from, day).toFloat() / width(chartWindow()) }

    /** The day that far across the plot, counted from today. */
    private fun dayAt(across: Float): Float = chartWindow().let {
        ChronoUnit.DAYS.between(today, it.first) + across * width(it)
    }

    private fun choose(range: ChartRange) {
        compose.onNodeWithTag("range-${range.name}").performClick()
        compose.waitForIdle()
    }

    /** The first and last dates the chart says it is showing. */
    private fun chartWindow(): Pair<LocalDate, LocalDate> {
        val description = chartDescription()
        val dates = Regex("\\d{4}-\\d{2}-\\d{2}").findAll(description).map { LocalDate.parse(it.value) }.toList()
        // A third date is today, which the description names whenever it is in view.
        check(dates.size >= 2) { "unexpected chart description: $description" }
        return dates[0] to dates[1]
    }

    private fun width(window: Pair<LocalDate, LocalDate>): Long = ChronoUnit.DAYS.between(window.first, window.second)

    /** Everything the chart says about itself: the window, and today's place in it. */
    private fun chartDescription(): String = compose.onNodeWithTag("chart").fetchSemanticsNode().name()

    private fun SemanticsNode.name() = config[SemanticsProperties.ContentDescription].first()

    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun nodes(tag: String) =
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag)).fetchSemanticsNodes()

    /** The card with the day under the finger, or nothing. */
    private fun cards() = nodes("scrub")

    private fun assertCard(day: LocalDate, weight: String, against: String?) {
        compose.waitUntil(5_000) { cards().any { day.toString() in it.texts() } }
        val texts = cards().single().texts()
        assertEquals(listOf(day.toString(), weight), texts.take(2))
        if (against == null) assertEquals("nothing to compare it with", 2, texts.size)
        else assertTrue("$texts", texts[2].endsWith(against))
    }

    private fun legend(): List<String> =
        compose.onNodeWithTag("legend").fetchSemanticsNode().children.flatMap { it.texts() }

    /** How far the page has been scrolled, in pixels. */
    private fun scrolled(): Float = compose
        .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
}
