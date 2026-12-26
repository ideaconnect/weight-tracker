package tech.idct.weighttracker.e2e

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.e2e.WidgetViews.Shot
import tech.idct.weighttracker.widget.WidgetKind
import java.io.File

/**
 * Every §8 widget at an explicit dp cell, so a launcher grid can be reproduced without a
 * launcher: measured in one test, and photographed in another for `e2e/widget_sizing.py`.
 *
 * A home-screen grid is only ever visible to a widget as the dp size the host
 * reports, and Glance's `compose` takes that size directly. Driving it is
 * therefore the whole of what a denser grid does to the composition, minus the
 * launcher choreography — and unlike a screenshot of a real home screen it can
 * hold every other variable still.
 */
class WidgetSizingTest {

    private val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    /**
     * Each widget's cell on a five-row grid, on a nine-row one, and the least it declares.
     * Rows are the axis that moves — nine rows into the same workspace is a little over half
     * the height, while five columns instead of four is four fifths of the width.
     */
    private val cells = mapOf(
        WidgetKind.RING to listOf(186 to 212, 158 to 140, 158 to 78, 110 to 110),
        WidgetKind.BAR to listOf(386 to 213, 316 to 280, 316 to 156, 250 to 110),
        WidgetKind.CHART to listOf(386 to 213, 316 to 280, 316 to 156, 250 to 110),
        WidgetKind.BIG to listOf(386 to 426, 316 to 560, 316 to 312, 250 to 250),
        WidgetKind.GLANCE to listOf(411 to 146, 316 to 140, 316 to 78, 250 to 60),
        WidgetKind.GLANCE_COMPACT to listOf(186 to 106, 158 to 78, 158 to 40, 110 to 40),
    )

    private val states = mapOf("" to WidgetStates.kilograms, "lb-" to WidgetStates.pounds)
        .flatMap { (unit, states) -> states.all.map { (name, data) -> "$unit$name" to data } }

    /** The ones to look at: each layout there is, and the widest figures. */
    private val photographed = setOf(
        "running", "out-of-reach", "missed", "reached", "locked", "no-plan", "lb-running", "lb-stopped",
    )

    private fun shots(phone: Context, named: (String) -> Boolean = { true }) =
        cells.flatMap { (kind, sizes) ->
            sizes.flatMap { cell ->
                states.filter { (name, _) -> named(name) }.map { (name, data) -> Shot(kind, cell, data, name, phone) }
            }
        }

    /**
     * Text is asked for in sp and the launcher multiplies it, so what fits at one size may be
     * cut at another, and a line that is cut says so nowhere but on the screen.
     */
    @Test
    fun nothingIsCutAtAnyTextSize() {
        val problems = mutableListOf<String>()
        listOf(1f, 1.3f, 2f).forEach { textSize ->
            WidgetViews.each(shots(WidgetViews.phone(textSize))) { shot, view ->
                problems += misfits(view).map { "$shot: $it" }
            }
        }
        assertTrue("${problems.size} problems:\n${problems.take(40).joinToString("\n")}", problems.isEmpty())
    }

    /** What a reader would see of a layout that does not fit, in words. */
    private fun misfits(root: View): List<String> {
        val texts = WidgetViews.texts(root)
        val boxes = texts.map { it to inkOf(it, root) }
        val whole = Rect(0, 0, root.width, root.height)
        return texts.mapNotNull(::cutText) +
            boxes.filterNot { (_, ink) -> whole.contains(ink) }
                .map { (text, _) -> "\"${text.text}\" is off the widget" } +
            boxes.flatMapIndexed { i, (text, ink) ->
                boxes.drop(i + 1).filter { (_, other) -> Rect.intersects(ink, other) }
                    .map { (other, _) -> "\"${text.text}\" is over \"${other.text}\"" }
            } +
            WidgetViews.pictures(root).filterNot { whole.contains(WidgetViews.place(it, root)) }
                .map { "a picture is off the widget" } +
            listOf("it shows nothing").filter { texts.isEmpty() && WidgetViews.pictures(root).isEmpty() }
    }

    private fun cutText(view: TextView): String? {
        val layout = view.layout ?: return "\"${view.text}\" was never laid out"
        val room = view.height - view.totalPaddingTop - view.totalPaddingBottom
        return when {
            layout.lineCount != 1 -> "\"${view.text}\" is on ${layout.lineCount} lines"
            layout.getEllipsisCount(0) > 0 -> "\"${view.text}\" ends in dots"
            layout.getLineWidth(0) > view.width + 1 -> "\"${view.text}\" is wider than its room"
            layout.height > room + 1 -> "\"${view.text}\" is ${layout.height - room} px too tall for its room"
            else -> null
        }
    }

    /** The part of a text's box that is written on: its box may be wider than the text. */
    private fun inkOf(view: TextView, root: View): Rect {
        val box = WidgetViews.place(view, root)
        val layout = view.layout ?: return box
        val left = box.left + view.totalPaddingLeft + layout.getLineLeft(0).toInt()
        // From the top of a capital to the bottom of a descender.
        val base = box.top + view.totalPaddingTop + layout.getLineBaseline(0)
        val metrics = view.paint.fontMetrics
        return Rect(
            left, (base + metrics.ascent * 0.78f).toInt(),
            left + layout.getLineWidth(0).toInt(), (base + metrics.descent * 0.9f).toInt(),
        )
    }

    /** A picture painted at one size and shown at another is a chart with squashed figures. */
    @Test
    fun aChartIsShownAtTheSizeItWasPaintedAt() {
        listOf(1f, 2f).forEach { textSize ->
            val phone = WidgetViews.phone(textSize)
            listOf(WidgetKind.CHART, WidgetKind.BIG).forEach { kind ->
                cells.getValue(kind).forEach { cell ->
                    val view = WidgetViews.inflate(Shot(kind, cell, WidgetStates.pounds.running, phone = phone))
                    val chart = WidgetViews.pictures(view).maxBy { it.height }
                    val where = "$kind ${cell.first}x${cell.second} at ${textSize}x"
                    // A large picture is painted smaller, and then it is the shape that counts.
                    val shown = chart.width.toFloat() / chart.height
                    val painted = chart.drawable.intrinsicWidth.toFloat() / chart.drawable.intrinsicHeight
                    assertEquals(where, 1f, shown / painted, 0.03f)
                    val dp = chart.height / phone.resources.displayMetrics.density
                    assertTrue("$where: the chart is $dp dp tall", dp >= if (kind == WidgetKind.BIG) 58f else 28f)
                }
            }
        }
    }

    /** The pictures of `e2e/widget_sizing.py`, in the density and the text size it has set. */
    @Test
    fun renderEveryWidgetAtEveryGridDensity() {
        val outDir = File(app.getExternalFilesDir(null), "widget-sizing").apply {
            deleteRecursively()
            mkdirs()
        }
        val settings = app.resources.configuration
        android.util.Log.i(
            "WidgetSizing",
            "density=${app.resources.displayMetrics.density} fontScale=${settings.fontScale}",
        )
        val problems = mutableListOf<String>()
        listOf(false, true).forEach { night ->
            val phone = WidgetViews.phone(settings.fontScale, night)
            WidgetViews.each(shots(phone) { if (night) it == "running" else it in photographed }) { shot, view ->
                problems += misfits(view).map { "$shot: $it" }
                // A launcher paints the wallpaper behind, so anything the widget
                // does not cover has to be visible as not covered.
                val picture = WidgetViews.picture(view, behind = Color.MAGENTA)
                val name = "${if (night) "dark" else shot.name}-${shot.kind.name.lowercase()}" +
                    "-${shot.cell.first}x${shot.cell.second}"
                File(outDir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
