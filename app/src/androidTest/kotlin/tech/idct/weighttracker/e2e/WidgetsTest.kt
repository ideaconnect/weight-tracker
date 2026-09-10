package tech.idct.weighttracker.e2e

import android.os.SystemClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.widget.WidgetUpdater

/**
 * Placing two widgets through the gallery, ending on the launcher with both
 * bound. The pin confirmation is a system dialog, so UiAutomator taps it.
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

        // The two lock-screen sizes were the only widgets no scenario ever placed.
        launchApp()
        openWidgetGallery()
        placeWidget("GLANCE")
        launchApp()
        openWidgetGallery()
        placeWidget("GLANCE_COMPACT")

        device.pressHome()
        SystemClock.sleep(1_500)
        screenshot("launcher-with-widgets")

        val bound = device.executeShellCommand("dumpsys appwidget")
        assertTrue("ring widget must be bound", bound.contains("RingWidgetReceiver"))
        assertTrue("bar widget must be bound", bound.contains("BarWidgetReceiver"))
        assertTrue("wide glance must be bound", bound.contains("GlanceWidgetReceiver"))
        assertTrue("compact glance must be bound", bound.contains("GlanceCompactWidgetReceiver"))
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

        // The widgets scenario usually ran first and left both widgets on the
        // launcher; when this scenario runs on its own, place them itself.
        val bound = device.executeShellCommand("dumpsys appwidget")
        for ((kind, receiver) in listOf("RING" to "RingWidgetReceiver", "BAR" to "BarWidgetReceiver")) {
            if (!bound.contains(receiver)) {
                launchApp()
                openWidgetGallery()
                placeWidget(kind)
            }
        }

        device.pressHome()
        SystemClock.sleep(2_500) // give Glance a moment to redraw with the amber data
        screenshot("launcher-widgets-behind")

        val after = device.executeShellCommand("dumpsys appwidget")
        assertTrue("ring widget must be bound", after.contains("RingWidgetReceiver"))
        assertTrue("bar widget must be bound", after.contains("BarWidgetReceiver"))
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
        device.executeShellCommand("pm clear com.google.android.apps.nexuslauncher")
        device.pressHome()
        SystemClock.sleep(1_500)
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
        assertFalse("no percentage", onLauncher("43%"))
        assertFalse("no energy figure", onLauncher("−370 kcal / day"))
        assertFalse("and not the old blank card", onLauncher("Widgets locked"))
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
        device.executeShellCommand("pm clear com.google.android.apps.nexuslauncher")
        device.pressHome()
        SystemClock.sleep(1_500)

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

        val bound = device.executeShellCommand("dumpsys appwidget")
        assertTrue("chart widget must be bound", bound.contains("ChartWidgetReceiver"))
        assertTrue("big widget must be bound", bound.contains("BigWidgetReceiver"))
    }
}
