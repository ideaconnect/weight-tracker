package tech.idct.weighttracker.e2e

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.AcknowledgePurchaseResponseListener
import com.android.billingclient.api.AlternativeBillingOnlyAvailabilityListener
import com.android.billingclient.api.AlternativeBillingOnlyInformationDialogListener
import com.android.billingclient.api.AlternativeBillingOnlyReportingDetailsListener
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingConfigResponseListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.ConsumeResponseListener
import com.android.billingclient.api.ExternalOfferAvailabilityListener
import com.android.billingclient.api.ExternalOfferInformationDialogListener
import com.android.billingclient.api.ExternalOfferReportingDetailsListener
import com.android.billingclient.api.GetBillingConfigParams
import com.android.billingclient.api.InAppMessageParams
import com.android.billingclient.api.InAppMessageResponseListener
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.ProductDetailsResponseListener
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesResponseListener
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryProductDetailsResult
import com.android.billingclient.api.QueryPurchasesParams
import org.json.JSONArray
import org.json.JSONObject
import tech.idct.weighttracker.R
import tech.idct.weighttracker.data.billing.BillingManager
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Google Play as the app meets it: the shop, what it holds for the account on this phone,
 * and the failures it cannot be asked for. The app's own code runs against it unchanged,
 * from the connection to the acknowledgement; no emulator can buy anything from the real one.
 *
 * What Play holds outlives the app: every start of the app connects a client of its own to
 * the same Play. The answers come as the real library gives them, about purchases on the
 * main thread and everything else on several of the library's own, in no certain order.
 *
 * It says what Google's documentation says and not what Play was seen to do. Whether the two
 * agree takes a licence tester on a real phone.
 */
class StandInPlay(context: Context) {

    private class Held(val token: String, var state: Int, var acknowledged: Boolean = false)

    // ---- what a scenario arranges --------------------------------------------

    /** The answer to a connection. Null where even asking for one fails. */
    @Volatile var setup: Int? = BillingResponseCode.OK

    /** Connections are answered only once this is called off, see [letGo]. */
    @Volatile var slow = false

    @Volatile var sells = true
    @Volatile var productAnswer = BillingResponseCode.OK
    @Volatile var launchAnswer = BillingResponseCode.OK

    /** Whether its list has what it holds. It can lack a purchase that is paid for. */
    @Volatile var listsWhatItHolds = true
    @Volatile var listAnswer = BillingResponseCode.OK

    /** The next acknowledgements fail with these, in order. After them it takes one. */
    val refusesToAcknowledge = ConcurrentLinkedQueue<Int>()

    /** The connection goes with the next refusal, once. */
    @Volatile var goesWithTheRefusal = false

    // ---- what it was asked ----------------------------------------------------

    @Volatile var connections = 0
        private set

    /** How often its own sheet came up over the app. */
    @Volatile var sheets = 0
        private set

    /** How often its list has been handed over. */
    val lists = AtomicInteger()

    /** Every purchase the app has acknowledged, by its token. */
    val acknowledged = CopyOnWriteArrayList<String>()

    val waiting: Boolean get() = held.isNotEmpty()

    private val productId = context.getString(R.string.billing_product_id)
    private val holds = CopyOnWriteArrayList<Held>()
    private var sold = 0
    private val held = ConcurrentLinkedQueue<() -> Unit>()
    private val clients = CopyOnWriteArrayList<Client>()
    private val ownThreads = Executors.newCachedThreadPool { Thread(it, "stand-in-play").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    /** From here on every start of the app finds this one. */
    fun install() {
        BillingManager.playForTests = ::Client
    }

    // ---- what happens in the shop ----------------------------------------------

    fun turnsBack() = tell(BillingResponseCode.USER_CANCELED, null)

    fun pays() = buys(Purchase.PurchaseState.PURCHASED)

    /** Cash at a shop: bought now, and paid for once somebody has been there. */
    fun willPayLater() = buys(Purchase.PurchaseState.PENDING)

    /** The shop has the money. An app that is open hears of it. */
    fun hasBeenPaid() {
        holds.forEach { it.state = Purchase.PurchaseState.PURCHASED }
        tell(BillingResponseCode.OK, holds.map(::purchase))
    }

    /** Bought on another phone, or before a new installation. */
    fun holdsAnEarlierPurchase() {
        holds += Held("bought-earlier", Purchase.PurchaseState.PURCHASED, acknowledged = true)
    }

    /** Leaves the list without a word to the app, as Google's do. */
    fun refunds() = holds.clear()

    /** Play updates itself, and every connection to it is gone. */
    fun drops() = clients.forEach { it.drop() }

    fun letGo() {
        slow = false
        while (true) ownThreads.execute(held.poll() ?: return)
    }

    private fun buys(state: Int) {
        holds += Held("token-${++sold}", state)
        tell(BillingResponseCode.OK, holds.map(::purchase))
    }

    private fun tell(code: Int, purchases: List<Purchase>?) = clients.filter { it.isReady }.forEach {
        main.post { it.listener.onPurchasesUpdated(result(code), purchases) }
    }

    private fun purchase(of: Held) = Purchase(
        JSONObject().put("productIds", JSONArray().put(productId)).put("purchaseToken", of.token)
            // Play counts a pending payment as 4 and one that is paid for as 0.
            .put("purchaseState", if (of.state == Purchase.PurchaseState.PENDING) 4 else 0)
            .put("acknowledged", of.acknowledged).toString(),
        "",
    )

    /** The library makes these from Play's own text and offers no other way. */
    private fun product(): ProductDetails {
        val offer = JSONObject().put("formattedPrice", PRICE).put("priceAmountMicros", 1_990_000)
            .put("priceCurrencyCode", "EUR").put("offerIdToken", "an-offer")
        val text = JSONObject().put("productId", productId).put("type", "inapp").put("title", "Widgets")
            .put("name", "Widgets").put("description", "Widgets").put("skuDetailsToken", "a-product")
            .put("oneTimePurchaseOfferDetails", offer)
            .put("oneTimePurchaseOfferDetailsList", JSONArray().put(offer))
        return ProductDetails::class.java.getDeclaredConstructor(String::class.java)
            .apply { isAccessible = true }.newInstance(text.toString())
    }

    private fun result(code: Int): BillingResult =
        BillingResult.newBuilder().setResponseCode(code).setDebugMessage("the stand-in says so").build()

    /** One connection of the app. */
    private inner class Client(val listener: PurchasesUpdatedListener) : BillingClient() {

        private var state: BillingClientStateListener? = null
        @Volatile private var ready = false

        init {
            clients += this
        }

        override fun isReady() = ready

        override fun getConnectionState() =
            if (ready) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED

        override fun startConnection(listener: BillingClientStateListener) {
            connections++
            val code = checkNotNull(setup) { "Play is not on this phone" }
            state = listener
            val answer = {
                ready = code == BillingResponseCode.OK
                listener.onBillingSetupFinished(result(code))
            }
            if (slow) held += answer else ownThreads.execute(answer)
        }

        fun drop() {
            if (!ready) return
            ready = false
            main.post { state?.onBillingServiceDisconnected() }
        }

        override fun endConnection() {
            ready = false
            clients -= this
        }

        /** Nothing is answered over a connection that is gone. */
        private fun answer(code: Int, then: (BillingResult) -> Unit) = ownThreads.execute {
            then(result(if (ready) code else BillingResponseCode.SERVICE_DISCONNECTED))
        }

        override fun queryProductDetailsAsync(
            asked: QueryProductDetailsParams, listener: ProductDetailsResponseListener,
        ) = answer(productAnswer) {
            val found = if (sells && it.responseCode == BillingResponseCode.OK) listOf(product()) else emptyList()
            listener.onProductDetailsResponse(it, QueryProductDetailsResult.create(found, emptyList()))
        }

        override fun queryPurchasesAsync(asked: QueryPurchasesParams, listener: PurchasesResponseListener) =
            answer(listAnswer) {
                val listed = listsWhatItHolds && it.responseCode == BillingResponseCode.OK
                listener.onQueryPurchasesResponse(it, if (listed) holds.map(::purchase) else emptyList())
                lists.incrementAndGet()
            }

        override fun launchBillingFlow(activity: Activity, params: BillingFlowParams): BillingResult {
            if (launchAnswer == BillingResponseCode.OK) sheets++
            // What went wrong is said twice: here, and to the listener.
            if (launchAnswer != BillingResponseCode.OK) tell(launchAnswer, null)
            return result(launchAnswer)
        }

        override fun acknowledgePurchase(
            params: AcknowledgePurchaseParams, listener: AcknowledgePurchaseResponseListener,
        ) = answer(refusesToAcknowledge.poll() ?: BillingResponseCode.OK) {
            if (it.responseCode == BillingResponseCode.OK) {
                holds.first { held -> held.token == params.purchaseToken }.acknowledged = true
                acknowledged += params.purchaseToken
            } else if (goesWithTheRefusal) {
                goesWithTheRefusal = false
                drops()
            }
            listener.onAcknowledgePurchaseResponse(it)
        }

        // Nothing below is anything the app asks for.

        override fun isFeatureSupported(feature: String): BillingResult = unused()
        override fun consumeAsync(params: ConsumeParams, listener: ConsumeResponseListener) = unused()
        override fun getBillingConfigAsync(params: GetBillingConfigParams, listener: BillingConfigResponseListener) =
            unused()
        override fun showInAppMessages(
            activity: Activity, params: InAppMessageParams, listener: InAppMessageResponseListener,
        ): BillingResult = unused()
        override fun isAlternativeBillingOnlyAvailableAsync(listener: AlternativeBillingOnlyAvailabilityListener) =
            unused()
        override fun showAlternativeBillingOnlyInformationDialog(
            activity: Activity, listener: AlternativeBillingOnlyInformationDialogListener,
        ): BillingResult = unused()
        override fun createAlternativeBillingOnlyReportingDetailsAsync(
            listener: AlternativeBillingOnlyReportingDetailsListener,
        ) = unused()
        override fun isExternalOfferAvailableAsync(listener: ExternalOfferAvailabilityListener) = unused()
        override fun showExternalOfferInformationDialog(
            activity: Activity, listener: ExternalOfferInformationDialogListener,
        ): BillingResult = unused()
        override fun createExternalOfferReportingDetailsAsync(listener: ExternalOfferReportingDetailsListener) =
            unused()

        private fun unused(): Nothing = error("the app does not ask Play for this")
    }

    companion object {
        const val PRICE = "€1.99"
    }
}
