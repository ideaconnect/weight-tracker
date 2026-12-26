package tech.idct.weighttracker.ui.chart

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** What the line under the chart says about the fingers. */
class ChartKeysTest {

    @Test
    fun `the hint says what can be done, and then how to take it back`() {
        assertEquals("drag to scrub · pinch to zoom", chartHint(null))
        assertEquals("6.5× · two fingers pan · tap a range to reset", chartHint(6.5f))
        assertEquals("0.5× · two fingers pan · tap a range to reset", chartHint(0.5f))
    }

    /** Panned and not zoomed: "1.0×" is not a zoom. */
    @Test
    fun `a chart that was only moved has no zoom figure`() {
        assertEquals("moved · two fingers pan · tap a range to reset", chartHint(1.02f))
    }

    /** Every weight has a point, and "6,5×" stood beside them on a Polish phone. */
    @Test
    fun `the zoom figure is written like every other number`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("pl"))
            assertEquals("6.5× · two fingers pan · tap a range to reset", chartHint(6.5f))
        } finally {
            Locale.setDefault(before)
        }
    }
}
