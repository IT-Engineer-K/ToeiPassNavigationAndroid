package com.konju.toeipassnavi.ui

import android.app.Activity
import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.ads.AdConsentGateway
import com.konju.toeipassnavi.engine.CommuterPassStorage
import com.konju.toeipassnavi.engine.CommuterPassStore
import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.InMemoryRouteHistoryStorage
import com.konju.toeipassnavi.engine.InMemorySearchStateStorage
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.PresetQuery
import com.konju.toeipassnavi.engine.RouteHistoryCodec
import com.konju.toeipassnavi.engine.RouteHistoryStorage
import com.konju.toeipassnavi.engine.RouteHistoryStore
import com.konju.toeipassnavi.engine.RouteResult
import com.konju.toeipassnavi.engine.RouteSortOption
import com.konju.toeipassnavi.engine.SearchStateStorage
import com.konju.toeipassnavi.engine.SearchStateStore
import com.konju.toeipassnavi.engine.Station
import com.konju.toeipassnavi.engine.TimeMode
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLocale
import com.konju.toeipassnavi.engine.TransitMultiRouteFinder
import io.github.itengineerk.ads.core.AdManager
import io.github.itengineerk.ads.core.HouseAdFallbackBridge
import io.github.itengineerk.ads.house.HouseAdController
import io.github.itengineerk.ads.house.HouseAdCooldownTracker
import io.github.itengineerk.billing.core.BillingGateway
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Calendar
import java.util.Locale

class ToeiPassViewModel internal constructor(
    application: Application,
    private val commuterPassStore: CommuterPassStorage,
    internal val billingGateway: BillingGateway,
    private val adConsentManager: AdConsentGateway,
    loadDatasetOnInit: Boolean,
    private val routeHistoryStore: RouteHistoryStorage = InMemoryRouteHistoryStorage(),
    initialDataset: TransitDataset? = null,
    computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val searchStateStore: SearchStateStorage = InMemorySearchStateStorage(),
    internal val adManager: AdManager? = null,
    internal val houseAdController: HouseAdController? = null,
    internal val houseAdCooldownTracker: HouseAdCooldownTracker? = null,
    private val houseAdFallbackBridge: HouseAdFallbackBridge? = null
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        deps = createToeiPassProductionDeps(application)
    )

    private constructor(application: Application, deps: ToeiPassProductionDeps) : this(
        application = application,
        commuterPassStore = CommuterPassStore(application),
        billingGateway = deps.billing,
        adConsentManager = deps.consentManager,
        loadDatasetOnInit = true,
        routeHistoryStore = RouteHistoryStore(application),
        searchStateStore = SearchStateStore(application),
        adManager = deps.adManager,
        houseAdController = deps.houseController,
        houseAdCooldownTracker = deps.cooldownTracker,
        houseAdFallbackBridge = deps.bridge
    )

    private val _uiState: MutableStateFlow<ToeiPassUiState>
    val uiState: StateFlow<ToeiPassUiState>

    private val billingCoordinator: ToeiPassBillingCoordinator
    private val searchCoordinator: ToeiPassSearchCoordinator

    init {
        // キャッシュ済み課金権限を先に読み込み、同意済み・購入済みユーザーの初回描画で広告が発火しないようにする
        billingGateway.initialize()
        val initialEntitlement = billingGateway.currentEntitlementState()
        adConsentManager.setAdFree(initialEntitlement.isAdFree)
        val initialLocale = resolveCurrentLocale()
        val loadedHistory = routeHistoryStore.loadHistory()
        val savedState = searchStateStore.loadState()
        val initialStations = ToeiPassStatePersistence.resolveInitialStations(
            savedState = savedState,
            history = loadedHistory,
            locale = initialLocale
        )
        val initialVia = RouteHistoryCodec.normalizeViaList(
            viaList = savedState.viaStationIds,
            fromId = initialStations.fromStationId,
            toId = initialStations.toStationId
        )
        _uiState = MutableStateFlow(
            ToeiPassUiState(
                currentPage = SearchScreenPage.INPUT,
                fromStationId = initialStations.fromStationId,
                toStationId = initialStations.toStationId,
                viaStationIds = initialVia,
                searchedFromStationId = initialStations.fromStationId,
                searchedToStationId = initialStations.toStationId,
                searchedViaStationIds = initialVia,
                passMode = savedState.passMode ?: PassMode.TOEI_FREE_PASS,
                useCommuterPass = commuterPassStore.loadUseCommuterPass(),
                commuterPasses = commuterPassStore.loadPasses(),
                accessibleTransfer = savedState.accessibleTransfer ?: true,
                includeToeiBus = savedState.includeToeiBus ?: true,
                entitlement = initialEntitlement,
                consentState = adConsentManager.state.value,
                searchHistory = loadedHistory
            )
        )
        uiState = _uiState.asStateFlow()
        billingCoordinator = ToeiPassBillingCoordinator(
            application = application,
            billingGateway = billingGateway,
            adConsentManager = adConsentManager,
            uiState = _uiState,
            scope = viewModelScope
        )
        searchCoordinator = ToeiPassSearchCoordinator(
            application = application,
            routeHistoryStore = routeHistoryStore,
            searchStateStore = searchStateStore,
            computeDispatcher = computeDispatcher,
            uiState = _uiState,
            scope = viewModelScope,
            resolveLocale = ::resolveCurrentLocale
        ).apply {
            hasRestoredOrCustomizedStations = initialStations.restoredFromStorage
        }
        setCurrentTime(triggerSearch = false)
        billingCoordinator.startObserving()
        if (initialDataset != null) {
            searchCoordinator.applyLoadedDataset(initialDataset, persistNormalized = false)
        } else if (loadDatasetOnInit) {
            searchCoordinator.loadDefaultDataset()
        }
    }

    private fun persistSearchState() {
        ToeiPassStatePersistence.saveSearchState(searchStateStore, _uiState.value)
    }

    fun gatherConsentAndInitAds(activity: Activity) = billingCoordinator.gatherConsentAndInitAds(activity)

    fun purchaseRemoveAds(activity: Activity) = billingCoordinator.purchaseRemoveAds(activity)

    fun restorePurchases() = billingCoordinator.restorePurchases()

    fun showPrivacyOptions(activity: Activity) = billingCoordinator.showPrivacyOptions(activity)

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun selectFromStation(stationId: String) {
        _uiState.update { state ->
            state.copy(fromStationId = stationId, viaStationIds = state.viaStationIds.filterNot { it == stationId })
        }
        persistSearchState()
    }

    fun selectToStation(stationId: String) {
        _uiState.update { state ->
            state.copy(toStationId = stationId, viaStationIds = state.viaStationIds.filterNot { it == stationId })
        }
        persistSearchState()
    }

    private fun resolveCurrentLocale(): Locale {
        val appLocales = runCatching { AppCompatDelegate.getApplicationLocales() }.getOrNull()
        if (appLocales != null && !appLocales.isEmpty) {
            appLocales[0]?.let { return it }
        }
        val resLocales = runCatching {
            val res = getApplication<Application>().resources
            if (res != null) ConfigurationCompat.getLocales(res.configuration)[0] else null
        }.getOrNull()
        return resLocales ?: Locale.getDefault()
    }

    fun syncDefaultStationsForLocale(locale: Locale) {
        val state = _uiState.value
        if (searchCoordinator.hasRestoredOrCustomizedStations || state.searchHistory.isNotEmpty()) return
        val isJa = TransitLocale.isJapanese(locale)
        val shouldSwitchToInbound = !isJa &&
            state.fromStationId == DefaultPresets.DEFAULT_FROM_STATION_ID &&
            state.toStationId == DefaultPresets.DEFAULT_TO_STATION_ID
        val shouldSwitchToDomestic = isJa &&
            state.fromStationId == DefaultPresets.INBOUND_DEFAULT_FROM_STATION_ID &&
            state.toStationId == DefaultPresets.INBOUND_DEFAULT_TO_STATION_ID
        if (shouldSwitchToInbound || shouldSwitchToDomestic) {
            _uiState.update {
                it.copy(
                    fromStationId = DefaultPresets.defaultFromStationId(locale),
                    toStationId = DefaultPresets.defaultToStationId(locale)
                )
            }
        }
    }

    fun swapStations() {
        _uiState.update {
            it.copy(
                fromStationId = it.toStationId,
                toStationId = it.fromStationId,
                viaStationIds = it.viaStationIds.reversed()
            )
        }
        persistSearchState()
    }

    fun addViaStation(stationId: String) {
        val state = _uiState.value
        val id = stationId.trim()
        if (id.isEmpty()) return
        if (id == state.fromStationId || id == state.toStationId) {
            _uiState.update { it.copy(statusMessage = safeGetString(R.string.via_error_same_endpoint)) }
            return
        }
        if (id in state.viaStationIds) return
        if (state.viaStationIds.size >= RouteHistoryCodec.MAX_VIA_STATIONS) {
            _uiState.update {
                it.copy(statusMessage = safeGetString(R.string.via_error_max_limit, RouteHistoryCodec.MAX_VIA_STATIONS))
            }
            return
        }
        if (state.dataset != null && state.dataset.getStation(id) == null) return
        _uiState.update { it.copy(viaStationIds = state.viaStationIds + id) }
        persistSearchState()
    }

    fun updateViaStation(index: Int, stationId: String) {
        val state = _uiState.value
        if (index !in state.viaStationIds.indices) {
            addViaStation(stationId)
            return
        }
        val id = stationId.trim()
        if (id.isEmpty()) return
        if (id == state.fromStationId || id == state.toStationId) {
            _uiState.update { it.copy(statusMessage = safeGetString(R.string.via_error_same_endpoint)) }
            return
        }
        if (state.dataset != null && state.dataset.getStation(id) == null) return
        val updated = state.viaStationIds.toMutableList().apply { set(index, id) }
        val normalized = RouteHistoryCodec.normalizeViaList(updated, state.fromStationId, state.toStationId)
        _uiState.update { it.copy(viaStationIds = normalized) }
        persistSearchState()
    }

    fun removeViaStation(index: Int) {
        val state = _uiState.value
        if (index !in state.viaStationIds.indices) return
        _uiState.update { it.copy(viaStationIds = state.viaStationIds.filterIndexed { i, _ -> i != index }) }
        persistSearchState()
    }

    fun submitSearch() {
        val state = _uiState.value
        if (state.fromStationId == state.toStationId) {
            _uiState.update {
                it.copy(
                    routes = emptyList(),
                    activeRouteIndex = 0,
                    resultViewMode = ResultViewMode.LIST,
                    statusMessage = safeGetString(R.string.empty_same_station)
                )
            }
            return
        }
        runSearch(recordHistory = true, navigateToResults = true)
    }

    fun navigateBackToInput() {
        _uiState.update { it.copy(currentPage = SearchScreenPage.INPUT, resultViewMode = ResultViewMode.LIST) }
    }

    fun navigateBackToRouteList() {
        _uiState.update { it.copy(resultViewMode = ResultViewMode.LIST) }
    }

    fun openRouteDetail(index: Int) {
        _uiState.update { state ->
            val maxIdx = (state.routes.size - 1).coerceAtLeast(0)
            state.copy(activeRouteIndex = index.coerceIn(0, maxIdx), resultViewMode = ResultViewMode.DETAIL)
        }
    }

    fun selectSortOption(option: RouteSortOption) {
        _uiState.update { state ->
            state.copy(
                sortOption = option,
                routes = TransitMultiRouteFinder.sortRoutesList(state.routes, option),
                activeRouteIndex = 0
            )
        }
    }

    fun applyQuickQuery(fromStationId: String, toStationId: String, viaStationIds: List<String> = emptyList()) {
        searchCoordinator.hasRestoredOrCustomizedStations = true
        val ds = _uiState.value.dataset
        val cleanVia = RouteHistoryCodec.normalizeViaList(
            viaList = viaStationIds,
            fromId = fromStationId,
            toId = toStationId,
            isValidStationId = { id -> ds == null || ds.getStation(id) != null }
        )
        _uiState.update {
            it.copy(fromStationId = fromStationId, toStationId = toStationId, viaStationIds = cleanVia)
        }
        persistSearchState()
        runSearch(recordHistory = true, navigateToResults = true)
    }

    fun applyPreset(preset: PresetQuery) = applyQuickQuery(preset.fromStationId, preset.toStationId, preset.viaStationIds)

    fun clearSearchHistory() {
        routeHistoryStore.clearHistory()
        _uiState.update { it.copy(searchHistory = emptyList()) }
    }

    fun setTime(hour: Int, minute: Int) {
        _uiState.update { it.copy(timeHour = hour, timeMinute = minute) }
        reSearchIfOnResults()
    }

    fun setCurrentTime(triggerSearch: Boolean = true) {
        val cal = Calendar.getInstance()
        _uiState.update { it.copy(timeHour = cal.get(Calendar.HOUR_OF_DAY), timeMinute = cal.get(Calendar.MINUTE)) }
        if (triggerSearch) reSearchIfOnResults()
    }

    fun setTimeMode(mode: TimeMode) {
        _uiState.update { it.copy(timeMode = mode) }
        reSearchIfOnResults()
    }

    fun setPassMode(mode: PassMode) {
        _uiState.update { it.copy(passMode = mode) }
        persistSearchState()
        reSearchIfOnResults()
    }

    fun toggleUseCommuterPass(enabled: Boolean) {
        commuterPassStore.saveUseCommuterPass(enabled)
        _uiState.update { it.copy(useCommuterPass = enabled) }
        reSearchIfOnResults()
    }

    fun findCommuterPassCandidates(
        fromStationId: String,
        toStationId: String,
        viaStationIds: List<String> = emptyList()
    ): List<RouteResult> = searchCoordinator.findCommuterPassCandidates(fromStationId, toStationId, viaStationIds)

    fun addCommuterPass(
        fromStationId: String,
        toStationId: String,
        route: RouteResult,
        viaStationIds: List<String> = emptyList()
    ) {
        val (newPass, addedMsg) = ToeiPassCommuterSupport.buildCommuterPass(
            application = getApplication(),
            dataset = _uiState.value.dataset,
            locale = resolveCurrentLocale(),
            fromStationId = fromStationId,
            toStationId = toStationId,
            route = route,
            viaStationIds = viaStationIds
        ) ?: return
        val updated = _uiState.value.commuterPasses + newPass
        commuterPassStore.savePasses(updated)
        if (!_uiState.value.useCommuterPass) commuterPassStore.saveUseCommuterPass(true)
        _uiState.update { it.copy(commuterPasses = updated, useCommuterPass = true, statusMessage = addedMsg) }
        reSearchIfOnResults()
    }

    fun toggleCommuterPassEnabled(passId: String, enabled: Boolean) {
        val updated = _uiState.value.commuterPasses.map { if (it.id == passId) it.copy(enabled = enabled) else it }
        commuterPassStore.savePasses(updated)
        _uiState.update { it.copy(commuterPasses = updated) }
        reSearchIfOnResults()
    }

    fun removeCommuterPass(passId: String) {
        val updated = _uiState.value.commuterPasses.filterNot { it.id == passId }
        commuterPassStore.savePasses(updated)
        val removedMsg = getApplication<Application>().getString(R.string.status_commuter_removed)
        _uiState.update { it.copy(commuterPasses = updated, statusMessage = removedMsg) }
        reSearchIfOnResults()
    }

    fun toggleAccessibleTransfer(enabled: Boolean) {
        _uiState.update { it.copy(accessibleTransfer = enabled) }
        persistSearchState()
        reSearchIfOnResults()
    }

    fun toggleIncludeToeiBus(enabled: Boolean) {
        _uiState.update { it.copy(includeToeiBus = enabled) }
        persistSearchState()
        reSearchIfOnResults()
    }

    fun selectRouteTab(index: Int) {
        _uiState.update { it.copy(activeRouteIndex = index) }
    }

    fun filterStations(query: String): List<Station> =
        _uiState.value.dataset?.filterStations(query) ?: emptyList()

    private fun reSearchIfOnResults() {
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun runSearch(recordHistory: Boolean = false, navigateToResults: Boolean = recordHistory) =
        searchCoordinator.runSearch(recordHistory = recordHistory, navigateToResults = navigateToResults)

    private fun safeGetString(resId: Int, vararg formatArgs: Any): String? {
        val app = getApplication<Application>()
        if (app.resources == null) return null
        return runCatching { app.getString(resId, *formatArgs) }.getOrNull()
    }

    override fun onCleared() {
        houseAdFallbackBridge?.destroy()
        billingCoordinator.destroy()
        super.onCleared()
    }
}
