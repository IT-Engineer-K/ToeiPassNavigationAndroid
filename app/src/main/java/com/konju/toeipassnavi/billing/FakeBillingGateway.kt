package com.konju.toeipassnavi.billing

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

/**
 * JVM 単体テストおよびオフライン動作検証用のフェイク [BillingGateway]。
 */
class FakeBillingGateway(
    private val catalog: BillingCatalog,
    private val store: EntitlementStore = InMemoryEntitlementStore(),
    clockMs: () -> Long = { System.currentTimeMillis() }
) : BillingGateway {

    val acknowledgedTokens = mutableListOf<String>()
    var shouldFailAcknowledge: Boolean = false
    var shouldFailRestore: Boolean = false

    private val activePurchases = linkedMapOf<String, PurchaseRecord>()
    private val offers = mutableMapOf<String, ProductOffer>()

    private val engine = BillingEngine(
        catalog = catalog,
        store = store,
        clientOps = object : BillingClientOperations {
            override fun acknowledgePurchase(purchaseToken: String, onComplete: (BillingOutcome<Unit>) -> Unit) {
                if (shouldFailAcknowledge) {
                    onComplete(BillingOutcome.Failure(BillingError(BillingStatusCode.ERROR, "Simulated ack failure")))
                } else {
                    acknowledgedTokens.add(purchaseToken)
                    val existing = activePurchases[purchaseToken]
                    if (existing != null) {
                        activePurchases[purchaseToken] = existing.copy(isAcknowledged = true)
                    }
                    onComplete(BillingOutcome.Success(Unit))
                }
            }
        },
        clockMs = clockMs
    )

    override val entitlementState: StateFlow<EntitlementState>
        get() = engine.stateFlow

    fun setOffer(offer: ProductOffer) {
        offers[offer.productId] = offer
    }

    fun simulatePurchase(
        productId: String,
        state: PurchaseState = PurchaseState.PURCHASED,
        isAcknowledged: Boolean = false,
        purchaseToken: String = "fake-token-$productId"
    ) {
        val record = PurchaseRecord(
            purchaseToken = purchaseToken,
            productIds = listOf(productId),
            state = state,
            isAcknowledged = isAcknowledged
        )
        activePurchases[purchaseToken] = record
        engine.processPurchases(listOf(record), isFullSnapshot = false) { outcome ->
            engine.notifyPurchaseEvent(outcome)
        }
    }

    fun simulateRefundOrRevoke(productId: String) {
        val keys = activePurchases.filterValues { productId in it.productIds }.keys.toList()
        keys.forEach { activePurchases.remove(it) }
        restorePurchasesAsync(null)
    }

    override fun initialize() {
        engine.loadCachedEntitlement()
        if (!shouldFailRestore) {
            restorePurchasesAsync(null)
        }
    }

    override fun queryCatalogAsync(onComplete: (BillingOutcome<List<ProductOffer>>) -> Unit) {
        val list = catalog.products.mapNotNull { offers[it.productId] }
        onComplete(BillingOutcome.Success(list))
    }

    override fun launchPurchase(activity: Activity, productId: String) {
        simulatePurchase(productId)
    }

    override fun restorePurchasesAsync(onComplete: ((BillingOutcome<EntitlementState>) -> Unit)?) {
        if (shouldFailRestore) {
            engine.markOfflineFallback()
            onComplete?.invoke(BillingOutcome.Failure(BillingError(BillingStatusCode.NETWORK_ERROR, "Offline")))
            return
        }
        engine.processPurchases(activePurchases.values.toList(), isFullSnapshot = true) { outcome ->
            onComplete?.invoke(outcome)
        }
    }

    override fun addPurchaseEventListener(listener: (BillingOutcome<EntitlementState>) -> Unit) {
        engine.addPurchaseEventListener(listener)
    }

    override fun removePurchaseEventListener(listener: (BillingOutcome<EntitlementState>) -> Unit) {
        engine.removePurchaseEventListener(listener)
    }

    override fun currentEntitlementState(): EntitlementState = engine.currentEntitlementState()

    override fun destroy() = Unit
}
