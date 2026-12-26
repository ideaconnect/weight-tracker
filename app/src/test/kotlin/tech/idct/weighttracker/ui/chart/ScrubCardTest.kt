package tech.idct.weighttracker.ui.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the card with the day under the finger stands. */
class ScrubCardTest {

    private val chart = IntSize(331, 206)
    private val card = IntSize(100, 60)

    @Test
    fun `it stands beside the reading, above it, and on the side with room`() {
        assertEquals(IntOffset(108, 82), cardPlace(Offset(100f, 150f), card, chart, gap = 8))
        assertEquals("left of the last day", IntOffset(192, 82), cardPlace(Offset(300f, 150f), card, chart, gap = 8))
        assertEquals("not above the chart", IntOffset(108, 0), cardPlace(Offset(100f, 20f), card, chart, gap = 8))
    }

    /** At twice the text size it is wider than either side of a reading in the middle. */
    @Test
    fun `too wide for either side it stands over the reading, or else under it`() {
        val wide = IntSize(200, 90)
        assertEquals(IntOffset(65, 52), cardPlace(Offset(165f, 150f), wide, chart, gap = 8))
        assertEquals(IntOffset(65, 58), cardPlace(Offset(165f, 50f), wide, chart, gap = 8))
    }

    @Test
    fun `it is never outside the chart`() {
        for (width in 80..331 step 25) for (height in 40..200 step 20) for (x in 0..331 step 10) for (y in 0..206 step 10) {
            val at = cardPlace(Offset(x.toFloat(), y.toFloat()), IntSize(width, height), chart, gap = 8)
            assertTrue("$width by $height at $x, $y: $at", at.x >= 0 && at.x + width <= chart.width)
            assertTrue("$width by $height at $x, $y: $at", at.y >= 0 && at.y + height <= chart.height)
        }
    }
}
