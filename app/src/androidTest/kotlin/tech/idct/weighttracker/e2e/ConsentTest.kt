package tech.idct.weighttracker.e2e

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent
import androidx.compose.ui.test.hasTestTag
import androidx.test.uiautomator.By
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.ads.AdConsent

/**
 * No ad before the reader has had their say, no question over something they have open,
 * and no word to Google about somebody who paid for the ads to be gone.
 */
class ConsentTest : E2eTestBase() {

    private val europe = AdConsent.State(questionWaiting = true, choicesOffered = true)

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    /** Through Compose, whose clock stands still in a test that waits any other way. */
    private fun until(timeoutMs: Long = 30_000, condition: () -> Boolean) =
        compose.waitUntil(timeoutMs, condition)

    private fun bannerShown(): Boolean {
        compose.waitForIdle()
        return bannerNow()
    }

    private fun bannerNow() =
        compose.onAllNodes(hasTestTag("ad-banner")).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theQuestionComesBeforeTheFirstAdAndNeverOverASheet() {
        google.answer = europe
        google.slow = true
        resetApp(seed = true)
        launchApp()
        waitForHome()
        until { google.loading }
        assertTrue("no ad before the answer", !bannerShown())

        // The form is ready while the keypad is up: it has to wait, and is fetched again.
        tapByDescription("Log weight")
        waitFor("Save")
        onMain { google.letGo() }
        compose.waitForIdle()
        assertEquals("not over the log sheet", 0, google.shown)
        device.pressBack()
        waitUntilGone("Save")
        until { google.loading }

        // Nor on another screen.
        tapTab("Plan")
        onMain { google.letGo() }
        compose.waitForIdle()
        assertEquals("not over the Plan screen", 0, google.shown)
        tapTab("Home")
        until { google.loading }
        onMain { google.letGo() }
        until { google.onScreen != null }
        screenshot("consent-question-on-home")

        // A change of theme builds the screen again and takes the form with it.
        rebuildScreen()
        until { google.loading }
        onMain { google.letGo() }
        until { google.onScreen != null }
        assertEquals(2, google.shown)
        assertTrue("still no ad", !bannerShown())

        onMain { google.reply() }
        until { bannerNow() }
        assertEquals("the server was asked once", 1, google.updates)

        tapTab("Settings")
        tapInScroll("Ad privacy choices")
        assertEquals(1, google.choicesOpened)
        screenshot("consent-row-in-settings")
        google.reachable = false
        tapInScroll("Ad privacy choices")
        waitFor("Your ad choices could not be opened. Try again in a moment.")
    }

    @Test
    fun ownersAreNeverMentionedToGoogle() {
        google.answer = europe
        resetApp(seed = true, unlock = true)
        launchApp()
        waitForHome()
        tapTab("Settings")
        waitFor("Widgets unlocked")
        assertNotVisible("Ad privacy choices")
        tapTab("Home")
        waitForHome()
        assertEquals(0, google.updates)
        assertTrue(!bannerShown())

        // Until the purchase is gone. Then the banner is back, and so is the question.
        val now = System.currentTimeMillis()
        runBlocking {
            repo.noteFromPlay(owned = false, now = now)
            repo.noteFromPlay(owned = false, now = now + 7 * 24 * 60 * 60 * 1000L)
        }
        until { google.onScreen != null }
        assertTrue("and it comes first", !bannerShown())

        // Bought again before answering: whatever the form is told, no ad follows.
        runBlocking { repo.noteFromPlay(owned = true, now = now) }
        onMain { google.reply() }
        compose.waitForIdle()
        assertTrue(!bannerShown())
    }

    @Test
    fun aFirstStartWithoutAConnectionAsksAgain() {
        google.answer = europe
        google.reachable = false
        resetApp(seed = true)
        startAppByIntent()
        waitForHome()
        until { google.updates == 1 }
        assertTrue("unasked, so no ad", !bannerShown())
        assertNull(google.onScreen)

        google.reachable = true
        backgroundApp(pauseMs = 1_000)
        foregroundApp()
        until { google.onScreen != null }
        assertEquals(2, google.updates)
        onMain { google.reply() }
        until { bannerNow() }

        // And once it has answered it is not asked on every return.
        backgroundApp(pauseMs = 1_000)
        foregroundApp()
        waitForHome()
        compose.waitForIdle()
        assertEquals(2, google.updates)
    }

    /**
     * The real thing: Google's server, its own sample app and a phone that says it is in
     * Europe. It needs a connection, and it is what shows that the stand-in is a fair one.
     */
    @Test
    fun googlesOwnForm() {
        val sample = ConsentRequestParameters.Builder()
            .setAdMobAppId("ca-app-pub-3940256099942544~3347511713")
            .setConsentDebugSettings(
                ConsentDebugSettings.Builder(app)
                    .setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
                    .build()
            )
            .build()
        val refuse = By.desc("Do not consent")
        val information = UserMessagingPlatform.getConsentInformation(app)
        information.reset()
        AdConsent.platformForTests = AdConsent.Ump(app, sample)
        // The form is a web page, and a page keeps its buttons to itself until somebody asks
        // for more than the views around it.
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_ENHANCED_WEB_ACCESSIBILITY or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            eventTypes = AccessibilityEvent.TYPES_ALL_MASK
        }
        try {
            resetApp(seed = true)
            launchApp()
            waitForHome()
            until(45_000) { device.hasObject(refuse) }
            assertTrue("no ad before the answer", !bannerShown())
            screenshot("consent-google-form")
            device.pressBack()
            assertNotNull("back does not answer for anybody", device.findObject(refuse))

            device.findObject(refuse).click()
            until { bannerNow() }
            screenshot("consent-refused-banner")

            tapTab("Settings")
            tapInScroll("Ad privacy choices")
            until { device.hasObject(refuse) }
            screenshot("consent-google-choices")
            device.findObject(By.desc("Consent")).click()
            until { !device.hasObject(refuse) }
        } finally {
            information.reset()
        }
    }
}
