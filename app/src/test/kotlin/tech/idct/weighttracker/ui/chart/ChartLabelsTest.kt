package tech.idct.weighttracker.ui.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.Win
import kotlin.math.max
import kotlin.math.sin

/**
 * Where the texts of a chart stand, for the home chart and the widgets alike. In dp, with the
 * figures as wide and as high as they are at the usual text size and at twice that.
 */
class ChartLabelsTest {

    private val charWidth = 5.7f
    private val lineHeight = 12.5f
    private val scales = listOf(1f, 1.3f, 2f)

    private fun sizeOf(chars: Int, scale: Float) = Size(chars * charWidth * scale, lineHeight * scale)

    /** Plans of many lengths, down and up, near and far, with half a kilo of noise on them. */
    private fun plans(): Sequence<Pair<String, ChartFrame>> = sequence {
        for (kg in listOf(-7f, -2f, 3f, 7.4f, 30f)) for (span in listOf(13, 60, 152, 400, null)) {
            val length = span ?: 120
            for (part in listOf(0f, 0.1f, 0.5f, 0.9f, 1f, 1.2f)) for (off in listOf(-0.7f, 0.1f, 0.5f)) {
                val today = (length * part).toInt()
                val readings = (0..today).map { day ->
                    val line = if (span == null) 82f - kg * 0.4f * day / length else 82f - kg * minOf(1f, day / length.toFloat())
                    day to line + (off * day / max(1, today) + 0.4f * sin(day * 1.7f)) * if (day == 0) 0f else 1f
                }
                val finish = if (span != null && part in 0.05f..0.99f) today + max(1, ((length - today) * 1.1f).toInt()) else null
                yield("$kg kg in $span days, day $today, $off off" to frameOf(today, span, 82f, 82f - kg, finish, readings))
            }
        }
    }

    private fun charts(): Sequence<Triple<String, ChartFrame, Plot>> = plans().flatMap { (name, frame) ->
        ChartRange.entries.asSequence().map { range ->
            Triple("$name, ${range.label}", frame, plotOf(frame, frame.window(range), width = 240f, height = 110f))
        }
    }

    /** Every place the readings' line passes through, a quarter of a day apart. */
    private fun line(frame: ChartFrame, plot: Plot): List<Offset> =
        frame.readings.zipWithNext { (day, a), (next, b) ->
            (0..(next - day) * 4).map { i ->
                val t = i / 4f / (next - day)
                Offset(plot.x(day + t * (next - day)), plot.y(a.kg + (b.kg - a.kg) * t))
            }
        }.flatten() + frame.readings.map { (day, entry) -> Offset(plot.x(day.toFloat()), plot.y(entry.kg)) }

    private fun assertStandsClear(name: String, frame: ChartFrame, plot: Plot, at: Offset, size: Size) {
        val under = line(frame, plot).filter { (x, y) ->
            x in at.x..(at.x + size.width) && y in (at.y - 3f)..(at.y + size.height + 3f)
        }
        assertTrue("$name: the label at $at is on a reading", under.isEmpty())
    }

    // ---- the goal beside its ring ----------------------------------------------

    /** Pushed clear of the lines without a limit it stood beside today's weight and named that. */
    @Test
    fun `the goal is named at its ring or not on the plot at all`() {
        var named = 0
        for ((name, frame, plot) in charts()) for (scale in scales) {
            val size = sizeOf("75.0 goal".length, scale)
            val at = goalLabel(frame, plot, size, dp = 1f) ?: continue
            named++
            val goal = plot.y(frame.goalKg!!)
            assertTrue("$name: ${at.y} is too far from $goal", max(goal - (at.y + size.height), at.y - goal) <= size.height)
            assertTrue("$name: the ring is in view", frame.targetDay!! in plot.win)
            assertTrue("$name: inside the plot", at.x >= plot.left && at.y >= plot.top && at.y + size.height <= plot.bottom)
            assertStandsClear(name, frame, plot, at, size)
        }
        assertTrue("some of them are", named > 50)
    }

    @Test
    fun `beside the level line after a short plan there is room for it`() {
        val frame = frameOf(today = 3, span = 7, startKg = 82f, targetKg = 81f, finish = 5)
        val plot = plotOf(frame, frame.window(ChartRange.PLAN))
        val at = goalLabel(frame, plot, sizeOf(9, 1f), dp = 1f)!!
        assertTrue("right of the ring", at.x > plot.x(7f))
    }

    /** Day 24 of a fortnight that ran out: 80.9 kg, and "80.0 goal" stood beside that dot. */
    @Test
    fun `it does not stand beside today's weight`() {
        val stalled = (0..13).map { it to 82f - 1.1f * it / 13 }
        val frame = frameOf(today = 13, span = 13, startKg = 82f, targetKg = 80f, readings = stalled)
        val plot = plotOf(frame, frame.window(ChartRange.PLAN))
        val size = sizeOf(9, 1f)
        val at = goalLabel(frame, plot, size, dp = 1f)!!
        val fromGoal = plot.y(80f) - (at.y + size.height)
        val fromToday = at.y - plot.y(80.9f)
        assertTrue("$fromGoal from the goal, $fromToday from today", fromToday > fromGoal * 2)
        // A month in, the line runs down over the width of the label, and there is no such place.
        val long = frameOf()
        assertNull(goalLabel(long, plotOf(long, long.window(ChartRange.PLAN)), sizeOf(9, 1f), dp = 1f))
    }

    /** Its ring stood six days before the right edge: in the past on the shorter ranges. */
    @Test
    fun `a goal without a date has neither a ring nor a label beside it`() {
        val frame = frameOf(today = 50, span = null, startKg = 82f, targetKg = 78f, readings = (0..50).map { it to 82f - it * 0.034f })
        assertNull(frame.targetDay)
        ChartRange.entries.forEach { range ->
            assertTrue("its level is in view", frame.weights(frame.window(range)).goal)
            assertNull(goalLabel(frame, plotOf(frame, frame.window(range)), sizeOf(9, 1f), dp = 1f))
        }
    }

    // ---- the way to a goal out of view -----------------------------------------

    @Test
    fun `the way to the goal is never on a reading`() {
        var above = 0
        var bottom = 0
        for ((name, frame, plot) in charts()) for (scale in scales) {
            if (frame.weights(plot.win).goal) continue
            val size = sizeOf("112.0 goal →".length, scale)
            val pointer = placePointer(frame, plot, size, dp = 1f)
            assertStandsClear(name, frame, pointer.plot, pointer.at, size)
            assertTrue("$name: in the picture", pointer.at.y >= 0f && pointer.at.y + size.height <= pointer.plot.bottom)
            assertEquals("$name: the plot still ends where it did", plot.bottom, pointer.plot.bottom, 0.01f)
            if (pointer.at.y < pointer.plot.top) above++
            if (pointer.at.y > pointer.plot.top + size.height) bottom++
        }
        assertTrue("all three places are used: $above above, $bottom below", above > 0 && bottom > 0)
    }

    /** A plan to gain, whose lowest reading is on the axis: the corner had no room to spare. */
    @Test
    fun `it does not hide today on a plan to gain`() {
        val week = listOf(60.2f, 60.0f, 60.1f, 59.9f, 60.0f, 59.5f, 59.6f).mapIndexed { i, kg -> 44 + i to kg }
        val frame = frameOf(today = 50, span = 180, startKg = 58f, targetKg = 65f, readings = listOf(0 to 58f) + week)
        val plot = plotOf(frame, frame.window(ChartRange.D7))
        val size = sizeOf("65.0 goal →".length, 1f)
        val pointer = placePointer(frame, plot, size, dp = 1f)
        assertStandsClear("the week", frame, pointer.plot, pointer.at, size)
    }

    // ---- the dates --------------------------------------------------------------

    private val Plot.picture get() = right + 11f

    private fun dates(frame: ChartFrame, plot: Plot, scale: Float = 1f, rows: Int = 2) =
        dateLabels(frame, plot, rows, plot.picture, gap = 4f) { it.length * charWidth * scale }

    private fun List<DateLabel>.of(kind: DateKind) = singleOrNull { it.kind == kind }

    @Test
    fun `today always has its date, and no two dates touch`() {
        for ((name, frame, plot) in charts()) for (scale in scales) for (rows in 1..2) {
            val at = "$name, ${scale}x, $rows rows"
            val dates = dates(frame, plot, scale, rows)
            assertNotNull("$at: today has no date", dates.of(DateKind.TODAY))
            if (rows == 2 && frame.landingDay?.let { it in plot.win && it != frame.today } == true) {
                assertNotNull("$at: the landing has no date", dates.of(DateKind.LANDING))
            }
            assertEquals("$at: a day is named twice", dates.size, dates.map { it.day }.toSet().size)
            dates.groupBy { it.row }.values.forEach { row ->
                row.sortedBy { it.left }.zipWithNext { a, b ->
                    assertTrue("$at: ${a.text} runs into ${b.text}", a.right < b.left)
                }
            }
            dates.forEach {
                assertTrue("$at: ${it.text} is cut", it.left >= 0f && it.right <= plot.picture + 0.01f)
            }
        }
    }

    /** The worked example four days before its end, with the trend landing six days late. */
    @Test
    fun `today keeps its date in the last days of a plan`() {
        for ((day, span, landing) in listOf(Triple(148, 152, 158), Triple(29, 30, 34))) {
            val frame = frameOf(today = day, span = span, finish = landing)
            val dates = dates(frame, plotOf(frame, frame.window(ChartRange.PLAN)))
            assertEquals(day, dates.of(DateKind.TODAY)?.day)
            assertEquals(landing, dates.of(DateKind.LANDING)?.day)
        }
    }

    /** The two answers of the chart come first, and the calendar fills in below them. */
    @Test
    fun `the calendar stands under the landings, and in the first row without them`() {
        val frame = frameOf(finish = 131)
        val whole = dates(frame, plotOf(frame, frame.window(ChartRange.PLAN)))
        assertEquals("the landing", 0, whole.of(DateKind.LANDING)?.row)
        assertEquals("the target date has its place too", 152, whole.of(DateKind.TARGET)?.day)
        assertTrue(whole.filter { it.kind == DateKind.CALENDAR }.let { it.size >= 3 && it.all { date -> date.row == 1 } })
        assertEquals("today is among them", 1, whole.of(DateKind.TODAY)?.row)
        val month = dates(frame, plotOf(frame, frame.window(ChartRange.D30)))
        assertTrue("$month", month.isNotEmpty() && month.all { it.row == 0 })
    }

    /** Both on one day: named once, in the trend's colour, whose dot would have no name. */
    @Test
    fun `a trend that lands on the target date is named once`() {
        val frame = frameOf(finish = 152)
        val dates = dates(frame, plotOf(frame, frame.window(ChartRange.PLAN)))
        assertEquals(DateKind.LANDING, dates.single { it.day == 152 }.kind)
    }

    /** A widget pays for a second row with a fifth of its plot, so it has to be needed. */
    @Test
    fun `a second row is for days of the plan that would lose their date`() {
        fun needs(finish: Int, today: Int = 57) = frameOf(today = today, finish = finish).let {
            val plot = plotOf(it, it.sparkline)
            needsTwoDateRows(it, plot, plot.picture, 3f) { text -> text.length * charWidth }
        }
        assertFalse("months apart", needs(finish = 110))
        assertTrue("days apart", needs(finish = 148))
        assertTrue("the trend lands next to today", needs(finish = 60, today = 55))
    }

    /** 08-27 at one end of a year and 08-27 at the other; 01-01 three times in three years. */
    @Test
    fun `no two dates of one chart are the same text`() {
        for (days in 10..1461 step 7) for (scale in scales) {
            val frame = frameOf(today = days / 3, span = days, startKg = 90f, targetKg = 80f, finish = days + 5)
            val dates = dates(frame, plotOf(frame, frame.window(ChartRange.PLAN)), scale)
            assertEquals("$days days: ${dates.map { it.text }}", dates.size, dates.map { it.text }.toSet().size)
        }
        val year = frameOf(today = 0, span = 365, startKg = 85f, targetKg = 80f)
        val dates = dates(year, plotOf(year, year.window(ChartRange.PLAN)))
        assertEquals("2026-07-02", dates.of(DateKind.TODAY)?.text)
        assertEquals("2027-07-02", dates.of(DateKind.TARGET)?.text)
        assertTrue("months have a year too", dates.any { it.text == "2027-01" })
        val months = frameOf()
        assertTrue("a shorter one does without", dates(months, plotOf(months, months.window(ChartRange.PLAN))).all { it.text.length == 5 })
    }

    @Test
    fun `a chart without a goal has today and a calendar`() {
        val frame = frameWithoutPlan(0 to 82f, 20 to 81f, 40 to 80f)
        val dates = dates(frame, plotOf(frame, frame.window(ChartRange.PLAN)))
        assertEquals(40, dates.of(DateKind.TODAY)?.day)
        assertTrue(dates.size > 3 && dates.all { it.row == 0 })
    }

    @Test
    fun `a plot turns days and weights into places and back`() {
        val plot = Plot(left = 30f, top = 10f, width = 300f, height = 100f, win = Win(10f, 40f), lo = 75f, hi = 80f)
        assertEquals(130f, plot.x(20f), 0.001f)
        assertEquals("the floor is the bottom", plot.bottom, plot.y(75f), 0.001f)
        assertEquals(20f, plot.dayAt(130f), 0.001f)
        val lower = plot.startingAt(30f)
        assertEquals("the same floor", plot.bottom, lower.y(75f), 0.001f)
        assertEquals(30f, lower.y(80f), 0.001f)
    }
}
