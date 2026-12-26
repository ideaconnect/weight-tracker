package tech.idct.weighttracker.e2e

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.debug.SeedData
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.Tone
import tech.idct.weighttracker.widget.BarWidget
import tech.idct.weighttracker.widget.BigWidget
import tech.idct.weighttracker.widget.ChartWidget
import tech.idct.weighttracker.widget.GlanceCompactWidget
import tech.idct.weighttracker.widget.GlanceWidget
import tech.idct.weighttracker.widget.RingWidget
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetPalette

/**
 * What a widget says when it is read out rather than looked at.
 *
 * A launcher reads type as it is written, and §8's widgets are written tight:
 * "−0.4" is a minus sign and a number, "43%" on its own is a percentage of
 * nothing, and the chip's "−0.4 vs plan" means 0.4 kg *ahead* —
 * a sign belonging to the weight and not to the verdict. Worse, three of the
 * pictures carry figures that appear nowhere else on their widget: the 2x2's
 * ring holds its own percentage, and both sparklines are the only place their
 * window and their status exist.
 *
 * The wording itself is pinned by FormatPlanCopyTest, which needs no device.
 * What this pins is the wiring: that the words reach the views a host inflates.
 * [GlanceAppWidget.compose] gives the RemoteViews a launcher would be handed and
 * `apply` inflates them into the real view tree, so what is walked below is what
 * an accessibility service would walk.
 */
class WidgetSpeechTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app: Context get() = instrumentation.targetContext.applicationContext

    /** One node of the inflated tree: what it shows, in which colour, and what it would say. */
    private data class Node(val text: String?, val description: String?, val colour: Int?)

    private data class Case(val label: String, val widget: GlanceAppWidget, val w: Int, val h: Int)

    private fun cases() = listOf(
        Case("ring-2x2", RingWidget(), 186, 212),
        Case("bar-4x2", BarWidget(), 386, 213),
        Case("chart-4x2", ChartWidget(), 386, 213),
        Case("big-4x4", BigWidget(), 386, 426),
        Case("glance-4x1", GlanceWidget(), 411, 146),
        Case("compact-2x1", GlanceCompactWidget(), 186, 106),
    )

    private fun render(case: Case): List<Node> {
        val remoteViews = runBlocking { case.widget.compose(app, size = DpSize(case.w.dp, case.h.dp)) }
        val nodes = mutableListOf<Node>()
        val density = app.resources.displayMetrics.density
        instrumentation.runOnMainSync {
            val parent = FrameLayout(app)
            val view = remoteViews.apply(app, parent)
            val wPx = (case.w * density).toInt()
            val hPx = (case.h * density).toInt()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, wPx, hPx)
            walk(view, nodes)
        }
        return nodes
    }

    private fun walk(view: View, out: MutableList<Node>) {
        val text = (view as? TextView)?.text?.toString()?.takeIf { it.isNotBlank() }
        val description = view.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        if (text != null || description != null) {
            out += Node(text, description, (view as? TextView)?.currentTextColor)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) walk(view.getChildAt(i), out)
        }
    }

    /**
     * The invariant, over every widget and both status colours: nothing that is
     * written as symbols is left to be read as symbols.
     */
    @Test
    fun noWidgetIsLeftReadingOutItsPunctuation() {
        listOf(false, true).forEach { behind ->
            seed(behind)
            cases().forEach { case ->
                render(case).forEach { node ->
                    val text = node.text ?: return@forEach
                    // The rule itself lives with ScreenSpeechTest: one set of characters
                    // for the app and its widgets alike.
                    if (!Speech.readsAsSymbols(text)) return@forEach
                    assertTrue(
                        "${case.label}${if (behind) " (behind)" else ""}: \"$text\" would be " +
                            "read out as written, with no description to say it in words",
                        node.description != null,
                    )
                }
            }
        }
    }

    /**
     * And the three pictures that carry figures of their own say them, rather
     * than being passed over as decoration.
     */
    @Test
    fun everyPictureThatCarriesAFigureSpeaks() {
        seed(behind = false)
        val data = runBlocking { WidgetData.load(app) }
        val stats = data.stats!!
        val verdict = Format.planVerdict(stats, data.unit)
        val progress = Format.spokenProgress(stats)

        // The 2x2's percentage is painted into the ring and printed nowhere else.
        val ring = render(cases().first { it.label == "ring-2x2" })
        assertTrue(
            "the 2x2 ring never says its own percentage: $ring",
            ring.any { it.text == null && it.description?.contains(progress) == true },
        )
        assertTrue(
            "nor its status: $ring",
            ring.any { it.description?.contains(verdict) == true },
        )

        // Both sparklines are the only place their window and status exist.
        listOf("chart-4x2", "big-4x4").forEach { label ->
            val nodes = render(cases().first { it.label == label })
            assertTrue(
                "$label's chart says nothing: $nodes",
                nodes.any { node ->
                    val said = node.description
                    node.text == null && said != null &&
                        said.startsWith("Weight chart, ") && said.endsWith(verdict)
                },
            )
        }
    }

    /** The verdict reaches every widget that carries the status colour at all. */
    @Test
    fun theStatusColourIsSaidOutLoudOnEveryWidget() {
        listOf(false, true).forEach { behind ->
            seed(behind)
            val data = runBlocking { WidgetData.load(app) }
            val stats = data.stats!!
            val verdict = Format.planVerdict(stats, data.unit)
            assertTrue("the fixture should be ${if (behind) "behind" else "on track"}", stats.behind == behind)
            cases().forEach { case ->
                val nodes = render(case)
                assertTrue(
                    "${case.label}${if (behind) " (behind)" else ""} never says \"$verdict\": $nodes",
                    nodes.any { it.description?.contains(verdict) == true },
                )
            }
        }
    }

    /**
     * The week on the 4x2 is green after a good week, on a plan that is behind as well: it
     * is the same figure as on Home and has the same colour. The rule is pinned by
     * FormatPlanCopyTest.
     */
    @Test
    fun aGoodWeekIsGreenOnAPlanThatIsBehind() {
        seed(behind = true)
        val data = runBlocking { WidgetData.load(app) }
        val stats = data.stats!!
        val palette = WidgetPalette(data.dark, stats.behind)
        assertEquals("the fixture's week", Tone.GOOD, Format.weekTone(stats, data.unit))

        val nodes = render(cases().first { it.label == "chart-4x2" })
        val week = nodes.single { it.text == Format.weekLine(stats, data.unit) }
        assertEquals(palette.onTrack, week.colour)
        assertTrue("said in words: $week", week.description!!.endsWith("down on last week"))

        val percent = render(cases().first { it.label == "bar-4x2" }).single { it.text == Format.percent(stats) }
        assertEquals("the plan's own colour is amber", palette.behindColor, percent.colour)
    }

    /** A stopped plan has no picture on any widget, and every one of them says why. */
    @Test
    fun aStoppedPlanIsSaidInWordsOnEveryWidget() {
        runBlocking { SeedData.seed(app, stopped = true, unlock = true) }
        cases().forEach { case ->
            val nodes = render(case)
            assertTrue(
                "${case.label} never says the plan has stopped: $nodes",
                nodes.any { it.text?.startsWith(Format.STOPPED) == true },
            )
            nodes.mapNotNull { node -> node.text.takeIf { node.description == null } }.forEach { text ->
                assertTrue("${case.label}: \"$text\" is read as symbols", !Speech.readsAsSymbols(text))
            }
        }
    }

    private fun seed(behind: Boolean) = runBlocking {
        SeedData.seed(app, behind = behind, unlock = true, reminder = false, reminderMinute = null)
    }
}
