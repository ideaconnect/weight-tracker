package tech.idct.weighttracker.e2e

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.widget.PhoneLook
import tech.idct.weighttracker.widget.WidgetPalette
import tech.idct.weighttracker.widget.WidgetUpdater

/**
 * Placing widgets through the gallery, ending on the launcher with all of them on it. The pin confirmation is a system dialog, so UiAutomator taps it.
 */
class WidgetsTest : E2eTestBase() {

    @Test
    fun multipleWidgets() {
        resetApp(seed = true, unlock = true)
        launchApp()
        openWidgetGallery()
        screenshot("gallery")
        placeWidget("RING")

        // The pin flow can leave the launcher in front (always after its data
        // was cleared), so the second placement starts from a fresh launch
        // rather than assuming the gallery survived.
        launchApp()
        openWidgetGallery()
        placeWidget("BAR")

        // The two glances were the only widgets no scenario ever placed.
        launchApp()
        openWidgetGallery()
        placeWidget("GLANCE")
        launchApp()
        openWidgetGallery()
        placeWidget("GLANCE_COMPACT")

        device.pressHome()
        SystemClock.sleep(1_500)
        screenshot("launcher-with-widgets")
    }

    /**
     * §6: the status colour reaches every widget. The same two widgets, with the
     * behind fixture underneath — rings, bars and percentages all turn amber.
     */
    @Test
    fun widgetsBehindPlan() {
        resetApp(seed = true, behind = true, unlock = true)
        launchApp()
        waitFor("behind", substring = true)
        screenshot("app-behind")

        emptyLauncher()
        for (kind in listOf("RING", "BAR")) {
            launchApp()
            openWidgetGallery()
            placeWidget(kind)
        }

        device.pressHome()
        SystemClock.sleep(2_500) // give Glance a moment to redraw with the amber data
        screenshot("launcher-widgets-behind")
        val shown = statusPixels()
        assertTrue("both are amber: $shown", shown.behind > 500)
        assertTrue("and nothing is still green: $shown", shown.onTrack < 200)
    }

    /**
     * PLAN/07: what §8 leaves on the launcher when the unlock is not there.
     *
     * A purchase that lapses, or a backup restored onto a phone without the
     * entitlement, turns every placed widget into this — and it used to turn them
     * into blank cards reading "Widgets locked · Tap to unlock", a 4x4 of nothing.
     * That is what makes somebody remove the widget rather than buy it.
     *
     * Now it keeps the widget's shape and shows the free facts: today's weight,
     * which is free on the home screen anyway, the goal beside it, and one line
     * naming what the unlock buys. What must not be there is everything §8 sells —
     * and the status colour, which belongs to a plan being tracked rather than to
     * an advertisement, so the launcher is read off its own pixels to prove it.
     */
    @Test
    fun lockedWidgetsKeepTheirShape() {
        // Place them unlocked, exactly as somebody who had paid would have.
        resetApp(seed = true, unlock = true)
        emptyLauncher()
        launchApp()
        openWidgetGallery()
        placeWidget("CHART")
        launchApp()
        openWidgetGallery()
        placeWidget("GLANCE_COMPACT")

        device.pressHome()
        SystemClock.sleep(2_500)
        val paid = statusPixels()
        assertTrue("the unlocked widgets carry §6's colour: $paid", paid.onTrack > 500)
        // "43% of plan" where the launcher's cell has the room for it, and "43%" elsewhere.
        val percentage = By.textStartsWith("43%")
        assertTrue("and the figures §8 sells", device.wait(Until.hasObject(percentage), 10_000) == true)
        screenshot("launcher-widgets-unlocked")

        // And now the entitlement is gone, with nothing else changed — which is what
        // a lapsed purchase is. Not resetApp: that returns the launcher to its
        // default page, and the widgets are not on it.
        runBlocking {
            repo.setUnlocked(false)
            WidgetUpdater.updateAll(app)
        }
        SystemClock.sleep(2_500)

        assertTrue("the weight is still there", onLauncher("79.2 kg"))
        assertTrue("and the way in is named", onLauncher("Unlock for the chart"))
        assertTrue("the goal is a free fact too", onLauncher("75.0 goal"))

        // Nothing §8 sells, and no status colour at all.
        val locked = statusPixels()
        assertTrue("a locked widget must not carry the status colour: $locked", locked.onTrack < 200)
        assertTrue("nor the amber one: $locked", locked.behind < 200)
        assertTrue("no percentage", !device.hasObject(percentage))
        assertTrue("no energy figure", notOnLauncher("−370 kcal / day"))
        assertTrue("and not the old blank card", notOnLauncher("Widgets locked"))
        screenshot("launcher-widgets-locked")
    }

    /**
     * The two widgets that carry a chart, on an otherwise empty launcher so both
     * land on the first page: their sparklines must show a readable scale — round
     * weights down the side, calendar dates underneath — like the app's own chart.
     */
    @Test
    fun chartWidgets() {
        resetApp(seed = true, unlock = true)
        emptyLauncher()

        launchApp()
        openWidgetGallery()
        screenshot("gallery-chart-previews")
        placeWidget("CHART")
        launchApp()
        openWidgetGallery()
        placeWidget("BIG")

        device.pressHome()
        SystemClock.sleep(2_500)
        screenshot("launcher-chart-widgets")
    }

    /**
     * Where a tap leads, on the launcher and with the app closed: Home, or the unlock while
     * the widget is locked. After the purchase the same widget leads Home again.
     */
    @Test
    fun aTapOpensTheAppOrTheUnlock() {
        resetApp(seed = true, unlock = true)
        emptyLauncher()
        startAppByIntent()
        openWidgetGallery()
        placeWidget("BAR")

        fun unlock(paid: Boolean) = runBlocking {
            repo.setUnlocked(paid)
            WidgetUpdater.updateAll(app)
        }
        fun tapOnLauncher(text: String) {
            device.pressHome()
            assertTrue("\"$text\" is not on the launcher", onLauncher(text))
            pollUntil(timeoutMs = 15_000, intervalMs = 1_000) {
                val there = device.currentPackageName == app.packageName
                if (!there) onScreen { device.findObject(By.text(text))?.click() }
                there
            }
        }

        tapOnLauncher("4.2 kg left")
        waitForHome()
        screenshot("from-the-widget")

        unlock(paid = false)
        tapOnLauncher("Unlock for the bar")
        waitFor("Keep using the free version")
        screenshot("from-the-locked-widget")

        unlock(paid = true)
        tapOnLauncher("4.2 kg left")
        waitUntilGone("Keep using the free version")
        waitForHome()
    }

    /**
     * The phone goes dark and its text grows with nothing logged in the app. On the System
     * theme the widget is dark at once, and at a larger text size it leaves out what no
     * longer fits, read off the launcher both times.
     */
    @Test
    fun widgetsFollowThePhonesDarkModeAndTextSize() {
        resetApp(seed = true, unlock = true)
        runBlocking { repo.updateSettings { it.copy(theme = ThemeChoice.SYSTEM) } }
        emptyLauncher()
        startAppByIntent()
        openWidgetGallery()
        placeWidget("BAR")
        device.pressHome()
        val wasNight = PhoneLook.of(app.resources.configuration).night
        try {
            assertTrue("the energy figure fits at first", onLauncher("−370 kcal / day"))
            listOf(false, true, false).forEach { night ->
                device.executeShellCommand("cmd uimode night ${if (night) "yes" else "no"}")
                val card = WidgetPalette(dark = night, behind = false).background
                pollUntil(timeoutMs = 20_000) { onItsPage("4.2 kg left") && cardColour("4.2 kg left") == card }
                screenshot(if (night) "launcher-by-night" else "launcher-by-day")
            }
            device.executeShellCommand("settings put system font_scale 2.0")
            pollUntil(timeoutMs = 40_000) { onItsPage("4.2 kg left") && notOnLauncher("−370 kcal / day") }
            screenshot("launcher-at-twice-the-text-size")
            device.executeShellCommand("settings put system font_scale 1.0")
            pollUntil(timeoutMs = 40_000) { onItsPage("4.2 kg left") && !notOnLauncher("−370 kcal / day") }
        } finally {
            device.executeShellCommand("settings put system font_scale 1.0")
            device.executeShellCommand("cmd uimode night ${if (wasNight) "yes" else "no"}")
        }
    }

    /**
     * The launcher builds itself again for a new look, and now and then it opens on its first
     * page then. A widget that was placed from the app is on the last one.
     */
    private fun onItsPage(text: String): Boolean {
        if (device.wait(Until.hasObject(By.text(text)), 3_000) == true) return true
        with(device) { swipe(displayWidth * 4 / 5, displayHeight * 3 / 5, displayWidth / 5, displayHeight * 3 / 5, 15) }
        return false
    }

    /** Null for something that the launcher redrew between finding it and asking about it. */
    private fun <T> onScreen(ask: () -> T?): T? = try {
        ask()
    } catch (redrawn: StaleObjectException) {
        null
    }

    /** The colour [text] is written on, which is the commonest one around it. */
    private fun cardColour(text: String): Int? {
        val bounds = onScreen { device.findObject(By.text(text))?.visibleBounds } ?: return null
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            .copy(Bitmap.Config.ARGB_8888, false)
        val pixels = IntArray(bounds.width() * bounds.height())
        shot.getPixels(pixels, 0, bounds.width(), bounds.left, bounds.top, bounds.width(), bounds.height())
        return pixels.groupBy { it }.maxByOrNull { (_, same) -> same.size }?.key
    }
}
