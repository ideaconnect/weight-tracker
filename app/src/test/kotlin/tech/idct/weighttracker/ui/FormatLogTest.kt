package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import tech.idct.weighttracker.domain.DayLog
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.KeypadEntry
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/** What logging a weight says: under the figure on the sheet, and once it is saved. */
class FormatLogTest {

    private val kg = WeightUnit.KG
    private val today = LocalDate.of(2026, 12, 26)

    private fun entry(date: LocalDate, weight: Float, source: EntrySource = EntrySource.MANUAL) =
        WeightEntry(date, weight, source)

    private val history = listOf(
        entry(today.minusDays(5), 81.1f), entry(today.minusDays(3), 80.4f), entry(today.minusDays(1), 79.6f),
    )

    private fun hint(
        typed: String,
        entries: List<WeightEntry> = history,
        day: LocalDate = today,
        unit: WeightUnit = kg,
    ) = Format.logHint(KeypadEntry(typed, unit), DayLog(entries, day, today))

    // ---- before the first key ------------------------------------------------------

    @Test
    fun `an empty sheet explains the muted weight`() {
        assertEquals("Yesterday you were 79.6 kg", hint(""))
        assertEquals("Last logged 80.4 kg on 2026-12-23", hint("", history.take(2)))
        assertEquals("Enter today's weight in kg", hint("", emptyList()))
        assertEquals("Enter today's weight in lb", hint("", emptyList(), unit = WeightUnit.LB))
        assertEquals("Enter a weight in kg", hint("", emptyList(), day = today.minusDays(1)))
    }

    @Test
    fun `a day gone by says that it has none, and whose weight is shown`() {
        assertEquals("No weight yet. 2026-12-21 was 81.1 kg.", hint("", day = today.minusDays(4)))
        assertEquals("No weight yet. 2026-12-21 was 81.1 kg.", hint("", day = today.minusDays(9)))
    }

    // ---- what is there already -----------------------------------------------------

    @Test
    fun `a day that has a weight says so before it is replaced`() {
        val answered = history + entry(today, 79.2f)
        assertEquals("Today is 79.2 kg. Saving replaces it.", hint("", answered))
        assertEquals("Today is 79.2 kg. Saving replaces it.", hint("79.4", answered))
        assertEquals("2026-12-23 has 80.4 kg. Saving replaces it.", hint("80", day = today.minusDays(3)))
    }

    @Test
    fun `a weight that came from health connect is not the reader's own`() {
        val synced = history + entry(today, 79.2f, EntrySource.HEALTH_CONNECT)
        assertEquals("Health Connect has 79.2 kg for today. Saving replaces it.", hint("", synced))
        val before = listOf(entry(today.minusDays(3), 80.4f, EntrySource.HEALTH_CONNECT))
        assertEquals(
            "Health Connect has 80.4 kg for 2026-12-23. Saving replaces it.",
            hint("", before, day = today.minusDays(3)),
        )
    }

    // ---- what is typed -------------------------------------------------------------

    @Test
    fun `a figure says which day it goes to`() {
        assertEquals("Saves to today, 2026-12-26", hint("79.2"))
        assertEquals("Saves to today, 2026-12-26", hint("7"))
        assertEquals("Saves to 2026-12-22", hint("80.9", day = today.minusDays(4)))
    }

    @Test
    fun `a figure far from the last weights says how far`() {
        assertEquals("18.0 kg less than yesterday", hint("61.6"))
        assertEquals("18.0 kg more than yesterday", hint("97.6"))
        assertEquals("19.5 kg less than on 2026-12-21", hint("61.6", history.take(1)))
        assertEquals("17.6 kg less than the 79.2 kg it replaces", hint("61.6", history + entry(today, 79.2f)))
        assertEquals("39.7 lb less than yesterday", hint("135.8", unit = WeightUnit.LB))
    }

    @Test
    fun `an impossible figure says what is possible and nothing else`() {
        assertEquals(Format.weightRange(kg), hint("400"))
        assertEquals(Format.weightRange(kg), hint("400", history + entry(today, 79.2f)))
    }

    // ---- once it is saved ----------------------------------------------------------

    @Test
    fun `a saved weight names its day, and widgets only where there are some`() {
        assertEquals("Logged 79.2 kg", Format.logged(79.2f, kg, today, today, widgets = false))
        assertEquals("Logged 79.2 kg · widgets updated", Format.logged(79.2f, kg, today, today, widgets = true))
        assertEquals(
            "Logged 80.5 kg for 2026-12-25",
            Format.logged(80.5f, kg, today.minusDays(1), today, widgets = false),
        )
        assertEquals("Plan saved · chart updated", Format.planSaved(widgets = false))
        assertEquals("Plan saved · chart and widgets updated", Format.planSaved(widgets = true))
    }
}
