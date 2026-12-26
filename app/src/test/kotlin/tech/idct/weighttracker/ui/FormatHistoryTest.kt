package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.HistoryRow
import tech.idct.weighttracker.domain.HistoryWeek
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/** The weeks and the rows of the history, as they are written and as they are read out. */
class FormatHistoryTest {

    private val kg = WeightUnit.KG

    @Test
    fun `a week is named with its year, and twice where it has two`() {
        fun week(monday: String) = HistoryWeek(LocalDate.parse(monday), 79.44f, emptyList())
        assertEquals("2026-12-21 – 12-27", Format.weekDays(week("2026-12-21")))
        assertEquals("2026-12-28 – 2027-01-03", Format.weekDays(week("2026-12-28")))
        assertEquals("Week of 2026-12-21, average 79.4 kg", Format.spokenWeek(week("2026-12-21"), kg))
    }

    @Test
    fun `a change is good on the way to the goal, and neither way without one`() {
        fun tones(direction: Float?) = listOf(-0.4f, 0.4f, 0f, null).map { Format.changeTone(it, direction, kg) }
        assertEquals(listOf(Tone.GOOD, Tone.BAD, Tone.NEUTRAL, Tone.NEUTRAL), tones(direction = 1f))
        assertEquals(listOf(Tone.BAD, Tone.GOOD, Tone.NEUTRAL, Tone.NEUTRAL), tones(direction = -1f))
        assertEquals(List(4) { Tone.NEUTRAL }, tones(direction = null))
    }

    @Test
    fun `a row is read out with the change it prints`() {
        val row = HistoryRow(WeightEntry(LocalDate.of(2026, 12, 26), 79.2f, EntrySource.MANUAL), changeKg = -0.4f)
        assertEquals("2026-12-26, 79.2 kg, 0.4 kg down, entered by hand", Format.spokenEntry(row, kg))
        assertEquals(
            "2026-12-26, 79.2 kg, no earlier entry, entered by hand",
            Format.spokenEntry(row.copy(changeKg = null), kg),
        )
    }
}
