package tech.idct.weighttracker.e2e

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.ui.screens.cell
import tech.idct.weighttracker.widget.SamplePlan
import tech.idct.weighttracker.widget.WidgetKind
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The pictures in the launcher's own list of widgets. They are drawn by the widgets, on
 * section 5's example, and kept in `res/drawable-xxhdpi`: `e2e/widget_previews.py` runs
 * [paintThePreviews] and puts what it draws there.
 */
class WidgetPreviewArtTest {

    private val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    private fun phone(night: Boolean) = WidgetViews.phone(textSize = 1f, night = night, densityDpi = 480)

    private fun name(kind: WidgetKind) = "widget_preview_${kind.name.lowercase()}"

    private fun paint(kind: WidgetKind, night: Boolean): Bitmap {
        val size = kind.cell(fourColumns = 320.dp)
        val data = SamplePlan.data(LocalDate.of(2026, 8, 27), dark = night)
        val cell = size.width.value.roundToInt() to size.height.value.roundToInt()
        val view = WidgetViews.inflate(WidgetViews.Shot(kind, cell, data, phone = phone(night)))
        return WidgetViews.picture(view, behind = Color.TRANSPARENT)
    }

    @Test
    fun paintThePreviews() {
        val out = File(app.getExternalFilesDir(null), "widget-previews").apply {
            deleteRecursively()
            mkdirs()
        }
        listOf(false, true).forEach { night ->
            WidgetKind.entries.forEach { kind ->
                File(out, "${if (night) "night" else "day"}-${name(kind)}.png").outputStream().use {
                    paint(kind, night).compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
    }

    /** What the launcher's list shows is what is placed. A changed widget needs new pictures. */
    @Test
    fun theListShowsTheWidgetsThemselves() = listOf(false, true).forEach { night ->
        val phone = phone(night)
        WidgetKind.entries.forEach { kind ->
            val layout = app.resources.getIdentifier(name(kind), "layout", app.packageName)
            val art = paint(kind, night)
            val view = WidgetViews.inflate(
                RemoteViews(app.packageName, layout), (art.width / 3) to (art.height / 3), phone,
            )
            val listed = (view as ImageView).drawable
            assertEquals("$kind", art.width to art.height, listed.intrinsicWidth to listed.intrinsicHeight)
            val difference = difference(art, WidgetViews.picture(view, behind = Color.TRANSPARENT))
            assertTrue(
                "$kind by ${if (night) "night" else "day"} is $difference off: run e2e/widget_previews.py",
                difference < 0.01f,
            )
        }
    }

    /** How far apart two pictures are, from 0 for the same to 1 for black on white. */
    private fun difference(a: Bitmap, b: Bitmap): Float {
        fun pixels(of: Bitmap) = IntArray(of.width * of.height).also {
            of.getPixels(it, 0, of.width, 0, 0, of.width, of.height)
        }
        fun channels(pixel: Int) = listOf(Color.alpha(pixel), Color.red(pixel), Color.green(pixel), Color.blue(pixel))
        val other = pixels(b)
        val total = pixels(a).foldIndexed(0L) { i, sum, pixel ->
            if (pixel == other[i]) sum
            else sum + channels(pixel).zip(channels(other[i])) { x, y -> abs(x - y) }.sum()
        }
        return total / (other.size * 4 * 255f)
    }
}
