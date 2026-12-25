package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TransitRouterFareTest {

    private lateinit var dataset: TransitDataset
    private lateinit var router: TransitRouter

    @Before
    fun setUp() {
        dataset = TransitTestDatasetLoader.loadAssetsDataset()
        router = TransitRouter(dataset)
    }

    @Test
    fun kantoRegionalRoutesExposeApproxFareAndShinkansenSurchargeFlags() {
        val kantoRoutes = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "roppongi",
            options = SearchOptions(useToeiFreePass = true)
        )
        assertTrue(kantoRoutes.isNotEmpty())
        assertFalse(kantoRoutes.first().hasApproxFare)
        assertFalse(kantoRoutes.first().hasExpressSurcharge)

        val utsunomiyaLrtToTokyo = router.searchRoutes(
            fromId = "utsunomiyadaigakuyoutoukyampasu",
            toId = "tokyo",
            options = SearchOptions(useToeiFreePass = true, includeToeiBus = false)
        )
        assertTrue("utsunomiyadaigakuyoutoukyampasu -> tokyo should return routes", utsunomiyaLrtToTokyo.isNotEmpty())
        assertTrue(
            "Expected at least one route with Shinkansen surcharge flag",
            utsunomiyaLrtToTokyo.any { it.hasExpressSurcharge }
        )
        assertTrue(
            "Expected estimated fare flag from Utsunomiya Light Rail",
            utsunomiyaLrtToTokyo.any { it.hasApproxFare }
        )

        val chichibuToShinjuku = router.searchRoutes(
            fromId = "chichibu",
            toId = "shinjuku",
            options = SearchOptions(useToeiFreePass = false, includeToeiBus = false)
        )
        assertTrue("chichibu -> shinjuku should return routes", chichibuToShinjuku.isNotEmpty())
        assertTrue(chichibuToShinjuku.any { it.hasApproxFare })
    }

    @Test
    fun fareCalculatorFallsBackForEstimatedAndFlatFareOperators() {
        val estimatedOp = Operator(
            id = "OP_EST_EMPTY",
            name = "テスト地方私鉄",
            isFreeWithToeiPass = false,
            badgeColor = "#475569",
            fareAccuracy = "estimated"
        )
        val flatOp = Operator(
            id = "OP_FLAT",
            name = "テスト均一運賃",
            isFreeWithToeiPass = false,
            badgeColor = "#475569",
            flatFare = 240
        )
        val calcDataset = TransitDataset(
            updatedAt = "2026-12-20T00:00:00Z",
            operators = mapOf("OP_EST_EMPTY" to estimatedOp, "OP_FLAT" to flatOp),
            lines = emptyMap(),
            stations = emptyList(),
            edges = emptyList()
        )
        val calc = TransitFareCalculator(calcDataset)
        assertEquals(180, calc.calculateOperatorFare("OP_EST_EMPTY", 2.5, SearchOptions()))
        assertEquals(290, calc.calculateOperatorFare("OP_EST_EMPTY", 8.0, SearchOptions()))
        assertEquals(240, calc.calculateOperatorFare("OP_FLAT", 5.0, SearchOptions()))
    }

    @Test
    fun cheapestModeNeverCostsMoreThanOtherModes() {
        val pairs = listOf(
            Triple("tokyo", "takasaki", false),
            Triple("tokyo", "utsunomiya", true),
            Triple("chichibu", "shinjuku", false)
        )
        for ((fromId, toId, pass) in pairs) {
            val routes = router.searchRoutes(
                fromId = fromId,
                toId = toId,
                options = SearchOptions(useToeiFreePass = pass)
            )
            assertTrue("Routes required for $fromId -> $toId", routes.isNotEmpty())
            val minFare = routes.minOf { it.totalFare }
            val cheapRoute = routes.firstOrNull { r -> r.badges.any { it.mode == SearchMode.CHEAPEST } }
            assertNotNull("Cheapest badge missing for $fromId -> $toId", cheapRoute)
            assertEquals("Cheapest fare exceeded minFare for $fromId -> $toId", minFare, cheapRoute!!.totalFare)
        }
    }

    @Test
    fun toeiArakawaToneriAndSubwayFaresMatchOfficialTables() {
        val calc = TransitFareCalculator(dataset)
        val noPassIc = SearchOptions(useToeiFreePass = false, fareType = FareType.IC)
        val noPassTicket = SearchOptions(useToeiFreePass = false, fareType = FareType.TICKET)
        val toeiPassIc = SearchOptions(
            useToeiFreePass = true,
            passMode = PassMode.TOEI_FREE_PASS,
            fareType = FareType.IC
        )

        // Tokyo Sakura Tram (Toden Arakawa Line): flat 168 IC / 170 ticket, free with Toei Free Pass
        assertEquals(168, calc.calculateOperatorFare("TOEI", 5.1, noPassIc, "TOEI_ARAKAWA"))
        assertEquals(170, calc.calculateOperatorFare("TOEI", 5.1, noPassTicket, "TOEI_ARAKAWA"))
        assertEquals(0, calc.calculateOperatorFare("TOEI", 5.1, toeiPassIc, "TOEI_ARAKAWA"))

        // Nippori-Toneri Liner
        assertEquals(168, calc.calculateOperatorFare("TOEI", 1.8, noPassIc, "TOEI_TONERI"))
        assertEquals(231, calc.calculateOperatorFare("TOEI", 3.5, noPassIc, "TOEI_TONERI"))
        assertEquals(290, calc.calculateOperatorFare("TOEI", 6.0, noPassTicket, "TOEI_TONERI"))
        assertEquals(335, calc.calculateOperatorFare("TOEI", 9.0, noPassIc, "TOEI_TONERI"))
        assertEquals(0, calc.calculateOperatorFare("TOEI", 9.0, toeiPassIc, "TOEI_TONERI"))

        // Toei Subway
        assertEquals(178, calc.calculateOperatorFare("TOEI", 3.0, noPassIc, "TOEI_OEDO"))
        assertEquals(272, calc.calculateOperatorFare("TOEI", 12.0, noPassIc, "TOEI_OEDO"))
        assertEquals(280, calc.calculateOperatorFare("TOEI", 12.0, noPassTicket, "TOEI_OEDO"))
        assertEquals(430, calc.calculateOperatorFare("TOEI", 30.0, noPassIc, "TOEI_OEDO"))
        assertEquals(0, calc.calculateOperatorFare("TOEI", 12.0, toeiPassIc, "TOEI_OEDO"))
    }

    private fun findLineRestrictedSteps(
        fromId: String,
        toId: String,
        allowedLineIds: Set<String>
    ): List<RouterStep> {
        val adj = HashMap<String, MutableList<Edge>>()
        for (edge in dataset.edges) {
            if (edge.lineId !in allowedLineIds) continue
            adj.getOrPut(edge.from) { ArrayList() }.add(edge)
            adj.getOrPut(edge.to) { ArrayList() }.add(
                Edge(edge.to, edge.from, edge.lineId, edge.minutes, edge.km, edge.addOnIc, edge.addOnTicket, edge.addOnGroup, edge.addOnMax)
            )
        }
        val dist = HashMap<String, Double>()
        val prev = HashMap<String, Edge>()
        dist[fromId] = 0.0
        val pq = java.util.PriorityQueue<Pair<Double, String>>(compareBy { it.first })
        pq.add(0.0 to fromId)
        while (pq.isNotEmpty()) {
            val (d, u) = pq.poll()!!
            if (u == toId) break
            if (d > (dist[u] ?: Double.POSITIVE_INFINITY)) continue
            for (e in adj[u].orEmpty()) {
                val nd = d + e.km
                if (nd < (dist[e.to] ?: Double.POSITIVE_INFINITY)) {
                    dist[e.to] = nd
                    prev[e.to] = e
                    pq.add(nd to e.to)
                }
            }
        }
        val steps = ArrayList<RouterStep>()
        var cur = toId
        while (cur != fromId) {
            val e = prev[cur] ?: error("Path not found for $fromId -> $toId on $allowedLineIds")
            steps.add(RouterStep(e.from, e.to, e.lineId, e.minutes, e.km))
            cur = e.from
        }
        steps.reverse()
        return steps
    }

    private fun evaluateSteps(steps: List<RouterStep>, options: SearchOptions): EvaluatedPath {
        val calc = TransitFareCalculator(dataset)
        val evaluator = TransitPathEvaluator(dataset, calc)
        return evaluator.evaluatePath(steps, options) ?: error("Failed to evaluate path")
    }

    @Test
    fun musashiKoganeiToKitaSenjuFiveRoutesMatchOfficialFares() {
        val passIc = SearchOptions(useToeiFreePass = true, fareType = FareType.IC)
        val passTicket = SearchOptions(useToeiFreePass = true, fareType = FareType.TICKET)
        val noPassIc = SearchOptions(useToeiFreePass = false, fareType = FareType.IC)
        val noPassTicket = SearchOptions(useToeiFreePass = false, fareType = FareType.TICKET)

        // Route 1: 武蔵小金井 -> 東中野(JR中央) -> 上野御徒町(大江戸) -> 仲御徒町(徒歩) -> 北千住(日比谷)
        val path1 = findLineRestrictedSteps("musashi_koganei", "higashi_nakano", setOf("JR_CHUO")) +
            findLineRestrictedSteps("higashi_nakano", "ueno_okachimachi", setOf("TOEI_OEDO")) +
            findLineRestrictedSteps("ueno_okachimachi", "naka_okachimachi", setOf("TRANSFER_WALK_LINE")) +
            findLineRestrictedSteps("naka_okachimachi", "kita_senju", setOf("METRO_HIBIYA"))
        assertEquals(519, evaluateSteps(path1, passIc).totalFare)
        assertEquals(530, evaluateSteps(path1, passTicket).totalFare)

        // Route 2: 武蔵小金井 -> 御茶ノ水(JR中央) -> 秋葉原(JR総武) -> 北千住(TX)
        val path2 = findLineRestrictedSteps("musashi_koganei", "ochanomizu", setOf("JR_CHUO")) +
            findLineRestrictedSteps("ochanomizu", "akihabara", setOf("JR_SOBU")) +
            findLineRestrictedSteps("akihabara", "kita_senju", setOf("MIR_TX"))
        assertEquals(848, evaluateSteps(path2, passIc).totalFare)
        assertEquals(850, evaluateSteps(path2, passTicket).totalFare)

        val listFinder = TransitMultiRouteFinder(dataset, router)
        val searchedIc = listFinder.searchRoutesList(
            fromId = "musashi_koganei",
            toId = "kita_senju",
            options = SearchOptions(useToeiFreePass = true, fareType = FareType.IC, includeToeiBus = true, accessibleTransfer = true)
        )
        val txRoute = searchedIc.firstOrNull { r -> r.segments.any { it.lineId == "MIR_TX" } }
        assertNotNull("searchRoutesList(musashi_koganei -> kita_senju) must include TX route", txRoute)
        assertEquals(848, txRoute!!.totalFare)

        // Route 3: 武蔵小金井 -> 新宿(JR中央) -> 日暮里(JR山手) -> 北千住(JR常磐) (公式35.3km)
        val path3 = findLineRestrictedSteps("musashi_koganei", "shinjuku", setOf("JR_CHUO")) +
            findLineRestrictedSteps("shinjuku", "nippori", setOf("JR_YAMANOTE")) +
            findLineRestrictedSteps("nippori", "kita_senju", setOf("JR_JOBAN"))
        val r3Ic = evaluateSteps(path3, noPassIc)
        assertEquals(35.3, r3Ic.totalKm, 0.001)
        assertEquals(715, r3Ic.totalFare)
        assertEquals(720, evaluateSteps(path3, noPassTicket).totalFare)

        // Route 4: 武蔵小金井 -> 荻窪(JR中央) -> 国会議事堂前(丸ノ内) -> 北千住(千代田)
        val path4 = findLineRestrictedSteps("musashi_koganei", "ogikubo", setOf("JR_CHUO")) +
            findLineRestrictedSteps("ogikubo", "kokkai_gijidomae", setOf("METRO_MARUNOUCHI")) +
            findLineRestrictedSteps("kokkai_gijidomae", "kita_senju", setOf("METRO_CHIYODA"))
        val r4Ic = evaluateSteps(path4, noPassIc)
        assertEquals(253, r4Ic.segments[0].fare)
        assertEquals(546, r4Ic.totalFare)

        // Route 5: 武蔵小金井 -> 中野(JR中央) -> 大手町(東西) -> 北千住(千代田)
        val path5 = findLineRestrictedSteps("musashi_koganei", "nakano", setOf("JR_CHUO")) +
            findLineRestrictedSteps("nakano", "otemachi", setOf("METRO_TOZAI")) +
            findLineRestrictedSteps("otemachi", "kita_senju", setOf("METRO_CHIYODA"))
        val r5Ic = evaluateSteps(path5, noPassIc)
        assertEquals(253, r5Ic.segments[0].fare)
        assertEquals(546, r5Ic.totalFare)
        assertEquals(560, evaluateSteps(path5, noPassTicket).totalFare)
    }

    @Test
    fun keiseiMatsudoAndHakoneCableSeparateFareGroupsAndTables() {
        val noPassIc = SearchOptions(useToeiFreePass = false, fareType = FareType.IC)
        val noPassTicket = SearchOptions(useToeiFreePass = false, fareType = FareType.TICKET)

        val matsudShinKamagaya = evaluateSteps(
            findLineRestrictedSteps("matsudo", "shin_kamagaya", setOf("KEISEI_MATSUDO")),
            noPassIc
        )
        assertEquals(209, matsudShinKamagaya.totalFare)
        assertFalse(matsudShinKamagaya.segments.first().isApproxFare)

        val matsudTsudanumaIc = evaluateSteps(
            findLineRestrictedSteps("matsudo", "keisei_tsudanuma", setOf("KEISEI_MATSUDO")),
            noPassIc
        )
        val matsudTsudanumaTicket = evaluateSteps(
            findLineRestrictedSteps("matsudo", "keisei_tsudanuma", setOf("KEISEI_MATSUDO")),
            noPassTicket
        )
        assertEquals(272, matsudTsudanumaIc.totalFare)
        assertEquals(280, matsudTsudanumaTicket.totalFare)

        val matsudFunabashi = evaluateSteps(
            findLineRestrictedSteps("matsudo", "keisei_funabashi", setOf("KEISEI_MATSUDO", "KEISEI_MAIN")),
            noPassIc
        )
        assertEquals(439, matsudFunabashi.totalFare)

        val hakoneCable = evaluateSteps(
            findLineRestrictedSteps("g_ra", "s_unzan", setOf("HAKONE_CABLE")),
            noPassIc
        )
        assertEquals(430, hakoneCable.totalFare)
        assertTrue(hakoneCable.segments.first().isApproxFare)

        val hakoneThrough = evaluateSteps(
            findLineRestrictedSteps("odawara", "s_unzan", setOf("HAKONE_TOZAN_RAIL", "HAKONE_CABLE")),
            noPassIc
        )
        assertEquals(1200, hakoneThrough.totalFare)
    }

    @Test
    fun keiseiAndKantoSpecialFaresMatchOfficialTables() {
        val noPassIc = SearchOptions(useToeiFreePass = false, fareType = FareType.IC)
        val noPassTicket = SearchOptions(useToeiFreePass = false, fareType = FareType.TICKET)

        assertEquals(272, evaluateSteps(findLineRestrictedSteps("keisei_narita", "narita_airport_terminal_2_3", setOf("KEISEI_MAIN")), noPassIc).totalFare)
        assertEquals(280, evaluateSteps(findLineRestrictedSteps("keisei_narita", "narita_airport_terminal_2_3", setOf("KEISEI_MAIN")), noPassTicket).totalFare)
        assertEquals(1052, evaluateSteps(findLineRestrictedSteps("keisei_ueno", "narita_airport_terminal_1", setOf("KEISEI_MAIN")), noPassIc).totalFare)
        assertEquals(1060, evaluateSteps(findLineRestrictedSteps("keisei_ueno", "narita_airport_terminal_1", setOf("KEISEI_MAIN")), noPassTicket).totalFare)
        assertEquals(155, evaluateSteps(findLineRestrictedSteps("ayase", "kita_senju", setOf("METRO_CHIYODA")), noPassIc).totalFare)
        assertEquals(160, evaluateSteps(findLineRestrictedSteps("ayase", "kita_senju", setOf("METRO_CHIYODA")), noPassTicket).totalFare)
        assertEquals(616, evaluateSteps(findLineRestrictedSteps("shinjuku", "hachioji", setOf("JR_CHUO")), noPassIc).totalFare)
    }

    @Test
    fun jrMixedClassAndLineFareAccuracyStrictness() {
        val noPassIc = SearchOptions(useToeiFreePass = false, fareType = FareType.IC)
        assertEquals(220, TransitFareCalculator(dataset).calculateOperatorFare("JR", 8.0, noPassIc, "JR_HACHIKO"))

        val omeSteps = findLineRestrictedSteps("tachikawa", "haijima", setOf("JR_OME"))
        val hachikoSteps = findLineRestrictedSteps("haijima", "komagawa", setOf("JR_HACHIKO"))
        val omeRoute = evaluateSteps(omeSteps, noPassIc)
        val hachikoRoute = evaluateSteps(hachikoSteps, noPassIc)
        val straddleRoute = evaluateSteps(omeSteps + hachikoSteps, noPassIc)

        assertFalse("JR_OME alone must not be approx", omeRoute.segments.first().isApproxFare)
        assertFalse("JR_HACHIKO alone must not be approx", hachikoRoute.segments.first().isApproxFare)
        assertTrue(
            "JR trunk + local straddle must mark segments as approx",
            straddleRoute.segments.all { it.isApproxFare }
        )

        assertEquals("estimated", dataset.operators["HAKONE_TOZAN"]?.fareAccuracy)
        assertEquals("exact", dataset.operators["KEISEI"]?.fareAccuracy)
        assertTrue(dataset.lines["KEISEI_MATSUDO"]?.separateFareGroup == true)
    }
}
