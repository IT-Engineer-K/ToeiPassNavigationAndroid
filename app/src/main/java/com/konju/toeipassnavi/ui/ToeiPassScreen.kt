package com.konju.toeipassnavi.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.ui.theme.SlateBg
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import java.util.Locale

private enum class StationPickerTarget {
    FROM, TO
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToeiPassScreen(viewModel: ToeiPassViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val activity = remember(context) { context.findActivity() }
    val snackbarHostState = remember { SnackbarHostState() }

    var pickerTarget by remember { mutableStateOf<StationPickerTarget?>(null) }
    var showCommuterPassSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(locale) {
        viewModel.syncDefaultStationsForLocale(locale)
    }

    LaunchedEffect(activity, state.entitlement.isAdFree) {
        if (activity != null && !state.entitlement.isAdFree) {
            viewModel.gatherConsentAndInitAds(activity)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        containerColor = SlateBg,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (state.shouldShowBannerAds) {
                AdBannerBar(onOpenRemoveAds = { showSettingsSheet = true })
            }
        }
    ) { innerPadding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = ToeiGreen)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.loading_transit_data),
                        color = SlateMuted,
                        fontSize = 14.sp
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp)
            ) {
                AppHeader(
                    passMode = state.passMode,
                    onOpenSettings = { showSettingsSheet = true }
                )

                SearchFormCard(
                    state = state,
                    locale = locale,
                    onPickFrom = { pickerTarget = StationPickerTarget.FROM },
                    onPickTo = { pickerTarget = StationPickerTarget.TO },
                    onHomeClick = { viewModel.setHomeAsDeparture(locale) },
                    onSwapClick = { viewModel.swapStations() },
                    onPickTime = {
                        TimePickerDialog(
                            context,
                            { _, hourOfDay, minute -> viewModel.setTime(hourOfDay, minute) },
                            state.timeHour,
                            state.timeMinute,
                            true
                        ).show()
                    },
                    onNowClick = { viewModel.setCurrentTime() },
                    onTimeModeChange = { viewModel.setTimeMode(it) },
                    onPassModeChange = { viewModel.setPassMode(it) },
                    onToggleCommuterPass = { viewModel.toggleUseCommuterPass(it) },
                    onOpenCommuterPassSheet = { showCommuterPassSheet = true },
                    onToggleAccessible = { viewModel.toggleAccessibleTransfer(it) },
                    onToggleBus = { viewModel.toggleIncludeToeiBus(it) },
                    onSearchClick = { viewModel.runSearch(recordHistory = true) }
                )

                PresetSection(
                    dataset = state.dataset,
                    searchHistory = state.searchHistory,
                    locale = locale,
                    onSelectQuery = { fromId, toId -> viewModel.applyQuickQuery(fromId, toId) },
                    onClearHistory = { viewModel.clearSearchHistory() }
                )

                if (state.isSearching) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = ToeiGreen, modifier = Modifier.size(28.dp))
                    }
                } else if (state.fromStationId == state.toStationId) {
                    EmptyMessageCard(stringResource(R.string.empty_same_station))
                } else if (state.routes.isEmpty()) {
                    EmptyMessageCard(stringResource(R.string.empty_no_routes))
                } else {
                    RouteTabsRow(
                        routes = state.routes,
                        activeIndex = state.activeRouteIndex,
                        onSelectTab = { viewModel.selectRouteTab(it) }
                    )

                    val activeRoute = state.activeRoute
                    val dataset = state.dataset
                    if (activeRoute != null && dataset != null) {
                        RouteDetailCard(
                            route = activeRoute,
                            dataset = dataset,
                            locale = locale,
                            isDelayVoteConfigured = state.isDelayVoteConfigured,
                            delayStatusByLine = state.delayStatusByLine,
                            delayCooldownMinutesByLine = state.delayCooldownMinutesByLine,
                            votingLineIds = state.votingLineIds,
                            onSubmitDelayVote = { lineId, status -> viewModel.submitDelayVote(lineId, status) }
                        )
                    }
                }
            }
        }
    }

    val currentTarget = pickerTarget
    if (currentTarget != null && state.dataset != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { pickerTarget = null },
            sheetState = sheetState,
            containerColor = Color.White
        ) {
            StationPickerSheetContent(
                title = stringResource(
                    if (currentTarget == StationPickerTarget.FROM) {
                        R.string.picker_from_title
                    } else {
                        R.string.picker_to_title
                    }
                ),
                locale = locale,
                filterStations = { query -> viewModel.filterStations(query) },
                onSelect = { station ->
                    if (currentTarget == StationPickerTarget.FROM) {
                        viewModel.selectFromStation(station.id)
                    } else {
                        viewModel.selectToStation(station.id)
                    }
                    pickerTarget = null
                }
            )
        }
    }

    val activeDataset = state.dataset
    if (showCommuterPassSheet && activeDataset != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCommuterPassSheet = false },
            sheetState = sheetState,
            containerColor = Color.White
        ) {
            CommuterPassSheetContent(
                dataset = activeDataset,
                locale = locale,
                passes = state.commuterPasses,
                defaultFromStationId = state.fromStationId,
                filterStations = { query -> viewModel.filterStations(query) },
                findCandidates = { fromId, toId, viaIds ->
                    viewModel.findCommuterPassCandidates(fromId, toId, viaIds)
                },
                onAddPass = { fromId, toId, route, viaIds ->
                    viewModel.addCommuterPass(fromId, toId, route, viaIds)
                },
                onTogglePass = { passId, enabled -> viewModel.toggleCommuterPassEnabled(passId, enabled) },
                onRemovePass = { passId -> viewModel.removeCommuterPass(passId) },
                onClose = { showCommuterPassSheet = false }
            )
        }
    }

    if (showSettingsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = sheetState,
            containerColor = Color.White
        ) {
            SettingsAndBillingSheetContent(
                state = state,
                onPurchaseRemoveAds = {
                    if (activity != null) {
                        viewModel.purchaseRemoveAds(activity)
                    }
                },
                onRestorePurchases = { viewModel.restorePurchases() },
                onShowPrivacyOptions = {
                    if (activity != null) {
                        viewModel.showPrivacyOptions(activity)
                    }
                },
                onClose = { showSettingsSheet = false }
            )
        }
    }
}

@Composable
private fun EmptyMessageCard(message: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Text(
            text = message,
            color = SlateMuted,
            fontSize = 14.sp,
            modifier = Modifier.padding(20.dp)
        )
    }
}
