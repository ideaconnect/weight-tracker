package tech.idct.weighttracker.e2e

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.data.repo.WeightRepository.Merged
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate
import java.time.ZoneOffset

/** Section 4 without a screen: which records count, for which day, and what a merge does with them. */
class HealthReadingsTest : HealthTestBase() {

    private val day: LocalDate = today.minusDays(5)

    @Before
    fun startEmpty() {
        grantHealthPermissions()
        resetApp()
        emptyHealthConnect()
    }

    private fun read(): Map<LocalDate, Float> = runBlocking {
        health.readWeights(today.minusDays(10), today).associate { it.date to it.kg }
    }

    private fun synced(on: LocalDate, kg: Float, at: Long = 1L) =
        WeightEntry(on, kg, EntrySource.HEALTH_CONNECT, hcRecordId = "$on-$at", recordedAt = at)

    /** A family's scale knows the baby too, and it was weighed first. */
    @Test
    fun weightsThatCannotBeAPersonsAreLeftOut() {
        weighed(8.2, day, "06:00")
        weighed(450.0, day, "06:10")
        weighed(80.4, day, "08:00")
        weighed(8.3, day.minusDays(1), "06:00")
        assertEquals(mapOf(day to 80.4f), read())
    }

    @Test
    fun aReadingBelongsToTheDayWhereItWasTaken() {
        // Half past eleven in the evening in Samoa, and half past midnight in Kiribati.
        weighed(80.4, day.atTime(23, 30).atZone(ZoneOffset.ofHours(-11)))
        weighed(79.4, day.plusDays(3).atTime(0, 30).atZone(ZoneOffset.ofHours(14)))
        assertEquals(mapOf(day to 80.4f, day.plusDays(3) to 79.4f), read())
    }

    /** Health Connect would refuse to delete another app's record; its name is not the day's either. */
    @Test
    fun aDeletedDayTakesOnlyTheRecordOfThisApp() {
        weighed(81.1, day, "06:00")
        runBlocking {
            health.writeWeight(day, 80f)
            health.writeWeight(day.minusDays(1), 80.5f)
            assertEquals(2, recordsOf(day).size)
            health.deleteWritten(day)
        }
        assertEquals(listOf(81.1), recordsOf(day).map { it.weight.inKilograms })
        assertEquals("the day beside it", 1, recordsOf(day.minusDays(1)).size)
    }

    /** "Nothing new" was said over a weight that had just changed. */
    @Test
    fun aMergeCountsWhatItAddedAndWhatItChanged() = runBlocking {
        assertEquals(Merged(1, 0), repo.mergeHealthConnectEntries(listOf(synced(day, 80.4f, at = 700))))
        assertEquals(Merged(0, 0), repo.mergeHealthConnectEntries(listOf(synced(day, 80.4f, at = 700))))
        val earlier = synced(day, 79.2f, at = 650)
        assertEquals(Merged(1, 1), repo.mergeHealthConnectEntries(listOf(earlier, synced(day.plusDays(1), 79f))))
        assertEquals(79.2f, repo.entry(day)?.kg)

        // The same figure from another record, and after a change of unit, is no news to anybody.
        // The backup still wants it.
        val sameFigure = earlier.copy(hcRecordId = "another")
        assertEquals(Merged(0, 0, changed = true), repo.mergeHealthConnectEntries(listOf(sameFigure)))
        repo.updateSettings { it.copy(unit = WeightUnit.LB) }
        assertEquals(Merged(0, 0, changed = true), repo.mergeHealthConnectEntries(listOf(sameFigure)))
        assertEquals(Units.asShown(79.2f, WeightUnit.LB), repo.entry(day)?.kg)
    }

    /** One of the two is always last, and the weight typed by hand stays either way. */
    @Test
    fun aWeightTypedDuringASyncIsKept() = runBlocking {
        repeat(60) { round ->
            forgetDay(day)
            listOf(
                async(Dispatchers.IO) { repo.mergeHealthConnectEntries(listOf(synced(day, 80.4f, at = 700L + round))) },
                async(Dispatchers.IO) { repo.saveManualEntry(day, 79f) },
            ).awaitAll()
            assertEquals("round $round", EntrySource.MANUAL to 79f, repo.entry(day)?.let { it.source to it.kg })
        }
    }

    /** The plan's line starts at the weight of its first day, also when a scale supplies it. */
    @Test
    fun aReadingOnTheFirstDayMovesTheStartOfThePlan() = runBlocking {
        fun startingAt(kg: Float) = Plan(
            startDate = today, startKg = kg, targetKg = 75f,
            mode = PlanMode.BY_DATE, targetDate = today.plusDays(90), ratePerWeek = null,
        )
        repo.savePlan(startingAt(80f))
        repo.mergeHealthConnectEntries(listOf(synced(today.minusDays(1), 81f)))
        assertEquals("yesterday's is not the start", 80f, repo.plan()?.startKg)
        repo.mergeHealthConnectEntries(listOf(synced(today, 79.6f)))
        assertEquals(79.6f, repo.plan()?.startKg)
        repo.deleteEntry(today)
        repo.mergeHealthConnectEntries(listOf(synced(today, 79.2f)))
        assertNull("a deleted day stays empty", repo.entry(today))
        assertEquals(79.6f, repo.plan()?.startKg)

        // An earlier reading of that day can still arrive once the day is over.
        repo.savePlan(startingAt(81f).copy(startDate = today.minusDays(1)))
        repo.mergeHealthConnectEntries(listOf(synced(today.minusDays(1), 80.7f, at = 1)))
        assertEquals(80.7f, repo.plan()?.startKg)
    }
}
