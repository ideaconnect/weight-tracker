package tech.idct.weighttracker.outside

import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.regex.Pattern

/** Android ended the app in the background, and its reader opens it again. */
class ComingBackTest : OutsideTestBase() {

    private val today = LocalDate.now()

    @Test
    fun theAccountFormKeepsTheAddress() {
        startEmpty()
        open()
        tap("Sign in or create account")
        val field = By.clazz("android.widget.EditText")
        waitFor(field).text = "reader@example.com"
        endInTheBackground()
        open()
        assertEquals("reader@example.com", waitFor(field).text)
    }

    /** A sheet goes with the app, and what was stepped on it must not turn up on the next one. */
    @Test
    fun theNextSheetShowsItsOwnDay() {
        seed()
        open()
        openTab("History")
        openDay(today)
        val was = weightOnTheSheet()
        repeat(5) { tapDescribed("Raise by 0.1") }
        assertFalse("it was stepped", was == weightOnTheSheet())

        endInTheBackground()
        open()
        waitFor("avg ")
        assertFalse("the sheet is gone", isShown("Save changes"))
        openDay(today)
        assertEquals(was, weightOnTheSheet())
    }

    @Test
    fun thePlanTabComesBackWithItsPlan() {
        seed()
        open()
        openTab("Plan")
        waitFor("Lost so far")
        endInTheBackground()
        open()
        waitFor("Lost so far")
        assertFalse(isShown("No plan yet"))
    }

    /** The tap on a reminder opened the log sheet hours ago, and that was then. */
    @Test
    fun theLogSheetOfAReminderDoesNotComeBack() {
        seed("reminder", "synced")
        shell("pm grant $app android.permission.POST_NOTIFICATIONS")
        shell("am broadcast -a tech.idct.weighttracker.SHOW_REMINDER -n $app/tech.idct.weighttracker.work.ReminderReceiver")
        device.openNotification()
        val card = By.textContains("weigh-in")
        checkNotNull(device.wait(Until.findObject(card), 20_000)) { "no reminder in the shade" }.click()
        waitFor("Save")
        endInTheBackground()
        open()
        waitFor("vs last week")
        assertFalse("nobody asked for the sheet again", isShown("Save"))
    }

    private fun openDay(day: LocalDate) {
        tap(day.format(DateTimeFormatter.ofPattern("MM-dd")))
        waitFor("Save changes")
    }

    /** The one figure on the sheet. The screen behind it says nothing while it is open. */
    private fun weightOnTheSheet(): String = waitFor(By.text(Pattern.compile("""\d+\.\d"""))).text
}
