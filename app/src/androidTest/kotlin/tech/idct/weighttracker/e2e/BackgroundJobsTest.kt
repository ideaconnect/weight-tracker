package tech.idct.weighttracker.e2e

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import tech.idct.weighttracker.work.DayChangeReceiver
import tech.idct.weighttracker.work.HealthSyncWorker
import tech.idct.weighttracker.work.PlanRefreshWorker
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** The two jobs that keep the widgets and the reminder in step while the app is closed. */
class BackgroundJobsTest : HealthTestBase() {

    private fun waitForRow(value: String) = waitForRow("Background sync", value)

    /** Settings → Background sync starts the half-hourly job and stops it. */
    @Test
    fun theSwitchStartsAndStopsTheSync() {
        grantHealthPermissions()
        grantBackgroundRead()
        assumeTrue("too old a Health Connect", health.backgroundReadSupported)
        resetApp(seed = true)
        HealthSyncWorker.cancel(app)
        // The daily job of an earlier version, which would go on beside the new one.
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(
            "daily-health-sync", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<HealthSyncWorker>(1, TimeUnit.DAYS).setInitialDelay(1, TimeUnit.DAYS).build(),
        )
        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = true) } }
        launchApp()
        tapTab("Settings")
        waitForRow("Off")
        tapInScroll("Background sync")
        device.executeShellCommand("dumpsys deviceidle whitelist -${app.packageName}")
        tapInScroll("Allow background sync")
        // Answered before anything is asserted, because it outlives the app. "No" changes nothing.
        refuseTheBatteryExemption()
        pollUntil { waiting("health-sync").size == 1 }
        assertEquals("the old job is gone", 0, waiting("daily-health-sync").size)
        waitForRow("On")
        screenshot("background-sync-on")

        tapInScroll("Background sync")
        waitFor("Background sync is on")
        assertNotVisible("Allow background sync")
        screenshot("background-sync-page-while-on")
        tapInScroll("Turn background sync off")
        pollUntil { waiting("health-sync").isEmpty() }
        waitForRow("Off")

        // Exempt from the battery saver, there is nothing to ask about it.
        device.executeShellCommand("dumpsys deviceidle whitelist +${app.packageName}")
        try {
            tapInScroll("Background sync")
            tapInScroll("Allow background sync")
            waitForRow("On")
            assertFalse("asked again", tapSystemButton("Deny", timeoutMs = 3_000))
            pollUntil { waiting("health-sync").size == 1 }
        } finally {
            device.executeShellCommand("dumpsys deviceidle whitelist -${app.packageName}")
        }

        tapInScroll("Delete all data")
        tap("Delete everything")
        waitFor("All data deleted")
        assertTrue("and the job goes with it", waiting("health-sync").isEmpty())
    }

    /** What is read with the app closed goes to the widgets, and a job without a use ends itself. */
    @Test
    fun theHalfHourlyJobReadsAndStopsWhereThereIsNothingToRead() {
        grantHealthPermissions()
        grantBackgroundRead()
        assumeTrue("too old a Health Connect", health.backgroundReadSupported)
        val day = today.minusDays(1)
        resetApp(seed = true)
        emptyHealthConnect()
        forgetDay(day)
        weighed(80.4, day, "07:00")
        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = true, backgroundSyncEnabled = true) } }
        HealthSyncWorker.enable(app)
        WorkManager.getInstance(app).enqueue(OneTimeWorkRequestBuilder<HealthSyncWorker>().build())
        pollUntil(40_000) { kgOf(day) == 80.4f }
        assertEquals("and it stays", 1, waiting("health-sync").size)

        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = false) } }
        WorkManager.getInstance(app).enqueue(OneTimeWorkRequestBuilder<HealthSyncWorker>().build())
        pollUntil(40_000) { waiting("health-sync").isEmpty() }
    }

    /** One missed midnight would leave the widgets on yesterday until the app is opened. */
    @Test
    fun theHourlyJobRepairsAMissedMidnight() {
        resetApp(seed = true)
        PendingIntent.getBroadcast(
            app, 0, Intent(app, DayChangeReceiver::class.java).setAction(DAY_CHANGED),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let(app.getSystemService(AlarmManager::class.java)::cancel)
        assertNull(alarm(DAY_CHANGED))
        val repaints = jobs("widget-refresh").map { it.id }

        assertEquals("it is waiting for everybody", 1, waiting("plan-refresh").size)
        WorkManager.getInstance(app).enqueue(OneTimeWorkRequestBuilder<PlanRefreshWorker>().build())
        pollUntil(40_000) { alarm(DAY_CHANGED)?.at == LocalDate.now().plusDays(1).atTime(0, 1) }
        pollUntil { (jobs("widget-refresh").map { it.id } - repaints.toSet()).isNotEmpty() }
    }

    private companion object {
        const val DAY_CHANGED = "tech.idct.weighttracker.DAY_CHANGED"
    }
}
