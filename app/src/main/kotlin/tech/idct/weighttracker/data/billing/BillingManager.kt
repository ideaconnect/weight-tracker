package tech.idct.weighttracker.data.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import tech.idct.weighttracker.R
import tech.idct.weighttracker.data.repo.WeightRepository
import tech.idct.weighttracker.domain.Unlock
import tech.idct.weighttracker.widget.WidgetUpdater
import kotlin.coroutines.resume

/**
 * Section 10: one non-consumable product unlocks every widget and removes the
 * banner. No subscriptions, no tiers.
 *
 * Section 3: the entitlement is cached locally and re-verified against Play Billing
 * on launch, but a cached true stays true offline. Only Play saying that it does not hold
 * the purchase counts against it, and [tech.idct.weighttracker.domain.Unlock] decides what
 * that takes away.
 */
class BillingManager(
    private val context: Context,
    private val repo: WeightRepository,
) {
    companion object {
        private const val TAG = "BillingManager"

        private const val UNREACHABLE = "Google Play can't be reached right now."
        private const val NOT_SET_UP =
            "Google Play can't take payments on this phone. Check that you're signed in to the Play Store."
        private const val NOT_ON_SALE = "Google Play isn't offering the unlock right now."
        private const val PENDING =
            "The payment is pending. Widgets unlock as soon as it goes through."

        private const val OWNED_NOT_LISTED =
            "Google Play says you already own the unlock, but doesn't list it yet. " +
                "Nothing was charged. Try again in a few minutes."

        /** How long Play gets to list what it has just said is owned. */
        private const val LIST_AGAIN_MS = 3_000L

        private val ACKNOWLEDGE_AFTER_MS = listOf(0L, 2_000L, 10_000L, 60_000L)

        /** Play for the tests, where nothing can be bought from the real one. */
        @Volatile
        internal var playForTests: ((PurchasesUpdatedListener) -> BillingClient)? = null
    }

    /** The single non-consumable in-app product, from res/values/oauth.xml. */
    private val productId: String get() = context.getString(R.string.billing_product_id)

    data class State(
        /** Localised price from Play, e.g. "$1.50". Null until Play answers. */
        val price: String? = null,
        /** Play did not answer the last time it was asked. */
        val unreachable: Boolean = false,
        val message: String? = null,
        /** Paid for by a method that takes its time, cash at a shop for one. */
        val pending: Boolean = false,
        /**
         * Whether Play holds the purchase, as far as this run of the app has been told. Null
         * until it has answered, or could not be asked. See [Unlock.ownedAfterList].
         */
        val owned: Boolean? = null,
    ) {
        /** What the paywall says: the last attempt, or the payment still under way. */
        val notice: String? get() = message ?: PENDING.takeIf { pending }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _takenBack = Channel<Unit>(Channel.CONFLATED)

    /**
     * The unlock has just been taken back. It waits here until it is read: on a quick
     * connection Play has answered before the app has looked at its own database once.
     */
    val takenBack: Flow<Unit> = _takenBack.receiveAsFlow()

    // Play answers on threads of its own.
    @Volatile private var productDetails: ProductDetails? = null
    @Volatile private var connecting = false
    @Volatile private var acknowledging: Job? = null

    private val client: BillingClient = playForTests?.invoke(::onPurchasesUpdated) ?: BillingClient
        .newBuilder(context)
        .setListener(::onPurchasesUpdated)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()
        )
        // Not enableAutoServiceReconnection: with it `isReady` says yes to a connection that
        // never opened, and every call spends four seconds on retries before it fails.
        .build()

    /**
     * Connects, or asks Play again over the connection there is. One that failed, or that
     * Play dropped to update itself, is opened again on every return to the app, when the
     * paywall opens and by its button: it used to stay closed, with the button disabled,
     * until the app was started again.
     */
    fun connect() {
        if (client.isReady) return refresh()
        if (connecting) return
        connecting = true
        runCatching {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    connecting = false
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        refresh()
                    } else {
                        unreachable(result)
                    }
                }

                override fun onBillingServiceDisconnected() {
                    connecting = false
                    noAnswer(UNREACHABLE)
                }
            })
        }.onFailure {
            connecting = false
            Log.w(TAG, "Could not connect to Play", it)
            noAnswer(UNREACHABLE)
        }
    }

    /** Play's own text goes to the log: it names API versions and response codes. */
    private fun unreachable(result: BillingResult) {
        Log.w(TAG, "Play answered ${result.responseCode}: ${result.debugMessage}")
        noAnswer(
            if (result.responseCode == BillingClient.BillingResponseCode.BILLING_UNAVAILABLE) {
                NOT_SET_UP
            } else {
                UNREACHABLE
            }
        )
    }

    private fun noAnswer(message: String) {
        _state.update { it.copy(unreachable = true, message = message, owned = it.owned ?: false) }
    }

    /** What the last attempt had to say is not news to somebody opening the paywall again. */
    fun onPaywallOpened() {
        _state.update { it.copy(message = null) }
        connect()
    }

    private fun refresh() {
        queryProduct()
        restorePurchases()
    }

    private fun queryProduct() {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(productId)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()
        client.queryProductDetailsAsync(params) { result, queryResult ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                if (productDetails == null || !client.isReady) unreachable(result) else reachableAgain()
                return@queryProductDetailsAsync
            }
            val details = queryResult.productDetailsList.firstOrNull { it.productId == productId }
            productDetails = details
            _state.update { state ->
                state.copy(
                    price = details?.oneTimePurchaseOfferDetails?.formattedPrice,
                    unreachable = details == null,
                    // Not on sale, so no list that could settle it is asked for below.
                    owned = if (details == null) state.owned ?: false else state.owned,
                    message = when {
                        details == null -> NOT_ON_SALE
                        state.unreachable -> null
                        else -> state.message
                    },
                )
            }
            // Play has just reached its server, and it sells what this looks for. Only a
            // list asked for now can say that the purchase is gone.
            if (details != null) queryPurchases(conclusive = true)
        }
    }

    /**
     * A price Play has already given stays good for as long as the connection is there. The
     * button buys then, so it must not go on saying "Try again".
     */
    private fun reachableAgain() =
        _state.update { if (it.unreachable) it.copy(unreachable = false, message = null) else it }

    /** Re-verify on launch. A failed response leaves the unlock exactly as it was. */
    fun restorePurchases() = queryPurchases(conclusive = false)

    /** [then] learns whether the unlock was in the list, paid for or on its way. */
    private fun queryPurchases(conclusive: Boolean, then: (listed: Boolean) -> Unit = {}) {
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        ) { result, purchases ->
            val answered = result.responseCode == BillingClient.BillingResponseCode.OK
            val paid = answered && take(purchases, conclusive)
            _state.update { it.copy(owned = Unlock.ownedAfterList(it.owned, paid, conclusive, answered)) }
            then(answered && purchases.any { productId in it.products })
        }
    }

    /**
     * Play says that this account owns the unlock already. Only the purchase itself says
     * whether it is paid for, and the list it is in may take a moment to agree. Where it
     * never does, somebody locked out by mistake must not be left without a word.
     */
    private fun findOwned() = queryPurchases(conclusive = false) { listed ->
        if (!listed) scope.launch {
            delay(LIST_AGAIN_MS)
            queryPurchases(conclusive = false) { listedNow ->
                if (!listedNow) _state.update { it.copy(message = OWNED_NOT_LISTED) }
            }
        }
    }

    fun launchPurchase(activity: Activity) {
        _state.update { it.copy(message = null) }
        val details = productDetails.takeIf { client.isReady } ?: return connect()
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .build()
                )
            )
            .build()
        val result = client.launchBillingFlow(activity, params)
        // An item already bought is the listener's to answer: it is told as well, and a
        // payment still under way has not failed.
        val left = setOf(
            BillingClient.BillingResponseCode.OK,
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED,
        )
        if (result.responseCode !in left) purchaseFailed(result)
    }

    internal fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK ->
                if (take(purchases.orEmpty(), conclusive = false)) _state.update { it.copy(owned = true) }

            BillingClient.BillingResponseCode.USER_CANCELED -> Unit

            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> findOwned()

            else -> purchaseFailed(result)
        }
    }

    /**
     * What Play holds for this app: the unlock where it is paid for, or that it is on its
     * way. Only a [conclusive] list says something by what is not in it. True where it is
     * paid for.
     */
    private fun take(purchases: List<Purchase>, conclusive: Boolean): Boolean {
        val ours = purchases.filter { productId in it.products }
        val paid = ours.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        paid.firstOrNull { !it.isAcknowledged }?.let { acknowledge(it) }
        val unclear = ours.any { it.purchaseState == Purchase.PurchaseState.UNSPECIFIED_STATE }
        if (paid.isNotEmpty() || (conclusive && !unclear)) note(owned = paid.isNotEmpty())
        val pending = paid.isEmpty() && ours.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        _state.update { it.copy(pending = pending) }
        return paid.isNotEmpty()
    }

    private fun purchaseFailed(result: BillingResult) {
        Log.w(TAG, "Purchase answered ${result.responseCode}: ${result.debugMessage}")
        val message = when (result.responseCode) {
            BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingClient.BillingResponseCode.NETWORK_ERROR -> UNREACHABLE
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> NOT_SET_UP
            else -> "The purchase did not complete. Nothing was charged."
        }
        _state.update { it.copy(message = message) }
    }

    /**
     * Google takes back a purchase that nobody acknowledged within three days, and with it
     * the unlock. So a failure is tried again while the app is open, over a new connection
     * where the old one is gone. After that it is the next open that finds it. One at a time:
     * two lists can bring the same purchase at the same moment.
     */
    @Synchronized
    private fun acknowledge(purchase: Purchase) {
        if (acknowledging?.isActive == true) return
        acknowledging = scope.launch {
            for (wait in ACKNOWLEDGE_AFTER_MS) {
                delay(wait)
                if (client.isReady) {
                    if (acknowledged(purchase)) return@launch
                } else {
                    withContext(Dispatchers.Main) { connect() }
                }
            }
        }
    }

    private suspend fun acknowledged(purchase: Purchase): Boolean {
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
        val result = suspendCancellableCoroutine { waiting ->
            client.acknowledgePurchase(params) { waiting.resume(it) }
        }
        if (result.responseCode == BillingClient.BillingResponseCode.OK) return true
        Log.w(TAG, "Acknowledging answered ${result.responseCode}: ${result.debugMessage}")
        return false
    }

    private fun note(owned: Boolean) {
        scope.launch {
            if (!repo.noteFromPlay(owned)) return@launch
            if (!owned) _takenBack.send(Unit)
            WidgetUpdater.updateAll(context)
        }
    }

    /** An answer that comes after this is the next one's to ask for: nobody is left to be told. */
    fun release() {
        scope.cancel()
        runCatching { client.endConnection() }
    }
}
