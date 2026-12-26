package tech.idct.weighttracker.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one rule for a line of figures that is too long for its widget: shrink a little, say it
 * shorter, then leave out the least important part. Nothing is ever cut or ends in dots.
 */
class LineFitTest {

    private val type = PaperType(1f)

    private val weight = Part("312.4", sp = 20f, keep = Keep.ALWAYS)
    private val unit = Part("lb", sp = 11f, keep = Keep.IF_LEGIBLE, gap = 6f)
    private val energy = Part("−1980 kcal / day", sp = 11f, keep = Keep.IF_ROOM, gap = 8f)
    private val all = listOf(weight, unit, energy)

    private fun Line.shown() = all.mapNotNull(::text)

    @Test
    fun `what fits is printed whole and at its own size`() {
        val line = type.fit(all, room = 300f)
        assertEquals(1f, line.k, 0f)
        assertEquals(listOf("312.4", "lb", "−1980 kcal / day"), line.shown())
        assertEquals(20f, line.sp(weight), 0f)
    }

    @Test
    fun `a line a little too long shrinks, all of it alike`() {
        val natural = type.fit(all, room = 1_000f).width
        val line = type.fit(all, room = natural * 0.95f)
        assertEquals(3, line.shown().size)
        assertTrue("k ${line.k}", line.k in 0.9f..0.99f)
        assertEquals(20f * line.k, line.sp(weight), 0.001f)
        assertEquals(11f * line.k, line.sp(unit), 0.001f)
        assertTrue("${line.width}", line.width <= natural * 0.95f && line.width > natural * 0.94f)
    }

    @Test
    fun `an extra goes before the rest becomes noticeably smaller for it`() {
        val natural = type.fit(all, room = 1_000f).width
        val line = type.fit(all, room = natural * 0.8f)
        assertEquals(listOf("312.4", "lb"), line.shown())
        assertEquals(1f, line.k, 0f)
        assertFalse(energy in line)
        assertNull(line.text(energy))
    }

    @Test
    fun `the least important goes first and the most important never`() {
        val line = type.fit(all, room = 30f)
        assertEquals(listOf("312.4"), line.shown())
        assertTrue("it shrinks as far as it must", line.width <= 30.01f)
        assertFalse("and says that it had to", line.legible)
        assertTrue(type.fit(all, room = 45f).legible)
    }

    @Test
    fun `a part is said shorter before anything is left out`() {
        val value = Part(listOf("−0.46 kg", "−0.46"), sp = 13.5f, keep = Keep.ALWAYS, floor = 0.9f)
        assertEquals("−0.46 kg", type.fit(listOf(value), room = 61f).text(value))
        val short = type.fit(listOf(value), room = 40f)
        assertEquals("−0.46", short.text(value))
        assertTrue(short.legible)
    }

    @Test
    fun `nothing is shrunk under what can be read, at any text size`() {
        val small = Part("goal", sp = 10f, keep = Keep.IF_LEGIBLE)
        // Three fifths of 10 sp is 6 dp, which is no size to print anything at.
        assertFalse(small in type.fit(listOf(small, weight), room = weight.sp * 0.5625f * 5f * 0.8f + 10f))
        // Larger text has more to give up before it is as small.
        val large = PaperType(2f).fit(listOf(small), room = 28f)
        assertTrue(large.legible)
        assertEquals(28f / 45f, large.k, 0.01f)
    }
}
