package com.konju.toeipassnavi.ui

import android.app.Activity
import android.app.Application
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.ads.AdConsentGateway
import com.konju.toeipassnavi.ads.AdConsentState
import com.konju.toeipassnavi.billing.BillingCatalog
import com.konju.toeipassnavi.billing.BillingGateway
import com.konju.toeipassnavi.billing.EntitlementState
import com.konju.toeipassnavi.billing.FakeBillingGateway
import com.konju.toeipassnavi.billing.InMemoryEntitlementStore
import com.konju.toeipassnavi.billing.ProductSpec
import com.konju.toeipassnavi.delay.DelayLineInfo
import com.konju.toeipassnavi.delay.DelayStatusSnapshot
import com.konju.toeipassnavi.delay.DelayVoteGateway
import com.konju.toeipassnavi.delay.DelayVoteStatus
import com.konju.toeipassnavi.delay.DelayVoteSubmitResult
import com.konju.toeipassnavi.engine.CommuterPass
import com.konju.toeipassnavi.engine.CommuterPassStorage
import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.Edge
import com.konju.toeipassnavi.engine.InMemoryRouteHistoryStorage
import com.konju.toeipassnavi.engine.Operator
import com.konju.toeipassnavi.engine.Station
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class ToeiPassViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private val catalog = BillingCatalog.of(
        ProductSpec.oneTimeNonConsumable(
            productId = BuildConfig.REMOVE_ADS_PRODUCT_ID,
            grantsAdFree = true
        )
    )

    private class FakeCommuterPassStorage : CommuterPassStorage {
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

    private class FakeAdConsentGateway(initialState: AdConsentState) : AdConsentGateway {
        private val _state = MutableStateFlow(initialState)
        override val state: StateFlow<AdConsentState> = _state.asStateFlow()

        override fun gatherConsentIfNeeded(activity: Activity, isAdFree: Boolean) = Unit
        override fun showPrivacyOptionsForm(activity: Activity, isAdFree: Boolean) = Unit

        fun emitState(next: AdConsentState) {
            _state.value = next
        }
    }

    private class RecordingBillingGateway(
        private val delegate: FakeBillingGateway
    ) : BillingGateway by delegate {
        val events = mutableListOf<String>()

        override fun initialize() {
            events.add("initialize")
            delegate.initialize()
        }

        override fun currentEntitlementState(): EntitlementState {
            events.add("currentEntitlementState")
            return delegate.currentEntitlementState()
        }

        override fun addPurchaseEventListener(listener: (com.konju.toeipassnavi.billing.BillingOutcome<EntitlementState>) -> Unit) {
            events.add("addPurchaseEventListener")
            delegate.addPurchaseEventListener(listener)
        }

        override val entitlementState: StateFlow<EntitlementState>
            get() {
                events.add("observeEntitlementState")
                return delegate.entitlementState
            }
    }

    private class FakeDelayVoteGateway(
        override val isConfigured: Boolean
    ) : DelayVoteGateway {
        var fetchCount = 0
        var submitCount = 0
        var statusMap: Map<String, DelayLineInfo> = emptyMap()
        var cooldownMap: MutableMap<String, Int> = mutableMapOf()

        override fun getCachedStatusMap(): Map<String, DelayLineInfo> =
            if (isConfigured) statusMap else emptyMap()

        override fun getDelayInfo(lineId: String): DelayLineInfo? =
            if (isConfigured) statusMap[lineId] else null

        override fun getCooldownRemainingMinutes(lineId: String): Int =
            if (isConfigured) (cooldownMap[lineId] ?: 0) else 0

        override fun getActiveCooldownMinutes(): Map<String, Int> =
            if (isConfigured) cooldownMap.toMap() else emptyMap()

        override suspend fun fetchDelayStatus(force: Boolean): DelayStatusSnapshot {
            fetchCount++
            return DelayStatusSnapshot(
                configured = isConfigured,
                lines = statusMap,
                fromCache = false
            )
        }

        override suspend fun submitVote(lineId: String, status: DelayVoteStatus): DelayVoteSubmitResult {
            submitCount++
            cooldownMap[lineId] = 30
            return DelayVoteSubmitResult.Success(lineId, status, 30)
        }
    }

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
            // キャッシュされた広告解除状態が初期化直後に有効なオフライン起動状態を再現
            shouldFailRestore = true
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

        // 初回フレーム（コルーチン実行前）から initialize() -> currentEntitlementState() が完了し
        // isAdFree=true / shouldShowBannerAds=false であること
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

        // 初期化順: initialize() -> currentEntitlementState() -> observeEntitlementState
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

        fakeBilling.simulatePurchase(BuildConfig.REMOVE_ADS_PRODUCT_ID)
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

        // 明示的に国内デフォルトへ合わせてから英語へ切替 -> インバウンドデフォルトへ遷移
        viewModel.selectFromStation(DefaultPresets.HOME_STATION_ID)
        viewModel.selectToStation(DefaultPresets.DEFAULT_TO_STATION_ID)
        viewModel.syncDefaultStationsForLocale(Locale.ENGLISH)
        assertEquals(DefaultPresets.INBOUND_DEFAULT_FROM_STATION_ID, viewModel.uiState.value.fromStationId)
        assertEquals(DefaultPresets.INBOUND_DEFAULT_TO_STATION_ID, viewModel.uiState.value.toStationId)

        // 日本語へ戻すと国内デフォルトへ戻る
        viewModel.syncDefaultStationsForLocale(Locale.JAPANESE)
        assertEquals(DefaultPresets.HOME_STATION_ID, viewModel.uiState.value.fromStationId)
        assertEquals(DefaultPresets.DEFAULT_TO_STATION_ID, viewModel.uiState.value.toStationId)

        // ユーザーが任意駅を選んだ後は言語切替しても上書きしない
        viewModel.selectFromStation("shibuya")
        viewModel.selectToStation("haneda_airport")
        viewModel.syncDefaultStationsForLocale(Locale.ENGLISH)
        assertEquals("shibuya", viewModel.uiState.value.fromStationId)
        assertEquals("haneda_airport", viewModel.uiState.value.toStationId)

        // Hubボタンはロケールに応じて出発駅を切り替える
        viewModel.setHomeAsDeparture(Locale.KOREAN)
        assertEquals(DefaultPresets.INBOUND_DEFAULT_FROM_STATION_ID, viewModel.uiState.value.fromStationId)
        viewModel.setHomeAsDeparture(Locale.JAPANESE)
        assertEquals(DefaultPresets.HOME_STATION_ID, viewModel.uiState.value.fromStationId)
    }

    @Test
    fun delayVoteUnconfiguredDisablesUiAndSkipsGatewayCalls() = runTest(testDispatcher) {
        val delayGateway = FakeDelayVoteGateway(isConfigured = false)
        val viewModel = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            delayVoteGateway = delayGateway
        )

        assertFalse(viewModel.uiState.value.isDelayVoteConfigured)
        viewModel.refreshDelayStatus()
        viewModel.submitDelayVote("TOEI_OEDO", DelayVoteStatus.DELAY)
        advanceUntilIdle()

        assertEquals(0, delayGateway.fetchCount)
        assertEquals(0, delayGateway.submitCount)
        assertTrue(viewModel.uiState.value.delayStatusByLine.isEmpty())
    }

    @Test
    fun delayVoteRefreshAndSubmitUpdatesUiState() = runTest(testDispatcher) {
        val delayGateway = FakeDelayVoteGateway(isConfigured = true).apply {
            statusMap = mapOf("TOEI_OEDO" to DelayLineInfo(delay = 4, normal = 1))
        }
        val viewModel = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            delayVoteGateway = delayGateway
        )

        assertTrue(viewModel.uiState.value.isDelayVoteConfigured)
        assertEquals(DelayLineInfo(delay = 4, normal = 1), viewModel.uiState.value.delayStatusByLine["TOEI_OEDO"])

        viewModel.refreshDelayStatus(force = true)
        advanceUntilIdle()
        assertEquals(1, delayGateway.fetchCount)

        viewModel.submitDelayVote("TOEI_OEDO", DelayVoteStatus.DELAY)
        advanceUntilIdle()
        assertEquals(1, delayGateway.submitCount)
        assertEquals(30, viewModel.uiState.value.delayCooldownMinutesByLine["TOEI_OEDO"])
        assertTrue(viewModel.uiState.value.votingLineIds.isEmpty())
    }

    @Test
    fun defaultBuildConfigDelayVoteApiUrlPointsToProductionWorkers() {
        assertEquals(
            "https://toei-navi-delay-vote.mind-map-worker.workers.dev",
            BuildConfig.DELAY_VOTE_API_BASE_URL
        )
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
        val viewModel = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            routeHistoryStore = historyStore,
            initialDataset = dataset,
            computeDispatcher = testDispatcher
        )

        // オプション切替や通常 runSearch() では履歴へ追加されない
        viewModel.runSearch(recordHistory = false)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.searchHistory.isEmpty())

        // 明示的な検索実行およびクイック検索で履歴へ記録・重複排除・先頭昇格される
        viewModel.applyQuickQuery("musashi_koganei", "roppongi")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchHistory.size)
        assertEquals("musashi_koganei" to "roppongi", viewModel.uiState.value.searchHistory[0].fromStationId to viewModel.uiState.value.searchHistory[0].toStationId)

        viewModel.selectToStation("shinjuku")
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.searchHistory.size)
        assertEquals("musashi_koganei" to "shinjuku", viewModel.uiState.value.searchHistory[0].fromStationId to viewModel.uiState.value.searchHistory[0].toStationId)

        // クリアで UI 状態とストレージ双方が空になる
        viewModel.clearSearchHistory()
        assertTrue(viewModel.uiState.value.searchHistory.isEmpty())
        assertTrue(historyStore.loadHistory().isEmpty())
    }
}
