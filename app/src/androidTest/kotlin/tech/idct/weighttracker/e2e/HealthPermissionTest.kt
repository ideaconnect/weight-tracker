package tech.idct.weighttracker.e2e

import androidx.compose.ui.test.performScrollTo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.work.HealthSyncWorker

/**
 * Health Connect's permissions given, refused and gone, with its own dialog. A permission
 * that is taken back ends the app, so no scenario here can do that for itself: `run.py`
 * takes all of them back before each one, and a missing permission is one not given yet.
 */
class HealthPermissionTest : HealthTestBase() {

    @Before
    fun needsBackgroundReads() = assumeTrue("too old a Health Connect", health.backgroundReadSupported)

    @Test
    fun theWelcomeConnectsHealthConnect() {
        allow("WRITE_WEIGHT") // or there is nothing in Health Connect to find
        newInstall()
        emptyHealthConnect()
        (1L..3L).forEach { weighed(80.0 + it / 10.0, today.minusDays(it), "07:00") }
        launchApp()
        tapInScroll("Continue offline")
        waitFor("Sync with Health Connect")
        waitFor("Required")
        assertNotVisible("Turn Health Connect off")

        tapInScroll("Connect Health Connect")
        assertTrue("Health Connect asks", healthConnectAsks())
        screenshot("health-connect-asks")
        answerHealthConnect(allow = true)
        waitFor("Health Connect linked · 3 new entries")
        waitFor("Sync while the app is closed?")
        screenshot("the-last-step")

        tapInScroll("Allow background sync")
        answerHealthConnect(allow = true)
        refuseTheBatteryExemption()
        waitFor("No goal yet")
        pollUntil { waiting("health-sync").size == 1 }
        waitFor("Health Connect · background sync ", substring = true)
        screenshot("home-after-the-welcome")

        // The welcome is said once.
        launchApp()
        waitFor("No goal yet")
        assertNotVisible("Continue offline")
        assertTrue(runBlocking { repo.settings().onboardingComplete })
    }

    @Test
    fun aRefusalIsSaidAndCanBeUndone() {
        newInstall()
        launchApp()
        tapInScroll("Continue offline")
        // After the second refusal Android answers "no" by itself and shows nothing.
        repeat(2) {
            tapInScroll("Connect Health Connect")
            answerHealthConnect(allow = false)
            waitFor(MAY_NOT_READ)
        }
        tapInScroll("Connect Health Connect")
        assertFalse("Android has stopped asking", healthConnectAsks(timeoutMs = 3_000))
        waitFor(MAY_NOT_READ)
        waitFor("Not now, I'll log by hand")
        assertFalse(runBlocking { repo.settings().healthConnectEnabled })
        screenshot("refused")

        // Allowed in Health Connect's own pages instead, the welcome goes on from there.
        tapInScroll("Open Health Connect")
        assertHealthConnectIsOpen()
        grantHealthPermissions()
        emptyHealthConnect()
        device.pressBack()
        waitFor("Sync while the app is closed?")
        pollUntil { runBlocking { repo.settings().healthConnectEnabled } }

        tapInScroll("Allow background sync")
        answerHealthConnect(allow = false)
        waitFor(MAY_NOT_READ_IN_BACKGROUND)
        assertFalse("nothing to exempt from anything", tapSystemButton("Deny", timeoutMs = 3_000))
        assertTrue(waiting("health-sync").isEmpty())
        screenshot("refused-in-the-background")
        tapInScroll("Open Health Connect")
        assertHealthConnectIsOpen()
        grantBackgroundRead()
        device.pressBack()
        refuseTheBatteryExemption()
        waitFor("Log first weight")
        pollUntil { waiting("health-sync").size == 1 }
    }

    /** A finished plan brought back by signing in during the welcome: its trophy is for afterwards. */
    @Test
    fun anEndingWaitsForTheWelcome() {
        newInstall()
        grantHealthPermissions()
        emptyHealthConnect()
        runBlocking {
            repo.saveManualEntry(today.minusDays(60), 80f)
            repo.saveManualEntry(today, 75f)
            repo.savePlan(
                Plan(
                    startDate = today.minusDays(60), startKg = 80f, targetKg = 75f,
                    mode = PlanMode.BY_DATE, targetDate = today.plusDays(30), ratePerWeek = null,
                )
            )
        }
        launchApp()
        tapInScroll("Continue offline")
        tapInScroll("Connect Health Connect")
        waitFor("Sync while the app is closed?")
        tapInScroll("Allow background sync")
        answerHealthConnect(allow = false)
        waitFor(MAY_NOT_READ_IN_BACKGROUND)
        pollUntil { runBlocking { repo.settings().onboardingComplete } }
        compose.waitForIdle()
        assertNotVisible("You did it")
        screenshot("the-welcome-goes-on")
        tapInScroll("Only sync when I open the app")
        waitFor("You did it")
    }

    /** Typed weights may go out and none come in: it looked connected, and was not. */
    @Test
    fun onlyWritingIsNotAConnection() {
        allow("WRITE_WEIGHT")
        resetApp(seed = true)
        launchApp()
        tapTab("Settings")
        tapInScroll("Health Connect")
        waitFor("Not allowed")
        tapInScroll("Connect Health Connect")
        answerHealthConnect(allow = false)
        waitFor(MAY_NOT_READ)
        waitFor("Allowed")
        screenshot("only-writing")
        tapByDescription("Back")
        waitForRow("Health Connect", "Off")
    }

    /**
     * Both switches on, and the permissions taken back in Health Connect. Nobody tells the app
     * that, so its next run finds out, and every screen says it instead of "synced".
     */
    @Test
    fun aPermissionThatIsGoneIsSaidAndStopsTheJob() {
        resetApp(seed = true)
        val weeksAgo = System.currentTimeMillis() - 25 * 86_400_000L
        runBlocking {
            repo.updateSettings {
                it.copy(healthConnectEnabled = true, backgroundSyncEnabled = true, lastSyncAt = weeksAgo)
            }
        }
        HealthSyncWorker.enable(app)
        assertEquals(1, waiting("health-sync").size)
        WorkManager.getInstance(app).enqueue(OneTimeWorkRequestBuilder<HealthSyncWorker>().build())
        pollUntil { waiting("health-sync").isEmpty() }

        startAppByIntent()
        waitForHome()
        waitFor("Health Connect needs permission")
        node("Health Connect needs permission").performScrollTo()
        screenshot("home-without-the-permission")
        tapInScroll("Connect")
        waitFor(MAY_NOT_READ)
        waitFor("Connect Health Connect")
        screenshot("page-without-the-permission")
        tapByDescription("Back")
        tapTab("Settings")
        waitForRow("Health Connect", "Needs a permission in Health Connect")
        waitForRow("Background sync", "Off while Health Connect is off")

        // Reading is allowed again, and reading in the background is not.
        grantHealthPermissions()
        awayAndBack()
        waitForRow("Health Connect", "Connected")
        waitForRow("Background sync", "Needs a permission in Health Connect")
        screenshot("settings-without-the-background")
        assertTrue(waiting("health-sync").isEmpty())
        tapInScroll("Background sync")
        waitFor(MAY_NOT_READ_IN_BACKGROUND)
        tapByDescription("Back")
        tapTab("Home")
        waitFor("Health Connect · synced on open, ", substring = true)

        // All of it back: nobody has to find a switch for it.
        grantBackgroundRead()
        awayAndBack()
        waitFor("Health Connect · background sync ", substring = true)
        pollUntil { waiting("health-sync").size == 1 }
    }

    /** Nothing is written, promised or deleted in Health Connect without the permission to write. */
    @Test
    fun readingAloneWritesNothing() {
        allow("READ_WEIGHT")
        resetApp(seed = true)
        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = true) } }
        val before = recordsOf(today).map { it.metadata.id }
        launchApp()
        tapByDescription("Log weight")
        logWeightViaKeypad("78.9")
        waitFor("Logged 78.9 kg", substring = true)
        assertEquals(before, recordsOf(today).map { it.metadata.id })

        tapTab("History")
        tap(today.format(tech.idct.weighttracker.ui.Format.monthDay))
        waitFor("Edit entry")
        tapByDescription("Delete entry")
        waitFor("78.9 kg is removed from Weight Tracker. Anything in Health Connect stays there.", substring = true)
        tap("Delete this entry")
        waitFor("Entry removed", substring = true)
        assertEquals(before, recordsOf(today).map { it.metadata.id })
    }

    private fun awayAndBack() {
        backgroundApp(pauseMs = 1_000)
        foregroundApp()
    }

    private companion object {
        const val MAY_NOT_READ = "Weight Tracker is not allowed to read your weight"
        const val MAY_NOT_READ_IN_BACKGROUND = "Weight Tracker is not allowed to read in the background"
    }
}
