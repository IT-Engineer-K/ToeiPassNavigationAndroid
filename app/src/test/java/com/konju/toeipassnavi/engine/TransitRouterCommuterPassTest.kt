package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TransitRouterCommuterPassTest {

    private lateinit var dataset: TransitDataset
    private lateinit var router: TransitRouter

    @Before
    fun setUp() {
        dataset = TransitTestDatasetLoader.loadAssetsDataset()
        router = TransitRouter(dataset)
    }

    @Test
    fun commuterPassMakesCoveredSectionFreeInBothDirections() {
        val passRoute = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "shinjuku",
            options = SearchOptions(useToeiFreePass = false)
        ).first()
        val pass = CommuterPass(
            id = "pass-jr",
            fromStationId = "musashi_koganei",
            toStationId = "shinjuku",
            summary = "JR中央線・総武線",
            edges = TransitRouter.extractCommuterPassEdges(passRoute)
        )

        val forward = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "shinjuku",
            options = SearchOptions(useToeiFreePass = false, commuterPasses = listOf(pass))
        ).first()
        assertEquals(0, forward.totalFare)
        assertTrue(forward.segments.all { it.isCommuterPassApplied })

        val reverse = router.searchRoutes(
            fromId = "shinjuku",
            toId = "musashi_koganei",
            options = SearchOptions(useToeiFreePass = false, commuterPasses = listOf(pass))
        ).first()
        assertEquals(0, reverse.totalFare)
    }

    @Test
    fun commuterPassOverridesOnlyUncoveredBeyondPassPortion() {
        val passRoute = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "shinjuku",
            options = SearchOptions(useToeiFreePass = false)
        ).first()
        val pass = CommuterPass(
            id = "pass-jr",
            fromStationId = "musashi_koganei",
            toStationId = "shinjuku",
            summary = "JR中央線・総武線",
            edges = TransitRouter.extractCommuterPassEdges(passRoute)
        )

        val shinjukuToKinshicho = router.searchRoutes(
            fromId = "shinjuku",
            toId = "kinshicho",
            options = SearchOptions(useToeiFreePass = false, includeToeiBus = false)
        ).first()

        val musashiToKinshichoWithPass = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "kinshicho",
            options = SearchOptions(useToeiFreePass = false, includeToeiBus = false, commuterPasses = listOf(pass))
        ).first()

        val musashiToKinshichoRegular = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "kinshicho",
            options = SearchOptions(useToeiFreePass = false, includeToeiBus = false)
        ).first()

        assertEquals(shinjukuToKinshicho.totalFare, musashiToKinshichoWithPass.totalFare)
        assertTrue(musashiToKinshichoWithPass.totalFare < musashiToKinshichoRegular.totalFare)

        // 手前駅から定期区間内に乗るケース（立川 -> 荻窪）
        val tachikawaToMusashi = router.searchRoutes(
            fromId = "tachikawa",
            toId = "musashi_koganei",
            options = SearchOptions(useToeiFreePass = false)
        ).first()
        val tachikawaToOgikuboWithPass = router.searchRoutes(
            fromId = "tachikawa",
            toId = "ogikubo",
            options = SearchOptions(useToeiFreePass = false, commuterPasses = listOf(pass))
        ).first()
        assertEquals(tachikawaToMusashi.totalFare, tachikawaToOgikuboWithPass.totalFare)
    }

    @Test
    fun commuterPassCoversParallelLineOfSameOperator() {
        val pass = CommuterPass(
            id = "pass-metro",
            fromStationId = "shibuya",
            toStationId = "aoyama_itchome",
            summary = "東京メトロ銀座線",
            edges = listOf(
                CommuterPassEdge.normalized("shibuya", "omotesando", "METRO"),
                CommuterPassEdge.normalized("omotesando", "aoyama_itchome", "METRO")
            )
        )
        val routes = router.searchRoutes(
            fromId = "shibuya",
            toId = "aoyama_itchome",
            options = SearchOptions(useToeiFreePass = false, commuterPasses = listOf(pass))
        )
        assertTrue(routes.isNotEmpty())
        assertEquals(0, routes.first().totalFare)
    }

    @Test
    fun commuterPassCombinedWithToeiFreePassYieldsZeroYenToRoppongi() {
        val passRoute = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "shinjuku",
            options = SearchOptions(useToeiFreePass = false)
        ).first()
        val pass = CommuterPass(
            id = "pass-jr",
            fromStationId = "musashi_koganei",
            toStationId = "shinjuku",
            summary = "JR中央線・総武線",
            edges = TransitRouter.extractCommuterPassEdges(passRoute)
        )

        val toRoppongi = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "roppongi",
            options = SearchOptions(useToeiFreePass = true, commuterPasses = listOf(pass))
        ).first()
        assertEquals(0, toRoppongi.totalFare)

        val disabled = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "roppongi",
            options = SearchOptions(
                useToeiFreePass = true,
                useCommuterPass = false,
                commuterPasses = listOf(pass)
            )
        ).first()
        assertTrue(disabled.totalFare > 0)
    }

    @Test
    fun commuterPassCodecRoundTripsPasses() {
        val pass = CommuterPass(
            id = "p1",
            fromStationId = "shinjuku",
            toStationId = "tokyo",
            summary = "JR中央線・総武線",
            operatorNames = listOf("JR東日本"),
            edges = listOf(
                CommuterPassEdge.normalized("shinjuku", "yotsuya", "JR"),
                CommuterPassEdge.normalized("yotsuya", "tokyo", "JR")
            ),
            enabled = true
        )
        val encoded = CommuterPassCodec.encode(listOf(pass))
        val decoded = CommuterPassCodec.decode(encoded)
        assertEquals(listOf(pass), decoded)
    }

    @Test
    fun musashiKoganeiToKitaSenjuViaKandaDoesNotPassTabataAndCoversIntermediateStations() {
        val candidates = router.searchRoutesThrough(
            fromId = "musashi_koganei",
            toId = "kita_senju",
            viaStationIds = listOf("kanda"),
            options = SearchOptions(
                useToeiFreePass = false,
                passMode = PassMode.NONE,
                useCommuterPass = false
            )
        )
        assertTrue("Via-Kanda candidates should not be empty", candidates.isNotEmpty())

        val jrOnly = candidates.firstOrNull { route ->
            route.segments.all { it.operatorId == "JR" }
        }
        assertNotNull("Expected a JR-only route via Kanda", jrOnly)

        val allStops = jrOnly!!.segments.flatMap { seg -> seg.stops.map { it.stationId } }
        assertTrue("Route should pass through kanda", "kanda" in allStops)
        assertTrue("Route via Kanda should not pass through tabata", "tabata" !in allStops)

        val pass = CommuterPass(
            id = "pass-musashi-kanda-kitasenju",
            fromStationId = "musashi_koganei",
            toStationId = "kita_senju",
            summary = "JR経由：神田",
            edges = TransitRouter.extractCommuterPassEdges(jrOnly, dataset)
        )

        val toKanda = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "kanda",
            options = SearchOptions(useToeiFreePass = false, passMode = PassMode.NONE, commuterPasses = listOf(pass))
        ).first()
        assertEquals(0, toKanda.totalFare)

        val toAkihabara = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "akihabara",
            options = SearchOptions(useToeiFreePass = false, passMode = PassMode.NONE, commuterPasses = listOf(pass))
        ).first()
        assertEquals(0, toAkihabara.totalFare)

        val toKitaSenjuViaKanda = router.searchRoutesThrough(
            fromId = "musashi_koganei",
            toId = "kita_senju",
            viaStationIds = listOf("kanda"),
            options = SearchOptions(useToeiFreePass = false, passMode = PassMode.NONE, commuterPasses = listOf(pass))
        ).first()
        assertEquals(0, toKitaSenjuViaKanda.totalFare)
    }
}
