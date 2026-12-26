package tech.idct.weighttracker.e2e

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.unit.ColorProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.R
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetKind
import tech.idct.weighttracker.widget.WidgetLook
import tech.idct.weighttracker.widget.WidgetPainter
import tech.idct.weighttracker.widget.WidgetPalette
import tech.idct.weighttracker.widget.card
import tech.idct.weighttracker.widget.chartFrame
import tech.idct.weighttracker.widget.launchIntent
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What a widget looks like: its colours by day and by night, and what is painted in its pictures. */
class WidgetLookTest {

    private val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    private val cells = mapOf(
        WidgetKind.RING to (186 to 212), WidgetKind.BAR to (386 to 213), WidgetKind.CHART to (386 to 213),
        WidgetKind.BIG to (386 to 426), WidgetKind.GLANCE to (411 to 146), WidgetKind.GLANCE_COMPACT to (186 to 106),
    )

    private val states = WidgetStates.kilograms.all.filterKeys {
        it in setOf("running", "behind", "missed", "locked", "no-plan")
    }

    private fun Bitmap.count(colour: Int): Int {
        val pixels = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
        return pixels.count { it == colour }
    }

    // ---- day and night -------------------------------------------------------

    /**
     * The app is closed when the sun sets, so a widget on the System theme is sent to the
     * launcher in both looks. One and the same widget is shown here on a phone by day and on
     * one by night: its card, its texts and its pictures have to turn together.
     */
    @SdkSuppress(minSdkVersion = 31)
    @Test
    fun oneWidgetIsLightByDayAndDarkByNight() = states.forEach { (state, data) ->
        cells.forEach { (kind, cell) ->
            val sent = WidgetViews.compose(WidgetViews.Shot(kind, cell, data))
            listOf(false, true).forEach { night ->
                val where = "$kind $state by ${if (night) "night" else "day"}"
                val view = WidgetViews.inflate(sent, cell, WidgetViews.phone(night = night))
                val own = WidgetPalette(night, data.behind)
                val other = WidgetPalette(!night, data.behind)
                val picture = WidgetViews.picture(view, behind = Color.MAGENTA)

                assertTrue("$where: the card", picture.count(own.background) > picture.width * picture.height / 4)
                assertEquals("$where: a card of the other look", 0, picture.count(other.background))
                WidgetViews.texts(view).forEach { text ->
                    assertTrue(
                        "$where: \"${text.text}\" is ${Integer.toHexString(text.currentTextColor)}",
                        text.currentTextColor in listOf(own.onSurface, own.muted, own.onTrack, own.behindColor),
                    )
                }
                if (WidgetViews.pictures(view).isNotEmpty()) {
                    assertTrue("$where: the pictures", picture.count(own.accent) > 100)
                    assertEquals("$where: a picture of the other look", 0, picture.count(other.accent))
                }
            }
        }
    }

    /** Light and Dark are choices about the app, and the phone's own setting is no part of them. */
    @Test
    fun aChosenThemeStaysByDayAndByNight() = listOf(false, true).forEach { dark ->
        val data = WidgetStates.kilograms.running.copy(dark = dark, followsSystem = false)
        cells.forEach { (kind, cell) ->
            val sent = WidgetViews.compose(WidgetViews.Shot(kind, cell, data))
            listOf(false, true).forEach { night ->
                val view = WidgetViews.inflate(sent, cell, WidgetViews.phone(night = night))
                val picture = WidgetViews.picture(view, behind = Color.MAGENTA)
                val own = WidgetPalette(dark, behind = false)
                val where = "$kind, dark=$dark, night=$night"
                assertTrue(where, picture.count(own.background) > picture.width * picture.height / 4)
                assertTrue(where, picture.count(own.accent) > 100)
            }
        }
    }

    // ---- before Android 12 ---------------------------------------------------

    /** A card of the kind that is drawn where a view on a launcher cannot have round corners. */
    private class Card(val shape: Int, val radius: Float) : GlanceAppWidget() {
        override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {
            Box(
                GlanceModifier.fillMaxSize().card(
                    ColorProvider(androidx.compose.ui.graphics.Color.Blue), radius, shape, sdk = 30,
                ),
            ) {}
        }
    }

    /**
     * Android 11 and older have no emulator here. This is their card on this phone: the shape
     * with its corners drawn in and tinted.
     */
    @Test
    fun beforeAndroid12TheCornersAreInTheCard() {
        listOf(R.drawable.widget_card to 16f, R.drawable.widget_chip to 11f).forEach { (shape, radius) ->
            val views = runBlocking { Card(shape, radius).compose(app, size = DpSize(120.dp, 60.dp)) }
            val picture = WidgetViews.picture(WidgetViews.inflate(views, 120 to 60), behind = Color.MAGENTA)
            assertEquals("the corner is cut", Color.MAGENTA, picture.getPixel(1, 1))
            assertEquals(Color.MAGENTA, picture.getPixel(picture.width - 2, picture.height - 2))
            assertEquals("the middle has the colour", Color.BLUE, picture.getPixel(picture.width / 2, picture.height / 2))
            assertEquals("and so have the sides", Color.BLUE, picture.getPixel(picture.width / 2, 1))
        }
        assertNull("nor can one be sent in two looks", WidgetLook.of(WidgetStates.kilograms.running, sdk = 30).night)
    }

    // ---- the pictures --------------------------------------------------------

    private val day = WidgetPalette(dark = false, behind = false)

    @Test
    fun theRingIsAsLongAsThePlanIsDone() = listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { progress ->
        val size = 400
        val ring = WidgetPainter.ring(size, progress, day)
        val radius = size / 2f - size * 0.079f / 2f
        val filled = (0 until 360).count { degree ->
            // Clockwise from twelve o'clock.
            val angle = (degree - 90) * PI / 180
            val x = (size / 2 + radius * cos(angle)).roundToInt()
            val y = (size / 2 + radius * sin(angle)).roundToInt()
            ring.getPixel(x.coerceIn(0, size - 1), y.coerceIn(0, size - 1)) == day.accent
        }
        // Each end of the arc is round and reaches a little further.
        assertEquals("$progress", 360 * progress, filled.toFloat(), if (progress in 0.01f..0.99f) 12f else 1f)
        if (progress == 0.25f) {
            val diagonal = (radius * 0.707f).toInt()
            assertEquals(
                "the first quarter is the upper right",
                day.accent, ring.getPixel(size / 2 + diagonal, size / 2 - diagonal),
            )
        }
    }

    @Test
    fun theBarIsAsLongAsThePlanIsDone() = listOf(0f, 0.1f, 0.43f, 1f).forEach { progress ->
        val bar = WidgetPainter.track(1_000, 20, progress, day)
        val filled = (0 until 1_000).count { bar.getPixel(it, 10) == day.accent }
        assertEquals("$progress", 1_000 * progress, filled.toFloat(), 2f)
    }

    private fun axes(fontScale: Float, nameGoal: Boolean = false) = WidgetPainter.Axes(
        WeightUnit.KG, textSp = 9.5f, typeface = Typeface.MONOSPACE, nameGoal = nameGoal, fontScale = fontScale,
    )

    private fun chart(
        heightDp: Int, axes: WidgetPainter.Axes, data: WidgetData = WidgetStates.kilograms.running,
    ): Bitmap = WidgetPainter.sparkline(
        720, heightDp * 2, chartFrame(app, data.stats!!, data), data.stats!!, day, density = 2f, axes = axes,
    )

    /** The height of the tallest figure in the gutter left of the plot, in pixels. */
    private fun figureHeight(chart: Bitmap): Int {
        fun written(y: Int) = (0 until 60).any { chart.getPixel(it, y) != 0 }
        var tallest = 0
        var run = 0
        (0 until chart.height).forEach { y ->
            run = if (written(y)) run + 1 else 0
            tallest = maxOf(tallest, run)
        }
        return tallest
    }

    /** They were 9.5 sp whatever the reader asked for, next to a header twice as large. */
    @Test
    fun theFiguresOnTheAxesFollowTheTextSize() {
        val normal = figureHeight(chart(200, axes(1f)))
        val large = figureHeight(chart(200, axes(2f)))
        assertTrue("$normal px at 1.0x", normal in 11..16)
        assertTrue("$large px at 2.0x, $normal at 1.0x", large >= normal * 1.9f)

        // On a small chart they stop where they would leave no room for the chart.
        val small = figureHeight(chart(80, axes(2f)))
        assertTrue("$small px on a small one", small > normal && small < large)
        assertEquals("and are never under their usual size", normal, figureHeight(chart(40, axes(2f))))
    }

    /** As on the home chart: at its own height beside the plot, in the colour of a figure that counts. */
    @Test
    fun aChartNamesTheGoalBesideItsHeight() {
        fun written(chart: Bitmap) = (0 until chart.height).filter { y -> (0 until 60).any { chart.getPixel(it, y) == day.onSurface } }
        val down = written(chart(100, axes(1f)))
        val up = written(chart(100, axes(1f), WidgetStates.kilograms.gain))
        assertTrue("on the axis of a plan to lose: $down", down.isNotEmpty() && down.min() > 140)
        assertTrue("at the top of one to gain: $up", up.isNotEmpty() && up.max() < 60)
        assertTrue(
            "with that it needs no other name",
            chart(100, axes(1f, nameGoal = true)).sameAs(chart(100, axes(1f))),
        )
    }

    /** Out of view it is named with the way to it, and grows further where no header has it. */
    @Test
    fun aChartPointsToAGoalOutOfView() {
        val far = WidgetStates.pounds.running
        fun written(nameGoal: Boolean) = chart(100, axes(2f, nameGoal), far).let { chart ->
            assertTrue("not beside the plot", (0 until chart.height).none { y -> (0 until 60).any { chart.getPixel(it, y) == day.onSurface } })
            (0 until chart.height).count { y -> (60 until chart.width).any { chart.getPixel(it, y) == day.onSurface } }
        }
        val (small, large) = written(false) to written(true)
        assertTrue("$small px, and $large where nothing else names it", small > 10 && large > small)
    }

    // ---- where a tap leads ---------------------------------------------------

    @Test
    fun aTapOpensTheAppAndOnALockedWidgetTheUnlock() {
        mapOf(false to MainActivity.ROUTE_HOME, true to MainActivity.ROUTE_PAYWALL).forEach { (locked, route) ->
            val intent = launchIntent(app, locked)
            assertEquals(MainActivity::class.java.name, intent.component!!.className)
            assertEquals(route, intent.getStringExtra(MainActivity.EXTRA_ROUTE))
            // From a launcher, and into the app that may be open already.
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        }
    }
}
