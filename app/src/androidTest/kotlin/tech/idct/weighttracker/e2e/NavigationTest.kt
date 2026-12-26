package tech.idct.weighttracker.e2e

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
        grantHealthPermissions()
        grantBackgroundRead()
        resetApp(seed = true, unlock = true)
        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = true, backgroundSyncEnabled = true) } }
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
        waitFor("Background sync is on")
        screenshot("background-sync-from-settings")
        tapByDescription("Back")
        waitFor("UNITS")
        assertTrue(runBlocking { repo.settings().backgroundSyncEnabled })
    }

    /** Back on a question is "no" here too, and the question goes before the screen does. */
    @Test
    fun backOnAQuestionAboutTheAccountKeepsTheScreen() {
        standInAccount()
        val email = "stand-in@example.com"
        createConfirmedUser(email, "stand-in-pass-1")
        server.holdsAnotherDevicesCopy(email)
        resetApp(seed = true, signedIn = email to "stand-in-pass-1")
        launchApp()
        openAccount()
        waitFor("Verified")
        for ((row, question) in listOf(
            "Restore from the backup" to "Restore from the backup?",
            "Clear backed-up data" to "Delete the backed-up data?",
            "Delete account" to "Delete this account?",
        )) {
            tapInScroll(row)
            waitFor(question)
            back()
            waitUntilGone(question)
            waitFor("Verified")
        }

        compose.onNodeWithTag("backupSwitch").performScrollTo().performClick()
        waitFor("The backup and this phone differ")
        screenshot("question-before-back")
        back()
        waitUntilGone("The backup and this phone differ")
        waitFor("Verified")
        assertEquals("back chose nothing", 0, server.uploads)
        back()
        waitFor("UNITS")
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
        tapByDescription("Back")

        // A sheet stays open on every screen, not only on Home.
        tapTab("History")
        tap(LocalDate.now().format(Format.monthDay))
        waitFor("Edit entry")
        tapByDescription("Lower by 0.1")
        waitFor("80.9")
        rebuildScreen()
        waitFor("Edit entry")
        waitFor("80.9")
    }

    /**
     * The arrow can still be tapped while its screen fades out. The second tap took the screen
     * underneath away as well, and after the welcome that left nothing at all.
     */
    @Test
    fun aBackArrowTappedTwiceLeavesOneScreen() {
        resetApp(seed = false)
        runBlocking { repo.updateSettings { it.copy(onboardingComplete = false) } }
        launchApp()
        tapInScroll("Sign in or create account")
        doubleTapBackArrow()
        waitFor("Continue offline")

        resetApp(seed = true)
        launchApp()
        tapTab("Plan")
        tap("Edit")
        doubleTapBackArrow()
        waitFor("Lost so far")
    }

    private fun doubleTapBackArrow() {
        val arrow = checkNotNull(device.wait(Until.findObject(By.desc("Back")), 10_000)) { "no arrow" }
            .visibleCenter
        repeat(2) { device.click(arrow.x, arrow.y) }
        compose.waitForIdle()
    }
}
