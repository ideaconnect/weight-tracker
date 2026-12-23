package tech.idct.weighttracker.e2e

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.ui.Format
import java.time.LocalDate

/** Where back leads, and what is still there when Android builds the screen again. */
class NavigationTest : E2eTestBase() {

    private fun back() {
        device.pressBack()
        compose.waitForIdle()
    }

    @Test
    fun backGoesWhereItCameFrom() {
        resetApp(seed = true, unlock = true)
        runBlocking { repo.updateSettings { it.copy(backgroundSyncEnabled = true) } }
        launchApp()
        waitForHome()

        // The editor is finished with once the plan is saved.
        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        tapInScroll("Save plan")
        waitFor("Lost so far")
        back()
        waitForHome()
        assertNotVisible("Target weight")

        // Back on a question is "no", and "no" returns to the sheet it was asked from.
        tapTab("History")
        tap(LocalDate.now().format(Format.monthDay))
        waitFor("Edit entry")
        tapByDescription("Delete entry")
        waitFor("Delete ${LocalDate.now()}?")
        back()
        waitUntilGone("Delete ${LocalDate.now()}?")
        waitFor("Edit entry")
        back()
        waitUntilGone("Edit entry")
        waitFor("History")

        // A look at Background sync changes nothing.
        tapTab("Settings")
        tapInScroll("Background sync")
        waitFor("Sync while the app is closed?")
        screenshot("background-sync-from-settings")
        tapByDescription("Back")
        waitFor("UNITS")
        assertTrue(runBlocking { repo.settings().backgroundSyncEnabled })
    }

    @Test
    fun theWelcomeSurvivesTheScreenBeingRebuilt() {
        resetApp(seed = false)
        runBlocking { repo.updateSettings { it.copy(onboardingComplete = false) } }
        launchApp()
        tapInScroll("Continue offline")
        waitFor("Sync with Health Connect")
        rebuildScreen()
        waitFor("Sync with Health Connect")
        screenshot("second-step-after-rebuild")
        tapInScroll("Not now, I'll log by hand")
        waitFor("Log first weight")

        // What was being entered is there too.
        tap("Log first weight")
        waitFor("Log weight")
        tap("8")
        tap("1")
        rebuildScreen()
        waitFor("81")
        tap("Save")
        waitFor("81.0", substring = true)

        tapTab("Plan")
        tap("Set a goal")
        waitFor("76.0")
        tapByDescription("Lower the target by 0.5")
        waitFor("75.5")
        rebuildScreen()
        waitFor("75.5")
    }
}
