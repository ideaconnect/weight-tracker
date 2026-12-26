package tech.idct.weighttracker.e2e

import android.content.Intent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.debug.SeedData
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * §4 both ways: records written by other apps come in on app open (earliest of
 * the day wins), and manual entries go back out when the write side is on.
 */
class HealthConnectTest : HealthTestBase() {

    @Before
    fun grantPermissions() {
        grantHealthPermissions()
    }

    @Test
    fun syncFromHealthConnect() {
        resetApp(seed = true)
        emptyHealthConnect()
        runBlocking {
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
        emptyHealthConnect()
        fun writtenToday(): List<Double> = recordsOf(today).map { it.weight.inKilograms }
        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = true) } }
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

        // And deleted, it is gone there too: 97.2 typed for 79.2 stood in every other app.
        tap(today.format(tech.idct.weighttracker.ui.Format.monthDay))
        waitFor("Edit entry")
        tapByDescription("Delete entry")
        waitFor("with any copy it wrote to Health Connect", substring = true)
        screenshot("delete-names-the-copy")
        tap("Delete this entry")
        pollUntil(timeoutMs = 40_000) { writtenToday().isEmpty() }
    }

    /**
     * Installed again, the app reads its own record back and shows it as one from Health
     * Connect. Deleting that day deletes the record as well, and the question says so.
     */
    @Test
    fun aRecordOfThisAppGoesWithItsDay() {
        resetApp(seed = true)
        emptyHealthConnect()
        val yesterday = today.minusDays(1)
        runBlocking {
            health.writeWeight(yesterday, 80.4f)
            repo.updateSettings { it.copy(healthConnectEnabled = true) }
        }
        forgetDay(yesterday)
        launchApp()
        pollUntil(timeoutMs = 40_000) { kgOf(yesterday) == 80.4f }
        tapTab("History")
        tap(yesterday.format(tech.idct.weighttracker.ui.Format.monthDay))
        waitFor("Came from Health Connect.", substring = true)
        tapByDescription("Delete entry")
        waitFor("with any copy it wrote to Health Connect", substring = true)
        tap("Delete this entry")
        pollUntil(timeoutMs = 40_000) { recordsOf(yesterday).isEmpty() }
    }

    /**
     * "Review permissions" opens Health Connect, where they can be taken back: asked for the
     * ones already granted, Android shows nothing. And a connection turned off takes the
     * background sync with it on the Settings row.
     */
    @Test
    fun permissionsAreReviewedWhereTheyCanBeTakenBack() {
        grantBackgroundRead()
        assumeTrue("too old a Health Connect", health.backgroundReadSupported)
        resetApp(seed = true)
        runBlocking {
            repo.updateSettings { it.copy(healthConnectEnabled = true, backgroundSyncEnabled = true) }
        }
        launchApp()
        tapTab("Settings")
        waitForRow("Background sync", "Every 30 minutes, app closed")
        waitForRow("Health Connect", "Connected")
        tapInScroll("Health Connect")
        waitFor("Allowed")
        assertNotVisible("Not allowed")
        assertNotVisible("Connect Health Connect")
        screenshot("connected")
        tapInScroll("Review permissions")
        assertHealthConnectIsOpen()
        screenshot("health-connect-app-permissions")

        device.pressBack()
        tapInScroll("Turn Health Connect off")
        waitForRow("Background sync", "Off while Health Connect is off")
        assertTrue("the switch is kept", runBlocking { repo.settings().backgroundSyncEnabled })
        pollUntil { waiting("health-sync").isEmpty() }
        screenshot("settings-with-health-connect-off")

        // Neither page offers what cannot work now, or turns off what is off.
        tapInScroll("Background sync")
        waitFor("Connect Health Connect")
        assertNotVisible("Turn Health Connect off")
        assertNotVisible("Allow background sync")
        screenshot("off")
        // Allowed before, so Android asks nothing, and the job is back with the connection.
        tapInScroll("Connect Health Connect")
        waitFor("Review permissions")
        tapByDescription("Back")
        waitForRow("Background sync", "Every 30 minutes, app closed")
        pollUntil { waiting("health-sync").size == 1 }
    }

    /** Section 4 rule 1 on a return, and the button that says what it brought. */
    @Test
    fun syncNowSaysWhatItBrought() {
        val day = today.minusDays(1)
        resetApp(seed = true)
        emptyHealthConnect()
        forgetDay(day)
        weighed(80.4, day, "07:00")
        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = true) } }
        startAppByIntent()
        waitForHome()
        pollUntil(timeoutMs = 40_000) { kgOf(day) == 80.4f }
        waitFor("Health Connect · synced on open, ", substring = true)
        tapInScroll("Sync now")
        waitFor("Synced · nothing new")

        // The scale was earlier, and its record is late.
        weighed(79.9, day, "06:50")
        tapInScroll("Sync now")
        waitFor("Synced · 1 entry updated")
        screenshot("an-earlier-reading-came-late")
        assertEquals(79.9f, kgOf(day))

        forgetDay(day.minusDays(1))
        weighed(80.1, day.minusDays(1), "07:00")
        tapInScroll("Sync now")
        waitFor("Synced · 1 new entry")

        weighed(79.7, day, "06:40")
        backgroundApp()
        assertEquals("nobody asked yet", 79.9f, kgOf(day))
        foregroundApp()
        pollUntil(timeoutMs = 40_000) { kgOf(day) == 79.7f }

        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = false) } }
        waitFor("Manual entries only")
        tapInScroll("Connect")
        waitFor("Connect Health Connect")
        screenshot("connect-opens-the-page")
    }

    /** The empty Home's second card, all the way to a Home that is no longer empty. */
    @Test
    fun theEmptyHomeIsFilledFromHealthConnect() {
        resetApp()
        emptyHealthConnect()
        weighed(80.4, today.minusDays(2), "07:00")
        weighed(80.1, today.minusDays(1), "07:00")
        launchApp()
        tapInScroll("Import from Health Connect")
        tapInScroll("Connect Health Connect")
        waitFor("Health Connect linked · 2 new entries")
        screenshot("linked")
        waitFor("Sync while the app is closed?")
        tapInScroll("Only sync when I open the app")
        waitFor("80.1", substring = true)
        waitFor("No goal yet")
        screenshot("home-after-the-import")
        assertTrue(waiting("health-sync").isEmpty())
    }

    /** The start dialog can ask Health Connect for the weight it needs, and writes back what it is given. */
    @Test
    fun aPlanStartsFromTodaysWeightInHealthConnect() {
        resetApp()
        emptyHealthConnect()
        runBlocking {
            repo.saveManualEntry(today.minusDays(3), 80f)
            repo.updateSettings { it.copy(healthConnectEnabled = true) }
        }
        launchApp()
        tapTab("Plan")
        tap("Set a goal")
        waitFor("Target weight")
        tapInScroll("Start this plan")
        // Nothing is there yet, and that is no answer: the question stays.
        tap("Take today's from Health Connect")
        waitFor("Synced · nothing new")
        waitFor("Take today's from Health Connect")
        weighed(79.6, ZonedDateTime.now().minusMinutes(1))
        tap("Take today's from Health Connect")
        waitFor("Health Connect has 79.6 kg for today", substring = true)
        screenshot("taken-from-health-connect")
        tap("Start from 79.6 kg")
        waitFor("Lost so far")
        assertEquals(79.6f, runBlocking { repo.plan()!!.startKg })
        pollUntil(timeoutMs = 40_000) { ownRecordOf(today)?.weight?.inKilograms?.let { abs(it - 79.6) < 0.01 } == true }
    }

    /** A past day is stamped 08:00, and a connection that is off takes nothing. */
    @Test
    fun aPastDayIsStampedAndNothingIsWrittenWhileItIsOff() {
        val day = today.minusDays(1)
        resetApp(seed = true)
        emptyHealthConnect()
        launchApp()
        fun correct(expected: String) {
            tapTab("History")
            tap(day.format(tech.idct.weighttracker.ui.Format.monthDay))
            waitFor("Edit entry")
            tapByDescription("Lower by 0.1")
            tap("Save changes")
            waitUntilGone("Edit entry")
            waitFor(expected, substring = true)
        }
        runBlocking { repo.saveManualEntry(day, 80f) }
        correct("79.9")
        waitFor("Entry saved")
        assertEquals("Health Connect is off", null, ownRecordOf(day))

        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = true) } }
        correct("79.8")
        pollUntil(timeoutMs = 40_000) { ownRecordOf(day) != null }
        assertStampedInTheMorning(day, 79.8)

        // The same for a day that is logged late, from the calendar of the log sheet.
        val missed = today.minusDays(2)
        runBlocking { repo.deleteEntry(missed) }
        tapByDescription("Log weight")
        chooseDay(missed)
        logWeightViaKeypad("80.3")
        waitFor("Logged 80.3 kg for $missed", substring = true)
        pollUntil(timeoutMs = 40_000) { ownRecordOf(missed) != null }
        assertStampedInTheMorning(missed, 80.3)
    }

    private fun assertStampedInTheMorning(day: LocalDate, kg: Double) {
        val record = ownRecordOf(day)!!
        assertEquals(day.atTime(8, 0), record.time.atZone(ZoneId.systemDefault()).toLocalDateTime())
        assertEquals(kg, record.weight.inKilograms, 0.01)
    }

    private fun ownRecordOf(day: LocalDate) =
        recordsOf(day).firstOrNull { it.metadata.clientRecordId == "weight-$day" }

    /**
     * "Why does this app need this" in Health Connect. Android 13 and older ask it with one
     * intent, Android 14 and newer with another, and both have to open the app.
     */
    @Test
    fun healthConnectCanAskWhy() {
        resetApp(seed = true)
        val older = Intent("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE")
        val newer = Intent(Intent.ACTION_VIEW_PERMISSION_USAGE).addCategory("android.intent.category.HEALTH_PERMISSIONS")
        listOf(older, newer).forEach { why ->
            val screen = checkNotNull(
                app.packageManager.resolveActivity(why.setPackage(app.packageName), 0)?.activityInfo,
            ) { "nothing answers ${why.action}" }
            assertTrue("${why.action} from outside", screen.exported)
            device.pressHome()
            app.startActivity(
                why.setClassName(app, screen.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            assertTrue(why.action, device.wait(Until.hasObject(By.pkg(app.packageName)), 10_000) == true)
            waitForHome()
        }
    }
}
