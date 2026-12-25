package com.konju.toeipassnavi.ui

import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateBg
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import io.github.itengineerk.billing.compose.rememberEntitlementState
import java.util.Locale

private sealed interface StationPickerTarget {
    data object From : StationPickerTarget
    data object To : StationPickerTarget
    data class Via(val index: Int) : StationPickerTarget
    data object AddVia : StationPickerTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToeiPassScreen(viewModel: ToeiPassViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val liveEntitlement by rememberEntitlementState(viewModel.billingGateway)
    val effectiveIsAdFree = state.entitlement.isAdFree || liveEntitlement.isAdFree
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val activity = remember(context) { context.findActivity() }
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollState = rememberScrollState()

    var pickerTarget by remember { mutableStateOf<StationPickerTarget?>(null) }
    var showCommuterPassSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var savedListScroll by rememberSaveable { mutableIntStateOf(0) }

    BackHandler(enabled = state.currentPage == SearchScreenPage.RESULTS) {
        if (state.resultViewMode == ResultViewMode.DETAIL) {
            viewModel.navigateBackToRouteList()
        } else {
            viewModel.navigateBackToInput()
        }
    }

    LaunchedEffect(locale) {
        viewModel.syncDefaultStationsForLocale(locale)
    }

    LaunchedEffect(state.currentPage) {
        savedListScroll = 0
        scrollState.scrollTo(0)
    }

    LaunchedEffect(state.resultViewMode) {
        if (state.currentPage == SearchScreenPage.RESULTS) {
            if (state.resultViewMode == ResultViewMode.DETAIL) {
                savedListScroll = scrollState.value
                scrollState.scrollTo(0)
            } else {
                scrollState.scrollTo(savedListScroll)
            }
        }
    }

    LaunchedEffect(activity, effectiveIsAdFree) {
        if (activity != null && !effectiveIsAdFree) {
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
            if (state.shouldShowBannerAds && !effectiveIsAdFree) {
                AdBannerBar(
                    adManager = viewModel.adManager,
                    houseAdController = viewModel.houseAdController,
                    cooldownTracker = viewModel.houseAdCooldownTracker,
                    locale = locale,
                    onOpenRemoveAds = { showSettingsSheet = true }
                )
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
                    .verticalScroll(scrollState)
                    .padding(bottom = 24.dp)
            ) {
                AppHeader(
                    passMode = state.passMode,
                    onOpenSettings = { showSettingsSheet = true }
                )

                if (state.currentPage == SearchScreenPage.INPUT) {
                    SearchFormCard(
                        state = state,
                        locale = locale,
                        onPickFrom = { pickerTarget = StationPickerTarget.From },
                        onPickTo = { pickerTarget = StationPickerTarget.To },
                        onPickVia = { idx -> pickerTarget = StationPickerTarget.Via(idx) },
                        onAddVia = { pickerTarget = StationPickerTarget.AddVia },
                        onRemoveVia = { idx -> viewModel.removeViaStation(idx) },
                        onToggleFavoriteVia = { id -> viewModel.toggleFavoriteViaStation(id) },
                        onApplyFavoriteVia = { id -> viewModel.applyFavoriteViaStation(id) },
                        onRemoveFavoriteVia = { id -> viewModel.removeFavoriteViaStation(id) },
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
                        onSearchClick = { viewModel.submitSearch() }
                    )

                    PresetSection(
                        dataset = state.dataset,
                        searchHistory = state.searchHistory,
                        locale = locale,
                        onSelectQuery = { fromId, toId, viaIds ->
                            viewModel.applyQuickQuery(fromId, toId, viaIds)
                        },
                        onClearHistory = { viewModel.clearSearchHistory() }
                    )
                } else {
                    SearchResultPage(
                        state = state,
                        locale = locale,
                        onBackToInput = { viewModel.navigateBackToInput() },
                        onBackToList = { viewModel.navigateBackToRouteList() },
                        onSelectSortOption = { viewModel.selectSortOption(it) },
                        onSelectRouteTab = { viewModel.openRouteDetail(it) },
                        onSubmitDelayVote = { lineId, status -> viewModel.submitDelayVote(lineId, status) }
                    )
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
                    when (currentTarget) {
                        StationPickerTarget.From -> R.string.picker_from_title
                        StationPickerTarget.To -> R.string.picker_to_title
                        is StationPickerTarget.Via, StationPickerTarget.AddVia -> R.string.picker_via_title
                    }
                ),
                locale = locale,
                filterStations = { query -> viewModel.filterStations(query) },
                onSelect = { station ->
                    when (currentTarget) {
                        StationPickerTarget.From -> viewModel.selectFromStation(station.id)
                        StationPickerTarget.To -> viewModel.selectToStation(station.id)
                        is StationPickerTarget.Via -> viewModel.updateViaStation(currentTarget.index, station.id)
                        StationPickerTarget.AddVia -> viewModel.addViaStation(station.id)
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
