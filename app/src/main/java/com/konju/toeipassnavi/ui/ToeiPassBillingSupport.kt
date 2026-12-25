package com.konju.toeipassnavi.ui

import android.app.Activity
import android.app.Application
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.ads.AdConsentGateway
import io.github.itengineerk.billing.core.BillingGateway
import io.github.itengineerk.billing.core.BillingOutcome
import io.github.itengineerk.billing.core.BillingStatusCode
import io.github.itengineerk.billing.core.PurchaseEventListener
import io.github.itengineerk.billing.core.entitlementStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 課金（Play Billing）および UMP 同意状態の監視・購入・復元処理を担当する ViewModel 補助クラス。
 */
internal class ToeiPassBillingCoordinator(
    private val application: Application,
    private val billingGateway: BillingGateway,
    private val adConsentManager: AdConsentGateway,
    private val uiState: MutableStateFlow<ToeiPassUiState>,
    private val scope: CoroutineScope
) {
    private val purchaseEventListener = PurchaseEventListener { outcome ->
        uiState.update { it.copy(isBillingBusy = false) }
        val message = when (outcome) {
            is BillingOutcome.Success -> when {
                outcome.value.isAdFree -> application.getString(R.string.billing_status_purchased)
                outcome.value.isPending(BuildConfig.REMOVE_ADS_PRODUCT_ID) ->
                    application.getString(R.string.billing_status_pending)
                else -> null
            }
            is BillingOutcome.Failure -> if (outcome.error.code == BillingStatusCode.USER_CANCELED) {
                application.getString(R.string.billing_status_canceled)
            } else {
                application.getString(R.string.billing_status_failed, outcome.error.code.name)
            }
        }
        if (message != null) {
            uiState.update { it.copy(statusMessage = message) }
        }
    }

    fun startObserving() {
        billingGateway.addPurchaseEventListener(purchaseEventListener)
        scope.launch {
            billingGateway.entitlementStateFlow().collect { entitlement ->
                adConsentManager.setAdFree(entitlement.isAdFree)
                uiState.update { it.copy(entitlement = entitlement) }
            }
        }
        scope.launch {
            adConsentManager.state.collect { consent ->
                uiState.update { it.copy(consentState = consent) }
            }
        }
        billingGateway.queryCatalogAsync { outcome ->
            if (outcome is BillingOutcome.Success) {
                val offer = outcome.value.firstOrNull { it.productId == BuildConfig.REMOVE_ADS_PRODUCT_ID }
                uiState.update { it.copy(removeAdsOffer = offer) }
            }
        }
    }

    fun gatherConsentAndInitAds(activity: Activity) {
        val isAdFree = billingGateway.currentEntitlementState().isAdFree
        adConsentManager.gatherConsentIfNeeded(activity, isAdFree = isAdFree)
    }

    fun purchaseRemoveAds(activity: Activity) {
        uiState.update { it.copy(isBillingBusy = true) }
        billingGateway.launchPurchase(activity, BuildConfig.REMOVE_ADS_PRODUCT_ID)
    }

    fun restorePurchases() {
        uiState.update { it.copy(isBillingBusy = true) }
        billingGateway.restorePurchasesAsync { outcome ->
            val message = when (outcome) {
                is BillingOutcome.Success -> when {
                    outcome.value.isAdFree -> application.getString(R.string.billing_status_restored)
                    outcome.value.isPending(BuildConfig.REMOVE_ADS_PRODUCT_ID) ->
                        application.getString(R.string.billing_status_pending)
                    else -> application.getString(R.string.billing_status_not_found)
                }
                is BillingOutcome.Failure ->
                    application.getString(R.string.billing_status_failed, outcome.error.code.name)
            }
            uiState.update { it.copy(isBillingBusy = false, statusMessage = message) }
        }
    }

    fun showPrivacyOptions(activity: Activity) {
        adConsentManager.showPrivacyOptionsForm(
            activity = activity,
            isAdFree = uiState.value.entitlement.isAdFree
        )
    }

    fun destroy() {
        adConsentManager.destroy()
        billingGateway.removePurchaseEventListener(purchaseEventListener)
        billingGateway.destroy()
    }
}
