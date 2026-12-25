package com.konju.toeipassnavi.ui

import android.app.Application
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.ads.AdConsentManager
import com.konju.toeipassnavi.billing.MigratingEntitlementStore
import io.github.itengineerk.ads.core.AdManager
import io.github.itengineerk.ads.core.HouseAdFallbackBridge
import io.github.itengineerk.ads.house.HouseAdController
import io.github.itengineerk.ads.house.HouseAdCooldownTracker
import io.github.itengineerk.ads.house.HouseAdPolicyConfig
import io.github.itengineerk.ads.house.SharedPreferencesCooldownStore
import io.github.itengineerk.ads.house.catalog.CompanyHouseAdCatalog
import io.github.itengineerk.ads.house.catalog.CompanyHouseAdOptions
import io.github.itengineerk.billing.core.BillingCatalog
import io.github.itengineerk.billing.core.BillingGateway
import io.github.itengineerk.billing.core.PlayBillingGateway
import io.github.itengineerk.billing.core.ProductSpec

internal data class ToeiPassProductionDeps(
    val billing: BillingGateway,
    val adManager: AdManager,
    val consentManager: AdConsentManager,
    val cooldownTracker: HouseAdCooldownTracker,
    val houseController: HouseAdController,
    val bridge: HouseAdFallbackBridge
)

/**
 * 本番用 ViewModel 依存（Billing / AdManager / UMP同意 / 自社広告カタログ）を組み立てる。
 */
internal fun createToeiPassProductionDeps(application: Application): ToeiPassProductionDeps {
    val billing = PlayBillingGateway(
        application,
        BillingCatalog.of(
            ProductSpec.oneTimeNonConsumable(
                productId = BuildConfig.REMOVE_ADS_PRODUCT_ID,
                grantsAdFree = true
            )
        ),
        MigratingEntitlementStore(application)
    )
    val adMgr = AdManager(context = application)
    val consentMgr = AdConsentManager(adMgr)
    val cooldownTracker = HouseAdCooldownTracker(
        store = SharedPreferencesCooldownStore(application),
        cooldownDurationMs = HouseAdPolicyConfig.DEFAULT_COOLDOWN_MS
    )
    val houseController = CompanyHouseAdCatalog.createController(
        context = application,
        policyConfig = HouseAdPolicyConfig(allowLocaleFallback = true),
        options = CompanyHouseAdOptions.forContext(application),
        initialAdFree = false
    )
    val bridge = HouseAdFallbackBridge(
        adManager = adMgr,
        houseAdController = houseController,
        cooldownTracker = cooldownTracker
    ).apply { attach() }
    return ToeiPassProductionDeps(billing, adMgr, consentMgr, cooldownTracker, houseController, bridge)
}
