package com.konju.toeipassnavi.billing

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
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
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

private data class PendingConnectRequest(
    val onConnected: () -> Unit,
    val onFailed: ((BillingError) -> Unit)?
)

/**
 * Google Play Billing Library 8.x を用いた本番用 [BillingGateway] 実装。
 */
class PlayBillingGateway(
    context: Context,
    private val catalog: BillingCatalog,
    entitlementStore: EntitlementStore = PrefsEntitlementStore(context)
) : BillingGateway {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cachedDetails = ConcurrentHashMap<String, ProductDetails>()
    private val isDestroyed = AtomicBoolean(false)
    private val isConnecting = AtomicBoolean(false)
    private val connectLock = Any()
    private val pendingRequests = mutableListOf<PendingConnectRequest>()
    private val reconnectAttempt = AtomicInteger(0)

    private val engine = BillingEngine(
        catalog = catalog,
        store = entitlementStore,
        clientOps = object : BillingClientOperations {
            override fun acknowledgePurchase(purchaseToken: String, onComplete: (BillingOutcome<Unit>) -> Unit) {
                val params = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchaseToken)
                    .build()
                billingClient.acknowledgePurchase(params) { result ->
                    val outcome = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        BillingOutcome.Success(Unit)
                    } else {
                        BillingOutcome.Failure(result.toBillingError())
                    }
                    runOnMain { onComplete(outcome) }
                }
            }
        }
    )

    private val purchasesUpdatedListener = PurchasesUpdatedListener { result, purchases ->
        if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            val records = purchases.map { it.toPurchaseRecord() }
            runOnMain {
                engine.processPurchases(records, isFullSnapshot = false) { outcome ->
                    runOnMain { engine.notifyPurchaseEvent(outcome) }
                }
            }
        } else if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            val err = result.toBillingError()
            runOnMain { engine.notifyPurchaseEvent(BillingOutcome.Failure(err)) }
        }
    }

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(purchasesUpdatedListener)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    override val entitlementState: StateFlow<EntitlementState>
        get() = engine.stateFlow

    override fun initialize() {
        if (isDestroyed.get()) return
        engine.loadCachedEntitlement()
        ensureConnected(onConnected = {
            restorePurchasesAsync(null)
            queryCatalogAsync { }
        })
    }

    override fun queryCatalogAsync(onComplete: (BillingOutcome<List<ProductOffer>>) -> Unit) {
        if (isDestroyed.get()) {
            onComplete(BillingOutcome.Failure(BillingError(BillingStatusCode.SERVICE_UNAVAILABLE, "Destroyed")))
            return
        }
        val productIds = catalog.inAppProductIds()
        if (productIds.isEmpty()) {
            onComplete(BillingOutcome.Success(emptyList()))
            return
        }
        ensureConnected(
            onConnected = {
                val products = productIds.map { id ->
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(id)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                }
                val params = QueryProductDetailsParams.newBuilder()
                    .setProductList(products)
                    .build()
                billingClient.queryProductDetailsAsync(params) { result, productDetailsResult ->
                    val outcome = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        val offers = productDetailsResult.productDetailsList.mapNotNull { pd ->
                            cachedDetails[pd.productId] = pd
                            val oneTime = pd.oneTimePurchaseOfferDetails ?: return@mapNotNull null
                            ProductOffer(
                                productId = pd.productId,
                                title = pd.title,
                                description = pd.description,
                                formattedPrice = oneTime.formattedPrice,
                                priceAmountMicros = oneTime.priceAmountMicros,
                                priceCurrencyCode = oneTime.priceCurrencyCode
                            )
                        }
                        BillingOutcome.Success(offers)
                    } else {
                        BillingOutcome.Failure(result.toBillingError())
                    }
                    runOnMain { onComplete(outcome) }
                }
            },
            onFailed = { err -> onComplete(BillingOutcome.Failure(err)) }
        )
    }

    override fun launchPurchase(activity: Activity, productId: String) {
        if (isDestroyed.get()) return
        val cached = cachedDetails[productId]
        if (cached != null) {
            launchBillingFlow(activity, cached)
            return
        }
        queryCatalogAsync { outcome ->
            when (outcome) {
                is BillingOutcome.Success -> {
                    val pd = cachedDetails[productId]
                    if (pd != null) {
                        launchBillingFlow(activity, pd)
                    } else {
                        engine.notifyPurchaseEvent(
                            BillingOutcome.Failure(
                                BillingError(BillingStatusCode.ITEM_UNAVAILABLE, "Product unavailable: $productId")
                            )
                        )
                    }
                }
                is BillingOutcome.Failure -> engine.notifyPurchaseEvent(BillingOutcome.Failure(outcome.error))
            }
        }
    }

    private fun launchBillingFlow(activity: Activity, pd: ProductDetails) {
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(pd)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()
        runOnMain {
            val result = billingClient.launchBillingFlow(activity, flowParams)
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                engine.notifyPurchaseEvent(BillingOutcome.Failure(result.toBillingError()))
            }
        }
    }

    override fun restorePurchasesAsync(onComplete: ((BillingOutcome<EntitlementState>) -> Unit)?) {
        if (isDestroyed.get()) {
            onComplete?.invoke(BillingOutcome.Failure(BillingError(BillingStatusCode.SERVICE_UNAVAILABLE, "Destroyed")))
            return
        }
        ensureConnected(
            onConnected = {
                val params = QueryPurchasesParams.newBuilder()
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
                billingClient.queryPurchasesAsync(params) { result, purchases ->
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        val records = purchases.map { it.toPurchaseRecord() }
                        runOnMain {
                            engine.processPurchases(records, isFullSnapshot = true) { outcome ->
                                onComplete?.invoke(outcome)
                            }
                        }
                    } else {
                        runOnMain {
                            engine.markOfflineFallback()
                            onComplete?.invoke(BillingOutcome.Failure(result.toBillingError()))
                        }
                    }
                }
            },
            onFailed = { err ->
                engine.markOfflineFallback()
                onComplete?.invoke(BillingOutcome.Failure(err))
            }
        )
    }

    override fun addPurchaseEventListener(listener: (BillingOutcome<EntitlementState>) -> Unit) {
        engine.addPurchaseEventListener(listener)
    }

    override fun removePurchaseEventListener(listener: (BillingOutcome<EntitlementState>) -> Unit) {
        engine.removePurchaseEventListener(listener)
    }

    override fun currentEntitlementState(): EntitlementState = engine.currentEntitlementState()

    override fun destroy() {
        if (isDestroyed.compareAndSet(false, true)) {
            mainHandler.removeCallbacksAndMessages(null)
            val pending = synchronized(connectLock) {
                isConnecting.set(false)
                val copy = pendingRequests.toList()
                pendingRequests.clear()
                copy
            }
            val err = BillingError(BillingStatusCode.SERVICE_UNAVAILABLE, "Gateway destroyed")
            pending.forEach { it.onFailed?.invoke(err) }
            billingClient.endConnection()
        }
    }

    private fun ensureConnected(onConnected: () -> Unit, onFailed: ((BillingError) -> Unit)? = null) {
        if (isDestroyed.get()) {
            onFailed?.invoke(BillingError(BillingStatusCode.SERVICE_UNAVAILABLE, "Destroyed"))
            return
        }
        val (ready, shouldStart) = synchronized(connectLock) {
            if (billingClient.isReady) {
                true to false
            } else {
                pendingRequests.add(PendingConnectRequest(onConnected, onFailed))
                false to isConnecting.compareAndSet(false, true)
            }
        }
        if (ready) {
            onConnected()
            return
        }
        if (!shouldStart) return

        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                val requests = synchronized(connectLock) {
                    isConnecting.set(false)
                    val copy = pendingRequests.toList()
                    pendingRequests.clear()
                    copy
                }
                if (isDestroyed.get()) return
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    reconnectAttempt.set(0)
                    runOnMain { requests.forEach { it.onConnected() } }
                } else {
                    val err = result.toBillingError()
                    runOnMain {
                        engine.markOfflineFallback()
                        requests.forEach { it.onFailed?.invoke(err) }
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                synchronized(connectLock) { isConnecting.set(false) }
                val attempt = reconnectAttempt.incrementAndGet()
                if (!isDestroyed.get() && attempt <= 3) {
                    val delayMs = min(1000L shl (attempt - 1), 8000L)
                    mainHandler.postDelayed({
                        if (!isDestroyed.get() && !billingClient.isReady) {
                            ensureConnected(onConnected = { restorePurchasesAsync(null) })
                        }
                    }, delayMs)
                }
            }
        })
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}

private fun Purchase.toPurchaseRecord(): PurchaseRecord {
    val mappedState = when (purchaseState) {
        Purchase.PurchaseState.PURCHASED -> PurchaseState.PURCHASED
        Purchase.PurchaseState.PENDING -> PurchaseState.PENDING
        else -> PurchaseState.UNSPECIFIED
    }
    return PurchaseRecord(
        purchaseToken = purchaseToken,
        productIds = products,
        state = mappedState,
        isAcknowledged = isAcknowledged
    )
}

private fun BillingResult.toBillingError(): BillingError {
    val mapped = when (responseCode) {
        BillingClient.BillingResponseCode.OK -> BillingStatusCode.OK
        BillingClient.BillingResponseCode.USER_CANCELED -> BillingStatusCode.USER_CANCELED
        BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE -> BillingStatusCode.SERVICE_UNAVAILABLE
        BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> BillingStatusCode.BILLING_UNAVAILABLE
        BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> BillingStatusCode.ITEM_UNAVAILABLE
        BillingClient.BillingResponseCode.DEVELOPER_ERROR -> BillingStatusCode.DEVELOPER_ERROR
        BillingClient.BillingResponseCode.ERROR -> BillingStatusCode.ERROR
        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> BillingStatusCode.ITEM_ALREADY_OWNED
        BillingClient.BillingResponseCode.NETWORK_ERROR -> BillingStatusCode.NETWORK_ERROR
        else -> BillingStatusCode.UNKNOWN
    }
    return BillingError(code = mapped, debugMessage = debugMessage, rawResponseCode = responseCode)
}
