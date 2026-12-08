package com.konju.toeipassnavi.billing

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

enum class ProductKind {
    ONE_TIME_NON_CONSUMABLE,
    CONSUMABLE,
    SUBSCRIPTION
}

/**
 * 課金商品の静的定義。共通課金モジュール (android-play-billing-kit) と同一インターフェース境界。
 */
data class ProductSpec(
    val productId: String,
    val kind: ProductKind,
    val grantsAdFree: Boolean = false
) {
    init {
        require(productId.isNotBlank()) { "productId must not be blank" }
    }

    companion object {
        fun oneTimeNonConsumable(productId: String, grantsAdFree: Boolean = false): ProductSpec =
            ProductSpec(productId = productId, kind = ProductKind.ONE_TIME_NON_CONSUMABLE, grantsAdFree = grantsAdFree)
    }
}

class BillingCatalog(products: List<ProductSpec>) {
    val products: List<ProductSpec> = products.toList()
    private val byId: Map<String, ProductSpec> = this.products.associateBy { it.productId }

    fun findById(productId: String): ProductSpec? = byId[productId]

    fun inAppProductIds(): List<String> =
        products.filter { it.kind != ProductKind.SUBSCRIPTION }.map { it.productId }

    companion object {
        fun of(vararg specs: ProductSpec): BillingCatalog = BillingCatalog(specs.toList())
    }
}

data class ProductOffer(
    val productId: String,
    val title: String,
    val description: String,
    val formattedPrice: String,
    val priceAmountMicros: Long,
    val priceCurrencyCode: String
)

/**
 * ユーザーの課金権限・広告解除状態の単一ソース。
 */
data class EntitlementState(
    val activeProductIds: Set<String> = emptySet(),
    val isAdFree: Boolean = false,
    val pendingProductIds: Set<String> = emptySet(),
    val isOfflineCached: Boolean = false,
    val lastSyncedEpochMs: Long = 0L
) {
    fun hasEntitlement(productId: String): Boolean = activeProductIds.contains(productId)
    fun isPending(productId: String): Boolean = pendingProductIds.contains(productId)

    companion object {
        val EMPTY = EntitlementState()
    }
}

enum class BillingStatusCode {
    OK,
    USER_CANCELED,
    SERVICE_UNAVAILABLE,
    BILLING_UNAVAILABLE,
    ITEM_UNAVAILABLE,
    DEVELOPER_ERROR,
    ERROR,
    ITEM_ALREADY_OWNED,
    NETWORK_ERROR,
    UNKNOWN
}

data class BillingError(
    val code: BillingStatusCode,
    val debugMessage: String,
    val rawResponseCode: Int? = null
)

sealed class BillingOutcome<out T> {
    data class Success<T>(val value: T) : BillingOutcome<T>()
    data class Failure(val error: BillingError) : BillingOutcome<Nothing>()
}

enum class PurchaseState {
    UNSPECIFIED,
    PURCHASED,
    PENDING
}

data class PurchaseRecord(
    val purchaseToken: String,
    val productIds: List<String>,
    val state: PurchaseState,
    val isAcknowledged: Boolean
)

/**
 * テスト可能な Google Play Billing 抽象ゲートウェイ。
 */
interface BillingGateway {
    val entitlementState: StateFlow<EntitlementState>
    fun initialize()
    fun queryCatalogAsync(onComplete: (BillingOutcome<List<ProductOffer>>) -> Unit)
    fun launchPurchase(activity: Activity, productId: String)
    fun restorePurchasesAsync(onComplete: ((BillingOutcome<EntitlementState>) -> Unit)? = null)
    fun addPurchaseEventListener(listener: (BillingOutcome<EntitlementState>) -> Unit)
    fun removePurchaseEventListener(listener: (BillingOutcome<EntitlementState>) -> Unit)
    fun currentEntitlementState(): EntitlementState
    fun destroy()
}
