package com.konju.toeipassnavi.ui

import android.app.Application
import com.konju.toeipassnavi.ads.AdConsentState
import com.konju.toeipassnavi.engine.Edge
import com.konju.toeipassnavi.engine.InMemoryRouteHistoryStorage
import com.konju.toeipassnavi.engine.InMemorySearchStateStorage
import com.konju.toeipassnavi.engine.Operator
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.RouteSortOption
import com.konju.toeipassnavi.engine.Station
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLine
import io.github.itengineerk.billing.core.FakeBillingGateway
import io.github.itengineerk.billing.core.InMemoryEntitlementStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToeiPassViewModelNavigationTest {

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

        val vm = ToeiPassViewModel(
            application = Application(),
            commuterPassStore = FakeCommuterPassStorage(),
            billingGateway = FakeBillingGateway(catalog = catalog, store = InMemoryEntitlementStore()),
            adConsentManager = FakeAdConsentGateway(AdConsentState()),
            loadDatasetOnInit = false,
            routeHistoryStore = historyStore,
            initialDataset = dataset,
            computeDispatcher = testDispatcher,
            searchStateStore = stateStore
        )

        assertEquals(SearchScreenPage.INPUT, vm.uiState.value.currentPage)
        assertTrue(vm.uiState.value.routes.isEmpty())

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

        vm.submitSearch()
        advanceUntilIdle()
        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertTrue(vm.uiState.value.routes.isNotEmpty())
        assertEquals(1, vm.uiState.value.searchHistory.size)
        assertEquals(listOf("roppongi", "otemachi"), vm.uiState.value.searchHistory[0].viaStationIds)

        vm.navigateBackToInput()
        assertEquals(SearchScreenPage.INPUT, vm.uiState.value.currentPage)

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
                Edge("shinjuku", "bakuro_yokoyama", "TOEI_SHINJUKU", 18, 8.0),
                Edge("bakuro_yokoyama", "asakusa", "TOEI_ASAKUSA", 12, 5.0),
                Edge("shinjuku", "kanda", "JR_CHUO", 10, 7.0),
                Edge("kanda", "asakusa", "METRO_GINZA", 9, 4.5),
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

        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)
        assertEquals(RouteSortOption.CHEAPEST, vm.uiState.value.sortOption)
        assertTrue("Expected >= 2 candidate routes, got ${vm.uiState.value.routes.size}", vm.uiState.value.routes.size >= 2)
        val cheapestFirst = vm.uiState.value.routes
        for (i in 1 until cheapestFirst.size) {
            assertTrue(cheapestFirst[i - 1].totalFare <= cheapestFirst[i].totalFare)
        }

        vm.selectSortOption(RouteSortOption.FASTEST)
        assertEquals(RouteSortOption.FASTEST, vm.uiState.value.sortOption)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)
        val fastestFirst = vm.uiState.value.routes
        for (i in 1 until fastestFirst.size) {
            assertTrue(fastestFirst[i - 1].totalMinutes <= fastestFirst[i].totalMinutes)
        }

        vm.selectSortOption(RouteSortOption.EASIEST)
        assertEquals(RouteSortOption.EASIEST, vm.uiState.value.sortOption)
        val easiestFirst = vm.uiState.value.routes
        for (i in 1 until easiestFirst.size) {
            assertTrue(easiestFirst[i - 1].transferCount <= easiestFirst[i].transferCount)
        }

        vm.openRouteDetail(1)
        assertEquals(ResultViewMode.DETAIL, vm.uiState.value.resultViewMode)
        assertEquals(1, vm.uiState.value.activeRouteIndex)
        assertEquals(easiestFirst[1].signature, vm.uiState.value.activeRoute?.signature)

        vm.navigateBackToRouteList()
        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)

        vm.navigateBackToInput()
        assertEquals(SearchScreenPage.INPUT, vm.uiState.value.currentPage)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)

        vm.openRouteDetail(1)
        vm.applyQuickQuery("shinjuku", "asakusa")
        advanceUntilIdle()
        assertEquals(SearchScreenPage.RESULTS, vm.uiState.value.currentPage)
        assertEquals(ResultViewMode.LIST, vm.uiState.value.resultViewMode)
        assertEquals(RouteSortOption.CHEAPEST, vm.uiState.value.sortOption)
    }
}
