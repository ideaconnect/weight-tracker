package tech.idct.weighttracker.e2e

import android.content.Context
import android.graphics.Picture
import android.util.Log
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.domain.Win
import tech.idct.weighttracker.ui.chart.ChartInks
import tech.idct.weighttracker.ui.chart.ChartPainter
import tech.idct.weighttracker.ui.chart.Plot
import tech.idct.weighttracker.ui.chart.readableDays
import tech.idct.weighttracker.ui.theme.LightWtColors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.system.measureNanoTime

/**
 * What is really painted on the home chart, read back from its pixels: that every line of §6 is
 * there, in its colour and at its height, and how long a frame of it takes.
 */
class ChartDrawingTest {

    private val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val density = Density(2.75f, 1f)
    private val size = Size(331f * density.density, 206f * density.density)
    private val measurers = mutableMapOf<Float, TextMeasurer>()
    private val paper = Color.White

    private inner class Drawn(case: ChartCase, range: ChartRange? = null, fontScale: Float = 1f) {
        val stats = case.stats
        val status = if (stats?.behind == true) LightWtColors.behind else LightWtColors.onTrack
        val frame = ChartFrame(stats, case.entries, ChartCase.today, readableDays(411f))
        val win = frame.window(range ?: frame.opening)
        private val painter = painter(frame, win, case, fontScale)
        val plot: Plot = painter.plot(size)
        private val pixels: PixelMap = ImageBitmap(size.width.toInt(), size.height.toInt()).also { bitmap ->
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), size) {
                drawRect(paper)
                with(painter) { paint(scrubbed = null) }
            }
        }.toPixelMap()

        /** Whether [colour] is within [reach] dp of a day and a weight. */
        fun has(colour: Color, day: Float, kg: Float, reach: Float = 1f) = hasAt(colour, plot.x(day), plot.y(kg), reach)

        fun hasAt(colour: Color, x: Float, y: Float, reach: Float = 1f): Boolean {
            val around = (reach * density.density).roundToInt()
            return (-around..around).any { dx ->
                (-around..around).any { dy ->
                    val (px, py) = (x + dx).roundToInt() to (y + dy).roundToInt()
                    px in 0 until pixels.width && py in 0 until pixels.height && near(pixels[px, py], colour)
                }
            }
        }

        fun at(day: Float, kg: Float): Color = pixels[plot.x(day).roundToInt(), plot.y(kg).roundToInt()]

        /** How much of the straight line between two points is [colour], from 0 to 1. */
        fun share(colour: Color, from: Pair<Float, Float>, to: Pair<Float, Float>): Float {
            val steps = 200
            return (0..steps).count { i ->
                val t = i / steps.toFloat()
                has(colour, from.first + (to.first - from.first) * t, from.second + (to.second - from.second) * t, reach = 0.5f)
            } / (steps + 1f)
        }

        private val gutterWidth = (plot.left - 3f * density.density).toInt()

        /** The heights beside the plot at which something is written in [colour]. */
        fun gutter(colour: Color): List<Int> = (0 until pixels.height).filter { y ->
            (0 until gutterWidth).any { near(pixels[it, y], colour) }
        }

        /** The first pixel from the left with anything on it, of the figures beside the plot. */
        fun firstInk(): Int = (0 until gutterWidth).first { x ->
            (0 until plot.bottom.toInt()).any { !near(pixels[x, it], paper) }
        }
    }

    private fun painter(frame: ChartFrame, win: Win, case: ChartCase, fontScale: Float = 1f): ChartPainter {
        val density = Density(density.density, fontScale)
        val measurer = measurers.getOrPut(fontScale) {
            TextMeasurer(createFontFamilyResolver(app), density, LayoutDirection.Ltr)
        }
        val status = if (case.stats?.behind == true) LightWtColors.behind else LightWtColors.onTrack
        return ChartPainter(frame, win, case.stats, case.unit, ChartInks(LightWtColors, status), measurer, density)
    }

    private fun near(a: Color, b: Color, tolerance: Float = 0.06f) =
        max(abs(a.red - b.red), max(abs(a.green - b.green), abs(a.blue - b.blue))) < tolerance

    /** The colour of [ink] at that strength on the paper. */
    private fun faint(ink: Color, alpha: Float) = ink.copy(alpha = alpha).compositeOver(paper)

    private val ahead = ChartCase.plan("ahead", 82.4f, 75f, 152, 57, offKg = -0.6f)

    @Test
    fun everyReadingIsOnTheChartInTheStatusColour() {
        for (case in listOf(ahead, ChartCase.plan("behind", 82.4f, 75f, 152, 57, offKg = 1.2f))) {
            val chart = Drawn(case)
            val other = if (case.stats!!.behind) LightWtColors.onTrack else LightWtColors.behind
            chart.frame.readings.forEach { (day, entry) ->
                assertTrue("${case.name}, day $day", chart.has(chart.status, day.toFloat(), entry.kg))
                assertFalse("${case.name}, day $day", chart.has(other, day.toFloat(), entry.kg, reach = 3f))
            }
            val (day, entry) = chart.frame.readings.last()
            val radius = 3f / (chart.plot.width / density.density / chart.win.width)
            assertTrue("the latest is the large dot", chart.has(chart.status, day + radius, entry.kg, reach = 0.5f))
        }
    }

    @Test
    fun thePlanLineRunsToTheGoalInsideItsBand() {
        val chart = Drawn(ahead)
        val plan = ahead.stats!!.plan
        val grey = faint(LightWtColors.muted, 0.85f)
        fun line(off: Float) = (60f to PlanMath.planKgAt(plan, 60f) + off) to (150f to PlanMath.planKgAt(plan, 150f) + off)
        fun drawn(off: Float) = line(off).let { (from, to) -> chart.share(grey, from, to) }
        assertTrue("dashed: ${drawn(0f)}", drawn(0f) in 0.3f..0.95f)
        assertTrue("and nowhere else: ${drawn(1.2f)}", drawn(1.2f) < 0.12f)

        // Level with the goal once it is there, and the goal's ring at that place, hollow.
        assertTrue(chart.share(grey, 152.5f to 75f, 156f to 75f) > 0.3f)
        val ring = 3.5f * chart.win.width / (chart.plot.width / density.density)
        assertTrue("the ring", chart.has(LightWtColors.onSurface, 152f - ring, 75f) && chart.has(LightWtColors.onSurface, 152f + ring, 75f))

        // The band is as high as it says: tinted at half a kilogram, paper at 0.8.
        val tint = faint(chart.status, 0.09f)
        fun tinted(off: Float) = (62..100).count { near(chart.at(it.toFloat(), PlanMath.planKgAt(plan, it.toFloat()) + off), tint, 0.02f) }
        for (side in listOf(1f, -1f)) {
            assertTrue("inside: ${tinted(0.5f * side)} of 39 days", tinted(0.5f * side) > 30)
            assertEquals("outside", 0, tinted(0.75f * side))
        }
    }

    /** §6's answer to "when": dotted, to the goal's own level on the day named under it. */
    @Test
    fun theTrendEndsOnTheGoalOnTheDayItLands() {
        for (case in listOf(ahead, ChartCase.plan("gaining", 60f, 68f, 152, 57, offKg = -0.6f))) {
            val chart = Drawn(case)
            val (day, entry) = chart.frame.readings.last()
            val landing = chart.frame.landingDay!!.toFloat()
            val goal = case.stats!!.targetKg
            val dotted = chart.share(LightWtColors.trend, day + 3f to entry.kg + (goal - entry.kg) * 3f / (landing - day), landing to goal)
            assertTrue("${case.name}: dotted: $dotted", dotted in 0.2f..0.95f)
            assertTrue("${case.name}: a dot where it lands", chart.hasAt(LightWtColors.trend, chart.plot.x(landing), chart.plot.y(goal), reach = 1f))
            assertFalse("${case.name}: and not beyond", chart.has(LightWtColors.trend, landing + 5f, goal, reach = 2f))
            val date = chart.plot.bottom + 11f * density.density
            assertTrue("${case.name}: its date in the same blue", chart.hasAt(LightWtColors.trend, chart.plot.x(landing), date, reach = 9f))
        }
    }

    @Test
    fun todayHasItsLineAndItsDate() {
        val chart = Drawn(ahead)
        val x = chart.plot.x(57f)
        val line = faint(chart.status, 0.8f)
        val heights = (chart.plot.top.toInt()..chart.plot.bottom.toInt())
        val drawn = heights.count { chart.hasAt(line, x, it.toFloat(), reach = 0.4f) } / heights.count().toFloat()
        assertTrue("dashed: $drawn", drawn in 0.3f..0.95f)
        val dates = chart.plot.bottom + 22f * density.density
        assertTrue("its date", chart.hasAt(chart.status, x, dates, reach = 8f))
    }

    /** In bold beside the plot, wherever the goal's own height is on it. */
    @Test
    fun theGoalIsNamedBesideItsHeight() {
        val undated = ChartCase.plan("no deadline", 82f, 78f, 0, 50, perDay = 0.034f)
        for ((case, range) in listOf(ahead to ChartRange.PLAN, undated to ChartRange.PLAN, undated to ChartRange.D7, undated to ChartRange.D30)) {
            val chart = Drawn(case, range)
            val name = "${case.name}, ${range.label}"
            val goal = chart.plot.y(case.stats!!.targetKg)
            val written = chart.gutter(LightWtColors.onSurface)
            assertTrue("$name: at $written, and the goal at $goal", written.isNotEmpty())
            assertTrue("$name: at $written, and the goal at $goal", written.all { abs(it - goal) < 7f * density.density })
        }
        val far = Drawn(ChartCase.plan("far", 110f, 80f, 365, 30))
        assertTrue("one out of view has no height to stand at", far.gutter(LightWtColors.onSurface).isEmpty())
    }

    /** At twice the text size "83.0" was cut to "33.0", and pounds have a digit more. */
    @Test
    fun theFiguresBesideThePlotAreWhole() {
        val pounds = ChartCase(ahead.name, ahead.entries, ahead.stats, WeightUnit.LB)
        for (case in listOf(ahead, pounds)) for (fontScale in listOf(1f, 1.5f, 2f)) for (range in ChartRange.entries) {
            val ink = Drawn(case, range, fontScale).firstInk()
            assertTrue("${case.unit.label}, ${range.label} at ${fontScale}x begins at $ink px", ink >= density.density)
        }
    }

    // ---- how long a frame takes ----------------------------------------------

    /**
     * Three years of mornings. A frame is what a phone records of the chart, which is the app's
     * part of it, and there are 16 ms for one. The middle of thirty is judged, because a shared
     * machine takes a single one of them for itself.
     */
    @Test
    fun threeYearsOfWeightsAreDrawnInTime() {
        for (case in listOf(
            ChartCase.weights("no goal", 1095, perDay = 0.004f),
            ChartCase.plan("a plan of four years", 100f, 88f, 1460, 1095),
        )) {
            val frame = ChartFrame(case.stats, case.entries, ChartCase.today, readableDays(411f))
            assertEquals(1096, frame.readings.size)
            val whole = frame.bounds
            val opened = middle {
                val opened = ChartFrame(case.stats, case.entries, ChartCase.today, readableDays(411f))
                record(painter(opened, opened.window(ChartRange.PLAN), case), null)
            }
            var win = whole
            val pinched = middle {
                win = frame.pinched(win, 0.6f, 0.6f, spread = 1.03f)
                record(painter(frame, win, case), null)
            }
            val still = painter(frame, whole, case)
            record(still, null)
            var x = 40f
            val scrubbed = middle {
                x += 9f
                record(still, frame.nearest(still.plot(size).dayAt(x * density.density), whole))
            }
            val figures = "${case.name}: opened in %.1f ms, a step of a pinch %.1f ms, a finger on it %.1f ms"
                .format(opened, pinched, scrubbed)
            Log.i("ChartDrawing", figures)
            println(figures)
            assertTrue(figures, opened < FRAME_MS && pinched < FRAME_MS && scrubbed < FRAME_MS)
        }
    }

    private fun middle(frame: () -> Unit): Double {
        repeat(5) { frame() }
        return List(30) { measureNanoTime(frame) / 1e6 }.sorted()[15]
    }

    private fun record(painter: ChartPainter, scrubbed: Pair<Int, WeightEntry>?) {
        val picture = Picture()
        val canvas = Canvas(picture.beginRecording(size.width.toInt(), size.height.toInt()))
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, canvas, size) { with(painter) { paint(scrubbed) } }
        picture.endRecording()
    }

    private companion object {
        const val FRAME_MS = 16.0
    }
}
