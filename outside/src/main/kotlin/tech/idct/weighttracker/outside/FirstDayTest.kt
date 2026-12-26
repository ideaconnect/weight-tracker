package tech.idct.weighttracker.outside

import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first day with the app, on the build it is run against. The one for Google Play is shrunk,
 * and what R8 took away by mistake is missing in no other: a screen, a migration, the reminder.
 */
class FirstDayTest : OutsideTestBase() {

    @Test
    fun aWeightAPlanAReminderAndEveryScreen() {
        startEmpty()
        shell("pm grant $app android.permission.POST_NOTIFICATIONS")
        open()
        tap("Continue offline")
        skipHealthConnect()

        tap("Log first weight")
        "82.4".forEach { tapKey(it) }
        tap("Save")
        waitFor("82.4")

        tap("Set a goal")
        waitFor("Target weight")
        repeat(4) { tapDescribed("Lower the target") }
        tap("Start this plan")
        if (isShown("What do you weigh today?")) tapLast("Start this plan")
        waitFor("Today's target")

        openTab("History")
        waitFor("82.4")
        openTab("Plan")
        waitFor("Lost so far")
        openTab("Settings")
        tap("Daily reminder")
        waitFor(By.checkable(true)).click()
        waitFor("08:00")
        device.pressBack()
        tap("Pounds")
        openTab("Home")
        waitFor("181.7")

        // It is all still there once the process is gone.
        endInTheBackground()
        open()
        waitFor("181.7")
        assertTrue("an alarm for the reminder", "SHOW_REMINDER" in shell("dumpsys alarm"))

        openTab("Settings")
        tap("Widgets & no ads")
        waitFor("Preview")
        tap("Unlock widgets")
        waitFor("Keep using the free version").click()
    }

    /** Android 14 has it built in, and then the welcome asks. */
    private fun skipHealthConnect() {
        val later = By.pkg(app).textStartsWith("Not now")
        while (device.wait(Until.hasObject(later), 4_000) == true) device.findObject(later)?.click()
    }
}
