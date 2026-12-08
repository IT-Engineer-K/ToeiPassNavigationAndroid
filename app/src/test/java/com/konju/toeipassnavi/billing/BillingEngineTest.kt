package com.konju.toeipassnavi.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingEngineTest {

    private val catalog = BillingCatalog.of(
        ProductSpec.oneTimeNonConsumable("toeipass_remove_ads", grantsAdFree = true)
    )

    @Test
    fun purchaseRemoveAdsAutomaticallyAcknowledgesAndGrantsAdFree() {
        val store = InMemoryEntitlementStore()
        val gateway = FakeBillingGateway(catalog = catalog, store = store, clockMs = { 1000L })
        gateway.initialize()

        assertFalse(gateway.currentEntitlementState().isAdFree)

        gateway.simulatePurchase("toeipass_remove_ads", state = PurchaseState.PURCHASED, isAcknowledged = false)

        val state = gateway.currentEntitlementState()
        assertTrue(state.isAdFree)
        assertTrue(state.hasEntitlement("toeipass_remove_ads"))
        assertFalse(state.isOfflineCached)
        assertEquals(listOf("fake-token-toeipass_remove_ads"), gateway.acknowledgedTokens)
        assertEquals(true, store.load()?.isAdFree)
    }

    @Test
    fun pendingPurchaseDoesNotGrantAdFreeUntilConfirmed() {
        val store = InMemoryEntitlementStore()
        val gateway = FakeBillingGateway(catalog = catalog, store = store)
        gateway.initialize()

        gateway.simulatePurchase("toeipass_remove_ads", state = PurchaseState.PENDING)

        val pendingState = gateway.currentEntitlementState()
        assertFalse(pendingState.isAdFree)
        assertTrue(pendingState.isPending("toeipass_remove_ads"))

        gateway.simulatePurchase("toeipass_remove_ads", state = PurchaseState.PURCHASED, isAcknowledged = false)

        val confirmedState = gateway.currentEntitlementState()
        assertTrue(confirmedState.isAdFree)
        assertFalse(confirmedState.isPending("toeipass_remove_ads"))
    }

    @Test
    fun offlineStartupPreservesCachedAdFreeAndOnlineRefundRevokesIt() {
        val store = InMemoryEntitlementStore()
        val firstSession = FakeBillingGateway(catalog = catalog, store = store, clockMs = { 2000L })
        firstSession.initialize()
        firstSession.simulatePurchase("toeipass_remove_ads")
        assertTrue(firstSession.currentEntitlementState().isAdFree)

        // オフライン状態で再起動してもキャッシュで広告非表示を維持
        val offlineSession = FakeBillingGateway(catalog = catalog, store = store)
        offlineSession.shouldFailRestore = true
        offlineSession.initialize()

        assertTrue(offlineSession.currentEntitlementState().isAdFree)
        assertTrue(offlineSession.currentEntitlementState().isOfflineCached)

        // オンライン復帰後に返金・取消があった場合は権限を剥奪
        val onlineSession = FakeBillingGateway(catalog = catalog, store = store)
        onlineSession.initialize()
        assertFalse(onlineSession.currentEntitlementState().isAdFree)
        assertFalse(onlineSession.currentEntitlementState().isOfflineCached)
    }

    @Test
    fun acknowledgeFailureDoesNotGrantAdFree() {
        val store = InMemoryEntitlementStore()
        val gateway = FakeBillingGateway(catalog = catalog, store = store)
        gateway.shouldFailAcknowledge = true
        gateway.initialize()

        gateway.simulatePurchase("toeipass_remove_ads", state = PurchaseState.PURCHASED, isAcknowledged = false)

        assertFalse(gateway.currentEntitlementState().isAdFree)
        assertTrue(gateway.acknowledgedTokens.isEmpty())
    }
}
