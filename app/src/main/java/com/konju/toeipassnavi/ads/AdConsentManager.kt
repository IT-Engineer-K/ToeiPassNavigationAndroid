package com.konju.toeipassnavi.ads

import android.app.Activity
import android.content.Context
import io.github.itengineerk.ads.core.AdManager
import io.github.itengineerk.ads.core.AdPolicyListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AdConsentState(
    val canRequestAds: Boolean = false,
    val isPrivacyOptionsRequired: Boolean = false
)

interface AdConsentGateway {
    val state: StateFlow<AdConsentState>
    fun gatherConsentIfNeeded(activity: Activity, isAdFree: Boolean)
    fun showPrivacyOptionsForm(activity: Activity, isAdFree: Boolean)
    fun setAdFree(isAdFree: Boolean) {}
    fun destroy() {}
}

/**
 * `android-admob-kit` ([AdManager]) を用いて UMP 同意取得と MobileAds 初期化を管理する。
 * 広告解除課金済み (`isAdFree == true`) の場合は初期化・同意フォーム表示・広告ロードを行わない。
 */
class AdConsentManager(
    val adManager: AdManager
) : AdConsentGateway {

    constructor(context: Context, initialAdFree: Boolean = false) : this(
        AdManager(context = context, initialAdFree = initialAdFree)
    )

    private val _state = MutableStateFlow(
        AdConsentState(
            canRequestAds = adManager.currentPolicyState().canRequestAds,
            isPrivacyOptionsRequired = adManager.currentPolicyState().privacyOptionsRequired
        )
    )
    override val state: StateFlow<AdConsentState> = _state.asStateFlow()

    private val policyListener = AdPolicyListener { policy ->
        _state.value = AdConsentState(
            canRequestAds = policy.canRequestAds,
            isPrivacyOptionsRequired = policy.privacyOptionsRequired
        )
    }

    init {
        adManager.addPolicyListener(policyListener)
    }

    override fun gatherConsentIfNeeded(activity: Activity, isAdFree: Boolean) {
        adManager.setAdFree(isAdFree)
        if (isAdFree) return
        adManager.gatherConsentIfNeeded(activity)
    }

    override fun showPrivacyOptionsForm(activity: Activity, isAdFree: Boolean) {
        adManager.setAdFree(isAdFree)
        if (isAdFree) return
        adManager.showPrivacyOptionsForm(activity)
    }

    override fun setAdFree(isAdFree: Boolean) {
        adManager.setAdFree(isAdFree)
    }

    override fun destroy() {
        adManager.removePolicyListener(policyListener)
    }
}
