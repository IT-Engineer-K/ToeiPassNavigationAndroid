package com.konju.toeipassnavi.ui

import android.app.Activity
import android.app.Application
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.ads.AdConsentGateway
import com.konju.toeipassnavi.ads.AdConsentState
import io.github.itengineerk.billing.core.BillingCatalog
import io.github.itengineerk.billing.core.EntitlementState
import io.github.itengineerk.billing.core.FakeBillingGateway
import io.github.itengineerk.billing.core.InMemoryEntitlementStore
import io.github.itengineerk.billing.core.ProductSpec
import io.github.itengineerk.billing.core.PurchaseEventListener
import io.github.itengineerk.billing.core.StateFlowBillingGateway
import com.konju.toeipassnavi.delay.DelayLineInfo
import com.konju.toeipassnavi.delay.DelayStatusSnapshot
import com.konju.toeipassnavi.delay.DelayVoteGateway
import com.konju.toeipassnavi.delay.DelayVoteStatus
import com.konju.toeipassnavi.delay.DelayVoteSubmitResult
import com.konju.toeipassnavi.engine.CommuterPass
import com.konju.toeipassnavi.engine.CommuterPassStorage
import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.Edge
import com.konju.toeipassnavi.engine.InMemoryFavoriteViaStorage
import com.konju.toeipassnavi.engine.InMemoryRouteHistoryStorage
import com.konju.toeipassnavi.engine.InMemorySearchStateStorage
import com.konju.toeipassnavi.engine.Operator
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.RouteHistoryEntry
import com.konju.toeipassnavi.engine.RouteSortOption
import com.konju.toeipassnavi.engine.SavedSearchState
import com.konju.toeipassnavi.engine.SearchStateCodec
import com.konju.toeipassnavi.engine.Station
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLine
import java.util.Calendar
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
    ) : StateFlowBillingGateway by delegate {
        val events = mutableListOf<String>()

        override fun initialize() {
            events.add("initialize")
            delegate.initialize()
        }

        override fun currentEntitlementState(): EntitlementState {
            events.add("currentEntitlementState")
            return delegate.currentEntitlementState()
        }

        override fun addPurchaseEventListener(listener: PurchaseEventListener) {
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

        // オプション切替や駅選択途中（出発駅・到着駅変更直後）では履歴へ追加されない
        viewModel.runSearch(recordHistory = false)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.searchHistory.isEmpty())

        viewModel.selectFromStation("shinjuku")
        advanceUntilIdle()
        assertTrue("selectFromStation must not pollute searchHistory", viewModel.uiState.value.searchHistory.isEmpty())

        viewModel.selectToStation("roppongi")
        advanceUntilIdle()
        assertTrue("selectToStation must not pollute searchHistory", viewModel.uiState.value.searchHistory.isEmpty())

        // 確定検索（ルートを検索ボタン押下）で初めて履歴に記録される
        viewModel.runSearch(recordHistory = true)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchHistory.size)
        assertEquals("shinjuku" to "roppongi", viewModel.uiState.value.searchHistory[0].fromStationId to viewModel.uiState.value.searchHistory[0].toStationId)

        // クイック検索でも履歴へ記録・重複排除・先頭昇格される
        viewModel.applyQuickQuery("musashi_koganei", "roppongi")
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.searchHistory.size)
        assertEquals("musashi_koganei" to "roppongi", viewModel.uiState.value.searchHistory[0].fromStationId to viewModel.uiState.value.searchHistory[0].toStationId)

        // 状態ストアにも最新選択が保存される
        val saved = searchStateStore.loadState()
        assertEquals("musashi_koganei", saved.fromStationId)
        assertEquals("roppongi", saved.toStationId)

        // クリアで UI 状態とストレージ双方が空になる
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

        // 1) 保存された駅・乗車券モード・オプションを起動時に復元し、時刻は現在時刻へ設定する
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

        // 2) 保存状態が空でも履歴があれば履歴先頭を復元し、英語切替ガードを維持する
        val historyOnlyStore = InMemoryRouteHistoryStorage(
            listOf(RouteHistoryEntry(DefaultPresets.HOME_STATION_ID, DefaultPresets.DEFAULT_TO_STATION_ID, 5000L))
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
        assertEquals(DefaultPresets.HOME_STATION_ID, historyVm.uiState.value.fromStationId)
        assertEquals(DefaultPresets.DEFAULT_TO_STATION_ID, historyVm.uiState.value.toStationId)
        historyVm.syncDefaultStationsForLocale(Locale.ENGLISH)
        assertEquals(DefaultPresets.HOME_STATION_ID, historyVm.uiState.value.fromStationId)
        assertEquals(DefaultPresets.DEFAULT_TO_STATION_ID, historyVm.uiState.value.toStationId)

        // 3) 保存状態に無効駅IDが含まれていても安全にフォールバックする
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
        assertEquals(DefaultPresets.HOME_STATION_ID, fallbackVm.uiState.value.fromStationId)
        assertEquals("tokyo", fallbackVm.uiState.value.toStationId)

        // 4) 旧TOKYO_SUBWAY_TICKET保存状態からの起動時はTOEI_FREE_PASSへ安全フォールバックする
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

    @Test
    fun phase2TwoViewTransitionAndViaAndFavoriteOperationsWorkWithoutAutoSearch() = runTest(testDispatcher) {
        val dataset = TransitDataset(
            updatedAt = "2026-12-24",
            operators = mapOf(
                "JR" to Operator(id = "JR", name = "JR東日本", isFreeWithToeiPass = false, badgeColor = "#16A34A", flatFare = 200),
                "TOEI" to Operator(id = "TOEI", name = "都営交通", isFreeWithToeiPass = true, badgeColor = "#15803D")
            ),
            lines = mapOf(
                "JR_CHUO" to TransitLine(id = "JR_CHUO", name = "JR中央線", operatorId = "JR", color = "#F97316", code = "JC"),
                "TOEI_OEDO" to TransitLine(id = "TOEI_OEDO", name = "都営大江戸線", operatorId = "TOEI", color = "#B6007A", code = "E")
            ),
            stations = listOf(
                Station(id = "musashi_koganei", name = "武蔵小金井"),
                Station(id = "shinjuku", name = "新宿"),
                Station(id = "kanda", name = "神田"),
                Station(id = "tokyo", name = "東京"),
                Station(id = "roppongi", name = "六本木"),
                Station(id = "otemachi", name = "大手町"),
                Station(id = "asakusa", name = "浅草")
            ),
            edges = listOf(
                Edge("musashi_koganei", "shinjuku", "JR_CHUO", 22, 16.0),
                Edge("shinjuku", "kanda", "JR_CHUO", 12, 8.0),
                Edge("kanda", "tokyo", "JR_CHUO", 2, 1.3),
                Edge("shinjuku", "roppongi", "TOEI_OEDO", 9, 4.5),
                Edge("roppongi", "otemachi", "TOEI_OEDO", 12, 6.0),
                Edge("otemachi", "asakusa", "TOEI_OEDO", 14, 7.0)
            )
        )
        val historyStore = InMemoryRouteHistoryStorage()
        val stateStore = InMemorySearchStateStorage()
        val favStore = InMemoryFavoriteViaStorage()

        val vm = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            routeHistoryStore = historyStore,
            initialDataset = dataset,
            computeDispatcher = testDispatcher,
            searchStateStore = stateStore,
            favoriteViaStore = favStore
        )

        // 起動直後は View 1 (INPUT) で自動検索されない
        assertEquals(SearchScreenPage.INPUT, vm.uiState.value.currentPage)
        assertTrue(vm.uiState.value.routes.isEmpty())

        // 駅・自宅・入替・モード・オプション変更のみでは自動検索・遷移・履歴記録されない
        vm.selectFromStation("shinjuku")
        vm.selectToStation("asakusa")
        vm.addViaStation("roppongi")
        vm.addViaStation("otemachi")
        vm.swapStations()
        assertEquals("asakusa", vm.uiState.value.fromStationId)
        assertEquals("shinjuku", vm.uiState.value.toStationId)
        assertEquals(listOf("otemachi", "roppongi"), vm.uiState.value.viaStationIds)
        vm.swapStations()
        vm.setPassMode(PassMode.NONE)
        vm.toggleAccessibleTransfer(false)
        vm.toggleIncludeToeiBus(false)
        advanceUntilIdle()
        assertEquals(SearchScreenPage.INPUT, vm.uiState.value.currentPage)
        assertTrue(vm.uiState.value.routes.isEmpty())
        assertTrue(vm.uiState.value.searchHistory.isEmpty())

        // お気に入り途中駅トグル・永続化・ワンタップ適用
        vm.toggleFavoriteViaStation("roppongi")
        assertEquals(listOf("roppongi"), vm.uiState.value.favoriteViaStationIds)
        assertEquals(listOf("roppongi"), favStore.loadFavorites())
        // すでに viaStationIds に入っている roppongi をチップタップすると削除トグル
        vm.applyFavoriteViaStation("roppongi")
        assertEquals(listOf("otemachi"), vm.uiState.value.viaStationIds)
        // もう一度タップで再挿入
        vm.applyFavoriteViaStation("roppongi")
        assertEquals(listOf("otemachi", "roppongi"), vm.uiState.value.viaStationIds)

        // 検索実行ボタンで View 2 (RESULTS) へ遷移し履歴に記録される
        vm.submitSearch()
        advanceUntilIdle()
        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertTrue(vm.uiState.value.routes.isNotEmpty())
        assertEquals(1, vm.uiState.value.searchHistory.size)
        assertEquals(listOf("otemachi", "roppongi"), vm.uiState.value.searchHistory[0].viaStationIds)

        // 戻る操作で INPUT へ復帰
        vm.navigateBackToInput()
        assertEquals(SearchScreenPage.INPUT, vm.uiState.value.currentPage)

        // 履歴・クイッククエリタップで via 込み即検索＋RESULTS 遷移
        vm.applyQuickQuery("musashi_koganei", "tokyo", listOf("shinjuku", "kanda"))
        advanceUntilIdle()
        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertEquals("musashi_koganei", vm.uiState.value.searchedFromStationId)
        assertEquals("tokyo", vm.uiState.value.searchedToStationId)
        assertEquals(listOf("shinjuku", "kanda"), vm.uiState.value.searchedViaStationIds)
        assertEquals(listOf("shinjuku", "kanda"), stateStore.loadState().viaStationIds)
    }

    @Test
    fun routeListSortDetailAndThreeStageBackNavigationWorkCorrectly() = runTest(testDispatcher) {
        val dataset = TransitDataset(
            updatedAt = "2026-12-25",
            operators = mapOf(
                "JR" to Operator(id = "JR", name = "JR東日本", isFreeWithToeiPass = false, badgeColor = "#16A34A", flatFare = 200),
                "METRO" to Operator(id = "METRO", name = "東京メトロ", isFreeWithToeiPass = false, badgeColor = "#0284C7", flatFare = 180),
                "TOEI" to Operator(id = "TOEI", name = "都営交通", isFreeWithToeiPass = true, badgeColor = "#15803D")
            ),
            lines = mapOf(
                "JR_CHUO" to TransitLine(id = "JR_CHUO", name = "JR中央線", operatorId = "JR", color = "#F97316", code = "JC"),
                "METRO_GINZA" to TransitLine(id = "METRO_GINZA", name = "銀座線", operatorId = "METRO", color = "#F59E0B", code = "G"),
                "TOEI_SHINJUKU" to TransitLine(id = "TOEI_SHINJUKU", name = "都営新宿線", operatorId = "TOEI", color = "#65A30D", code = "S"),
                "TOEI_ASAKUSA" to TransitLine(id = "TOEI_ASAKUSA", name = "都営浅草線", operatorId = "TOEI", color = "#E11D48", code = "A")
            ),
            stations = listOf(
                Station(id = "shinjuku", name = "新宿"),
                Station(id = "kanda", name = "神田"),
                Station(id = "bakuro_yokoyama", name = "馬喰横山"),
                Station(id = "asakusa", name = "浅草")
            ),
            edges = listOf(
                // 0円だが時間がかかる都営ルート
                Edge("shinjuku", "bakuro_yokoyama", "TOEI_SHINJUKU", 18, 8.0),
                Edge("bakuro_yokoyama", "asakusa", "TOEI_ASAKUSA", 12, 5.0),
                // 課金ありだが早いJR+メトロルート
                Edge("shinjuku", "kanda", "JR_CHUO", 10, 7.0),
                Edge("kanda", "asakusa", "METRO_GINZA", 9, 4.5),
                // 直通風の別経路
                Edge("shinjuku", "asakusa", "METRO_GINZA", 24, 11.0)
            )
        )

        val vm = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            initialDataset = dataset,
            computeDispatcher = testDispatcher
        )

        vm.selectFromStation("shinjuku")
        vm.selectToStation("asakusa")
        vm.submitSearch()
        advanceUntilIdle()

        // 検索直後は RESULTS + LIST + CHEAPEST
        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)
        assertEquals(RouteSortOption.CHEAPEST, vm.uiState.value.sortOption)
        assertTrue("Expected >= 2 candidate routes, got ${vm.uiState.value.routes.size}", vm.uiState.value.routes.size >= 2)
        val cheapestFirst = vm.uiState.value.routes
        for (i in 1 until cheapestFirst.size) {
            assertTrue(cheapestFirst[i - 1].totalFare <= cheapestFirst[i].totalFare)
        }

        // 時間順ソート切替
        vm.selectSortOption(RouteSortOption.FASTEST)
        assertEquals(RouteSortOption.FASTEST, vm.uiState.value.sortOption)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)
        val fastestFirst = vm.uiState.value.routes
        for (i in 1 until fastestFirst.size) {
            assertTrue(fastestFirst[i - 1].totalMinutes <= fastestFirst[i].totalMinutes)
        }

        // 乗換順ソート切替
        vm.selectSortOption(RouteSortOption.EASIEST)
        assertEquals(RouteSortOption.EASIEST, vm.uiState.value.sortOption)
        val easiestFirst = vm.uiState.value.routes
        for (i in 1 until easiestFirst.size) {
            assertTrue(easiestFirst[i - 1].transferCount <= easiestFirst[i].transferCount)
        }

        // 候補カードタップで DETAIL へ遷移
        vm.openRouteDetail(1)
        assertEquals(ResultViewMode.DETAIL, vm.uiState.value.resultViewMode)
        assertEquals(1, vm.uiState.value.activeRouteIndex)
        assertEquals(easiestFirst[1].signature, vm.uiState.value.activeRoute?.signature)

        // 1段戻り: DETAIL -> LIST
        vm.navigateBackToRouteList()
        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)

        // 2段戻り: LIST -> INPUT
        vm.navigateBackToInput()
        assertEquals(SearchScreenPage.INPUT, vm.uiState.value.currentPage)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)

        // 再検索時は LIST + CHEAPEST にリセットされる
        vm.openRouteDetail(1)
        vm.applyQuickQuery("shinjuku", "asakusa")
        advanceUntilIdle()
        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)
        assertEquals(RouteSortOption.CHEAPEST, vm.uiState.value.sortOption)
    }
}
