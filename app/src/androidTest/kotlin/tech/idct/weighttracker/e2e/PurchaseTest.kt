package tech.idct.weighttracker.e2e

import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.hasTestTag
import androidx.lifecycle.Lifecycle
import com.android.billingclient.api.BillingClient.BillingResponseCode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.data.billing.BillingManager
import tech.idct.weighttracker.data.db.AppDatabase
import tech.idct.weighttracker.widget.WidgetUpdater

/**
 * §10's one purchase, from the button on the paywall to the widget on the launcher, and every
 * way it can go wrong on the way. Against [StandInPlay], because no emulator can buy anything.
 */
class PurchaseTest : E2eTestBase() {

    private val play by lazy { StandInPlay(app) }

    @Before
    fun openTheShop() = play.install()

    private fun until(timeoutMs: Long = 20_000, condition: () -> Boolean) = compose.waitUntil(timeoutMs, condition)

    private fun unlocked() = runBlocking { repo.isUnlocked() }

    private fun bannerShown() =
        compose.onAllNodes(hasTestTag("ad-banner")).fetchSemanticsNodes().isNotEmpty()

    private fun openThePaywall() {
        launchApp()
        waitForHome()
        tapTab("Settings")
        tap("Widgets & no ads")
        waitFor("Preview · unlock to place them")
        tap("Unlock")
        waitFor("Keep using the free version")
    }

    /** The app from its button to Google's sheet. What happens there is for [play] to say. */
    private fun tapTheButton() {
        val before = play.sheets
        tap(BUTTON)
        until { play.sheets == before + 1 }
    }

    private fun waitUntilUnlocked() {
        waitFor("Widgets unlocked · the ad banner is gone")
        waitUntilGone("Keep using the free version")
        waitFor("Unlocked · ads off")
        assertTrue(unlocked())
    }

    /** Leaves the app and comes back to it, which is when Play is asked again. */
    private fun comeBack() {
        moveTo(Lifecycle.State.CREATED)
        moveTo(Lifecycle.State.RESUMED)
    }

    @Test
    fun aPurchaseUnlocksTheWidgetsAndTakesTheBannerAway() {
        resetApp(seed = true, unlock = true)
        emptyLauncher()
        launchApp()
        openWidgetGallery()
        placeWidget("BAR")
        runBlocking {
            repo.setUnlocked(false)
            WidgetUpdater.updateAll(app)
        }
        device.pressHome()
        assertTrue("locked", onLauncher("Unlock for the bar"))

        launchApp()
        waitForHome()
        until { bannerShown() }
        openThePaywall()
        waitFor(BUTTON)
        screenshot("the-price")

        tapTheButton()
        play.turnsBack()
        compose.waitForIdle()
        waitFor(BUTTON)
        assertNotVisible("Nothing was charged")
        assertFalse(unlocked())

        // Google's sheet covers the app, so its answer meets the question the app asks on every
        // return, and both bring the purchase.
        tapTheButton()
        moveTo(Lifecycle.State.STARTED)
        play.pays()
        moveTo(Lifecycle.State.RESUMED)
        waitUntilUnlocked()
        screenshot("unlocked")
        // Google takes a purchase back that nobody acknowledged within three days.
        until { play.acknowledged.isNotEmpty() }
        tapTab("Home")
        waitForHome()
        until { !bannerShown() }
        device.pressHome()
        assertTrue("the widget on the launcher is unlocked too", onLauncher("4.2 kg left"))
        screenshot("the-widget-on-the-launcher")

        // The next morning Play lists it, and there is nothing left to acknowledge.
        launchApp()
        waitForHome()
        val connections = play.connections
        val lists = play.lists.get()
        comeBack()
        until { play.lists.get() >= lists + 2 }
        SystemClock.sleep(500)
        assertFalse(bannerShown())
        assertEquals("the connection is still there", connections, play.connections)
        assertEquals("acknowledged once", 1, play.acknowledged.size)
        assertTrue(unlocked())
    }

    /** Cash at a shop: bought today, paid for tomorrow, with the app closed in between. */
    @Test
    fun aPendingPaymentUnlocksOnceItHasGoneThrough() {
        resetApp(seed = true)
        openThePaywall()
        tapTheButton()
        play.willPayLater()
        waitFor(PENDING)
        screenshot("pending")
        assertFalse(unlocked())
        assertTrue("nobody acknowledges what is not paid", play.acknowledged.isEmpty())

        // Another tap buys nothing twice, and does not call the payment missing.
        play.launchAnswer = BillingResponseCode.ITEM_ALREADY_OWNED
        tap(BUTTON)
        // That is said three seconds after the first list without it.
        assertStaysAway("Google Play says you already own the unlock", forMs = 5_000)
        waitFor(PENDING)

        openThePaywall()
        waitFor(PENDING)
        assertFalse("still on its way after a new start", unlocked())

        play.hasBeenPaid()
        waitUntilUnlocked()
        until { play.acknowledged.size == 1 }
    }

    @Test
    fun aPendingPaymentThatGoesThroughWhileTheAppIsClosed() {
        resetApp(seed = true)
        openThePaywall()
        tapTheButton()
        play.willPayLater()
        waitFor(PENDING)

        play.drops()
        play.hasBeenPaid()
        launchApp()
        waitForHome()
        until { unlocked() }
        until { play.acknowledged.size == 1 }
        until { !bannerShown() }
        tapTab("Settings")
        waitFor("Widgets unlocked")

        // A widget that has not been drawn since leads to the paywall, which has nothing to sell,
        // and Play is not there to say so again.
        play.setup = BillingResponseCode.SERVICE_UNAVAILABLE
        play.drops()
        onActivity {
            it.startActivity(
                Intent(it, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, MainActivity.ROUTE_PAYWALL),
            )
        }
        waitUntilUnlocked()
        screenshot("nothing-left-to-sell")
    }

    /** Unacknowledged for three days it is refunded, so one failure must not be the end of it. */
    @Test
    fun aPurchaseIsAcknowledgedInTheEnd() {
        /** Up to the refusal. The app tries again two seconds later. */
        fun buyWithoutAcknowledging() {
            play.refunds()
            play.acknowledged.clear()
            resetApp(seed = true)
            play.refusesToAcknowledge += BillingResponseCode.SERVICE_UNAVAILABLE
            openThePaywall()
            tapTheButton()
            play.pays()
            until { play.refusesToAcknowledge.isEmpty() }
            assertTrue(play.acknowledged.isEmpty())
        }

        buyWithoutAcknowledging()
        waitUntilUnlocked()
        until { play.acknowledged.size == 1 }

        // The connection is gone as well, and a new one has to be opened for it.
        val connections = play.connections
        play.goesWithTheRefusal = true
        buyWithoutAcknowledging()
        waitUntilUnlocked()
        until(timeoutMs = 30_000) { play.acknowledged.size == 1 }
        assertEquals("the start's, and the one it took", connections + 2, play.connections)

        // Closed before it was tried again: the next start finds it in the list.
        buyWithoutAcknowledging()
        launchApp()
        waitForHome()
        until { play.acknowledged.size == 1 }
        assertTrue(unlocked())
    }

    /** What the paywall says to each failure, and that its button gets past all of them. */
    @Test
    fun whatThePaywallSaysWhilePlayDoesNotSell() {
        resetApp(seed = true)
        play.setup = null
        openThePaywall()
        waitFor(UNREACHABLE)

        play.setup = BillingResponseCode.BILLING_UNAVAILABLE
        tap("Try again")
        waitFor(NOT_SET_UP)
        screenshot("play-is-not-set-up")

        play.setup = BillingResponseCode.SERVICE_UNAVAILABLE
        tap("Try again")
        waitFor(UNREACHABLE)

        play.setup = BillingResponseCode.OK
        play.sells = false
        tap("Try again")
        waitFor("Google Play isn't offering the unlock right now.")

        play.productAnswer = BillingResponseCode.NETWORK_ERROR
        tap("Try again")
        waitFor(UNREACHABLE)

        play.productAnswer = BillingResponseCode.OK
        play.sells = true
        tap("Try again")
        waitFor(BUTTON)
        waitUntilGone(UNREACHABLE)

        // Play updates itself while the paywall is open.
        play.drops()
        waitFor(UNREACHABLE)
        tap("Try again")
        waitFor(BUTTON)
        waitUntilGone(UNREACHABLE)

        // A price already given stays good while Play has a bad moment, and over a connection
        // that had to be opened again the button is back to buying, and says so.
        play.productAnswer = BillingResponseCode.ERROR
        play.listAnswer = BillingResponseCode.ERROR
        comeBack()
        assertStaysAway("Google Play")
        waitFor(BUTTON)
        play.drops()
        waitFor(UNREACHABLE)
        tap("Try again")
        waitFor(BUTTON)
        waitUntilGone(UNREACHABLE)
        assertEquals("asking again is not buying", 0, play.sheets)

        for ((answer, says) in listOf(
            BillingResponseCode.BILLING_UNAVAILABLE to NOT_SET_UP,
            BillingResponseCode.SERVICE_DISCONNECTED to UNREACHABLE,
            BillingResponseCode.DEVELOPER_ERROR to "The purchase did not complete. Nothing was charged.",
        )) {
            play.launchAnswer = answer
            tap(BUTTON)
            waitFor(says)
        }
        screenshot("the-purchase-did-not-complete")
        assertEquals("none of them opened Google's sheet", 0, play.sheets)
        assertFalse(unlocked())

        play.launchAnswer = BillingResponseCode.OK
        tapTheButton()
        waitUntilGone("Nothing was charged", substring = true)
        play.pays()
        waitUntilUnlocked()
    }

    /** Play knows of the purchase and its list does not have it yet. */
    @Test
    fun whoeverOwnsItAlreadyIsNotLeftWithoutAWord() {
        resetApp(seed = true)
        play.holdsAnEarlierPurchase()
        play.listsWhatItHolds = false
        play.launchAnswer = BillingResponseCode.ITEM_ALREADY_OWNED
        openThePaywall()
        tap(BUTTON)
        waitFor("Google Play says you already own the unlock", substring = true)
        screenshot("owned-and-not-listed")
        assertFalse(unlocked())

        tap(BUTTON)
        play.listsWhatItHolds = true
        waitUntilUnlocked()
        assertTrue("acknowledged when it was bought", play.acknowledged.isEmpty())
    }

    /** Until Play has answered, somebody who paid looks like anybody else on a new phone. */
    @Test
    fun aNewPhoneFindsThePurchaseBeforeItShowsAnAd() {
        fun openedWhilePlayIsSilent() {
            resetApp(seed = true)
            play.slow = true
            launchApp()
            waitForHome()
            until { play.waiting }
            assertFalse("no ad before Play has said", bannerShown())
            assertEquals("and no word to Google about ads", 0, google.updates)
        }

        play.holdsAnEarlierPurchase()
        openedWhilePlayIsSilent()
        play.letGo()
        until { unlocked() }
        compose.waitForIdle()
        assertFalse(bannerShown())
        assertEquals(0, google.updates)

        play.refunds()
        openedWhilePlayIsSilent()
        play.letGo()
        until { bannerShown() }
        assertEquals(1, google.updates)
    }

    /**
     * A refund leaves Play's list without a word, and so does a purchase that Play has mislaid.
     * So one list without it changes nothing, a Play that cannot be reached says nothing, and
     * a week later it is over.
     */
    @Test
    fun aRefundTakesTheUnlockBack() {
        fun missing() = runBlocking { AppDatabase.get(app).entitlement().get()?.missingSince != null }
        fun open() {
            val before = play.connections
            launchApp()
            waitForHome()
            until { play.connections > before }
        }

        resetApp(seed = true)
        play.holdsAnEarlierPurchase()
        open()
        until { unlocked() }

        play.refunds()
        open()
        until { missing() }
        assertTrue("one list without it changes nothing", unlocked())

        clock.advance(days = 8)
        play.setup = BillingResponseCode.SERVICE_UNAVAILABLE
        open()
        assertStaysAway("Google Play lists no purchase")
        assertTrue("no answer takes nothing away", unlocked())

        // The message is there for four seconds, and a slow start takes longer.
        play.setup = BillingResponseCode.OK
        play.slow = true
        launchApp()
        waitForHome()
        until { play.waiting }
        play.letGo()
        waitFor("Google Play lists no purchase · widgets locked")
        assertFalse(unlocked())
        waitUntilGone("Google Play lists no purchase · widgets locked")
        openThePaywall()
        waitFor("If you paid with another Google account", substring = true)
        screenshot("paywall-taken-back")

        // Found again, with the account back on the phone.
        play.holdsAnEarlierPurchase()
        comeBack()
        waitUntilUnlocked()
        screenshot("unlock-found-again")
    }

    /**
     * Play can answer before the app has looked at its own database once. That the unlock is
     * gone was found by comparing two such looks, and then nobody was told.
     */
    @Test
    fun aRefundIsKeptForWhoeverAsksLater() {
        resetApp(seed = true)
        val dayMs = 24 * 60 * 60 * 1000L
        val now = System.currentTimeMillis()
        runBlocking {
            repo.noteFromPlay(owned = true, now = now - 9 * dayMs)
            repo.noteFromPlay(owned = false, now = now - 8 * dayMs)
        }
        assertTrue(unlocked())

        val billing = BillingManager(app, repo)
        try {
            billing.connect()
            pollUntil { !unlocked() }
            SystemClock.sleep(500)
            runBlocking { withTimeout(5_000) { billing.takenBack.first() } }
        } finally {
            billing.release()
        }
    }

    private companion object {
        const val BUTTON = "Unlock for ${StandInPlay.PRICE}"
        const val PENDING = "The payment is pending. Widgets unlock as soon as it goes through."
        const val UNREACHABLE = "Google Play can't be reached right now."
        const val NOT_SET_UP =
            "Google Play can't take payments on this phone. Check that you're signed in to the Play Store."
    }
}
