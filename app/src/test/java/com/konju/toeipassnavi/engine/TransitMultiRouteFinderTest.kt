package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class TransitMultiRouteFinderTest {

    private lateinit var dataset: TransitDataset
    private lateinit var finder: TransitMultiRouteFinder

    @Before
    fun setUp() {
        val assetFile = listOf(
            File("src/main/assets/transit-data.json"),
            File("app/src/main/assets/transit-data.json")
        ).firstOrNull { it.exists() }
        assertNotNull("transit-data.json should exist in assets", assetFile)
        dataset = TransitDataParser.parse(assetFile!!.readText(Charsets.UTF_8))
        finder = TransitMultiRouteFinder(dataset)
        // Warmup graph compilation before timed assertion
        finder.searchRoutesList(
            "shinjuku",
            "asakusa",
            options = SearchOptions(useToeiFreePass = true, includeToeiBus = true)
        )
    }

    @Test
    fun searchRoutesListReturnsDiverseCandidatesWithAllAnchorsAndCheapestDefaultSort() {
        val t0 = System.nanoTime()
        val routes = finder.searchRoutesList(
            fromId = "musashi_koganei",
            toId = "kita_senju",
            options = SearchOptions(
                useToeiFreePass = true,
                accessibleTransfer = true,
                includeToeiBus = true,
                baseTimeMinutes = 12 * 60 + 14
            )
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0

        assertTrue(
            "Expected 5..8 diverse routes for musashi_koganei -> kita_senju, got ${routes.size}",
            routes.size in 5..8
        )
        assertTrue("Expected searchRoutesList under 700ms, got ${elapsedMs}ms", elapsedMs < 700.0)
        assertEquals(
            "All returned route signatures must be unique",
            routes.size,
            routes.map { it.signature }.distinct().size
        )

        for (i in 1 until routes.size) {
            assertTrue(
                "Default sort must be CHEAPEST (fare ASC): ${routes[i - 1].totalFare} <= ${routes[i].totalFare}",
                routes[i - 1].totalFare <= routes[i].totalFare
            )
        }

        val allModes = routes.flatMap { r -> r.badges.map { it.mode } }.toSet()
        for (mode in SearchMode.values()) {
            assertTrue("Anchor badge $mode must be preserved", mode in allModes)
        }
    }

    @Test
    fun shinjukuToAsakusaRetainsMultipleAlternativesWithoutStrictParetoCollapse() {
        val routes = finder.searchRoutesList(
            fromId = "shinjuku",
            toId = "asakusa",
            options = SearchOptions(useToeiFreePass = true, includeToeiBus = false)
        )
        assertTrue(
            "Expected >= 3 alternatives for shinjuku -> asakusa, got ${routes.size}",
            routes.size >= 3
        )
    }

    @Test
    fun sortRoutesListSortsByFastestAndEasiestAndViaSearchRespectsWaypoints() {
        val routes = finder.searchRoutesList(
            fromId = "musashi_koganei",
            toId = "kita_senju",
            options = SearchOptions(useToeiFreePass = true, includeToeiBus = true)
        )
        val byFastest = TransitMultiRouteFinder.sortRoutesList(routes, RouteSortOption.FASTEST)
        for (i in 1 until byFastest.size) {
            assertTrue(byFastest[i - 1].totalMinutes <= byFastest[i].totalMinutes)
        }
        val byEasiest = TransitMultiRouteFinder.sortRoutesList(routes, RouteSortOption.EASIEST)
        for (i in 1 until byEasiest.size) {
            assertTrue(byEasiest[i - 1].transferCount <= byEasiest[i].transferCount)
        }

        val viaTokyo = finder.searchRoutesList(
            fromId = "musashi_koganei",
            toId = "kita_senju",
            viaStationIds = listOf("tokyo"),
            options = SearchOptions(useToeiFreePass = true, includeToeiBus = false)
        )
        assertTrue("Expected >= 3 via-tokyo routes, got ${viaTokyo.size}", viaTokyo.size >= 3)
        for (r in viaTokyo) {
            val stopIds = r.segments.flatMap { seg -> seg.stops.map { it.stationId } }
            assertTrue("Every via route must pass through tokyo", "tokyo" in stopIds)
        }
    }

    @Test
    fun commuterPassAndMaxResultsCapAreRespected() {
        val passRoute = TransitRouter(dataset).searchRoutes(
            fromId = "musashi_koganei",
            toId = "shinjuku",
            options = SearchOptions(useToeiFreePass = false, includeToeiBus = false)
        ).first()
        val jrPass = CommuterPass(
            id = "pass-1",
            fromStationId = "musashi_koganei",
            toStationId = "shinjuku",
            summary = "武蔵小金井 ↔ 新宿",
            edges = TransitRouter.extractCommuterPassEdges(passRoute, dataset),
            enabled = true
        )
        val withPass = finder.searchRoutesList(
            fromId = "musashi_koganei",
            toId = "kita_senju",
            options = SearchOptions(
                useToeiFreePass = true,
                useCommuterPass = true,
                commuterPasses = listOf(jrPass),
                includeToeiBus = false
            ),
            maxResults = 15
        )
        assertTrue("Hard cap must limit results to <= 10, got ${withPass.size}", withPass.size <= 10)
        assertTrue("Expected commuter pass to discount matching segments", withPass.any { r ->
            r.segments.any { it.isCommuterPassApplied }
        })
    }

    @Test
    fun boundedSanityFilterKeepsAnchorsAndValidMidRoutesWhileRejectingExtremeDetours() {
        fun mockEntry(
            sig: String,
            fare: Int,
            minutes: Int,
            transfers: Int,
            express: Boolean = false,
            anchor: Boolean = false
        ): CandidateEntry {
            val route = RouteResult(
                segments = emptyList(),
                totalFare = fare,
                rideMinutes = minutes,
                transferCount = transfers,
                transferMargin = 5,
                totalMinutes = minutes,
                departTime = "09:00",
                arriveTime = "09:30",
                totalKm = 10.0,
                signature = sig,
                label = "test",
                badges = emptyList(),
                hasExpressSurcharge = express
            )
            return CandidateEntry(route = route, collapsedSignature = sig, isAnchor = anchor)
        }

        val pool = listOf(
            mockEntry("a1", fare = 200, minutes = 30, transfers = 0, anchor = true),
            mockEntry("a2", fare = 500, minutes = 20, transfers = 0, anchor = true),
            mockEntry("slower_exp", fare = 800, minutes = 25, transfers = 0, express = true),
            mockEntry("detour_expensive", fare = 900, minutes = 45, transfers = 2),
            mockEntry("detour_slow", fare = 250, minutes = 65, transfers = 1),
            mockEntry("good_mid", fare = 300, minutes = 25, transfers = 1)
        )
        val filtered = TransitMultiRouteFinder.filterSanityCandidates(pool, 8)
        val sigs = filtered.map { it.signature }

        assertTrue("a1" in sigs && "a2" in sigs)
        assertTrue("good_mid" in sigs)
        assertFalse("slower_exp" in sigs)
        assertFalse("detour_expensive" in sigs)
        assertFalse("detour_slow" in sigs)
    }

    @Test
    fun searchRoutesListPreventsViaSelfLoopsAndShortUrbanShinkansenHijack() {
        val cases = listOf(
            Triple("shinjuku", "asakusa", listOf("otemachi")),
            Triple("shibuya", "roppongi", listOf("ebisu")),
            Triple("shibuya", "tokyo", emptyList()),
            Triple("musashi_koganei", "haneda_airport", emptyList()),
            Triple("shinjuku", "asakusa", listOf("tokyo"))
        )
        for ((fromId, toId, vias) in cases) {
            val list = finder.searchRoutesList(
                fromId = fromId,
                toId = toId,
                viaStationIds = vias,
                options = SearchOptions(useToeiFreePass = true, includeToeiBus = true)
            )
            assertTrue("Expected routes for $fromId -> $toId", list.isNotEmpty())
            for (r in list) {
                for (seg in r.segments) {
                    assertTrue(
                        "Self-loop segment in $fromId -> $toId: ${seg.lineId}:${seg.fromStationId}->${seg.toStationId}",
                        seg.fromStationId != seg.toStationId
                    )
                }
                val badgeModes = r.badges.map { it.mode }
                if (SearchMode.FASTEST in badgeModes || SearchMode.EASIEST in badgeModes) {
                    assertTrue(
                        "Short urban Shinkansen hijacked FASTEST/EASIEST in list for $fromId->$toId",
                        r.segments.none { dataset.lines[it.lineId]?.isShinkansen == true }
                    )
                }
            }
        }
    }
}
