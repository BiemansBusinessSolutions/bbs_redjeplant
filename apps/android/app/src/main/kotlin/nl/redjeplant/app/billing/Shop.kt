package nl.redjeplant.app.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A subscription of the Google account on this phone. [pending]: started, but not paid yet, such as with cash in a shop. */
data class Bought(val token: String, val pending: Boolean)

sealed interface BuyResult {
    data class Bought(val purchases: List<nl.redjeplant.app.billing.Bought>) : BuyResult
    data object Cancelled : BuyResult
    data object Failed : BuyResult
}

/** Where sync is paid for. An interface so that tests can play the shop. */
interface Shop {
    /** What a month of sync costs, as Google writes it for this country. Null: it is not for sale here. */
    suspend fun price(): String?

    /** The subscriptions this Google account has now, or null when Google does not say. */
    suspend fun purchases(): List<Bought>?

    /** Google's own payment sheet. [billingRef] is the only thing Google gets to know about the garden. */
    suspend fun buy(activity: Activity, billingRef: String): BuyResult

    fun close()
}

/**
 * Google Play Billing. The library reports its own errors and timings to Google, so there is only a connection
 * between opening the subscription and leaving it: people who do not sync have nothing to do with it.
 */
class PlayShop(private val context: Context) : Shop {
    private var client: BillingClient? = null
    private var product: ProductDetails? = null
    private var buying: CompletableDeferred<BuyResult>? = null
    private val connecting = Mutex()

    override suspend fun price(): String? {
        val details = product() ?: return null
        return monthly(details)?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
    }

    override suspend fun purchases(): List<Bought>? {
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        val answer = connect()?.queryPurchasesAsync(params) ?: return null
        return if (answer.billingResult.responseCode == BillingResponseCode.OK) answer.purchasesList.bought() else null
    }

    override suspend fun buy(activity: Activity, billingRef: String): BuyResult {
        val play = connect() ?: return BuyResult.Failed
        val details = product() ?: return BuyResult.Failed
        val offer = monthly(details) ?: return BuyResult.Failed
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(offer.offerToken).build()),
            )
            .setObfuscatedAccountId(billingRef)
            .build()
        val result = CompletableDeferred<BuyResult>()
        buying = result
        val started = play.launchBillingFlow(activity, params)
        if (started.responseCode != BillingResponseCode.OK) return outcome(started, null)
        return result.await()
    }

    override fun close() {
        client?.endConnection()
        client = null
        product = null
        buying?.complete(BuyResult.Cancelled)
    }

    private suspend fun connect(): BillingClient? = connecting.withLock {
        client?.takeIf { it.isReady }?.let { return it }
        client?.endConnection()
        val play = BillingClient.newBuilder(context)
            .setListener { result, purchases -> buying?.complete(outcome(result, purchases)) }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
        client = play
        val connected = CompletableDeferred<Boolean>()
        play.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                connected.complete(result.responseCode == BillingResponseCode.OK)
            }

            override fun onBillingServiceDisconnected() {
                connected.complete(false)
            }
        })
        return play.takeIf { connected.await() }
    }

    private suspend fun product(): ProductDetails? {
        product?.let { return it }
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT).setProductType(BillingClient.ProductType.SUBS).build()),
        ).build()
        return connect()?.queryProductDetails(params)?.productDetailsList?.firstOrNull { it.productId == PRODUCT }?.also { product = it }
    }

    /** The base plan itself, without any offer on top of it. */
    private fun monthly(details: ProductDetails) =
        details.subscriptionOfferDetails?.firstOrNull { it.basePlanId == BASE_PLAN && it.offerId == null }

    private fun outcome(result: BillingResult, purchases: List<Purchase>?): BuyResult = when (result.responseCode) {
        BillingResponseCode.OK -> BuyResult.Bought(purchases.orEmpty().bought())
        BillingResponseCode.USER_CANCELED -> BuyResult.Cancelled
        // It is there already: the caller looks at the purchases again.
        BillingResponseCode.ITEM_ALREADY_OWNED -> BuyResult.Bought(emptyList())
        else -> BuyResult.Failed
    }

    private fun List<Purchase>.bought() = filter { purchase -> purchase.productsList.any { it.productId == PRODUCT } }
        .map { Bought(it.purchaseToken, pending = it.purchaseState == Purchase.PurchaseState.PENDING) }

    companion object {
        /** As in Play Console and server/site/src/GooglePlay.php. */
        const val PRODUCT = "sync"
        const val BASE_PLAN = "monthly"
    }
}
