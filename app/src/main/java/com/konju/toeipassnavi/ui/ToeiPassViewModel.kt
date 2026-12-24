package com.konju.toeipassnavi.ui

import android.app.Activity
import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.ads.AdConsentGateway
import com.konju.toeipassnavi.ads.AdConsentManager
import com.konju.toeipassnavi.ads.AdConsentState
import com.konju.toeipassnavi.billing.BillingCatalog
import com.konju.toeipassnavi.billing.BillingGateway
import com.konju.toeipassnavi.billing.BillingOutcome
import com.konju.toeipassnavi.billing.BillingStatusCode
import com.konju.toeipassnavi.billing.EntitlementState
import com.konju.toeipassnavi.billing.PlayBillingGateway
import com.konju.toeipassnavi.billing.ProductOffer
import com.konju.toeipassnavi.billing.ProductSpec
import com.konju.toeipassnavi.delay.DelayLineInfo
import com.konju.toeipassnavi.delay.DelayVoteCodec
import com.konju.toeipassnavi.delay.DelayVoteGateway
import com.konju.toeipassnavi.delay.DelayVoteRepository
import com.konju.toeipassnavi.delay.DelayVoteStatus
import com.konju.toeipassnavi.delay.DelayVoteSubmitResult
import com.konju.toeipassnavi.engine.CommuterPass
import com.konju.toeipassnavi.engine.CommuterPassStorage
import com.konju.toeipassnavi.engine.CommuterPassStore
import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.FareType
import com.konju.toeipassnavi.engine.InMemoryRouteHistoryStorage
import com.konju.toeipassnavi.engine.InMemorySearchStateStorage
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.PresetQuery
import com.konju.toeipassnavi.engine.RouteHistoryCodec
import com.konju.toeipassnavi.engine.RouteHistoryEntry
import com.konju.toeipassnavi.engine.RouteHistoryStorage
import com.konju.toeipassnavi.engine.RouteHistoryStore
import com.konju.toeipassnavi.engine.RouteResult
import com.konju.toeipassnavi.engine.SavedSearchState
import com.konju.toeipassnavi.engine.SearchOptions
import com.konju.toeipassnavi.engine.SearchStateStorage
import com.konju.toeipassnavi.engine.SearchStateStore
import com.konju.toeipassnavi.engine.Station
import com.konju.toeipassnavi.engine.TimeMode
import com.konju.toeipassnavi.engine.TransitDataParser
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLocale
import com.konju.toeipassnavi.engine.TransitRouter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import java.util.UUID

data class ToeiPassUiState(
    val isLoading: Boolean = true,
    val isSearching: Boolean = false,
    val dataset: TransitDataset? = null,
    val fromStationId: String = DefaultPresets.HOME_STATION_ID,
    val toStationId: String = DefaultPresets.DEFAULT_TO_STATION_ID,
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

class ToeiPassViewModel internal constructor(
    application: Application,
    private val commuterPassStore: CommuterPassStorage,
    private val billingGateway: BillingGateway,
    private val adConsentManager: AdConsentGateway,
    loadDatasetOnInit: Boolean,
    private val delayVoteGateway: DelayVoteGateway = DelayVoteRepository(
        application,
        BuildConfig.DELAY_VOTE_API_BASE_URL
    ),
    private val routeHistoryStore: RouteHistoryStorage = InMemoryRouteHistoryStorage(),
    initialDataset: TransitDataset? = null,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val searchStateStore: SearchStateStorage = InMemorySearchStateStorage()
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        commuterPassStore = CommuterPassStore(application),
        billingGateway = PlayBillingGateway(
            application,
            BillingCatalog.of(
                ProductSpec.oneTimeNonConsumable(
                    productId = BuildConfig.REMOVE_ADS_PRODUCT_ID,
                    grantsAdFree = true
                )
            )
        ),
        adConsentManager = AdConsentManager(application),
        loadDatasetOnInit = true,
        routeHistoryStore = RouteHistoryStore(application),
        searchStateStore = SearchStateStore(application)
    )

    private val _uiState: MutableStateFlow<ToeiPassUiState>
    val uiState: StateFlow<ToeiPassUiState>

    private var router: TransitRouter? = null
    private var searchJob: Job? = null
    private var delayStatusJob: Job? = null
    private var hasRestoredOrCustomizedStations: Boolean = false

    private val purchaseEventListener: (BillingOutcome<EntitlementState>) -> Unit

    init {
        // キャッシュ済み課金権限を先に読み込み、同意済み・購入済みユーザーの初回描画で広告が発火しないようにする
        billingGateway.initialize()
        val initialLocale = resolveCurrentLocale()
        val loadedHistory = routeHistoryStore.loadHistory()
        val savedState = searchStateStore.loadState()
        val initialStations = resolveInitialStations(savedState, loadedHistory, initialLocale)
        hasRestoredOrCustomizedStations = initialStations.restoredFromStorage
        _uiState = MutableStateFlow(
            ToeiPassUiState(
                fromStationId = initialStations.fromStationId,
                toStationId = initialStations.toStationId,
                passMode = savedState.passMode ?: PassMode.TOEI_FREE_PASS,
                useCommuterPass = commuterPassStore.loadUseCommuterPass(),
                commuterPasses = commuterPassStore.loadPasses(),
                accessibleTransfer = savedState.accessibleTransfer ?: true,
                includeToeiBus = savedState.includeToeiBus ?: true,
                entitlement = billingGateway.currentEntitlementState(),
                consentState = adConsentManager.state.value,
                isDelayVoteConfigured = delayVoteGateway.isConfigured,
                delayStatusByLine = delayVoteGateway.getCachedStatusMap(),
                delayCooldownMinutesByLine = delayVoteGateway.getActiveCooldownMinutes(),
                searchHistory = loadedHistory
            )
        )
        uiState = _uiState.asStateFlow()
        purchaseEventListener = { outcome ->
            val app = getApplication<Application>()
            _uiState.update { it.copy(isBillingBusy = false) }
            when (outcome) {
                is BillingOutcome.Success -> {
                    val msg = when {
                        outcome.value.isAdFree -> app.getString(R.string.billing_status_purchased)
                        outcome.value.isPending(BuildConfig.REMOVE_ADS_PRODUCT_ID) ->
                            app.getString(R.string.billing_status_pending)
                        else -> null
                    }
                    if (msg != null) {
                        _uiState.update { it.copy(statusMessage = msg) }
                    }
                }
                is BillingOutcome.Failure -> {
                    val msg = if (outcome.error.code == BillingStatusCode.USER_CANCELED) {
                        app.getString(R.string.billing_status_canceled)
                    } else {
                        app.getString(R.string.billing_status_failed, outcome.error.code.name)
                    }
                    _uiState.update { it.copy(statusMessage = msg) }
                }
            }
        }
        setCurrentTime(triggerSearch = false)
        billingGateway.addPurchaseEventListener(purchaseEventListener)
        observeBillingAndConsent()
        queryBillingCatalog()
        if (initialDataset != null) {
            router = TransitRouter(initialDataset)
            val normalizedHistory = RouteHistoryCodec.normalizeEntries(
                entries = _uiState.value.searchHistory,
                isValidStationId = { initialDataset.getStation(it) != null }
            )
            val validatedStations = validateStationsAgainstDataset(initialDataset, normalizedHistory)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    dataset = initialDataset,
                    fromStationId = validatedStations.fromStationId,
                    toStationId = validatedStations.toStationId,
                    searchHistory = normalizedHistory
                )
            }
        } else if (loadDatasetOnInit) {
            loadDefaultDataset()
        }
    }

    private data class InitialStationsResolution(
        val fromStationId: String,
        val toStationId: String,
        val restoredFromStorage: Boolean
    )

    private fun resolveInitialStations(
        savedState: SavedSearchState,
        history: List<RouteHistoryEntry>,
        locale: Locale
    ): InitialStationsResolution {
        val savedFrom = savedState.fromStationId?.trim().orEmpty()
        val savedTo = savedState.toStationId?.trim().orEmpty()
        if (savedFrom.isNotEmpty() && savedTo.isNotEmpty() && savedFrom != savedTo) {
            return InitialStationsResolution(savedFrom, savedTo, restoredFromStorage = true)
        }
        val latest = history.firstOrNull()
        if (latest != null && latest.fromStationId != latest.toStationId) {
            return InitialStationsResolution(
                latest.fromStationId,
                latest.toStationId,
                restoredFromStorage = true
            )
        }
        return InitialStationsResolution(
            DefaultPresets.defaultFromStationId(locale),
            DefaultPresets.defaultToStationId(locale),
            restoredFromStorage = false
        )
    }

    private fun validateStationsAgainstDataset(
        dataset: TransitDataset,
        normalizedHistory: List<RouteHistoryEntry>
    ): InitialStationsResolution {
        val state = _uiState.value
        val locale = resolveCurrentLocale()
        val currentFromValid = dataset.getStation(state.fromStationId) != null
        val currentToValid = dataset.getStation(state.toStationId) != null
        if (currentFromValid && currentToValid && state.fromStationId != state.toStationId) {
            return InitialStationsResolution(
                state.fromStationId,
                state.toStationId,
                restoredFromStorage = hasRestoredOrCustomizedStations
            )
        }
        val latest = normalizedHistory.firstOrNull()
        if (latest != null &&
            dataset.getStation(latest.fromStationId) != null &&
            dataset.getStation(latest.toStationId) != null &&
            latest.fromStationId != latest.toStationId
        ) {
            hasRestoredOrCustomizedStations = true
            return InitialStationsResolution(latest.fromStationId, latest.toStationId, restoredFromStorage = true)
        }
        val defaultFrom = DefaultPresets.defaultFromStationId(locale)
        val defaultTo = DefaultPresets.defaultToStationId(locale)
        val resolvedFrom = if (currentFromValid) state.fromStationId else defaultFrom
        val resolvedTo = if (currentToValid) state.toStationId else defaultTo
        return if (resolvedFrom != resolvedTo) {
            InitialStationsResolution(resolvedFrom, resolvedTo, restoredFromStorage = hasRestoredOrCustomizedStations)
        } else {
            hasRestoredOrCustomizedStations = false
            InitialStationsResolution(defaultFrom, defaultTo, restoredFromStorage = false)
        }
    }

    private fun persistSearchState() {
        val state = _uiState.value
        val previous = searchStateStore.loadState()
        val hasValidPair = state.fromStationId.isNotBlank() &&
            state.toStationId.isNotBlank() &&
            state.fromStationId != state.toStationId
        searchStateStore.saveState(
            SavedSearchState(
                fromStationId = if (hasValidPair) state.fromStationId else previous.fromStationId,
                toStationId = if (hasValidPair) state.toStationId else previous.toStationId,
                passMode = state.passMode,
                accessibleTransfer = state.accessibleTransfer,
                includeToeiBus = state.includeToeiBus
            )
        )
    }

    private fun observeBillingAndConsent() {
        viewModelScope.launch {
            billingGateway.entitlementState.collect { entitlement ->
                _uiState.update { it.copy(entitlement = entitlement) }
            }
        }
        viewModelScope.launch {
            adConsentManager.state.collect { consent ->
                _uiState.update { it.copy(consentState = consent) }
            }
        }
    }

    private fun queryBillingCatalog() {
        billingGateway.queryCatalogAsync { outcome ->
            if (outcome is BillingOutcome.Success) {
                val offer = outcome.value.firstOrNull { it.productId == BuildConfig.REMOVE_ADS_PRODUCT_ID }
                _uiState.update { it.copy(removeAdsOffer = offer) }
            }
        }
    }

    fun gatherConsentAndInitAds(activity: Activity) {
        val isAdFree = billingGateway.currentEntitlementState().isAdFree
        adConsentManager.gatherConsentIfNeeded(activity, isAdFree = isAdFree)
    }

    fun purchaseRemoveAds(activity: Activity) {
        _uiState.update { it.copy(isBillingBusy = true) }
        billingGateway.launchPurchase(activity, BuildConfig.REMOVE_ADS_PRODUCT_ID)
    }

    fun restorePurchases() {
        val app = getApplication<Application>()
        _uiState.update { it.copy(isBillingBusy = true) }
        billingGateway.restorePurchasesAsync { outcome ->
            val message = when (outcome) {
                is BillingOutcome.Success -> when {
                    outcome.value.isAdFree -> app.getString(R.string.billing_status_restored)
                    outcome.value.isPending(BuildConfig.REMOVE_ADS_PRODUCT_ID) ->
                        app.getString(R.string.billing_status_pending)
                    else -> app.getString(R.string.billing_status_not_found)
                }
                is BillingOutcome.Failure ->
                    app.getString(R.string.billing_status_failed, outcome.error.code.name)
            }
            _uiState.update { it.copy(isBillingBusy = false, statusMessage = message) }
        }
    }

    fun showPrivacyOptions(activity: Activity) {
        adConsentManager.showPrivacyOptionsForm(
            activity = activity,
            isAdFree = _uiState.value.entitlement.isAdFree
        )
    }

    private fun loadDefaultDataset() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, statusMessage = null) }
            try {
                val jsonText = withContext(Dispatchers.IO) {
                    getApplication<Application>().assets
                        .open("transit-data.json")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                }
                val parsed = withContext(computeDispatcher) {
                    TransitDataParser.parse(jsonText)
                }
                router = TransitRouter(parsed)
                val normalizedHistory = RouteHistoryCodec.normalizeEntries(
                    entries = _uiState.value.searchHistory,
                    isValidStationId = { parsed.getStation(it) != null }
                )
                if (normalizedHistory != _uiState.value.searchHistory) {
                    routeHistoryStore.saveHistory(normalizedHistory)
                }
                val validatedStations = validateStationsAgainstDataset(parsed, normalizedHistory)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        dataset = parsed,
                        fromStationId = validatedStations.fromStationId,
                        toStationId = validatedStations.toStationId,
                        searchHistory = normalizedHistory
                    )
                }
                runSearch(recordHistory = false)
            } catch (e: Exception) {
                val app = getApplication<Application>()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = app.getString(R.string.error_load_data, e.localizedMessage ?: "")
                    )
                }
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun selectFromStation(stationId: String) {
        _uiState.update { it.copy(fromStationId = stationId) }
        persistSearchState()
        runSearch(recordHistory = false)
    }

    fun selectToStation(stationId: String) {
        _uiState.update { it.copy(toStationId = stationId) }
        persistSearchState()
        runSearch(recordHistory = false)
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
        if (hasRestoredOrCustomizedStations || state.searchHistory.isNotEmpty()) {
            return
        }
        val isJa = TransitLocale.isJapanese(locale)
        val shouldSwitchToInbound = !isJa &&
            state.fromStationId == DefaultPresets.HOME_STATION_ID &&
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
            runSearch()
        }
    }

    fun setHomeAsDeparture(locale: Locale = resolveCurrentLocale()) {
        _uiState.update { it.copy(fromStationId = DefaultPresets.defaultFromStationId(locale)) }
        persistSearchState()
        runSearch(recordHistory = true)
    }

    fun swapStations() {
        _uiState.update {
            it.copy(
                fromStationId = it.toStationId,
                toStationId = it.fromStationId
            )
        }
        persistSearchState()
        runSearch(recordHistory = true)
    }

    fun applyQuickQuery(fromStationId: String, toStationId: String) {
        hasRestoredOrCustomizedStations = true
        _uiState.update {
            it.copy(
                fromStationId = fromStationId,
                toStationId = toStationId
            )
        }
        persistSearchState()
        runSearch(recordHistory = true)
    }

    fun applyPreset(preset: PresetQuery) {
        applyQuickQuery(preset.fromStationId, preset.toStationId)
    }

    fun clearSearchHistory() {
        routeHistoryStore.clearHistory()
        _uiState.update { it.copy(searchHistory = emptyList()) }
    }

    fun setTime(hour: Int, minute: Int) {
        _uiState.update { it.copy(timeHour = hour, timeMinute = minute) }
        runSearch()
    }

    fun setCurrentTime(triggerSearch: Boolean = true) {
        val cal = Calendar.getInstance()
        _uiState.update {
            it.copy(
                timeHour = cal.get(Calendar.HOUR_OF_DAY),
                timeMinute = cal.get(Calendar.MINUTE)
            )
        }
        if (triggerSearch) runSearch()
    }

    fun setTimeMode(mode: TimeMode) {
        _uiState.update { it.copy(timeMode = mode) }
        runSearch()
    }

    fun setPassMode(mode: PassMode) {
        _uiState.update { it.copy(passMode = mode) }
        persistSearchState()
        runSearch()
    }

    fun toggleUseCommuterPass(enabled: Boolean) {
        commuterPassStore.saveUseCommuterPass(enabled)
        _uiState.update { it.copy(useCommuterPass = enabled) }
        runSearch()
    }

    fun findCommuterPassCandidates(
        fromStationId: String,
        toStationId: String,
        viaStationIds: List<String> = emptyList()
    ): List<RouteResult> {
        val currentRouter = router ?: return emptyList()
        if (fromStationId == toStationId) return emptyList()
        return currentRouter.searchRoutesThrough(
            fromId = fromStationId,
            toId = toStationId,
            viaStationIds = viaStationIds,
            options = SearchOptions(
                useToeiFreePass = false,
                passMode = PassMode.NONE,
                useCommuterPass = false,
                includeToeiBus = true
            )
        )
    }

    fun addCommuterPass(
        fromStationId: String,
        toStationId: String,
        route: RouteResult,
        viaStationIds: List<String> = emptyList()
    ) {
        val dataset = _uiState.value.dataset
        val edges = if (dataset != null) {
            TransitRouter.extractCommuterPassEdges(route, dataset)
        } else {
            TransitRouter.extractCommuterPassEdges(route)
        }
        if (edges.isEmpty()) return
        val locale = resolveCurrentLocale()
        val lineSummary = route.segments.joinToString(" → ") {
            dataset?.getLineName(it.lineId, locale) ?: it.lineName
        }
        val highlightViaIds = extractRouteHighlightViaStationIds(route, viaStationIds)
        val fullSummary = if (highlightViaIds.isNotEmpty()) {
            val viaNames = highlightViaIds.joinToString("・") { id ->
                dataset?.getStationName(id, locale) ?: id
            }
            val viaText = safeGetString(R.string.commuter_via_summary, viaNames) ?: "経由：$viaNames"
            "$lineSummary（$viaText）"
        } else {
            lineSummary
        }
        val operators = route.segments.map {
            dataset?.getOperatorName(it.operatorId, locale) ?: it.operatorName
        }.distinct()
        val newPass = CommuterPass(
            id = UUID.randomUUID().toString(),
            fromStationId = fromStationId,
            toStationId = toStationId,
            summary = fullSummary,
            operatorNames = operators,
            edges = edges,
            enabled = true
        )
        val updated = _uiState.value.commuterPasses + newPass
        commuterPassStore.savePasses(updated)
        if (!_uiState.value.useCommuterPass) {
            commuterPassStore.saveUseCommuterPass(true)
        }
        val fromName = dataset?.getStationName(fromStationId, locale) ?: fromStationId
        val toName = dataset?.getStationName(toStationId, locale) ?: toStationId
        val addedMsg = getApplication<Application>().getString(R.string.status_commuter_added, fromName, toName)
        _uiState.update {
            it.copy(
                commuterPasses = updated,
                useCommuterPass = true,
                statusMessage = addedMsg
            )
        }
        runSearch()
    }

    fun toggleCommuterPassEnabled(passId: String, enabled: Boolean) {
        val updated = _uiState.value.commuterPasses.map {
            if (it.id == passId) it.copy(enabled = enabled) else it
        }
        commuterPassStore.savePasses(updated)
        _uiState.update { it.copy(commuterPasses = updated) }
        runSearch()
    }

    fun removeCommuterPass(passId: String) {
        val updated = _uiState.value.commuterPasses.filterNot { it.id == passId }
        commuterPassStore.savePasses(updated)
        val removedMsg = getApplication<Application>().getString(R.string.status_commuter_removed)
        _uiState.update {
            it.copy(
                commuterPasses = updated,
                statusMessage = removedMsg
            )
        }
        runSearch()
    }

    fun toggleAccessibleTransfer(enabled: Boolean) {
        _uiState.update { it.copy(accessibleTransfer = enabled) }
        persistSearchState()
        runSearch()
    }

    fun toggleIncludeToeiBus(enabled: Boolean) {
        _uiState.update { it.copy(includeToeiBus = enabled) }
        persistSearchState()
        runSearch()
    }

    fun selectRouteTab(index: Int) {
        _uiState.update { it.copy(activeRouteIndex = index) }
    }

    fun filterStations(query: String): List<Station> {
        return _uiState.value.dataset?.filterStations(query) ?: emptyList()
    }

    fun runSearch(recordHistory: Boolean = false) {
        val currentRouter = router ?: return
        val state = _uiState.value
        if (state.fromStationId == state.toStationId) {
            _uiState.update { it.copy(routes = emptyList(), activeRouteIndex = 0, isSearching = false) }
            return
        }

        val options = SearchOptions(
            useToeiFreePass = state.useToeiFreePass,
            passMode = state.passMode,
            useCommuterPass = state.useCommuterPass,
            commuterPasses = state.commuterPasses,
            accessibleTransfer = state.accessibleTransfer,
            includeToeiBus = state.includeToeiBus,
            fareType = state.fareType,
            timeMode = state.timeMode,
            baseTimeMinutes = state.timeHour * 60 + state.timeMinute
        )

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true) }
            val results = withContext(computeDispatcher) {
                currentRouter.searchRoutes(state.fromStationId, state.toStationId, options)
            }
            val updatedHistory = if (recordHistory && results.isNotEmpty()) {
                hasRestoredOrCustomizedStations = true
                persistSearchState()
                val ds = _uiState.value.dataset
                val next = RouteHistoryCodec.recordSearch(
                    current = _uiState.value.searchHistory,
                    fromStationId = state.fromStationId,
                    toStationId = state.toStationId,
                    isValidStationId = { id -> ds == null || ds.getStation(id) != null }
                )
                routeHistoryStore.saveHistory(next)
                next
            } else {
                _uiState.value.searchHistory
            }
            _uiState.update {
                it.copy(
                    routes = results,
                    activeRouteIndex = 0,
                    isSearching = false,
                    delayCooldownMinutesByLine = delayVoteGateway.getActiveCooldownMinutes(),
                    searchHistory = updatedHistory
                )
            }
            if (results.any { route -> route.segments.any { DelayVoteCodec.isLineSupported(it.lineId) } } &&
                delayVoteGateway.isConfigured
            ) {
                refreshDelayStatus()
            }
        }
    }

    fun refreshDelayStatus(force: Boolean = false) {
        if (!delayVoteGateway.isConfigured) return
        delayStatusJob?.cancel()
        delayStatusJob = viewModelScope.launch {
            val snapshot = delayVoteGateway.fetchDelayStatus(force = force)
            _uiState.update {
                it.copy(
                    delayStatusByLine = snapshot.lines,
                    delayCooldownMinutesByLine = delayVoteGateway.getActiveCooldownMinutes()
                )
            }
        }
    }

    fun submitDelayVote(lineId: String, status: DelayVoteStatus) {
        if (!delayVoteGateway.isConfigured) return
        if (!DelayVoteCodec.isLineSupported(lineId)) return
        if (lineId in _uiState.value.votingLineIds) return
        _uiState.update { it.copy(votingLineIds = it.votingLineIds + lineId) }
        viewModelScope.launch {
            try {
                val result = delayVoteGateway.submitVote(lineId, status)
                val message = when (result) {
                    is DelayVoteSubmitResult.Success ->
                        safeGetString(R.string.delay_vote_status_submitted, result.cooldownMinutes)
                    is DelayVoteSubmitResult.RateLimited ->
                        safeGetString(R.string.delay_vote_status_cooldown, result.cooldownMinutes)
                    is DelayVoteSubmitResult.Error ->
                        safeGetString(R.string.delay_vote_status_failed)
                }
                _uiState.update {
                    it.copy(
                        votingLineIds = it.votingLineIds - lineId,
                        delayCooldownMinutesByLine = delayVoteGateway.getActiveCooldownMinutes(),
                        statusMessage = message
                    )
                }
            } finally {
                _uiState.update { it.copy(votingLineIds = it.votingLineIds - lineId) }
            }
        }
    }

    private fun safeGetString(resId: Int, vararg formatArgs: Any): String? {
        val app = getApplication<Application>()
        if (app.resources == null) return null
        return runCatching { app.getString(resId, *formatArgs) }.getOrNull()
    }

    override fun onCleared() {
        billingGateway.removePurchaseEventListener(purchaseEventListener)
        billingGateway.destroy()
        super.onCleared()
    }
}
