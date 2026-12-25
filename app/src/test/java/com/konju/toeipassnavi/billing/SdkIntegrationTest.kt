package com.konju.toeipassnavi.billing

import io.github.itengineerk.ads.house.catalog.CompanyHouseAdCatalog
import io.github.itengineerk.ads.house.catalog.CompanyHouseAdOptions
import io.github.itengineerk.billing.core.BillingCatalog
import io.github.itengineerk.billing.core.FakeBillingGateway
import io.github.itengineerk.billing.core.InMemoryEntitlementStore
import io.github.itengineerk.billing.core.ProductSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SdkIntegrationTest {

    @Test
    fun legacyEntitlementJsonDecodesForZeroDowntimeMigration() {
        val raw = """
            {"activeProductIds":["toeipass_remove_ads"],"isAdFree":true,"pendingProductIds":[],"lastSyncedEpochMs":123456}
        """.trimIndent()
        val decoded = MigratingEntitlementStore.decodeLegacyState(raw)
        assertNotNull(decoded)
        assertTrue(decoded!!.isAdFree)
        assertTrue(decoded.hasEntitlement("toeipass_remove_ads"))
        assertTrue(decoded.isOfflineCached)
        assertEquals(123456L, decoded.lastSyncedEpochMs)
        assertNull(MigratingEntitlementStore.decodeLegacyState("{invalid"))
    }

    @Test
    fun companyHouseAdCatalogExcludesToeiPassNaviSelfPromotion() {
        val options = CompanyHouseAdOptions(excludePackageName = "com.konju.toeipassnavi")
        val entries = CompanyHouseAdCatalog.createEntries(options)
        assertTrue(entries.isNotEmpty())
        assertFalse(
            entries.any { it.item.marketPackageName == "com.konju.toeipassnavi" }
        )
    }

    @Test
    fun billingKitFakeGatewayAcknowledgesAndRevokesAdFree() {
        val catalog = BillingCatalog.of(
            ProductSpec.oneTimeNonConsumable("toeipass_remove_ads", grantsAdFree = true)
        )
        val store = InMemoryEntitlementStore()
        val gateway = FakeBillingGateway(catalog = catalog, store = store, clockMs = { 5000L })
        gateway.initialize()
        assertFalse(gateway.currentEntitlementState().isAdFree)

        gateway.simulatePurchaseSuccess("toeipass_remove_ads", purchaseToken = "tok-1")
        assertTrue(gateway.currentEntitlementState().isAdFree)
        assertTrue("tok-1" in gateway.recordedAcknowledgedTokens)
        assertEquals(true, store.load()?.isAdFree)

        gateway.simulateRefundOrRevoke("toeipass_remove_ads")
        assertFalse(gateway.currentEntitlementState().isAdFree)
    }
}
