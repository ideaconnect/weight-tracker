package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** What the log sheet knows about the day it saves to. */
class DayLogTest {

    private val today = LocalDate.of(2026, 12, 26)

    private fun entry(daysAgo: Long, kg: Float) = WeightEntry(today.minusDays(daysAgo), kg, EntrySource.MANUAL)

    private fun log(vararg entries: WeightEntry, daysAgo: Long = 0) =
        DayLog(entries.sortedBy { it.date }, today.minusDays(daysAgo), today)

    private fun typed(text: String, unit: WeightUnit = WeightUnit.KG) = KeypadEntry(text, unit)

    @Test
    fun `the example is the day's own weight, else the last one before it`() {
        val before = entry(6, 81f)
        val own = entry(3, 80f)
        val after = entry(1, 79f)
        assertEquals(own, log(before, own, after, daysAgo = 3).example)
        assertEquals(own, log(before, own, after, daysAgo = 3).entry)
        assertEquals(before, log(before, own, after, daysAgo = 4).example)
        assertNull(log(before, own, after, daysAgo = 4).entry)
        assertEquals("nothing before the day", before, log(before, own, after, daysAgo = 9).example)
        assertNull(log().example)
    }

    @Test
    fun `an entry dated after today is not asked`() {
        val ahead = entry(-400, 60f)
        assertNull(log(ahead).example)
        assertEquals(79f, log(entry(1, 79f), ahead).example!!.kg)
        assertNull("nothing to be far from", log(ahead).farFrom(typed("100")))
    }

    @Test
    fun `more than five kilograms from every weight around the day is far`() {
        val yesterday = entry(1, 80f)
        assertEquals(yesterday, log(yesterday).farFrom(typed("61")))
        assertEquals(yesterday, log(yesterday).farFrom(typed("85.1")))
        assertNull(log(yesterday).farFrom(typed("85")))
        assertNull(log(yesterday).farFrom(typed("75")))
    }

    /** An old slip in the history must not make the right weight look like one. */
    @Test
    fun `near one of them is near enough`() {
        assertNull(log(entry(1, 61.2f), entry(2, 79f)).farFrom(typed("79.2")))
        assertEquals("the nearest day is named", 61.2f, log(entry(1, 61.2f), entry(2, 79f)).farFrom(typed("100"))!!.kg)
    }

    /** Over 200 kg, or 440 lb, the first two digits are a weight as well. */
    @Test
    fun `nothing is far while the next digit can bring it near`() {
        val kilograms = log(entry(1, 210.4f))
        assertNull(kilograms.farFrom(typed("21")))
        assertNull(kilograms.farFrom(typed("210")))
        assertEquals(210.4f, kilograms.farFrom(typed("21.0"))!!.kg)
        assertEquals("no other digit helps", 210.4f, kilograms.farFrom(typed("24"))!!.kg)
        val pounds = log(entry(1, Units.fromDisplay(463.8f, WeightUnit.LB)))
        assertNull(pounds.farFrom(typed("46", WeightUnit.LB)))
        assertEquals("610 is no weight", 80f, log(entry(1, 80f)).farFrom(typed("61"))!!.kg)
    }

    @Test
    fun `a weight from more than two weeks away says nothing`() {
        assertNull(log(entry(15, 80f)).farFrom(typed("60")))
        assertEquals(80f, log(entry(14, 80f)).farFrom(typed("60"))!!.kg)
        assertEquals("a day before the first weight", 80f, log(entry(1, 80f), daysAgo = 8).farFrom(typed("60"))!!.kg)
    }
}
