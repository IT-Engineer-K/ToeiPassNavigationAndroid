package com.konju.toeipassnavi.ui

import android.app.Activity
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.ads.AdConsentGateway
import com.konju.toeipassnavi.ads.AdConsentState
import com.konju.toeipassnavi.engine.CommuterPass
import com.konju.toeipassnavi.engine.CommuterPassStorage
import io.github.itengineerk.billing.core.BillingCatalog
import io.github.itengineerk.billing.core.EntitlementState
import io.github.itengineerk.billing.core.FakeBillingGateway
import io.github.itengineerk.billing.core.ProductSpec
import io.github.itengineerk.billing.core.PurchaseEventListener
import io.github.itengineerk.billing.core.StateFlowBillingGateway
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun createTestBillingCatalog(): BillingCatalog = BillingCatalog.of(
    ProductSpec.oneTimeNonConsumable(
        productId = BuildConfig.REMOVE_ADS_PRODUCT_ID,
        grantsAdFree = true
    )
)

internal class FakeCommuterPassStorage : CommuterPassStorage {
    private var passes: List<CommuterPass> = emptyList()
    private var useCommuterPass: Boolean = true

    override fun loadPasses(): List<CommuterPass> = passes
    override fun savePasses(passes: List<CommuterPass>) {
        this.passes = passes
    }
    override fun loadUseCommuterPass(): Boolean = useCommuterPass
    override fun saveUseCommuterPass(enabled: Boolean) {
        this.useCommuterPass = enabled
    }
}

internal class FakeAdConsentGateway(initialState: AdConsentState) : AdConsentGateway {
    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<AdConsentState> = _state.asStateFlow()

    override fun gatherConsentIfNeeded(activity: Activity, isAdFree: Boolean) = Unit
    override fun showPrivacyOptionsForm(activity: Activity, isAdFree: Boolean) = Unit

    fun emitState(next: AdConsentState) {
        _state.value = next
    }
}

internal class RecordingBillingGateway(
    private val delegate: FakeBillingGateway
) : StateFlowBillingGateway by delegate {
    val events = mutableListOf<String>()

    override fun initialize() {
        events.add("initialize")
        delegate.initialize()
    }

    override fun currentEntitlementState(): EntitlementState {
        events.add("currentEntitlementState")
        return delegate.currentEntitlementState()
    }

    override fun addPurchaseEventListener(listener: PurchaseEventListener) {
        events.add("addPurchaseEventListener")
        delegate.addPurchaseEventListener(listener)
    }

    override val entitlementState: StateFlow<EntitlementState>
        get() {
            events.add("observeEntitlementState")
            return delegate.entitlementState
        }
}
