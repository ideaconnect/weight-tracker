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
    ) = SyncMerge.toStore(listOf(incoming), listOfNotNull(stored).associateBy { it.date }, deleted, unit)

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

    /** Rounded again in the other unit, 75.02 kg moved by enough to take back a goal of 75.0. */
    @Test
    fun `a change of unit rewrites nothing`() {
        for (unit in WeightUnit.entries) for (other in WeightUnit.entries) {
            val stored = store(synced(75.02f, 700), unit = unit).single()
            assertEquals("$unit to $other", emptyList<WeightEntry>(), store(synced(75.02f, 700), stored, unit = other))
        }
    }
}
