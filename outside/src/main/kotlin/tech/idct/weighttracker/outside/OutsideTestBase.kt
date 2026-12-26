package tech.idct.weighttracker.outside

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Before
import java.util.regex.Pattern

/** The app as its reader has it: what is on screen, and nothing of the inside. */
abstract class OutsideTestBase {

    protected val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    protected val app: String =
        InstrumentationRegistry.getArguments().getString("app", "tech.idct.weighttracker.debug")

    /** Google's question about ads is a web page, and one keeps its buttons to itself until asked. */
    @Before
    fun seeIntoWebPages() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_ENHANCED_WEB_ACCESSIBILITY or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            eventTypes = AccessibilityEvent.TYPES_ALL_MASK
        }
    }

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

    /**
     * Android ends an app in the background when it needs the memory, and keeps its state.
     * `am kill` waits its turn: after a repaint the widgets hold the process for up to a minute.
     * A build that can be debugged may be ended at once.
     */
    protected fun endInTheBackground() {
        device.pressHome()
        SystemClock.sleep(2_000)
        val left = SystemClock.uptimeMillis() + 90_000
        while (true) {
            val process = shell("pidof $app").trim().ifEmpty { return }
            check(SystemClock.uptimeMillis() < left) { "the app would not end" }
            shell("run-as $app kill -9 $process")
            shell("am kill $app")
            SystemClock.sleep(500)
        }
    }

    protected fun waitFor(what: BySelector): UiObject2 {
        val until = SystemClock.uptimeMillis() + 20_000
        while (true) {
            device.wait(Until.findObject(By.copy(what).pkg(app)), 1_000)?.let { return it }
            // Google asks about ads in Europe, over Home and whenever it is ready. How its web page
            // names a button depends on the age of the phone's WebView.
            (device.findObject(By.desc(REFUSE)) ?: device.findObject(By.text(REFUSE)))?.click()
            check(SystemClock.uptimeMillis() < until) { "not on screen: $what, but: ${words()}" }
        }
    }

    protected fun waitFor(text: String): UiObject2 = waitFor(By.textContains(text))

    private fun words() = Pattern.compile(".+").let { any ->
        device.findObjects(By.text(any)).map { it.text } + device.findObjects(By.desc(any)).map { it.contentDescription }
    }

    protected fun isShown(text: String): Boolean = device.hasObject(By.pkg(app).textContains(text))

    /** What was found may have been drawn again before the finger comes down. */
    protected fun click(find: () -> UiObject2) {
        repeat(3) {
            try {
                return find().click()
            } catch (_: StaleObjectException) {
                device.waitForIdle()
            }
        }
        find().click()
    }

    protected fun tap(text: String) = click { scrollTo(text) }

    protected fun tap(what: BySelector) = click { waitFor(what) }

    protected fun tapDescribed(description: String) = tap(By.descContains(description))

    /** The name of a tab is the title of its screen as well, and the bar is below that. */
    protected fun openTab(name: String) {
        waitFor(By.text(name))
        tapLast(name)
        device.waitForIdle()
    }

    protected fun tapKey(key: Char) =
        tap(By.desc(if (key == '.') "decimal point" else key.toString()))

    /** The question that opened over a screen has a button of the same name. */
    protected fun tapLast(text: String) =
        click { device.findObjects(By.pkg(app).text(text)).maxBy { it.visibleBounds.top } }

    /** The whole text before a part of one: "Saves to today" stands above "Save". */
    private fun scrollTo(text: String): UiObject2 {
        val whole = By.pkg(app).text(text)
        device.wait(Until.findObject(whole), 3_000)?.let { return it }
        if (device.hasObject(By.pkg(app).scrollable(true))) {
            UiScrollable(UiSelector().scrollable(true)).scrollTextIntoView(text)
        }
        return device.findObject(whole) ?: waitFor(text)
    }

    private companion object {
        const val REFUSE = "Do not consent"
    }
}
