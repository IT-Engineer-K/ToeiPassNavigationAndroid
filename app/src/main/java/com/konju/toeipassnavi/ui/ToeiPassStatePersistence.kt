package com.konju.toeipassnavi.ui

import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.RouteHistoryCodec
import com.konju.toeipassnavi.engine.RouteHistoryEntry
import com.konju.toeipassnavi.engine.SavedSearchState
import com.konju.toeipassnavi.engine.SearchStateStorage
import com.konju.toeipassnavi.engine.TransitDataset
import java.util.Locale

internal data class InitialStationsResolution(
    val fromStationId: String,
    val toStationId: String,
    val restoredFromStorage: Boolean
)

internal object ToeiPassStatePersistence {

    fun resolveInitialStations(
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

    fun validateStationsAgainstDataset(
        state: ToeiPassUiState,
        hasRestoredOrCustomizedStations: Boolean,
        dataset: TransitDataset,
        normalizedHistory: List<RouteHistoryEntry>,
        locale: Locale
    ): InitialStationsResolution {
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
            return InitialStationsResolution(
                latest.fromStationId,
                latest.toStationId,
                restoredFromStorage = true
            )
        }
        val defaultFrom = DefaultPresets.defaultFromStationId(locale)
        val defaultTo = DefaultPresets.defaultToStationId(locale)
        val resolvedFrom = if (currentFromValid) state.fromStationId else defaultFrom
        val resolvedTo = if (currentToValid) state.toStationId else defaultTo
        return if (resolvedFrom != resolvedTo) {
            InitialStationsResolution(resolvedFrom, resolvedTo, restoredFromStorage = hasRestoredOrCustomizedStations)
        } else {
            InitialStationsResolution(defaultFrom, defaultTo, restoredFromStorage = false)
        }
    }

    fun saveSearchState(searchStateStore: SearchStateStorage, state: ToeiPassUiState) {
        val previous = searchStateStore.loadState()
        val hasValidPair = state.fromStationId.isNotBlank() &&
            state.toStationId.isNotBlank() &&
            state.fromStationId != state.toStationId
        val cleanVia = RouteHistoryCodec.normalizeViaList(
            viaList = state.viaStationIds,
            fromId = if (hasValidPair) state.fromStationId else previous.fromStationId.orEmpty(),
            toId = if (hasValidPair) state.toStationId else previous.toStationId.orEmpty()
        )
        searchStateStore.saveState(
            SavedSearchState(
                fromStationId = if (hasValidPair) state.fromStationId else previous.fromStationId,
                toStationId = if (hasValidPair) state.toStationId else previous.toStationId,
                passMode = state.passMode,
                accessibleTransfer = state.accessibleTransfer,
                includeToeiBus = state.includeToeiBus,
                viaStationIds = cleanVia
            )
        )
    }
}
