package com.konju.toeipassnavi.ui

import android.app.Application
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.ads.AdConsentState
import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.Edge
import com.konju.toeipassnavi.engine.InMemoryRouteHistoryStorage
import com.konju.toeipassnavi.engine.InMemorySearchStateStorage
import com.konju.toeipassnavi.engine.Operator
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.RouteHistoryEntry
import com.konju.toeipassnavi.engine.SavedSearchState
import com.konju.toeipassnavi.engine.SearchStateCodec
import com.konju.toeipassnavi.engine.Station
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLine
import io.github.itengineerk.billing.core.EntitlementState
import io.github.itengineerk.billing.core.FakeBillingGateway
import io.github.itengineerk.billing.core.InMemoryEntitlementStore
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToeiPassViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val catalog = createTestBillingCatalog()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun consentedAdFreeUserNeverShowsBannerAdsEvenOnFirstFrame() = runTest(testDispatcher) {
        val cachedAdFree = EntitlementState(
            activeProductIds = setOf(BuildConfig.REMOVE_ADS_PRODUCT_ID),
            isAdFree = true,
            lastSyncedEpochMs = 1000L
        )
        val fakeBilling = FakeBillingGateway(
            catalog = catalog,
            store = InMemoryEntitlementStore(cachedAdFree)
        ).apply {
            setOnline(false)
        }
        val recordingBilling = RecordingBillingGateway(fakeBilling)
        val consentedGateway = FakeAdConsentGateway(
            AdConsentState(canRequestAds = true, isPrivacyOptionsRequired = true)
        )

        val viewModel = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = recordingBilling,
            adConsentManager = consentedGateway,
            loadDatasetOnInit = false
        )

        val initIdx = recordingBilling.events.indexOf("initialize")
        val snapshotIdx = recordingBilling.events.indexOf("currentEntitlementState")
        assertTrue(initIdx in 0 until snapshotIdx)

        val initialState = viewModel.uiState.value
        assertTrue(initialState.entitlement.isAdFree)
        assertTrue(initialState.consentState.canRequestAds)
        assertFalse(initialState.shouldShowBannerAds)

        val observedShowBanner = mutableListOf<Boolean>()
        val collectJob = launch {
            viewModel.uiState.collect { observedShowBanner.add(it.shouldShowBannerAds) }
        }
        advanceUntilIdle()
        collectJob.cancel()

        val observeIdx = recordingBilling.events.indexOf("observeEntitlementState")
        assertTrue(snapshotIdx < observeIdx)
        assertTrue(observedShowBanner.isNotEmpty())
        assertEquals(listOf(false), observedShowBanner.distinct())
    }

    @Test
    fun consentedNonAdFreeUserShowsBannerUntilPurchased() = runTest(testDispatcher) {
        val fakeBilling = FakeBillingGateway(
            catalog = catalog,
            store = InMemoryEntitlementStore()
        )
        val consentGateway = FakeAdConsentGateway(
            AdConsentState(canRequestAds = false, isPrivacyOptionsRequired = false)
        )

        val viewModel = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = fakeBilling,
            adConsentManager = consentGateway,
            loadDatasetOnInit = false
        )

        assertFalse(viewModel.uiState.value.shouldShowBannerAds)

        consentGateway.emitState(AdConsentState(canRequestAds = true, isPrivacyOptionsRequired = false))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.shouldShowBannerAds)

        fakeBilling.simulatePurchaseSuccess(BuildConfig.REMOVE_ADS_PRODUCT_ID)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.shouldShowBannerAds)
    }

    @Test
    fun syncDefaultStationsForLocaleSwitchesUntouchedDefaultsOnly() = runTest(testDispatcher) {
        val fakeBilling = FakeBillingGateway(
            catalog = catalog,
            store = InMemoryEntitlementStore()
        )
        val consentGateway = FakeAdConsentGateway(AdConsentState())

        val viewModel = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = fakeBilling,
            adConsentManager = consentGateway,
            loadDatasetOnInit = false
        )

        viewModel.selectFromStation(DefaultPresets.DEFAULT_FROM_STATION_ID)
        viewModel.selectToStation(DefaultPresets.DEFAULT_TO_STATION_ID)
        viewModel.syncDefaultStationsForLocale(Locale.ENGLISH)
        assertEquals(DefaultPresets.INBOUND_DEFAULT_FROM_STATION_ID, viewModel.uiState.value.fromStationId)
        assertEquals(DefaultPresets.INBOUND_DEFAULT_TO_STATION_ID, viewModel.uiState.value.toStationId)

        viewModel.syncDefaultStationsForLocale(Locale.JAPANESE)
        assertEquals(DefaultPresets.DEFAULT_FROM_STATION_ID, viewModel.uiState.value.fromStationId)
        assertEquals(DefaultPresets.DEFAULT_TO_STATION_ID, viewModel.uiState.value.toStationId)

        viewModel.selectFromStation("shibuya")
        viewModel.selectToStation("haneda_airport")
        viewModel.syncDefaultStationsForLocale(Locale.ENGLISH)
        assertEquals("shibuya", viewModel.uiState.value.fromStationId)
        assertEquals("haneda_airport", viewModel.uiState.value.toStationId)
    }

    @Test
    fun searchHistoryRecordsOnlyExplicitUserSearchesAndClearsCleanly() = runTest(testDispatcher) {
        val dataset = TransitDataset(
            updatedAt = "2026-12-21",
            operators = mapOf(
                "JR" to Operator(id = "JR", name = "JR東日本", isFreeWithToeiPass = false, badgeColor = "#16A34A", flatFare = 200)
            ),
            lines = mapOf(
                "JR_CHUO" to TransitLine(id = "JR_CHUO", name = "JR中央線", operatorId = "JR", color = "#F97316", code = "JC")
            ),
            stations = listOf(
                Station(id = "musashi_koganei", name = "武蔵小金井"),
                Station(id = "shinjuku", name = "新宿"),
                Station(id = "roppongi", name = "六本木")
            ),
            edges = listOf(
                Edge("musashi_koganei", "shinjuku", "JR_CHUO", 22, 16.0),
                Edge("shinjuku", "roppongi", "JR_CHUO", 10, 5.0)
            )
        )
        val historyStore = InMemoryRouteHistoryStorage()
        val searchStateStore = InMemorySearchStateStorage()
        val viewModel = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            routeHistoryStore = historyStore,
            initialDataset = dataset,
            computeDispatcher = testDispatcher,
            searchStateStore = searchStateStore
        )

        viewModel.runSearch(recordHistory = false)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.searchHistory.isEmpty())

        viewModel.selectFromStation("shinjuku")
        advanceUntilIdle()
        assertTrue("selectFromStation must not pollute searchHistory", viewModel.uiState.value.searchHistory.isEmpty())

        viewModel.selectToStation("roppongi")
        advanceUntilIdle()
        assertTrue("selectToStation must not pollute searchHistory", viewModel.uiState.value.searchHistory.isEmpty())

        viewModel.runSearch(recordHistory = true)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchHistory.size)
        assertEquals("shinjuku" to "roppongi", viewModel.uiState.value.searchHistory[0].fromStationId to viewModel.uiState.value.searchHistory[0].toStationId)

        viewModel.applyQuickQuery("musashi_koganei", "roppongi")
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.searchHistory.size)
        assertEquals("musashi_koganei" to "roppongi", viewModel.uiState.value.searchHistory[0].fromStationId to viewModel.uiState.value.searchHistory[0].toStationId)

        val saved = searchStateStore.loadState()
        assertEquals("musashi_koganei", saved.fromStationId)
        assertEquals("roppongi", saved.toStationId)

        viewModel.clearSearchHistory()
        assertTrue(viewModel.uiState.value.searchHistory.isEmpty())
        assertTrue(historyStore.loadHistory().isEmpty())
    }

    @Test
    fun restoresSavedSearchStateOrHistoryOnBootAndProtectsLocaleSync() = runTest(testDispatcher) {
        val dataset = TransitDataset(
            updatedAt = "2026-12-24",
            operators = mapOf(
                "JR" to Operator(id = "JR", name = "JR東日本", isFreeWithToeiPass = false, badgeColor = "#16A34A", flatFare = 200)
            ),
            lines = mapOf(
                "JR_CHUO" to TransitLine(id = "JR_CHUO", name = "JR中央線", operatorId = "JR", color = "#F97316", code = "JC")
            ),
            stations = listOf(
                Station(id = "musashi_koganei", name = "武蔵小金井"),
                Station(id = "shinjuku", name = "新宿"),
                Station(id = "roppongi", name = "六本木"),
                Station(id = "tokyo", name = "東京")
            ),
            edges = listOf(
                Edge("musashi_koganei", "shinjuku", "JR_CHUO", 22, 16.0),
                Edge("shinjuku", "roppongi", "JR_CHUO", 10, 5.0),
                Edge("shinjuku", "tokyo", "JR_CHUO", 14, 10.0)
            )
        )

        val savedStore = InMemorySearchStateStorage(
            SavedSearchState(
                fromStationId = "tokyo",
                toStationId = "shinjuku",
                passMode = PassMode.NONE,
                accessibleTransfer = false,
                includeToeiBus = false
            )
        )
        val restoredVm = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            initialDataset = dataset,
            computeDispatcher = testDispatcher,
            searchStateStore = savedStore
        )
        assertEquals("tokyo", restoredVm.uiState.value.fromStationId)
        assertEquals("shinjuku", restoredVm.uiState.value.toStationId)
        assertEquals(PassMode.NONE, restoredVm.uiState.value.passMode)
        assertFalse(restoredVm.uiState.value.accessibleTransfer)
        assertFalse(restoredVm.uiState.value.includeToeiBus)
        val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        assertTrue(
            "Boot time must reflect current hour ($nowHour), got ${restoredVm.uiState.value.timeHour}",
            kotlin.math.abs(restoredVm.uiState.value.timeHour - nowHour) <= 1 ||
                (nowHour == 0 && restoredVm.uiState.value.timeHour == 23) ||
                (nowHour == 23 && restoredVm.uiState.value.timeHour == 0)
        )

        val historyOnlyStore = InMemoryRouteHistoryStorage(
            listOf(RouteHistoryEntry("musashi_koganei", DefaultPresets.DEFAULT_TO_STATION_ID, 5000L))
        )
        val historyVm = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            routeHistoryStore = historyOnlyStore,
            initialDataset = dataset,
            computeDispatcher = testDispatcher,
            searchStateStore = InMemorySearchStateStorage()
        )
        assertEquals("musashi_koganei", historyVm.uiState.value.fromStationId)
        assertEquals(DefaultPresets.DEFAULT_TO_STATION_ID, historyVm.uiState.value.toStationId)
        historyVm.syncDefaultStationsForLocale(Locale.ENGLISH)
        assertEquals("musashi_koganei", historyVm.uiState.value.fromStationId)
        assertEquals(DefaultPresets.DEFAULT_TO_STATION_ID, historyVm.uiState.value.toStationId)

        val invalidSavedStore = InMemorySearchStateStorage(
            SavedSearchState(fromStationId = "deleted_station", toStationId = "tokyo")
        )
        val fallbackVm = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            initialDataset = dataset,
            computeDispatcher = testDispatcher,
            searchStateStore = invalidSavedStore
        )
        assertEquals(DefaultPresets.DEFAULT_FROM_STATION_ID, fallbackVm.uiState.value.fromStationId)
        assertEquals("tokyo", fallbackVm.uiState.value.toStationId)

        val legacyTstState = SearchStateCodec.decode(
            """{"from":"tokyo","to":"shinjuku","passMode":"TOKYO_SUBWAY_TICKET","accessibleTransfer":false}"""
        )
        val legacyTstVm = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            initialDataset = dataset,
            computeDispatcher = testDispatcher,
            searchStateStore = InMemorySearchStateStorage(legacyTstState)
        )
        assertEquals("tokyo", legacyTstVm.uiState.value.fromStationId)
        assertEquals("shinjuku", legacyTstVm.uiState.value.toStationId)
        assertEquals(PassMode.TOEI_FREE_PASS, legacyTstVm.uiState.value.passMode)
        assertFalse(legacyTstVm.uiState.value.accessibleTransfer)
    }
}
