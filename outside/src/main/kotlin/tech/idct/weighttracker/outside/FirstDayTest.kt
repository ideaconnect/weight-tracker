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
        // The first unit is that of the phone's region.
        openTab("Settings")
        tap("Kilograms")
        openTab("Home")

        tap("Log first weight")
        "82.4".forEach { tapKey(it) }
        tap("Save")
        // The sheet shows the same weight, and takes no taps on its way out.
        assertTrue("the sheet closes", device.wait(Until.gone(By.pkg(app).desc("decimal point")), 10_000))
        waitFor("82.4")

        tap("Set a goal")
        waitFor("Target weight")
        repeat(4) { tapDescribed("Lower by 0.5") }
        tap("Start this plan")
        if (isShown("What do you weigh today?")) tapLast("Start this plan")
        waitFor("Lost so far")

        openTab("Home")
        waitFor("Today's target")
        openTab("History")
        waitFor("82.4")
        openTab("Settings")
        tap("Daily reminder")
        tap(By.checkable(true))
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
        tap("Unlock")
        tap("Keep using the free version")
    }

    /** Android 14 has it built in, and then the welcome asks. */
    private fun skipHealthConnect() {
        val later = By.pkg(app).textStartsWith("Not now")
        while (device.wait(Until.hasObject(later), 4_000) == true) runCatching { device.findObject(later)?.click() }
    }
}
