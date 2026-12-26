package tech.idct.weighttracker.data.health

import org.junit.Assert.assertEquals
import org.junit.Test
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import java.time.LocalDate

/** How far back a sync reads. */
class SyncWindowTest {

    private val today = LocalDate.parse("2026-12-26")

    private fun plan(start: String) = Plan(
        startDate = LocalDate.parse(start), startKg = 82.4f, targetKg = 75f,
        mode = PlanMode.NO_DEADLINE, targetDate = null, ratePerWeek = null,
    )

    @Test
    fun `a year, whatever the plan`() {
        assertEquals(LocalDate.parse("2025-12-26"), SyncService.readFrom(today, null))
        assertEquals(LocalDate.parse("2025-12-26"), SyncService.readFrom(today, plan("2026-07-01")))
    }

    @Test
    fun `a plan older than that is read from the day before it began`() {
        assertEquals(LocalDate.parse("2025-02-28"), SyncService.readFrom(today, plan("2025-03-01")))
    }
}
