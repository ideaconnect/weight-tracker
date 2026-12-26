package tech.idct.weighttracker.outside

import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue

/** The app as its reader has it: what is on screen, and nothing of the inside. */
abstract class OutsideTestBase {

    protected val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    protected val app: String =
        InstrumentationRegistry.getArguments().getString("app", "tech.idct.weighttracker.debug")

    protected fun shell(command: String): String = device.executeShellCommand(command)

    protected fun startEmpty() {
        shell("pm clear $app")
    }

    /** The plan of the specification's example with its weights; see DebugSeedReceiver. */
    protected fun seed(vararg extras: String) {
        startEmpty()
        val receiver = "$app/tech.idct.weighttracker.debug.DebugSeedReceiver"
        shell("am broadcast -a tech.idct.weighttracker.debug.SEED -n $receiver ${extras.joinToString(" ") { "--ez $it true" }}")
    }

    /** What the icon on the launcher does, also for an app that is still in the recent ones. */
    protected fun open() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val intent = checkNotNull(context.packageManager.getLaunchIntentForPackage(app)) { "$app is not installed" }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        assertTrue("the app opens", device.wait(Until.hasObject(By.pkg(app)), 20_000) == true)
    }

    /** Android ends an app in the background when it needs the memory, and keeps its state. */
    protected fun endInTheBackground() {
        device.pressHome()
        val left = SystemClock.uptimeMillis() + 10_000
        while (shell("pidof $app").isNotBlank()) {
            check(SystemClock.uptimeMillis() < left) { "the app would not end" }
            SystemClock.sleep(500)
            shell("am kill $app")
        }
    }

    protected fun waitFor(what: BySelector): UiObject2 =
        checkNotNull(device.wait(Until.findObject(what.pkg(app)), 15_000)) { "not on screen: $what" }

    protected fun waitFor(text: String): UiObject2 = waitFor(By.textContains(text))

    protected fun isShown(text: String): Boolean = device.hasObject(By.pkg(app).textContains(text))

    protected fun tap(text: String) = scrollTo(text).click()

    protected fun tapDescribed(description: String) = waitFor(By.descContains(description)).click()

    /** The name of a tab is the title of its screen as well, and the bar is below that. */
    protected fun openTab(name: String) {
        waitFor(By.text(name))
        device.findObjects(By.pkg(app).text(name)).maxBy { it.visibleBounds.top }.click()
        device.waitForIdle()
    }

    protected fun tapKey(key: Char) =
        waitFor(By.desc(if (key == '.') "decimal point" else key.toString())).click()

    /** The question that opened over a screen has a button of the same name. */
    protected fun tapLast(text: String) =
        device.findObjects(By.pkg(app).text(text)).maxBy { it.visibleBounds.top }.click()

    private fun scrollTo(text: String): UiObject2 {
        device.wait(Until.hasObject(By.pkg(app)), 5_000)
        device.wait(Until.findObject(By.pkg(app).textContains(text)), 3_000)?.let { return it }
        UiScrollable(UiSelector().scrollable(true)).scrollTextIntoView(text)
        return waitFor(text)
    }
}
