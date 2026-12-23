package tech.idct.weighttracker.e2e

import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.debug.SeedData
import java.time.LocalDate
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * §4 both ways: records written by other apps come in on app open (earliest of
 * the day wins), and manual entries go back out when the write side is on.
 */
class HealthConnectTest : E2eTestBase() {

    @Before
    fun grantPermissions() {
        grantHealthPermissions()
    }

    @Test
    fun syncFromHealthConnect() {
        resetApp(seed = true)
        runBlocking {
            // Records this app wrote in earlier runs would otherwise take part in
            // the earliest-of-day pick and skew the expected numbers.
            HealthConnectManager(app).client?.deleteRecords(
                androidx.health.connect.client.records.WeightRecord::class,
                androidx.health.connect.client.time.TimeRangeFilter.between(
                    LocalDate.now().minusDays(14)
                        .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant(),
                    java.time.Instant.now(),
                ),
            )
            SeedData.hcWrite(app) // three records, two days, one duplicate day
            repo.updateSettings { it.copy(healthConnectEnabled = true) }
        }
        launchApp() // §4 rule 1: autosync on open

        val yesterday = LocalDate.now().minusDays(1)
        pollUntil(timeoutMs = 40_000) {
            runBlocking { repo.entry(yesterday) } != null
        }
        runBlocking {
            // 06:00 (81.1) beats 20:00 (88.8): earliest of the day wins.
            assertEquals(81.1f, repo.entry(yesterday)!!.kg, 0.001f)
            assertEquals(81.9f, repo.entry(yesterday.minusDays(1))!!.kg, 0.001f)
        }
        // §4 rule 1: the on-open sync is silent — the imported numbers are the proof.
        waitFor("79.2", substring = true)
        screenshot("home-after-sync")

        tapTab("History")
        waitFor("81.1", substring = true)
        screenshot("imported-entries")
    }

    @Test
    fun syncToHealthConnect() {
        resetApp(seed = true)
        val today = LocalDate.now()
        val health = HealthConnectManager(app)
        val zone = java.time.ZoneId.systemDefault()
        val thisMorning = TimeRangeFilter.between(
            today.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant(),
        )
        fun writtenToday(): List<Double> = runBlocking {
            health.client!!.readRecords(ReadRecordsRequest(WeightRecord::class, thisMorning))
                .records.map { it.weight.inKilograms }
        }
        runBlocking {
            health.client!!.deleteRecords(WeightRecord::class, thisMorning)
            repo.updateSettings { it.copy(healthConnectEnabled = true) }
        }
        launchApp()
        waitFor("79.2", substring = true)

        tapByDescription("Log weight")
        logWeightViaKeypad("78.9")
        waitFor("78.9", substring = true)
        screenshot("logged-locally")
        pollUntil(timeoutMs = 40_000) { writtenToday().singleOrNull()?.let { abs(it - 78.9) < 0.01 } == true }

        // Logged again and then corrected from History: still one record for the day, with
        // the last word in it. Every save used to leave another.
        tapByDescription("Log weight")
        logWeightViaKeypad("78.7")
        waitFor("78.7", substring = true)
        pollUntil(timeoutMs = 40_000) { writtenToday().singleOrNull()?.let { abs(it - 78.7) < 0.01 } == true }
        tapTab("History")
        tap(today.format(tech.idct.weighttracker.ui.Format.monthDay))
        waitFor("Edit entry")
        tapByDescription("Lower by 0.1")
        tap("Save changes")
        waitUntilGone("Edit entry")
        pollUntil(timeoutMs = 40_000) { writtenToday().singleOrNull()?.let { abs(it - 78.6) < 0.01 } == true }
        screenshot("written-to-health-connect")
    }

    /**
     * "Review permissions" asked for the ones already granted, which shows nothing. It opens
     * Health Connect, where they can be taken back. And a connection turned off takes the
     * background sync with it on the Settings row, which went on saying "Every 30 minutes".
     */
    @Test
    fun permissionsAreReviewedWhereTheyCanBeTakenBack() {
        resetApp(seed = true)
        runBlocking {
            repo.updateSettings { it.copy(healthConnectEnabled = true, backgroundSyncEnabled = true) }
        }
        launchApp()
        tapTab("Settings")
        waitFor("Every 30 minutes, app closed")
        tapInScroll("Health Connect")
        tapInScroll("Review permissions")
        // Health Connect names this app on its first page, or behind "App permissions" in older ones.
        val listsItsApps = By.pkg(Pattern.compile(".*healthconnect.*"))
            .text(Pattern.compile("Weight Tracker|App permissions"))
        assertTrue("Health Connect's own page", device.wait(Until.hasObject(listsItsApps), 10_000))
        screenshot("health-connect-app-permissions")

        device.pressBack()
        tapInScroll("Turn Health Connect off")
        waitFor("Off while Health Connect is off")
        assertTrue("the switch is kept", runBlocking { repo.settings().backgroundSyncEnabled })
        screenshot("settings-with-health-connect-off")
    }
}
