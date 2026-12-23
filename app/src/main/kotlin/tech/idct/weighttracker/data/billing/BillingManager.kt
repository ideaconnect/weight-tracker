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
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tech.idct.weighttracker.R
import tech.idct.weighttracker.data.repo.WeightRepository
import tech.idct.weighttracker.widget.WidgetUpdater

/**
 * Section 10: one non-consumable product unlocks every widget and removes the
 * banner permanently. No subscriptions, no tiers.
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

        /** Google takes a purchase back that nobody acknowledged within three days. */
        private val ACKNOWLEDGE_AGAIN_MS = listOf(2_000L, 10_000L, 60_000L)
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
    ) {
        /** What the paywall says: the last attempt, or the payment still under way. */
        val notice: String? get() = message ?: PENDING.takeIf { pending }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var productDetails: ProductDetails? = null
    private var connecting = false

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener { result, purchases -> onPurchasesUpdated(result, purchases) }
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
                    _state.value = _state.value.copy(unreachable = true, message = UNREACHABLE)
                }
            })
        }.onFailure {
            connecting = false
            Log.w(TAG, "Could not connect to Play", it)
            _state.value = _state.value.copy(unreachable = true, message = UNREACHABLE)
        }
    }

    /** Play's own text goes to the log: it names API versions and response codes. */
    private fun unreachable(result: BillingResult) {
        Log.w(TAG, "Play answered ${result.responseCode}: ${result.debugMessage}")
        _state.value = _state.value.copy(
            unreachable = true,
            message = if (result.responseCode == BillingClient.BillingResponseCode.BILLING_UNAVAILABLE) {
                NOT_SET_UP
            } else {
                UNREACHABLE
            },
        )
    }

    /** What the last attempt had to say is not news to somebody opening the paywall again. */
    fun onPaywallOpened() {
        _state.value = _state.value.copy(message = null)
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
                // A price Play has already given stays good for as long as it can be bought.
                if (productDetails == null) unreachable(result)
                return@queryProductDetailsAsync
            }
            val details = queryResult.productDetailsList.firstOrNull { it.productId == productId }
            productDetails = details
            val state = _state.value
            _state.value = state.copy(
                price = details?.oneTimePurchaseOfferDetails?.formattedPrice,
                unreachable = details == null,
                message = when {
                    details == null -> NOT_ON_SALE
                    state.unreachable -> null
                    else -> state.message
                },
            )
            // Play has just reached its server, and it sells what this looks for. Only a
            // list asked for now can say that the purchase is gone.
            if (details != null) queryPurchases(conclusive = true)
        }
    }

    /** Re-verify on launch. A failed response leaves the unlock exactly as it was. */
    fun restorePurchases() = queryPurchases(conclusive = false)

    private fun queryPurchases(conclusive: Boolean) {
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        ) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryPurchasesAsync
            take(purchases, conclusive)
        }
    }

    fun launchPurchase(activity: Activity) {
        _state.value = _state.value.copy(message = null)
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

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> take(purchases.orEmpty(), conclusive = false)

            BillingClient.BillingResponseCode.USER_CANCELED -> Unit

            // Owned or still being paid for: only the purchase itself says which.
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> restorePurchases()

            else -> purchaseFailed(result)
        }
    }

    /**
     * What Play holds for this app: the unlock where it is paid for, or that it is on its
     * way. Only a [conclusive] list says something by what is not in it.
     */
    private fun take(purchases: List<Purchase>, conclusive: Boolean) {
        val ours = purchases.filter { productId in it.products }
        val paid = ours.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        paid.forEach { acknowledgeIfNeeded(it) }
        val unclear = ours.any { it.purchaseState == Purchase.PurchaseState.UNSPECIFIED_STATE }
        if (paid.isNotEmpty() || (conclusive && !unclear)) note(owned = paid.isNotEmpty())
        val pending = paid.isEmpty() && ours.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        _state.value = _state.value.copy(pending = pending)
    }

    private fun purchaseFailed(result: BillingResult) {
        Log.w(TAG, "Purchase answered ${result.responseCode}: ${result.debugMessage}")
        _state.value = _state.value.copy(
            message = when (result.responseCode) {
                BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
                BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
                BillingClient.BillingResponseCode.NETWORK_ERROR -> UNREACHABLE
                BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> NOT_SET_UP
                else -> "The purchase did not complete. Nothing was charged."
            }
        )
    }

    private fun acknowledgeIfNeeded(purchase: Purchase, attempt: Int = 0) {
        if (purchase.isAcknowledged) return
        client.acknowledgePurchase(
            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
        ) { result ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) return@acknowledgePurchase
            Log.w(TAG, "Acknowledging answered ${result.responseCode}: ${result.debugMessage}")
            // After these it is the next open that tries again.
            val wait = ACKNOWLEDGE_AGAIN_MS.getOrNull(attempt) ?: return@acknowledgePurchase
            scope.launch {
                delay(wait)
                acknowledgeIfNeeded(purchase, attempt + 1)
            }
        }
    }

    private fun note(owned: Boolean) {
        scope.launch {
            if (repo.noteFromPlay(owned)) WidgetUpdater.updateAll(context)
        }
    }

    fun release() {
        runCatching { client.endConnection() }
    }
}
