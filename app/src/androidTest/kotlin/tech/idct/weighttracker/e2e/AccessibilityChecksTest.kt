package tech.idct.weighttracker.e2e

import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResult.AccessibilityCheckResultType
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityValidator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.ads.AdConsent

/**
 * Google's own Accessibility Test Framework, run over the app's screens.
 *
 * `ScreenSpeechTest` and `ContrastTest` are this repository's rules, written
 * because they say something the framework does not: the app's own vocabulary of
 * symbols, §12's 44 dp, the palette's every pair in both themes. The framework
 * says the things nobody thought to write down — a description that repeats the
 * role, two controls that announce the same words, text on a background the
 * palette never anticipated — and it evaluates what was actually rendered rather
 * than what the tokens promise.
 *
 * Checks are attached to the Compose rule, so they run on every tap the walk
 * makes, from the root of the tree each time. Results are collected rather than
 * thrown at the first one: a screen at a time is a slow way to learn what a whole
 * app has to say.
 */
class AccessibilityChecksTest : E2eTestBase() {

    private val found = linkedSetOf<String>()

    private fun watchEverything() {
        val validator = AccessibilityValidator()
            .setRunChecksFromRootView(true)
            // Collected, not thrown: see the class comment.
            .setThrowExceptionFor(null)
            // The one check this app deliberately does not answer to. It asks for
            // Material's 48 dp; §12 of the specification asks for 44, which is what
            // ScreenSpeechTest.everyControlIsBigEnoughToHit measures and what WCAG
            // 2.1's enhanced criterion 2.5.5 asks for (the AA criterion, 2.5.8, asks
            // for 24). Raising the token to 48 would move every row, chip, switch and
            // stepper in the app against a written contract, so it is a decision for
            // whoever owns the specification rather than a thing to fix in a test.
            // Every other check the framework has stays live.
            .setSuppressingResultMatcher(
                AccessibilityCheckResultUtils.matchesCheck(TouchTargetSizeCheck::class.java)
            )
            .addCheckListener { _, results ->
                results
                    .filter { it.type == AccessibilityCheckResultType.ERROR }
                    .forEach { result ->
                        // The element's own words, so two findings on the same
                        // control in two screens collapse to one line.
                        val where = result.element?.let { element ->
                            val name = element.contentDescription?.toString()
                                ?: element.text?.toString()
                                ?: element.className?.toString()
                                ?: "?"
                            // A finding you cannot locate is a poor finding.
                            val box = element.boundsInScreen
                            "$name @ ${box.left},${box.top} ${box.width}x${box.height}px"
                        } ?: "?"
                        found += "[$where] ${result.message}"
                    }
            }
        compose.enableAccessibilityChecks(validator)
    }

    /**
     * The same walk `ScreenSpeechTest` makes, for the same reason: these are the
     * screens somebody actually opens.
     */
    @Test
    fun theFrameworkFindsNothingOnAnyScreen() {
        watchEverything()

        resetApp(seed = true, unlock = true)
        launchApp()
        waitFor("Today's target")

        listOf("History", "Plan", "Settings").forEach { tab ->
            tapTab(tab)
            compose.waitForIdle()
        }

        listOf("Daily reminder", "Account & backup", "Widgets unlocked").forEach { row ->
            tapTab("Settings")
            tapInScroll(row)
            compose.waitForIdle()
            device.pressBack()
            compose.waitForIdle()
        }

        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        device.pressBack()
        compose.waitForIdle()

        tapTab("Home")
        tapByDescription("Log weight")
        waitFor("Log weight")
        // A tap inside the sheet, so the checks see it with the keypad up.
        tap("1")
        compose.waitForIdle()
        device.pressBack()
        compose.waitForIdle()

        // The card a stopped plan puts where the chart was.
        google.answer = AdConsent.State(adsAllowed = true, choicesOffered = true)
        resetApp(seed = true, stopped = true)
        launchApp()
        waitFor("Suggested plan")
        tapTab("Plan")
        waitFor("Suggested plan")

        // And the row that only somebody who sees the banner in Europe has.
        tapTab("Settings")
        tapInScroll("Ad privacy choices")
        instrumentation.runOnMainSync { google.reply() }

        // The welcome, which a first-time user cannot avoid, and its pages about Health Connect
        // where the phone has it. Allowed already, so nothing of Android's stands in the way.
        grantHealthPermissions()
        resetApp(seed = false)
        runBlocking { repo.updateSettings { it.copy(onboardingComplete = false) } }
        launchApp()
        tapInScroll("Continue offline")
        compose.waitUntil(25_000) { shows("Log first weight") || shows("Connect Health Connect") }
        if (shows("Connect Health Connect")) {
            tapInScroll("Connect Health Connect")
            tapInScroll("Only sync when I open the app")
            tapTab("Settings")
            tapInScroll("Health Connect")
            waitFor("Review permissions")
            tapByDescription("Back")
        }

        assertTrue(
            "the framework found ${found.size}:\n" + found.joinToString("\n"),
            found.isEmpty(),
        )
    }
}
