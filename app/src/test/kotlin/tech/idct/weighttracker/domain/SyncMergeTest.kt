package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SyncMergeTest {

    private val day = LocalDate.of(2026, 10, 22)

    private fun synced(kg: Float, at: Long, id: String = "a") =
        WeightEntry(day, kg, EntrySource.HEALTH_CONNECT, hcRecordId = id, recordedAt = at)

    private fun store(
        incoming: WeightEntry,
        stored: WeightEntry? = null,
        deleted: Set<LocalDate> = emptySet(),
        unit: WeightUnit = WeightUnit.KG,
        plan: Plan? = null,
    ) = SyncMerge.toStore(listOf(incoming), listOfNotNull(stored).associateBy { it.date }, deleted, unit, plan)

    @Test
    fun `an empty day is filled`() {
        assertEquals(listOf(synced(79.2f, 700)), store(synced(79.2f, 700)))
    }

    @Test
    fun `a day entered by hand and a deleted one are left alone`() {
        assertEquals(emptyList<WeightEntry>(), store(synced(79.2f, 700), WeightEntry(day, 80f, EntrySource.MANUAL)))
        assertEquals(emptyList<WeightEntry>(), store(synced(79.2f, 700), deleted = setOf(day)))
    }

    @Test
    fun `an earlier reading that arrives late still wins the day`() {
        val evening = synced(80.4f, 2000, "evening")
        val morning = synced(79.2f, 700, "morning")
        assertEquals(listOf(morning), store(morning, stored = evening))
    }

    @Test
    fun `a reading corrected at its source is corrected here`() {
        assertEquals(listOf(synced(79.2f, 700)), store(synced(79.2f, 700), stored = synced(97.2f, 700)))
    }

    @Test
    fun `reading the same record again writes nothing`() {
        assertEquals(emptyList<WeightEntry>(), store(synced(79.23f, 700), stored = synced(79.2f, 700)))
    }

    @Test
    fun `a scale that weighs in pounds is read in pounds`() {
        // 174.5 lb, which 0.1 kg cannot hold.
        val stored = store(synced(79.1520f, 700), unit = WeightUnit.LB).single()
        assertEquals("174.5", Units.format(stored.kg, WeightUnit.LB))
        assertEquals(emptyList<WeightEntry>(), store(synced(79.1520f, 700), stored = stored, unit = WeightUnit.LB))
    }

    /** The welcome connects Health Connect before anybody can choose pounds. */
    @Test
    fun `a change of unit reads every synced day in the new one`() {
        val scale = synced(75.0696f, 700) // 165.5 lb
        val asKg = store(scale).single()
        assertEquals("165.6", Units.format(asKg.kg, WeightUnit.LB))
        val asLb = store(scale, asKg, unit = WeightUnit.LB).single()
        assertEquals("165.5", Units.format(asLb.kg, WeightUnit.LB))
        assertEquals("and back", asKg, store(scale, asLb).single())
    }

    /** 75.02 kg is 75.0 in kilograms, the goal, and 165.4 lb, which is a step over it. */
    @Test
    fun `a change of unit never takes back a goal reached`() {
        val plan = Plan(day.minusDays(60), 80f, 75f, PlanMode.BY_DATE, day.plusDays(9), null)
        val scale = synced(75.02f, 700)
        val reached = store(scale).single()
        fun inPounds(plan: Plan) = store(scale, reached, unit = WeightUnit.LB, plan = plan)
        assertEquals(emptyList<WeightEntry>(), inPounds(plan))
        assertEquals("no goal at stake", 1, inPounds(plan.copy(targetKg = 70f)).size)
        assertEquals("before the plan began", 1, inPounds(plan.copy(startDate = day.plusDays(1))).size)
    }
}
