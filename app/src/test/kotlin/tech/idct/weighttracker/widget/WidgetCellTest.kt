package tech.idct.weighttracker.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The §8 widget fit, pinned at both ends.
 *
 * The whole of the dense-grid bug was arithmetic — invisible in code, obvious in a
 * screenshot — so CLAUDE.md's rule for `PlanMath` applies here for the same reason:
 * fix the maths and extend the test rather than adjust a screen. `WidgetSizingTest`
 * draws the widgets at these same cells on a device; this pins the numbers underneath
 * them without one.
 * What each widget makes of its cell is in `WidgetLayoutTest`.
 *
 * The design sizes are the ones the six widgets pass to `cell`.
 */
class WidgetCellTest {

    private fun cell(
        w: Float,
        h: Float,
        dw: Float,
        dh: Float,
        fontScale: Float = 1f,
        maxScale: Float = 2.2f,
    ) = Cell(w, h, dw, dh, PaperType(fontScale), maxScale)

    /** The declared minimums in res/xml, with the design each widget is drawn to. */
    private val declared = listOf(
        Widget("ring", 110f, 110f, 96f, 104f),
        Widget("bar", 250f, 110f, 190f, 78f),
        Widget("chart", 250f, 110f, 175f, 86f),
        Widget("big", 250f, 250f, 215f, 238f),
        Widget("glance", 250f, 60f, 165f, 44f, maxScale = 1.7f),
        Widget("compact", 110f, 40f, 122f, 36f, maxScale = 1.7f),
    )

    private data class Widget(
        val name: String,
        val minWidth: Float,
        val minHeight: Float,
        val designWidth: Float,
        val designHeight: Float,
        val maxScale: Float = 2.2f,
    )

    /**
     * The bug, and the rule that replaced it.
     *
     * The size a launcher reports is a floor, not a measurement: HyperOS keeps
     * answering with the provider's own declared minimum however large the cell it
     * gave. The old scale read that figure in both directions, so on that launcher a
     * 4x2 drew its design at a fraction of the cell — small type, a chart in half its
     * tile, a margin at each end. A report can never be a reason to draw smaller than
     * the design, because the design fits the smallest cell the widget accepts.
     */
    @Test
    fun theDesignIsNeverDrawnSmallerThanItself() {
        declared.forEach {
            assertTrue(
                "${it.name} shrinks at its own declared minimum",
                cell(it.minWidth, it.minHeight, it.designWidth, it.designHeight).scale >= 1f,
            )
        }
        // Even asked to draw into less than it declares, which the lock screen does.
        assertEquals(1f, cell(90f, 30f, 122f, 36f).scale, 0.001f)
        assertEquals(1f, cell(158f, 78f, 96f, 104f).scale, 0.001f)
        assertEquals(1f, cell(250f, 110f, 215f, 238f).scale, 0.001f)
    }

    /** A launcher that reports honestly still gets the design grown into the cell. */
    @Test
    fun aLargerCellGrowsTheDesign() {
        // The 4x2 chart at the test device's 386x213.
        val big = cell(386f, 213f, 175f, 86f)
        assertTrue(big.scale > 1.9f)
        assertTrue(big.text(20f) > 20f)
        assertTrue(big.space(8f) > 8f)
        // Type grows more slowly than the box, or a large cell is all numerals.
        assertTrue(big.text(20f) / 20f < big.scale)
        assertTrue(big.stroke(8f) / 8f < big.scale)
    }

    /** A cell wider than it is tall must not let height alone size the type across it. */
    @Test
    fun widthLimitsTheScale() {
        val tallAndNarrow = cell(158f, 560f, 122f, 36f)
        val square = cell(560f, 560f, 122f, 36f)
        assertTrue(tallAndNarrow.scale < square.scale)
    }

    /** A lock-screen strip has its own, lower ceiling; the home-screen sizes share one. */
    @Test
    fun growthHasACeiling() {
        assertEquals(2.2f, cell(900f, 900f, 175f, 86f).scale, 0.001f)
        assertEquals(1.7f, cell(900f, 900f, 122f, 36f, maxScale = 1.7f).scale, 0.001f)
    }

    /** At the tested sizes the inset is still the prototype's 14 dp at the sides. */
    @Test
    fun theInsetShrinksOnlyForACellThatCannotSpareIt() {
        assertEquals(14f, padH(386f), 0.001f)
        assertEquals(12f, padV(213f), 0.001f)
        // A 4x1 is where a constant inset was taking a third of the cell.
        assertTrue(padV(78f) < 12f)
        assertTrue(padV(40f) < padV(78f))
        assertTrue(padH(110f) < 14f)
    }

    /**
     * A column measured in bare sp overruns by exactly the reader's text setting,
     * which is the same clipping arriving by a different door.
     */
    @Test
    fun lineHeightCountsTheReadersTextSetting() {
        val default = cell(316f, 156f, 175f, 86f, fontScale = 1f)
        val larger = cell(316f, 156f, 175f, 86f, fontScale = 1.3f)
        assertEquals(default.lineH(12f) * 1.3f, larger.lineH(12f), 0.001f)
    }

    /** What does not fit shrinks to exactly what does, and what fits is left alone. */
    @Test
    fun theSqueezeEndsWhereTheStackFits() {
        val c = cell(250f, 110f, 190f, 78f)
        assertEquals(1f, c.squeeze { it * c.height }, 0.001f)
        assertEquals(1f, c.squeeze { it * c.height / 2f }, 0.001f)
        assertEquals(0.5f, c.squeeze { it * c.height * 2f }, 0.002f)
        assertEquals(0.5f, c.squeeze(room = 40f) { it * 80f }, 0.002f)
    }

    /** Small type is enlarged more than large type is, so a halved line is over half as wide. */
    @Test
    fun theSqueezeHoldsWhereTypeDoesNotShrinkEvenly() {
        fun needed(k: Float) = 100f * k * (1.4f - 0.4f * k)
        listOf(90f, 60f, 30f).forEach { room ->
            val k = shrinkInto(room, ::needed)
            assertTrue("$k in $room", needed(k) <= room)
            assertTrue("$k in $room", needed(k) > room * 0.98f)
        }
    }
}
