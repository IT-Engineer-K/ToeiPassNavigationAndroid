package com.konju.toeipassnavi.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

data class AdConsentState(
    val canRequestAds: Boolean = false,
    val isPrivacyOptionsRequired: Boolean = false
)

interface AdConsentGateway {
    val state: StateFlow<AdConsentState>
    fun gatherConsentIfNeeded(activity: Activity, isAdFree: Boolean)
    fun showPrivacyOptionsForm(activity: Activity, isAdFree: Boolean)
}

/**
 * Google UMP SDK による同意取得と MobileAds 初期化を管理する。
 * 広告解除課金済み (isAdFree == true) の場合は初期化・広告ロードを一切行わない。
 */
class AdConsentManager(context: Context) : AdConsentGateway {
    private val appContext = context.applicationContext
    private val consentInformation: ConsentInformation =
        UserMessagingPlatform.getConsentInformation(appContext)
    private val isMobileAdsInitialized = AtomicBoolean(false)

    private val _state = MutableStateFlow(
        AdConsentState(
            canRequestAds = consentInformation.canRequestAds(),
            isPrivacyOptionsRequired = consentInformation.privacyOptionsRequirementStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        )
    )
    override val state: StateFlow<AdConsentState> = _state.asStateFlow()

    override fun gatherConsentIfNeeded(activity: Activity, isAdFree: Boolean) {
        if (isAdFree) return

        val params = ConsentRequestParameters.Builder()
            .setTagForUnderAgeOfConsent(false)
            .build()

        consentInformation.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                    refreshConsentState(isAdFree)
                }
            },
            {
                // オフライン等で同意更新に失敗しても、既存の canRequestAds() 状態に従う
                refreshConsentState(isAdFree)
            }
        )

        if (consentInformation.canRequestAds()) {
            initializeMobileAdsIfAllowed(isAdFree)
        }
    }

    override fun showPrivacyOptionsForm(activity: Activity, isAdFree: Boolean) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { _ ->
            refreshConsentState(isAdFree)
        }
    }

    private fun refreshConsentState(isAdFree: Boolean) {
        val canRequest = consentInformation.canRequestAds()
        val privacyRequired = consentInformation.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        _state.value = AdConsentState(
            canRequestAds = canRequest,
            isPrivacyOptionsRequired = privacyRequired
        )
        if (canRequest && !isAdFree) {
            initializeMobileAdsIfAllowed(isAdFree)
        }
    }

    private fun initializeMobileAdsIfAllowed(isAdFree: Boolean) {
        if (isAdFree) return
        if (isMobileAdsInitialized.compareAndSet(false, true)) {
            MobileAds.initialize(appContext) { }
        }
    }
}
