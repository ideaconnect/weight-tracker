package tech.idct.weighttracker.e2e

import android.os.Build
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.work.Reminder
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * What Android withholds from a new install, and what the reminder makes of it.
 *
 * Neither grant can be taken back from in here, because Android ends the app with it.
 * `e2e/run.py` starts every scenario the way an app is installed, so run this one through it.
 */
class ReminderPermissionTest : ReminderTestBase() {

    @Before
    fun nothingGranted() {
        assumeTrue("Android denies exact alarms by default since 14", Build.VERSION.SDK_INT >= 34)
        check(!Reminder.canDeliver(app) && !Reminder.canScheduleExact(app)) {
            "something was granted already: run this through e2e/run.py"
        }
    }

    private val switch get() = compose.onNodeWithTag("reminderSwitch")

    private fun reminderOn() = runBlocking { repo.settings().reminderEnabled }

    /** Does what [open] does, waits for the page of the system's settings, and comes back from it. */
    private fun visitSettings(name: String, open: () -> Unit, there: () -> Unit) {
        open()
        assertTrue("$name never opened", device.wait(Until.hasObject(By.pkg("com.android.settings")), 15_000))
        screenshot(name)
        there()
        device.pressBack()
        assertTrue("back in the app", device.wait(Until.hasObject(By.pkg(app.packageName)), 15_000))
    }

    @Test
    fun theReminderWithoutItsPermissions() {
        // Switched on once, and blocked since: every place that says "on" says that too.
        resetApp(seed = true, reminder = true)
        runBlocking { Reminder.post(app) }
        launchApp()
        tapTab("Settings")
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Daily reminder") and hasContentDescription("08:00, notifications blocked"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("settings-blocked")
        tap("Daily reminder")
        waitFor("Notifications are turned off for Weight Tracker, so this will not arrive.")
        waitFor("Allow exact alarms")
        screenshot("both-notes")
        assertEquals("nothing reaches the shade", null, reminder())
        switch.performClick()
        pollUntil { !reminderOn() }

        // Refused: the switch stays off, and the message says what the next tap does.
        switch.performClick()
        assertTrue("Android's question", tapSystemButton("Don’t allow", "Don't allow"))
        waitFor("Notifications are off — tap again to open settings")
        switch.assertIsOff()
        screenshot("refused")

        // A look at the page that changes nothing leaves the switch alone.
        visitSettings("notification-settings", open = { switch.performClick() }, there = {})
        compose.waitForIdle()
        switch.assertIsOff()
        assertFalse(reminderOn())

        // Allowed there, which is what the trip was for.
        visitSettings("notification-settings-again", open = { switch.performClick() }) {
            device.executeShellCommand("pm grant ${app.packageName} android.permission.POST_NOTIFICATIONS")
        }
        pollUntil { reminderOn() }
        compose.waitForIdle()
        switch.assertIsOn()
        waitUntilGone("Open settings")
        screenshot("switched-on-by-itself")

        // Within the hour and not to the minute, as the note says; and it does arrive.
        pollUntil { dailyAlarm()?.exact == false }
        val due = dailyAlarm()!!.at
        runBlocking { repo.deleteEntry(due.toLocalDate()) }
        clock.travelTo(due.toLocalDate(), LocalTime.of(9, 10))
        waitForReminder(40_000) { it.actionTitles().isNotEmpty() }
        pollUntil { dailyAlarm()?.at == due.plusDays(1) }

        visitSettings("exact-alarm-settings", open = { tap("Allow exact alarms") }) { grantExactAlarms() }
        waitUntilGone("Allow exact alarms")
        pollUntil { dailyAlarm() == Alarm(due.plusDays(1), exact = true) }
        assertTrue("no note is left", compose.onAllNodes(hasClickAction() and hasText("Open settings"))
            .fetchSemanticsNodes().isEmpty())
        screenshot("nothing-withheld")
        assertTrue(LocalDateTime.now().isBefore(due.plusDays(1)))
    }
}
