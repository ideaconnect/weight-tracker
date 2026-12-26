package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** Section 7 History: which week a day belongs to, and what stands beside it. */
class HistoryTest {

    private fun entry(date: String, kg: Float) = WeightEntry(LocalDate.parse(date), kg, EntrySource.MANUAL)

    private fun weeks(vararg entries: WeightEntry, unit: WeightUnit = WeightUnit.KG) =
        historyByWeek(entries.toList(), unit)

    @Test
    fun `a week runs from monday to sunday`() {
        val weeks = weeks(entry("2026-12-20", 81f), entry("2026-12-21", 80f), entry("2026-12-27", 79f))
        assertEquals(listOf("2026-12-21", "2026-12-14"), weeks.map { it.monday.toString() })
        assertEquals(listOf("2026-12-27", "2026-12-21"), weeks[0].rows.map { it.entry.date.toString() })
        assertEquals(listOf("2026-12-20"), weeks[1].rows.map { it.entry.date.toString() })
    }

    @Test
    fun `the average is the week's own`() {
        val weeks = weeks(entry("2026-12-20", 90f), entry("2026-12-21", 80f), entry("2026-12-24", 79f))
        assertEquals(79.5f, weeks[0].averageKg, 0.001f)
        assertEquals(90f, weeks[1].averageKg, 0.001f)
    }

    /** Also from one week to the next, and over days that nobody logged. */
    @Test
    fun `a change is held against the entry before it`() {
        val weeks = weeks(entry("2026-12-10", 81f), entry("2026-12-21", 80f), entry("2026-12-24", 80.4f))
        assertEquals(0.4f, weeks[0].rows[0].changeKg!!, 0.001f)
        assertEquals(-1f, weeks[0].rows[1].changeKg!!, 0.001f)
        assertNull(weeks[1].rows.single().changeKg)
    }

    /** 79.0 and 78.8 kg are 0.4 lb apart, and the list reads 174.2 and 173.7. */
    @Test
    fun `a change in pounds is the difference of the figures in the list`() {
        val row = weeks(entry("2026-12-21", 79f), entry("2026-12-22", 78.8f), unit = WeightUnit.LB)[0].rows[0]
        assertEquals("−0.5", Units.formatSigned(row.changeKg!!, WeightUnit.LB))
    }

    /** Logged by hand in either unit, so what is in the list is what is subtracted. */
    @Test
    fun `every pair of neighbours adds up in both units`() {
        for (tenths in 500..1500) for (step in listOf(-7, -1, 1, 3)) for (unit in WeightUnit.entries) {
            val kept = listOf(tenths / 10f, (tenths + step) / 10f)
            val row = weeks(entry("2026-12-21", kept[0]), entry("2026-12-22", kept[1]), unit = unit)[0].rows[0]
            val (from, to) = kept.map { Units.format(it, unit).toBigDecimal() }
            val change = Units.formatSigned(row.changeKg!!, unit).replace('−', '-').replace("±", "").toBigDecimal()
            assertEquals("$kept in $unit", 0, (to - from).compareTo(change))
        }
    }

    @Test
    fun `the week over a new year is one week`() {
        val weeks = weeks(entry("2026-12-31", 80f), entry("2027-01-01", 79f), entry("2027-01-04", 78f))
        assertEquals(listOf("2027-01-04", "2026-12-28"), weeks.map { it.monday.toString() })
        assertEquals(79.5f, weeks[1].averageKg, 0.001f)
    }

    /** The same days of a month come round again, and each year keeps its own. */
    @Test
    fun `two years of days are all there once, newest first`() {
        val first = LocalDate.of(2025, 1, 1)
        val entries = (0L until 730).map { WeightEntry(first.plusDays(it), 90f - it / 100f, EntrySource.MANUAL) }
        val weeks = historyByWeek(entries, WeightUnit.KG)
        assertEquals(entries.asReversed(), weeks.flatMap { week -> week.rows.map { it.entry } })
        assertEquals(weeks.size, weeks.map { it.monday }.toSet().size)
        assertTrue(weeks.all { it.monday.dayOfWeek == DayOfWeek.MONDAY && it.rows.size <= 7 })
    }

    @Test
    fun `nothing logged is no week`() = assertEquals(emptyList<HistoryWeek>(), weeks())
}
