package com.konju.toeipassnavi.billing

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger

interface BillingClientOperations {
    fun acknowledgePurchase(purchaseToken: String, onComplete: (BillingOutcome<Unit>) -> Unit)
}

/**
 * 課金状態マシン。未確認購入の自動 acknowledgePurchase、PENDING 保留、
 * オフラインキャッシュ維持とオンライン同期時の上書きを担う。
 */
internal class BillingEngine(
    private val catalog: BillingCatalog,
    private val store: EntitlementStore,
    private val clientOps: BillingClientOperations,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val purchaseEventListeners = CopyOnWriteArraySet<(BillingOutcome<EntitlementState>) -> Unit>()
    private val stateLock = Any()
    private val _stateFlow = MutableStateFlow(EntitlementState.EMPTY)

    val stateFlow: StateFlow<EntitlementState> = _stateFlow.asStateFlow()

    fun loadCachedEntitlement(): EntitlementState {
        val cached = store.load()
        val next = if (cached != null) {
            cached.copy(
                isAdFree = computeIsAdFree(cached.activeProductIds),
                isOfflineCached = true
            )
        } else {
            EntitlementState.EMPTY
        }
        _stateFlow.value = next
        return next
    }

    fun currentEntitlementState(): EntitlementState = _stateFlow.value

    fun addPurchaseEventListener(listener: (BillingOutcome<EntitlementState>) -> Unit) {
        purchaseEventListeners.add(listener)
    }

    fun removePurchaseEventListener(listener: (BillingOutcome<EntitlementState>) -> Unit) {
        purchaseEventListeners.remove(listener)
    }

    fun notifyPurchaseEvent(outcome: BillingOutcome<EntitlementState>) {
        for (listener in purchaseEventListeners) {
            listener(outcome)
        }
    }

    fun markOfflineFallback() {
        synchronized(stateLock) {
            val current = _stateFlow.value
            if (!current.isOfflineCached && (current.activeProductIds.isNotEmpty() || current.lastSyncedEpochMs > 0L)) {
                _stateFlow.value = current.copy(isOfflineCached = true)
            }
        }
    }

    fun processPurchases(
        purchases: List<PurchaseRecord>,
        isFullSnapshot: Boolean,
        onComplete: ((BillingOutcome<EntitlementState>) -> Unit)? = null
    ) {
        if (purchases.isEmpty()) {
            val updated = applySnapshot(emptySet(), emptySet(), isFullSnapshot)
            onComplete?.invoke(BillingOutcome.Success(updated))
            return
        }

        val pendingCount = AtomicInteger(purchases.size)
        val grantedIds = linkedSetOf<String>()
        val pendingIds = linkedSetOf<String>()
        val resultLock = Any()
        var firstError: BillingError? = null

        fun finishOne() {
            if (pendingCount.decrementAndGet() == 0) {
                val err = synchronized(resultLock) { firstError }
                if (err != null && isFullSnapshot) {
                    markOfflineFallback()
                    onComplete?.invoke(BillingOutcome.Failure(err))
                    return
                }
                val updated = synchronized(resultLock) {
                    applySnapshot(grantedIds, pendingIds, isFullSnapshot)
                }
                if (err != null) {
                    onComplete?.invoke(BillingOutcome.Failure(err))
                } else {
                    onComplete?.invoke(BillingOutcome.Success(updated))
                }
            }
        }

        for (purchase in purchases) {
            val knownIds = purchase.productIds.mapNotNull { catalog.findById(it)?.productId }
            if (knownIds.isEmpty()) {
                finishOne()
                continue
            }
            when (purchase.state) {
                PurchaseState.PENDING -> {
                    synchronized(resultLock) { pendingIds.addAll(knownIds) }
                    finishOne()
                }
                PurchaseState.UNSPECIFIED -> finishOne()
                PurchaseState.PURCHASED -> {
                    if (purchase.isAcknowledged) {
                        synchronized(resultLock) { grantedIds.addAll(knownIds) }
                        finishOne()
                    } else {
                        clientOps.acknowledgePurchase(purchase.purchaseToken) { ackResult ->
                            when (ackResult) {
                                is BillingOutcome.Success -> synchronized(resultLock) {
                                    grantedIds.addAll(knownIds)
                                }
                                is BillingOutcome.Failure -> synchronized(resultLock) {
                                    if (firstError == null) firstError = ackResult.error
                                }
                            }
                            finishOne()
                        }
                    }
                }
            }
        }
    }

    private fun applySnapshot(
        grantedIds: Set<String>,
        pendingIds: Set<String>,
        isFullSnapshot: Boolean
    ): EntitlementState {
        return synchronized(stateLock) {
            val current = _stateFlow.value
            val nextActive = if (isFullSnapshot) grantedIds.toSet() else (current.activeProductIds + grantedIds).toSet()
            val nextPending = if (isFullSnapshot) {
                (pendingIds - nextActive).toSet()
            } else {
                ((current.pendingProductIds - nextActive) + (pendingIds - nextActive)).toSet()
            }
            val nextState = EntitlementState(
                activeProductIds = nextActive,
                isAdFree = computeIsAdFree(nextActive),
                pendingProductIds = nextPending,
                isOfflineCached = false,
                lastSyncedEpochMs = clockMs()
            )
            store.save(nextState)
            _stateFlow.value = nextState
            nextState
        }
    }

    private fun computeIsAdFree(activeIds: Set<String>): Boolean =
        activeIds.any { id -> catalog.findById(id)?.grantsAdFree == true }
}
