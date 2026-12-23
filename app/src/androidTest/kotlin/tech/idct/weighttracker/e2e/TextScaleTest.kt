package tech.idct.weighttracker.e2e

import androidx.compose.ui.test.performScrollTo
import kotlinx.coroutines.runBlocking
import org.junit.Test
import tech.idct.weighttracker.data.ads.AdConsent

/**
 * Every screen photographed at whatever text size the device is set to.
 *
 * The widgets are checked across densities and at 1.3x text by
 * `e2e/widget_sizing.py`, and the reasoning there applies to the app as well: a
 * layout that fits is a layout that fits *at one size*, and the reader's text
 * setting is the one variable the design cannot see. Type is asked for in sp and
 * the host multiplies it, so at 2.0x a row that was comfortable is a row that
 * wraps, ellipsises or pushes its neighbour off the edge — and the app is full of
 * `maxLines = 1` with `TextOverflow.Ellipsis`, which fails silently and cannot be
 * caught from the semantics tree, because the text a node reports is the whole
 * string whether or not it was drawn.
 *
 * So this takes the pictures and `e2e/text_scale.py` drives it at each scale and
 * lays them out side by side. What it asserts by itself is only that each screen
 * still arrives — every `waitFor` below is an assertion — which at 2.0x is not
 * nothing: a row that overflows its constraints crashes rather than clips.
 */
class TextScaleTest : E2eTestBase() {

    @Test
    fun everyScreenAtThisTextSize() {
        resetApp(seed = true, unlock = true)
        launchApp()

        waitFor("Today's target")
        screenshot("home")

        tapTab("History")
        waitFor("History")
        screenshot("history")

        tapTab("Plan")
        waitFor("Left to go")
        screenshot("plan")

        tapTab("Settings")
        waitFor("UNITS")
        screenshot("settings")

        tapInScroll("Daily reminder")
        waitFor("Remind me to weigh in")
        screenshot("reminder")
        device.pressBack()
        compose.waitForIdle()

        tapTab("Settings")
        tapInScroll("Account & backup")
        waitFor("Create an account")
        screenshot("account")
        device.pressBack()
        compose.waitForIdle()

        tapTab("Settings")
        tapInScroll("Widgets unlocked")
        waitFor("Unlocked", substring = true)
        screenshot("widget-gallery")
        device.pressBack()
        compose.waitForIdle()

        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        screenshot("plan-editor")
        device.pressBack()
        compose.waitForIdle()

        tapTab("Home")
        tapByDescription("Log weight")
        waitFor("Log weight")
        screenshot("log-sheet")
        device.pressBack()
        compose.waitForIdle()

        // The two endings, which are the screens with the most words on them.
        resetApp(seed = true, missed = true, unlock = true)
        launchApp()
        waitFor("Time is up")
        screenshot("missed")

        // A plan that has stopped, whose card stands where the chart was.
        resetApp(seed = true, stopped = true, unlock = true)
        launchApp()
        waitFor("Suggested plan")
        screenshot("stopped")

        // Settings as somebody sees it who has not paid and lives in Europe.
        google.answer = AdConsent.State(adsAllowed = true, choicesOffered = true)
        resetApp(seed = true)
        launchApp()
        tapTab("Settings")
        waitFor("Ad privacy choices")
        node("Ad privacy choices").performScrollTo()
        screenshot("settings-ads")

        // And day one, where the app has nothing to show and says so.
        resetApp(seed = false)
        runBlocking { repo.updateSettings { it.copy(onboardingComplete = false) } }
        launchApp()
        compose.waitForIdle()
        screenshot("onboarding")
    }
}
