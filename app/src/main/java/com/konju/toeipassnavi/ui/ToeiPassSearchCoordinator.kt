package com.konju.toeipassnavi.ui

import android.app.Application
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.RouteHistoryCodec
import com.konju.toeipassnavi.engine.RouteHistoryStorage
import com.konju.toeipassnavi.engine.RouteResult
import com.konju.toeipassnavi.engine.RouteSortOption
import com.konju.toeipassnavi.engine.SearchOptions
import com.konju.toeipassnavi.engine.SearchStateStorage
import com.konju.toeipassnavi.engine.TransitDataParser
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitMultiRouteFinder
import com.konju.toeipassnavi.engine.TransitRouter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * データセット読込・経路検索ジョブ管理・履歴保存を担当する ViewModel 補助クラス。
 */
internal class ToeiPassSearchCoordinator(
    private val application: Application,
    private val routeHistoryStore: RouteHistoryStorage,
    private val searchStateStore: SearchStateStorage,
    private val computeDispatcher: CoroutineDispatcher,
    private val uiState: MutableStateFlow<ToeiPassUiState>,
    private val scope: CoroutineScope,
    private val resolveLocale: () -> Locale
) {
    private var router: TransitRouter? = null
    private var multiRouteFinder: TransitMultiRouteFinder? = null
    private var searchJob: Job? = null
    var hasRestoredOrCustomizedStations: Boolean = false

    fun applyLoadedDataset(dataset: TransitDataset, persistNormalized: Boolean) {
        val builtRouter = TransitRouter(dataset)
        router = builtRouter
        multiRouteFinder = TransitMultiRouteFinder(dataset, builtRouter)
        val normalizedHistory = RouteHistoryCodec.normalizeEntries(
            entries = uiState.value.searchHistory,
            isValidStationId = { dataset.getStation(it) != null }
        )
        if (persistNormalized && normalizedHistory != uiState.value.searchHistory) {
            routeHistoryStore.saveHistory(normalizedHistory)
        }
        val resolution = ToeiPassStatePersistence.validateStationsAgainstDataset(
            state = uiState.value,
            hasRestoredOrCustomizedStations = hasRestoredOrCustomizedStations,
            dataset = dataset,
            normalizedHistory = normalizedHistory,
            locale = resolveLocale()
        )
        hasRestoredOrCustomizedStations = resolution.restoredFromStorage
        val normalizedVia = RouteHistoryCodec.normalizeViaList(
            viaList = uiState.value.viaStationIds,
            fromId = resolution.fromStationId,
            toId = resolution.toStationId,
            isValidStationId = { dataset.getStation(it) != null }
        )
        uiState.update {
            it.copy(
                isLoading = false,
                dataset = dataset,
                fromStationId = resolution.fromStationId,
                toStationId = resolution.toStationId,
                viaStationIds = normalizedVia,
                searchedFromStationId = resolution.fromStationId,
                searchedToStationId = resolution.toStationId,
                searchedViaStationIds = normalizedVia,
                searchHistory = normalizedHistory
            )
        }
    }

    fun loadDefaultDataset() {
        scope.launch {
            uiState.update { it.copy(isLoading = true, statusMessage = null) }
            try {
                val jsonText = withContext(Dispatchers.IO) {
                    application.assets
                        .open("transit-data.json")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                }
                val parsed = withContext(computeDispatcher) { TransitDataParser.parse(jsonText) }
                applyLoadedDataset(parsed, persistNormalized = true)
            } catch (e: Exception) {
                uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = application.getString(R.string.error_load_data, e.localizedMessage ?: "")
                    )
                }
            }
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
                passMode = com.konju.toeipassnavi.engine.PassMode.NONE,
                useCommuterPass = false,
                includeToeiBus = true
            )
        )
    }

    fun runSearch(recordHistory: Boolean = false, navigateToResults: Boolean = recordHistory) {
        val currentFinder = multiRouteFinder ?: return
        val state = uiState.value
        val ds = state.dataset
        val effectiveSort = if (navigateToResults) RouteSortOption.CHEAPEST else state.sortOption
        val cleanVias = RouteHistoryCodec.normalizeViaList(
            viaList = state.viaStationIds,
            fromId = state.fromStationId,
            toId = state.toStationId,
            isValidStationId = { id -> ds == null || ds.getStation(id) != null }
        )
        if (state.fromStationId == state.toStationId) {
            uiState.update {
                it.copy(
                    routes = emptyList(),
                    activeRouteIndex = 0,
                    resultViewMode = if (navigateToResults) ResultViewMode.LIST else it.resultViewMode,
                    sortOption = effectiveSort,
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
        searchJob = scope.launch {
            uiState.update {
                it.copy(
                    isSearching = true,
                    currentPage = if (navigateToResults) SearchScreenPage.RESULTS else it.currentPage,
                    resultViewMode = if (navigateToResults) ResultViewMode.LIST else it.resultViewMode,
                    sortOption = effectiveSort,
                    searchedFromStationId = state.fromStationId,
                    searchedToStationId = state.toStationId,
                    searchedViaStationIds = cleanVias
                )
            }
            val results = withContext(computeDispatcher) {
                currentFinder.searchRoutesList(
                    fromId = state.fromStationId,
                    toId = state.toStationId,
                    viaStationIds = cleanVias,
                    options = options,
                    sortBy = effectiveSort
                )
            }
            val updatedHistory = if (recordHistory && results.isNotEmpty()) {
                hasRestoredOrCustomizedStations = true
                ToeiPassStatePersistence.saveSearchState(searchStateStore, uiState.value)
                val next = RouteHistoryCodec.recordSearch(
                    current = uiState.value.searchHistory,
                    fromStationId = state.fromStationId,
                    toStationId = state.toStationId,
                    viaStationIds = cleanVias,
                    isValidStationId = { id: String -> ds == null || ds.getStation(id) != null }
                )
                routeHistoryStore.saveHistory(next)
                next
            } else {
                uiState.value.searchHistory
            }
            uiState.update {
                it.copy(routes = results, activeRouteIndex = 0, isSearching = false, searchHistory = updatedHistory)
            }
        }
    }
}
