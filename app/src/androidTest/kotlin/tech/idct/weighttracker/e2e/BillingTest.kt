package tech.idct.weighttracker.e2e

import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.Purchase
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.R
import tech.idct.weighttracker.data.billing.BillingManager

/**
 * What the app makes of Play's answers to a purchase. No emulator can buy anything, so the
 * answers are said for it. That a purchase is acknowledged is only seen by Play itself: it
 * takes a licence tester on a real phone.
 */
class BillingTest : E2eTestBase() {

    private val pending = 4
    private val paid = 0

    private fun purchase(state: Int, product: String = app.getString(R.string.billing_product_id)) = Purchase(
        JSONObject().put("productIds", JSONArray().put(product)).put("purchaseToken", "a-token")
            .put("purchaseState", state).put("acknowledged", true).toString(),
        "",
    )

    private fun answer(code: Int): BillingResult = BillingResult.newBuilder().setResponseCode(code).build()

    private fun unlocked() = runBlocking { repo.isUnlocked() }

    @Test
    fun everyAnswerToAPurchase() {
        resetApp()
        val billing = BillingManager(app, repo)
        fun notice() = billing.state.value.notice

        billing.onPurchasesUpdated(answer(BillingResponseCode.USER_CANCELED), null)
        assertEquals("turning back is no failure", null, notice())

        billing.onPurchasesUpdated(answer(BillingResponseCode.ERROR), null)
        assertEquals("The purchase did not complete. Nothing was charged.", notice())
        billing.onPurchasesUpdated(answer(BillingResponseCode.NETWORK_ERROR), null)
        assertEquals("Google Play can't be reached right now.", notice())

        // Owned already, and Play's list, asked twice, does not have it.
        billing.onPurchasesUpdated(answer(BillingResponseCode.ITEM_ALREADY_OWNED), null)
        pollUntil { notice().orEmpty().startsWith("Google Play says you already own the unlock") }
        assertFalse(unlocked())
        billing.release()

        val shop = BillingManager(app, repo)
        shop.onPurchasesUpdated(answer(BillingResponseCode.OK), listOf(purchase(paid, product = "something-else")))
        // Judged at once, and stored a moment later.
        assertNotEquals("another product unlocks nothing", true, shop.state.value.owned)
        shop.onPurchasesUpdated(answer(BillingResponseCode.OK), listOf(purchase(pending)))
        assertEquals("The payment is pending. Widgets unlock as soon as it goes through.", shop.state.value.notice)
        assertNotEquals("cash at a shop is not paid yet", true, shop.state.value.owned)
        assertFalse(unlocked())

        shop.onPurchasesUpdated(answer(BillingResponseCode.OK), listOf(purchase(paid)))
        pollUntil { unlocked() }
        assertEquals(null, shop.state.value.notice)
        assertTrue(shop.state.value.owned == true)
        shop.release()
    }
}
