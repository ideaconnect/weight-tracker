package tech.idct.weighttracker.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.widget.WidgetPalette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * §12's palette, held to WCAG AA.
 *
 * The colours are the app's whole vocabulary for status — §6 spends green and
 * amber on being ahead or behind, and §12 spends the green again on every primary
 * control — so they are read more than any other part of the design. In the light
 * theme all three of those uses were under the 4.5:1 that normal text needs:
 * green at 3.4:1 on a card, amber at 3.9:1, and white on the green button at
 * 3.6:1. Nothing here says which shade to pick; it says a shade that cannot be
 * read is not a choice.
 *
 * Ratios are WCAG 2.1's: (L1 + 0.05) / (L2 + 0.05) over relative luminance.
 */
class ContrastTest {

    private fun channel(c: Float): Double {
        val v = c.toDouble()
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(c: Color): Double =
        0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)

    private fun ratio(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** What normal-size text needs; every figure in this app is normal size. */
    private val readable = 4.5

    private fun palettes() = listOf("light" to LightWtColors, "dark" to DarkWtColors)

    @Test
    fun `every colour the app writes text in can be read on every surface it writes it on`() {
        palettes().forEach { (name, p) ->
            val inks = listOf(
                "onSurface" to p.onSurface,
                "muted" to p.muted,
                // §6: the status colour, which is text as often as it is a line —
                // "0.4 kg ahead", "On plan", the percentage labels.
                "onTrack" to p.onTrack,
                "behind" to p.behind,
                // The projection's landing date, printed on the chart.
                "trend" to p.trend,
            )
            val grounds = listOf(
                "background" to p.background,
                "surface" to p.surface,
                "surfaceAlt" to p.surfaceAlt,
            )
            inks.forEach { (ink, fg) ->
                grounds.forEach { (ground, bg) ->
                    val r = ratio(fg, bg)
                    assertTrue(
                        "$name: $ink on $ground is %.2f:1, under $readable:1".format(r),
                        r >= readable,
                    )
                }
            }
        }
    }

    /** §12 puts white on the green for every primary button in the app. */
    @Test
    fun `the label on a primary button can be read on the button`() {
        palettes().forEach { (name, p) ->
            val r = ratio(p.onAccent, p.onTrack)
            assertTrue(
                "$name: onAccent on onTrack is %.2f:1, under $readable:1".format(r),
                r >= readable,
            )
        }
    }

    /**
     * The widgets carry their own copy of the palette as plain integers, because a
     * Canvas cannot read a Compose theme. Two copies of a colour are two chances to
     * change one of them, and a widget drifting from the app is the drift this
     * repository already watches for in its drawings.
     */
    @Test
    fun `the widget palette is the same palette`() {
        listOf(true to DarkWtColors, false to LightWtColors).forEach { (dark, theme) ->
            val widget = WidgetPalette(dark = dark, behind = false)
            val where = if (dark) "dark" else "light"
            fun same(name: String, mine: Int, theirs: Color) =
                assertEquals(
                    "$where: the widgets' $name is not the theme's",
                    "%08X".format(theirs.value.toLong() ushr 32),
                    "%08X".format(mine.toLong() and 0xFFFFFFFFL),
                )
            same("background", widget.background, theme.surface)
            same("surfaceAlt", widget.surfaceAlt, theme.surfaceAlt)
            same("outline", widget.outline, theme.outline)
            same("grid", widget.grid, theme.grid)
            same("onSurface", widget.onSurface, theme.onSurface)
            same("muted", widget.muted, theme.muted)
            same("onTrack", widget.onTrack, theme.onTrack)
            same("behind", widget.behindColor, theme.behind)
            same("onAccent", widget.onAccent, theme.onAccent)
            same("trend", widget.trend, theme.trend)
        }
    }

    /**
     * And the status colour a widget paints with is the one the plan is in, which is
     * the rule §6 states and the widgets implement themselves.
     */
    @Test
    fun `a widget behind the plan paints in amber and one on it in green`() {
        assertEquals(WidgetPalette(dark = false, behind = true).behindColor,
            WidgetPalette(dark = false, behind = true).accent)
        assertEquals(WidgetPalette(dark = false, behind = false).onTrack,
            WidgetPalette(dark = false, behind = false).accent)
    }
}
