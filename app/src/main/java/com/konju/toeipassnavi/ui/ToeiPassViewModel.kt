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
import io.github.itengineerk.billing.core.BillingOutcome
import io.github.itengineerk.billing.core.BillingStatusCode
import io.github.itengineerk.billing.core.EntitlementState
import io.github.itengineerk.billing.core.PlayBillingGateway
import io.github.itengineerk.billing.core.ProductSpec
import io.github.itengineerk.billing.core.PurchaseEventListener
import io.github.itengineerk.billing.core.entitlementStateFlow
import com.konju.toeipassnavi.delay.DelayVoteCodec
import com.konju.toeipassnavi.delay.DelayVoteGateway
import com.konju.toeipassnavi.delay.DelayVoteRepository
import com.konju.toeipassnavi.delay.DelayVoteStatus
import com.konju.toeipassnavi.delay.DelayVoteSubmitResult
import com.konju.toeipassnavi.engine.CommuterPass
import com.konju.toeipassnavi.engine.CommuterPassStorage
import com.konju.toeipassnavi.engine.CommuterPassStore
import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.FavoriteViaCodec
import com.konju.toeipassnavi.engine.FavoriteViaStorage
import com.konju.toeipassnavi.engine.FavoriteViaStore
import com.konju.toeipassnavi.engine.InMemoryFavoriteViaStorage
import com.konju.toeipassnavi.engine.InMemoryRouteHistoryStorage
import com.konju.toeipassnavi.engine.InMemorySearchStateStorage
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.PresetQuery
import com.konju.toeipassnavi.engine.RouteHistoryCodec
import com.konju.toeipassnavi.engine.RouteHistoryEntry
import com.konju.toeipassnavi.engine.RouteHistoryStorage
import com.konju.toeipassnavi.engine.RouteHistoryStore
import com.konju.toeipassnavi.engine.RouteResult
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

class ToeiPassViewModel internal constructor(
    application: Application,
    private val commuterPassStore: CommuterPassStorage,
    internal val billingGateway: BillingGateway,
    private val adConsentManager: AdConsentGateway,
    loadDatasetOnInit: Boolean,
    private val delayVoteGateway: DelayVoteGateway = DelayVoteRepository(
        application,
        BuildConfig.DELAY_VOTE_API_BASE_URL
    ),
    private val routeHistoryStore: RouteHistoryStorage = InMemoryRouteHistoryStorage(),
    initialDataset: TransitDataset? = null,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val searchStateStore: SearchStateStorage = InMemorySearchStateStorage(),
    private val favoriteViaStore: FavoriteViaStorage = InMemoryFavoriteViaStorage(),
    internal val adManager: AdManager? = null,
    internal val houseAdController: HouseAdController? = null,
    internal val houseAdCooldownTracker: HouseAdCooldownTracker? = null,
    private val houseAdFallbackBridge: HouseAdFallbackBridge? = null
) : AndroidViewModel(application) {

    companion object {
        private fun createProductionDependencies(application: Application): ProductionDeps {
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
            return ProductionDeps(billing, adMgr, consentMgr, cooldownTracker, houseController, bridge)
        }
    }

    private data class ProductionDeps(
        val billing: BillingGateway,
        val adManager: AdManager,
        val consentManager: AdConsentManager,
        val cooldownTracker: HouseAdCooldownTracker,
        val houseController: HouseAdController,
        val bridge: HouseAdFallbackBridge
    )

    constructor(application: Application) : this(
        application = application,
        deps = createProductionDependencies(application)
    )

    private constructor(application: Application, deps: ProductionDeps) : this(
        application = application,
        commuterPassStore = CommuterPassStore(application),
        billingGateway = deps.billing,
        adConsentManager = deps.consentManager,
        loadDatasetOnInit = true,
        routeHistoryStore = RouteHistoryStore(application),
        searchStateStore = SearchStateStore(application),
        favoriteViaStore = FavoriteViaStore(application),
        adManager = deps.adManager,
        houseAdController = deps.houseController,
        houseAdCooldownTracker = deps.cooldownTracker,
        houseAdFallbackBridge = deps.bridge
    )

    private val _uiState: MutableStateFlow<ToeiPassUiState>
    val uiState: StateFlow<ToeiPassUiState>

    private var router: TransitRouter? = null
    private var searchJob: Job? = null
    private var delayStatusJob: Job? = null
    private var hasRestoredOrCustomizedStations: Boolean = false

    private val purchaseEventListener: PurchaseEventListener

    init {
        // キャッシュ済み課金権限を先に読み込み、同意済み・購入済みユーザーの初回描画で広告が発火しないようにする
        billingGateway.initialize()
        val initialEntitlement = billingGateway.currentEntitlementState()
        adConsentManager.setAdFree(initialEntitlement.isAdFree)
        val initialLocale = resolveCurrentLocale()
        val loadedHistory = routeHistoryStore.loadHistory()
        val savedState = searchStateStore.loadState()
        val loadedFavorites = favoriteViaStore.loadFavorites()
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
        hasRestoredOrCustomizedStations = initialStations.restoredFromStorage
        _uiState = MutableStateFlow(
            ToeiPassUiState(
                currentPage = SearchScreenPage.INPUT,
                fromStationId = initialStations.fromStationId,
                toStationId = initialStations.toStationId,
                viaStationIds = initialVia,
                favoriteViaStationIds = loadedFavorites,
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
                isDelayVoteConfigured = delayVoteGateway.isConfigured,
                delayStatusByLine = delayVoteGateway.getCachedStatusMap(),
                delayCooldownMinutesByLine = delayVoteGateway.getActiveCooldownMinutes(),
                searchHistory = loadedHistory
            )
        )
        uiState = _uiState.asStateFlow()
        purchaseEventListener = PurchaseEventListener { outcome ->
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
            val normalizedVia = RouteHistoryCodec.normalizeViaList(
                viaList = _uiState.value.viaStationIds,
                fromId = validatedStations.fromStationId,
                toId = validatedStations.toStationId,
                isValidStationId = { initialDataset.getStation(it) != null }
            )
            val normalizedFavorites = FavoriteViaCodec.normalize(
                entries = _uiState.value.favoriteViaStationIds,
                isValidStationId = { initialDataset.getStation(it) != null }
            )
            _uiState.update {
                it.copy(
                    isLoading = false,
                    dataset = initialDataset,
                    fromStationId = validatedStations.fromStationId,
                    toStationId = validatedStations.toStationId,
                    viaStationIds = normalizedVia,
                    favoriteViaStationIds = normalizedFavorites,
                    searchedFromStationId = validatedStations.fromStationId,
                    searchedToStationId = validatedStations.toStationId,
                    searchedViaStationIds = normalizedVia,
                    searchHistory = normalizedHistory
                )
            }
        } else if (loadDatasetOnInit) {
            loadDefaultDataset()
        }
    }

    private fun validateStationsAgainstDataset(
        dataset: TransitDataset,
        normalizedHistory: List<RouteHistoryEntry>
    ): InitialStationsResolution {
        val resolution = ToeiPassStatePersistence.validateStationsAgainstDataset(
            state = _uiState.value,
            hasRestoredOrCustomizedStations = hasRestoredOrCustomizedStations,
            dataset = dataset,
            normalizedHistory = normalizedHistory,
            locale = resolveCurrentLocale()
        )
        hasRestoredOrCustomizedStations = resolution.restoredFromStorage
        return resolution
    }

    private fun persistSearchState() {
        ToeiPassStatePersistence.saveSearchState(searchStateStore, _uiState.value)
    }

    private fun observeBillingAndConsent() {
        viewModelScope.launch {
            billingGateway.entitlementStateFlow().collect { entitlement ->
                adConsentManager.setAdFree(entitlement.isAdFree)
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
                val normalizedVia = RouteHistoryCodec.normalizeViaList(
                    viaList = _uiState.value.viaStationIds,
                    fromId = validatedStations.fromStationId,
                    toId = validatedStations.toStationId,
                    isValidStationId = { parsed.getStation(it) != null }
                )
                val normalizedFavorites = FavoriteViaCodec.normalize(
                    entries = _uiState.value.favoriteViaStationIds,
                    isValidStationId = { parsed.getStation(it) != null }
                )
                if (normalizedFavorites != _uiState.value.favoriteViaStationIds) {
                    favoriteViaStore.saveFavorites(normalizedFavorites)
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        dataset = parsed,
                        fromStationId = validatedStations.fromStationId,
                        toStationId = validatedStations.toStationId,
                        viaStationIds = normalizedVia,
                        favoriteViaStationIds = normalizedFavorites,
                        searchedFromStationId = validatedStations.fromStationId,
                        searchedToStationId = validatedStations.toStationId,
                        searchedViaStationIds = normalizedVia,
                        searchHistory = normalizedHistory
                    )
                }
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
        _uiState.update { state ->
            state.copy(
                fromStationId = stationId,
                viaStationIds = state.viaStationIds.filterNot { it == stationId }
            )
        }
        persistSearchState()
    }

    fun selectToStation(stationId: String) {
        _uiState.update { state ->
            state.copy(
                toStationId = stationId,
                viaStationIds = state.viaStationIds.filterNot { it == stationId }
            )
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
        }
    }

    fun setHomeAsDeparture(locale: Locale = resolveCurrentLocale()) {
        val homeId = DefaultPresets.defaultFromStationId(locale)
        _uiState.update { state ->
            state.copy(
                fromStationId = homeId,
                viaStationIds = state.viaStationIds.filterNot { it == homeId }
            )
        }
        persistSearchState()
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
            _uiState.update {
                it.copy(statusMessage = safeGetString(R.string.via_error_same_endpoint))
            }
            return
        }
        if (id in state.viaStationIds) return
        if (state.viaStationIds.size >= RouteHistoryCodec.MAX_VIA_STATIONS) {
            _uiState.update {
                it.copy(
                    statusMessage = safeGetString(
                        R.string.via_error_max_limit,
                        RouteHistoryCodec.MAX_VIA_STATIONS
                    )
                )
            }
            return
        }
        val ds = state.dataset
        if (ds != null && ds.getStation(id) == null) return
        val next = state.viaStationIds + id
        _uiState.update { it.copy(viaStationIds = next) }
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
            _uiState.update {
                it.copy(statusMessage = safeGetString(R.string.via_error_same_endpoint))
            }
            return
        }
        val ds = state.dataset
        if (ds != null && ds.getStation(id) == null) return
        val updated = state.viaStationIds.toMutableList().apply { set(index, id) }
        val normalized = RouteHistoryCodec.normalizeViaList(
            viaList = updated,
            fromId = state.fromStationId,
            toId = state.toStationId
        )
        _uiState.update { it.copy(viaStationIds = normalized) }
        persistSearchState()
    }

    fun removeViaStation(index: Int) {
        val state = _uiState.value
        if (index !in state.viaStationIds.indices) return
        val updated = state.viaStationIds.filterIndexed { i, _ -> i != index }
        _uiState.update { it.copy(viaStationIds = updated) }
        persistSearchState()
    }

    fun toggleFavoriteViaStation(stationId: String) {
        val ds = _uiState.value.dataset
        val updated = FavoriteViaCodec.toggleFavorite(
            current = _uiState.value.favoriteViaStationIds,
            stationId = stationId,
            isValidStationId = { id -> ds == null || ds.getStation(id) != null }
        )
        favoriteViaStore.saveFavorites(updated)
        _uiState.update { it.copy(favoriteViaStationIds = updated) }
    }

    fun removeFavoriteViaStation(stationId: String) {
        val ds = _uiState.value.dataset
        val updated = FavoriteViaCodec.removeFavorite(
            current = _uiState.value.favoriteViaStationIds,
            stationId = stationId,
            isValidStationId = { id -> ds == null || ds.getStation(id) != null }
        )
        favoriteViaStore.saveFavorites(updated)
        _uiState.update { it.copy(favoriteViaStationIds = updated) }
    }

    fun applyFavoriteViaStation(stationId: String) {
        val id = stationId.trim()
        if (id.isEmpty()) return
        val existingIndex = _uiState.value.viaStationIds.indexOf(id)
        if (existingIndex >= 0) {
            removeViaStation(existingIndex)
        } else {
            addViaStation(id)
        }
    }

    fun submitSearch() {
        val state = _uiState.value
        if (state.fromStationId == state.toStationId) {
            _uiState.update {
                it.copy(
                    routes = emptyList(),
                    activeRouteIndex = 0,
                    statusMessage = safeGetString(R.string.empty_same_station)
                )
            }
            return
        }
        runSearch(recordHistory = true, navigateToResults = true)
    }

    fun navigateBackToInput() {
        _uiState.update { it.copy(currentPage = SearchScreenPage.INPUT) }
    }

    fun applyQuickQuery(
        fromStationId: String,
        toStationId: String,
        viaStationIds: List<String> = emptyList()
    ) {
        hasRestoredOrCustomizedStations = true
        val ds = _uiState.value.dataset
        val cleanVia = RouteHistoryCodec.normalizeViaList(
            viaList = viaStationIds,
            fromId = fromStationId,
            toId = toStationId,
            isValidStationId = { id -> ds == null || ds.getStation(id) != null }
        )
        _uiState.update {
            it.copy(
                fromStationId = fromStationId,
                toStationId = toStationId,
                viaStationIds = cleanVia
            )
        }
        persistSearchState()
        runSearch(recordHistory = true, navigateToResults = true)
    }

    fun applyPreset(preset: PresetQuery) {
        applyQuickQuery(preset.fromStationId, preset.toStationId, preset.viaStationIds)
    }

    fun clearSearchHistory() {
        routeHistoryStore.clearHistory()
        _uiState.update { it.copy(searchHistory = emptyList()) }
    }

    fun setTime(hour: Int, minute: Int) {
        _uiState.update { it.copy(timeHour = hour, timeMinute = minute) }
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun setCurrentTime(triggerSearch: Boolean = true) {
        val cal = Calendar.getInstance()
        _uiState.update {
            it.copy(
                timeHour = cal.get(Calendar.HOUR_OF_DAY),
                timeMinute = cal.get(Calendar.MINUTE)
            )
        }
        if (triggerSearch && _uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun setTimeMode(mode: TimeMode) {
        _uiState.update { it.copy(timeMode = mode) }
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun setPassMode(mode: PassMode) {
        _uiState.update { it.copy(passMode = mode) }
        persistSearchState()
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun toggleUseCommuterPass(enabled: Boolean) {
        commuterPassStore.saveUseCommuterPass(enabled)
        _uiState.update { it.copy(useCommuterPass = enabled) }
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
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
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun toggleCommuterPassEnabled(passId: String, enabled: Boolean) {
        val updated = _uiState.value.commuterPasses.map {
            if (it.id == passId) it.copy(enabled = enabled) else it
        }
        commuterPassStore.savePasses(updated)
        _uiState.update { it.copy(commuterPasses = updated) }
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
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
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun toggleAccessibleTransfer(enabled: Boolean) {
        _uiState.update { it.copy(accessibleTransfer = enabled) }
        persistSearchState()
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun toggleIncludeToeiBus(enabled: Boolean) {
        _uiState.update { it.copy(includeToeiBus = enabled) }
        persistSearchState()
        if (_uiState.value.currentPage == SearchScreenPage.RESULTS) {
            runSearch(recordHistory = false, navigateToResults = false)
        }
    }

    fun selectRouteTab(index: Int) {
        _uiState.update { it.copy(activeRouteIndex = index) }
    }

    fun filterStations(query: String): List<Station> {
        return _uiState.value.dataset?.filterStations(query) ?: emptyList()
    }

    fun runSearch(
        recordHistory: Boolean = false,
        navigateToResults: Boolean = recordHistory
    ) {
        val currentRouter = router ?: return
        val state = _uiState.value
        val ds = state.dataset
        val cleanVias = RouteHistoryCodec.normalizeViaList(
            viaList = state.viaStationIds,
            fromId = state.fromStationId,
            toId = state.toStationId,
            isValidStationId = { id -> ds == null || ds.getStation(id) != null }
        )
        if (state.fromStationId == state.toStationId) {
            _uiState.update {
                it.copy(
                    routes = emptyList(),
                    activeRouteIndex = 0,
                    isSearching = false,
                    currentPage = if (navigateToResults) SearchScreenPage.RESULTS else it.currentPage,
                    searchedFromStationId = state.fromStationId,
                    searchedToStationId = state.toStationId,
                    searchedViaStationIds = cleanVias
                )
            }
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
            _uiState.update {
                it.copy(
                    isSearching = true,
                    currentPage = if (navigateToResults) SearchScreenPage.RESULTS else it.currentPage,
                    searchedFromStationId = state.fromStationId,
                    searchedToStationId = state.toStationId,
                    searchedViaStationIds = cleanVias
                )
            }
            val results = withContext(computeDispatcher) {
                currentRouter.searchRoutesThrough(
                    fromId = state.fromStationId,
                    toId = state.toStationId,
                    viaStationIds = cleanVias,
                    options = options
                )
            }
            val updatedHistory = if (recordHistory && results.isNotEmpty()) {
                hasRestoredOrCustomizedStations = true
                persistSearchState()
                val next = RouteHistoryCodec.recordSearch(
                    current = _uiState.value.searchHistory,
                    fromStationId = state.fromStationId,
                    toStationId = state.toStationId,
                    viaStationIds = cleanVias,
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
        houseAdFallbackBridge?.destroy()
        adConsentManager.destroy()
        billingGateway.removePurchaseEventListener(purchaseEventListener)
        billingGateway.destroy()
        super.onCleared()
    }
}
