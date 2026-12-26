package tech.idct.weighttracker.e2e

import android.content.Context
import android.graphics.Point
import android.webkit.WebView
import androidx.compose.ui.test.hasTestTag
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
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

        // Settings has the row already. Whoever taps it and turns back is asked on Home.
        tapTab("Settings")
        tapInScroll("Ad privacy choices")
        until { google.loading }
        val loads = google.loads
        tapTab("Home")
        until { google.loads > loads }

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

        // The answer can be changed. The form is fetched for it, which may take a moment, and
        // two taps are not two forms.
        tapTab("Settings")
        tapInScroll("Ad privacy choices")
        until { google.loading }
        waitFor("Opening…")
        val fetched = google.loads
        tapInScroll("Ad privacy choices")
        assertEquals("the second tap fetches nothing", fetched, google.loads)
        onMain { google.letGo() }
        until { google.onScreen != null }
        assertEquals(3, google.shown)
        onMain { google.reply() }
        waitFor("What Google may use for the banner")
        screenshot("consent-row-in-settings")

        // Nobody is followed to another screen by it.
        tapInScroll("Ad privacy choices")
        until { google.loading }
        tapTab("History")
        waitUntilGone("Ad privacy choices")
        onMain { google.letGo() }
        compose.waitForIdle()
        assertEquals(3, google.shown)

        // Where it does not come, the app says so and asks the server again.
        google.slow = false
        google.reachable = false
        tapTab("Settings")
        tapInScroll("Ad privacy choices")
        waitFor("Your ad choices could not be opened. Try again in a moment.")
        until { google.updates == 2 }
        google.reachable = true
        tapInScroll("Ad privacy choices")
        until { google.onScreen != null }
        onMain { google.reply() }
    }

    @Test
    fun onlyHomeCarriesTheBanner() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        until { bannerNow() }
        for (tab in listOf("History", "Plan", "Settings")) {
            tapTab(tab)
            assertTrue("no ad on $tab", !bannerShown())
        }
        tap("Account & backup")
        waitFor("Create an account")
        assertTrue("no ad on the account", !bannerShown())
        device.pressBack()
        tapTab("Home")
        until { bannerNow() }
        runBlocking { repo.setUnlocked(true) }
        until { !bannerNow() }
    }

    @Test
    fun theQuestionWaitsUntilAnEndingWasRead() {
        google.answer = europe
        google.slow = true
        resetApp(seed = true, missed = true)
        launchApp()
        waitFor("Time is up")
        until { google.updates == 1 }
        compose.waitForIdle()
        assertTrue("not even fetched yet", !google.loading)
        assertEquals(0, google.shown)

        tap("Keep tracking")
        until { google.loading }
        onMain { google.letGo() }
        until { google.onScreen != null }
        onMain { google.reply() }
        until { bannerNow() }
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
        tapTab("Settings")
        waitFor("Widgets unlocked")
        tapTab("Home")
        waitForHome()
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

    /** Google gives a page ten seconds to load. A slow machine gets another go at it. */
    private fun waitForForm(there: () -> Boolean) {
        repeat(2) {
            runCatching { until(20_000, there) }.onSuccess { return }
            rebuildScreen()
        }
        until(20_000, there)
    }

    /** The web page in Google's form, which has a window of its own. The banner is a page too. */
    private fun formPage(google: AdConsent.Ump): WebView? {
        var page: WebView? = null
        onMain {
            val screens = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED).map { it.window.decorView }
            page = google.formPage(before = screens)
        }
        return page
    }

    /**
     * Where a button of the form is on the screen, asked of the page itself: to Android an
     * older WebView, as Android 13 brings it, is an empty box. Null while the page still moves.
     */
    private fun formButton(google: AdConsent.Ump, name: String): Point? {
        fun place(): Point? {
            val page = formPage(google) ?: return null
            val answers = ArrayBlockingQueue<String>(1)
            onMain {
                page.evaluateJavascript(
                    """
                    (function() {
                        const button = [...document.querySelectorAll('button')]
                            .find(b => b.innerText.trim() === '$name');
                        const box = button && button.getBoundingClientRect();
                        const dpr = window.devicePixelRatio;
                        return box && box.width > 0
                            ? [(box.x + box.width / 2) * dpr, (box.y + box.height / 2) * dpr] : null;
                    })()
                    """,
                    answers::offer,
                )
            }
            // A page whose process has gone never answers.
            val answer = answers.poll(2, TimeUnit.SECONDS)?.takeUnless { it == "null" } ?: return null
            val (x, y) = JSONArray(answer).let { it.getDouble(0).toInt() to it.getDouble(1).toInt() }
            val corner = IntArray(2)
            onMain { page.getLocationOnScreen(corner) }
            return Point(corner[0] + x, corner[1] + y)
        }
        val first = place() ?: return null
        Thread.sleep(100)
        return first.takeIf { it == place() }
    }

    private fun tapInForm(google: AdConsent.Ump, name: String) {
        val button = checkNotNull(formButton(google, name)) { "no \"$name\" in the form" }
        device.click(button.x, button.y)
    }

    /** What the ads library reads: a digit for each purpose, 1 where it was agreed to. */
    private fun purposes(): String? =
        app.getSharedPreferences("${app.packageName}_preferences", Context.MODE_PRIVATE)
            .getString("IABTCF_PurposeConsents", null)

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
        val information = UserMessagingPlatform.getConsentInformation(app)
        information.reset()
        val google = AdConsent.Ump(app, sample)
        AdConsent.platformForTests = google
        fun asked() = formButton(google, "Do not consent") != null
        try {
            resetApp(seed = true)
            launchApp()
            waitForHome()
            waitForForm { asked() }
            assertTrue("no ad before the answer", !bannerShown())
            screenshot("consent-google-form")
            device.pressBack()
            compose.waitForIdle()
            assertTrue("back does not answer for anybody", asked())

            // Android takes the page's process away. What Google's library leaves is a window
            // that nobody can see or close, so the screen is built again and asks again.
            val page = checkNotNull(formPage(google)) { "no page in the form" }
            onMain { page.loadUrl("chrome://kill") }
            waitForForm { formPage(google).let { it != null && it !== page } && asked() }

            tapInForm(google, "Do not consent")
            until { bannerNow() }
            until { purposes() != null }
            assertTrue("refused: ${purposes()}", '1' !in purposes()!!)
            screenshot("consent-refused-place-for-an-ad")

            // Another day: the answer stands, and it can be changed.
            launchApp()
            waitForHome()
            until { bannerNow() }
            repeat(10) {
                assertNull("asked once", formPage(google))
                Thread.sleep(300)
            }
            tapTab("Settings")
            tapInScroll("Ad privacy choices")
            until { asked() }
            screenshot("consent-google-choices")
            tapInForm(google, "Consent")
            until { !asked() }
            until { '1' in purposes().orEmpty() }
        } finally {
            information.reset()
        }
    }

    /**
     * An app with no message published in AdMob, which is what this one is until somebody
     * writes it: Google's server calls that an error, and it means that ads may run and that
     * there is nothing to ask. Google is asked for an app that does not exist.
     */
    @Test
    fun withoutAMessageAdsRunAndNobodyIsAsked() {
        val nobodys = ConsentRequestParameters.Builder()
            .setAdMobAppId("ca-app-pub-0000000000000000~0000000000")
            .setConsentDebugSettings(
                ConsentDebugSettings.Builder(app)
                    .setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
                    .build()
            )
            .build()
        val information = UserMessagingPlatform.getConsentInformation(app)
        information.reset()
        val google = AdConsent.Ump(app, nobodys)
        AdConsent.platformForTests = google
        try {
            resetApp(seed = true)
            launchApp()
            waitForHome()
            until { bannerNow() }
            assertEquals(AdConsent.State(adsAllowed = true), google.read())
            tapTab("Settings")
            assertNotVisible("Ad privacy choices")

            // Nor is there a form for whoever would ask for one all the same.
            val forms = ArrayBlockingQueue<Boolean>(1)
            onMain { google.load { forms.offer(it != null) } }
            assertEquals(false, forms.poll(20, TimeUnit.SECONDS))
        } finally {
            information.reset()
        }
    }
}
