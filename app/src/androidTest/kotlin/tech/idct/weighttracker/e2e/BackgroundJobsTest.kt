package tech.idct.weighttracker.e2e

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.os.PowerManager
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.work.DayChangeReceiver
import tech.idct.weighttracker.work.HealthSyncWorker
import tech.idct.weighttracker.work.PlanRefreshWorker
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** The two jobs that keep the widgets and the reminder in step while the app is closed. */
class BackgroundJobsTest : ReminderTestBase() {

    private fun waitForRow(value: String) = compose.waitUntil(15_000) {
        compose.onAllNodes(hasText("Background sync") and hasText(value) and hasClickAction())
            .fetchSemanticsNodes().isNotEmpty()
    }

    /** Settings → Background sync starts the half-hourly job and stops it. */
    @Test
    fun theSwitchStartsAndStopsTheSync() {
        grantHealthPermissions()
        grantBackgroundRead()
        assumeTrue("too old a Health Connect", HealthConnectManager(app).backgroundReadSupported)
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
        val asksAboutTheBattery =
            !app.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName)
        tapInScroll("Allow background sync")
        // Answered before anything is asserted: the question is Android's, and outlives the app.
        if (asksAboutTheBattery) assertTrue("Android asks about the battery", tapSystemButton("Deny"))
        pollUntil { waiting("health-sync").size == 1 }
        assertEquals("the old job is gone", 0, waiting("daily-health-sync").size)
        waitForRow("On")
        screenshot("background-sync-on")

        tapInScroll("Background sync")
        tapInScroll("Only sync when I open the app")
        pollUntil { waiting("health-sync").isEmpty() }
        waitForRow("Off")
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
