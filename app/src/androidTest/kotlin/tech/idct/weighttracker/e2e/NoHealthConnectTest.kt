package tech.idct.weighttracker.e2e

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.ui.Format
import java.time.LocalDate

/**
 * The whole app on a phone that has no Health Connect, which is one with Android 13 or older
 * where nobody installed it. It is never asked about it, and never told about it either.
 */
class NoHealthConnectTest : E2eTestBase() {

    private fun assertItIsNotMentioned() = assertNotVisible("Health Connect")

    @Test
    fun nobodyIsAskedAboutWhatThePhoneDoesNotHave() {
        assumeFalse("this phone has Health Connect", HealthConnectManager(app).isAvailable)
        newInstall()
        launchApp()
        waitFor("Continue offline")
        assertItIsNotMentioned()
        tapInScroll("Continue offline")

        // Straight in: a step whose only answer is "no" is not a step.
        waitFor("Log first weight")
        assertItIsNotMentioned()
        screenshot("day-one")
        assertTrue(runBlocking { repo.settings().onboardingComplete })
        tapTab("History")
        waitFor("Weights you log appear here week by week.")
        assertItIsNotMentioned()

        resetApp(seed = true)
        launchApp()
        waitForHome()
        assertItIsNotMentioned()
        assertNotVisible("Manual entries only")
        screenshot("home")

        tapTab("History")
        tap(LocalDate.now().format(Format.monthDay))
        waitFor("Entered by hand.")
        assertItIsNotMentioned()
        tapByDescription("Delete entry")
        waitFor("The day stays empty until you log it by hand again.", substring = true)
        assertItIsNotMentioned()
        screenshot("delete-a-day")
        tap("Keep it")
        waitFor("Edit entry")
        device.pressBack()

        tapTab("Settings")
        waitFor("Daily reminder")
        assertItIsNotMentioned()
        assertNotVisible("Background sync")
        screenshot("settings")
        tapInScroll("Delete all data")
        waitFor("Delete everything")
        assertItIsNotMentioned()
    }
}
