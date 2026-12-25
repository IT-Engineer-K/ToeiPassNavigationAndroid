package com.konju.toeipassnavi.ui

import com.konju.toeipassnavi.ads.AdConsentState
import io.github.itengineerk.billing.core.EntitlementState
import io.github.itengineerk.billing.core.ProductOffer
import com.konju.toeipassnavi.delay.DelayLineInfo
import com.konju.toeipassnavi.engine.CommuterPass
import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.FareType
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.RouteHistoryEntry
import com.konju.toeipassnavi.engine.RouteResult
import com.konju.toeipassnavi.engine.RouteSortOption
import com.konju.toeipassnavi.engine.TimeMode
import com.konju.toeipassnavi.engine.TransitDataset

enum class SearchScreenPage {
    INPUT,
    RESULTS
}

enum class ResultViewMode {
    LIST,
    DETAIL
}

data class ToeiPassUiState(
    val isLoading: Boolean = true,
    val isSearching: Boolean = false,
    val currentPage: SearchScreenPage = SearchScreenPage.INPUT,
    val dataset: TransitDataset? = null,
    val fromStationId: String = DefaultPresets.HOME_STATION_ID,
    val toStationId: String = DefaultPresets.DEFAULT_TO_STATION_ID,
    val viaStationIds: List<String> = emptyList(),
    val favoriteViaStationIds: List<String> = emptyList(),
    val searchedFromStationId: String = DefaultPresets.HOME_STATION_ID,
    val searchedToStationId: String = DefaultPresets.DEFAULT_TO_STATION_ID,
    val searchedViaStationIds: List<String> = emptyList(),
    val timeHour: Int = 9,
    val timeMinute: Int = 0,
    val timeMode: TimeMode = TimeMode.DEPARTURE,
    val passMode: PassMode = PassMode.TOEI_FREE_PASS,
    val useCommuterPass: Boolean = true,
    val commuterPasses: List<CommuterPass> = emptyList(),
    val accessibleTransfer: Boolean = true,
    val includeToeiBus: Boolean = true,
    val fareType: FareType = FareType.IC,
    val routes: List<RouteResult> = emptyList(),
    val activeRouteIndex: Int = 0,
    val resultViewMode: ResultViewMode = ResultViewMode.LIST,
    val sortOption: RouteSortOption = RouteSortOption.CHEAPEST,
    val statusMessage: String? = null,
    val entitlement: EntitlementState = EntitlementState.EMPTY,
    val removeAdsOffer: ProductOffer? = null,
    val isBillingBusy: Boolean = false,
    val consentState: AdConsentState = AdConsentState(),
    val isDelayVoteConfigured: Boolean = false,
    val delayStatusByLine: Map<String, DelayLineInfo> = emptyMap(),
    val delayCooldownMinutesByLine: Map<String, Int> = emptyMap(),
    val votingLineIds: Set<String> = emptySet(),
    val searchHistory: List<RouteHistoryEntry> = emptyList()
) {
    val useToeiFreePass: Boolean
        get() = passMode == PassMode.TOEI_FREE_PASS

    val fromStationName: String
        get() = dataset?.getStationName(fromStationId) ?: fromStationId

    val toStationName: String
        get() = dataset?.getStationName(toStationId) ?: toStationId

    val formattedTime: String
        get() = "%02d:%02d".format(timeHour, timeMinute)

    val activeRoute: RouteResult?
        get() = routes.getOrNull(activeRouteIndex) ?: routes.firstOrNull()

    val activeCommuterPassCount: Int
        get() = commuterPasses.count { it.enabled }

    val shouldShowBannerAds: Boolean
        get() = !entitlement.isAdFree && consentState.canRequestAds
}
