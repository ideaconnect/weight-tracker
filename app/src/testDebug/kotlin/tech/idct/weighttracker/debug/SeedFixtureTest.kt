package tech.idct.weighttracker.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanState
import tech.idct.weighttracker.domain.PlanStats
import java.time.LocalDate

/**
 * Every fixture is in the state it is named after. The device scenarios and the README
 * lean on that, and a rule moved in PlanMath can quietly turn one into another: the
 * seven-day stop did it to the missed plan, whose readings had been a week off the line.
 */
class SeedFixtureTest {

    private val today = LocalDate.of(2026, 8, 27)

    private fun stats(
        behind: Boolean = false,
        missed: Boolean = false,
        stopped: Boolean = false,
    ): PlanStats {
        val (plan, entries) = SeedData.fixture(today, behind, missed, stopped)
        return PlanMath.stats(plan, entries, today)
    }

    @Test
    fun `the default is the worked example, ahead and running`() {
        val stats = stats()
        assertEquals(PlanState.RUNNING, stats.state)
        assertEquals(79.2f, stats.currentKg, 0.001f)
        assertEquals(0.4f, stats.aheadKg, 0.05f)
    }

    @Test
    fun `behind is behind and still running`() {
        val stats = stats(behind = true)
        assertEquals(PlanState.RUNNING, stats.state)
        assertTrue(stats.behind)
        assertEquals(80.3f, stats.currentKg, 0.001f)
    }

    @Test
    fun `missed ran to its date without stopping and without arriving`() {
        assertEquals(PlanState.MISSED, stats(missed = true).state)
    }

    @Test
    fun `stopped offers a plan that can be started`() {
        val stats = stats(stopped = true)
        assertEquals(PlanState.STOPPED, stats.state)
        val next = stats.suggestion!!.plan
        assertEquals(today, next.startDate)
        assertEquals(stats.currentKg, next.startKg, 0.001f)
        assertEquals(PlanState.RUNNING, PlanMath.stats(next, emptyList(), today).state)
    }
}
