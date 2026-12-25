package com.konju.toeipassnavi.engine

import com.konju.toeipassnavi.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class TransitRouterTest {

    private lateinit var dataset: TransitDataset
    private lateinit var router: TransitRouter

    @Before
    fun setUp() {
        dataset = TransitTestDatasetLoader.loadAssetsDataset()
        router = TransitRouter(dataset)
    }

    @Test
    fun datasetLoadsExpectedCounts() {
        assertTrue("Expected Kanto 1都6県 stations (1900..2100)", dataset.stations.size in 1900..2100)
        assertTrue("Expected >= 2300 edges", dataset.edges.size >= 2300)
        assertTrue("Expected >= 145 lines", dataset.lines.size >= 145)
        assertTrue("Expected >= 45 operators", dataset.operators.size >= 45)
        for (excluded in listOf("osaka", "hakata", "sapporo_2", "nagoya", "atami", "tsuki")) {
            assertTrue("Out-of-area station must be excluded: $excluded", dataset.getStation(excluded) == null)
        }
    }

    @Test
    fun kandaAndKantoStationsSearchCorrectly() {
        val kandaMatches = dataset.filterStations("神田")
        assertTrue("Kanda station should exist", kandaMatches.any { it.id == "kanda" && it.name == "神田" })
        assertEquals("Kanda", dataset.getStationName("kanda", Locale.ENGLISH))

        val musashiToKanda = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "kanda",
            options = SearchOptions(useToeiFreePass = true)
        )
        assertTrue("musashi_koganei -> kanda should return routes", musashiToKanda.isNotEmpty())

        val kandaToRoppongi = router.searchRoutes(
            fromId = "kanda",
            toId = "roppongi",
            options = SearchOptions(useToeiFreePass = true)
        )
        assertTrue("kanda -> roppongi should return routes", kandaToRoppongi.isNotEmpty())
        assertTrue("kanda -> roppongi with Toei pass should be < 300 yen", kandaToRoppongi.first().totalFare < 300)
    }

    @Test
    fun toeiDirectRouteIsFreeWithToeiPass() {
        val withPass = router.searchRoutes(
            fromId = "shinjuku",
            toId = "roppongi",
            options = SearchOptions(useToeiFreePass = true)
        )
        assertTrue(withPass.isNotEmpty())
        assertEquals(0, withPass.first().totalFare)

        val withoutPass = router.searchRoutes(
            fromId = "shinjuku",
            toId = "roppongi",
            options = SearchOptions(useToeiFreePass = false)
        )
        assertTrue(withoutPass.isNotEmpty())
        assertTrue(withoutPass.first().totalFare > 0)
    }

    @Test
    fun musashiKoganeiToRoppongiFindsMultipleRoutesAndSavesWithPass() {
        val withPass = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "roppongi",
            options = SearchOptions(useToeiFreePass = true, baseTimeMinutes = 9 * 60)
        )
        assertTrue(withPass.isNotEmpty())
        val cheapestWithPass = withPass.first()
        assertEquals("09:00", cheapestWithPass.departTime)

        val withoutPass = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "roppongi",
            options = SearchOptions(useToeiFreePass = false, baseTimeMinutes = 9 * 60)
        )
        assertTrue(withoutPass.isNotEmpty())
        assertTrue(
            "Expected Toei pass fare (${cheapestWithPass.totalFare}) < regular fare (${withoutPass.first().totalFare})",
            cheapestWithPass.totalFare < withoutPass.first().totalFare
        )
    }

    @Test
    fun arrivalTimeModeMatchesTargetArrival() {
        val routes = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "asakusa",
            options = SearchOptions(
                timeMode = TimeMode.ARRIVAL,
                baseTimeMinutes = 14 * 60 + 30
            )
        )
        assertTrue(routes.isNotEmpty())
        assertEquals("14:30", routes.first().arriveTime)
    }

    @Test
    fun accessibleTransferMarginChangesTotalMinutes() {
        val accessible = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "roppongi",
            options = SearchOptions(accessibleTransfer = true)
        ).first()

        val standard = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "roppongi",
            options = SearchOptions(accessibleTransfer = false)
        ).first()

        assertEquals(9, accessible.transferMargin)
        assertEquals(5, standard.transferMargin)
        if (accessible.transferCount > 0 && accessible.signature == standard.signature) {
            assertEquals(
                accessible.transferCount * 4,
                accessible.totalMinutes - standard.totalMinutes
            )
        }
    }

    @Test
    fun filterStationsMatchesNameKanaAndArea() {
        assertTrue(dataset.filterStations("むさしこがねい").any { it.id == "musashi_koganei" })
        assertTrue(dataset.filterStations("六本木").any { it.id == "roppongi" })
        assertTrue(dataset.filterStations("多摩").isNotEmpty())
    }

    @Test
    fun yamanoteEastSideAndChuoTokyoAreConnected() {
        val yamanoteEdges = dataset.edges.filter { it.lineId == "JR_YAMANOTE" }
        fun hasYamanote(a: String, b: String): Boolean =
            yamanoteEdges.any { (it.from == a && it.to == b) || (it.from == b && it.to == a) }

        assertTrue(hasYamanote("kanda", "akihabara"))
        assertTrue(hasYamanote("ueno", "uguisudani"))
        assertTrue(hasYamanote("nippori", "nishi_nippori"))
        assertTrue(hasYamanote("tokyo", "yurakucho"))

        val chuoEdges = dataset.edges.filter { it.lineId == "JR_CHUO" }
        assertTrue(chuoEdges.any { (it.from == "tokyo" && it.to == "kanda") || (it.from == "kanda" && it.to == "tokyo") })
    }

    @Test
    fun toeiMitaAsakusaArakawaAndFukutoshinAreFixedAndConnected() {
        fun hasEdge(lineId: String, a: String, b: String): Boolean =
            dataset.edges.any { it.lineId == lineId && ((it.from == a && it.to == b) || (it.from == b && it.to == a)) }

        assertEquals("新高島平", dataset.getStation("shin_takashimadaira")?.name)
        assertTrue(hasEdge("TOEI_MITA", "takashimadaira", "shin_takashimadaira"))
        assertTrue(hasEdge("TOEI_MITA", "shin_takashimadaira", "nishi_takashimadaira"))

        assertEquals("西馬込", dataset.getStation("nishi_magome")?.name)
        assertEquals("馬込", dataset.getStation("magome")?.name)
        assertTrue(hasEdge("TOEI_ASAKUSA", "nishi_magome", "magome"))
        assertTrue(hasEdge("TOEI_ASAKUSA", "magome", "nakanobu"))

        assertTrue(!hasEdge("TOEI_ARAKAWA", "nishi_sugamo", "shin_koshinzuka"))
        assertTrue(hasEdge("METRO_FUKUTOSHIN", "chikatetsu_akatsuka", "heiwadai_2"))
        assertTrue(hasEdge("METRO_FUKUTOSHIN", "heiwadai_2", "hikawadai"))

        val connectedIds = dataset.edges.flatMap { listOf(it.from, it.to) }.toSet()
        assertEquals(dataset.stations.size, connectedIds.size)
    }

    @Test
    fun toeiFreePassMakesToneriFreeWhileNoPassChargesStandardFares() {
        val metroRouteNoPass = router.searchRoutes(
            fromId = "shibuya",
            toId = "roppongi",
            options = SearchOptions(passMode = PassMode.NONE, includeToeiBus = false)
        ).first()
        assertTrue(metroRouteNoPass.totalFare > 0)

        val toneriNoPass = router.searchRoutes(
            fromId = "nippori",
            toId = "toneri",
            options = SearchOptions(passMode = PassMode.NONE, includeToeiBus = false)
        ).first()
        assertTrue(toneriNoPass.totalFare > 0)

        val toneriWithToeiPass = router.searchRoutes(
            fromId = "nippori",
            toId = "toneri",
            options = SearchOptions(passMode = PassMode.TOEI_FREE_PASS, includeToeiBus = false)
        ).first()
        assertEquals(0, toneriWithToeiPass.totalFare)
    }

    @Test
    fun multilingualDictionariesCoverAllStationsLinesAndOperators() {
        val requiredKeys = TransitLocale.SUPPORTED_KEYS
        assertEquals(5, requiredKeys.size)

        for (op in dataset.operators.values) {
            for (lang in requiredKeys) {
                assertTrue("Operator ${op.id} missing name for $lang", !op.names[lang].isNullOrBlank())
            }
        }
        for (line in dataset.lines.values) {
            for (lang in requiredKeys) {
                assertTrue("Line ${line.id} missing name for $lang", !line.names[lang].isNullOrBlank())
                if (line.dirHint.isNotBlank()) {
                    assertTrue("Line ${line.id} missing dirHint for $lang", !line.dirHints[lang].isNullOrBlank())
                }
            }
        }
        for (station in dataset.stations) {
            for (lang in requiredKeys) {
                assertTrue("Station ${station.id} missing name for $lang", !station.names[lang].isNullOrBlank())
                if (station.area.isNotBlank()) {
                    assertTrue("Station ${station.id} missing area for $lang", !station.areas[lang].isNullOrBlank())
                }
                if (station.barrierFree.isNotBlank()) {
                    assertTrue("Station ${station.id} missing barrierFree for $lang", !station.barrierFrees[lang].isNullOrBlank())
                }
            }
        }
    }

    @Test
    fun localizedAccessorsReturnExpectedTranslationsForFiveLocales() {
        val zhTw = Locale.forLanguageTag("zh-TW")
        val zhCn = Locale.forLanguageTag("zh-CN")

        assertEquals("六本木", dataset.getStationName("roppongi", Locale.JAPANESE))
        assertEquals("Roppongi", dataset.getStationName("roppongi", Locale.ENGLISH))
        assertEquals("롯폰기", dataset.getStationName("roppongi", Locale.KOREAN))
        assertEquals("涩谷", dataset.getStationName("shibuya", zhCn))
        assertEquals("澀谷", dataset.getStationName("shibuya", zhTw))
        assertEquals("Roppongi", dataset.getStationName("roppongi", Locale.FRENCH))

        assertEquals("Toei Oedo Line", dataset.getLineName("TOEI_OEDO", Locale.ENGLISH))
        assertEquals("도에이 오에도선", dataset.getLineName("TOEI_OEDO", Locale.KOREAN))
        assertEquals("Tokyo Metro", dataset.getOperatorName("METRO", Locale.ENGLISH))
        assertEquals("东京Metro", dataset.getOperatorName("METRO", zhCn))
    }

    @Test
    fun filterStationsMatchesMultilingualNamesAndAreas() {
        assertTrue(dataset.filterStations("Roppongi").any { it.id == "roppongi" })
        assertTrue(dataset.filterStations("롯폰기").any { it.id == "roppongi" })
        assertTrue(dataset.filterStations("涩谷").any { it.id == "shibuya" })
        assertTrue(dataset.filterStations("澀谷").any { it.id == "shibuya" })
        assertTrue(dataset.filterStations("하네다").any { it.id == "haneda_airport" })
        assertTrue(dataset.filterStations("Minato").isNotEmpty())
    }

    @Test
    fun presetsSwitchBetweenDomesticAndInboundByLocale() {
        val jaPresets = DefaultPresets.presetsFor(Locale.JAPANESE)
        assertEquals(DefaultPresets.list, jaPresets)
        assertEquals("shinjuku", DefaultPresets.defaultFromStationId(Locale.JAPANESE))

        val enPresets = DefaultPresets.presetsFor(Locale.ENGLISH)
        assertEquals(DefaultPresets.inboundList, enPresets)
        assertEquals("shinjuku", DefaultPresets.defaultFromStationId(Locale.ENGLISH))
        assertEquals("asakusa", DefaultPresets.defaultToStationId(Locale.KOREAN))

        for (preset in jaPresets + enPresets) {
            assertNotNull("Missing preset from ${preset.fromStationId}", dataset.getStation(preset.fromStationId))
            assertNotNull("Missing preset to ${preset.toStationId}", dataset.getStation(preset.toStationId))
        }
    }

    @Test
    fun legalUrlsPointToFirebaseHosting() {
        assertEquals("https://toei-pass-navi.web.app/privacypolicy.html", BuildConfig.PRIVACY_POLICY_URL)
        assertEquals("https://toei-pass-navi.web.app/tokushoho.html", BuildConfig.TOKUSHOHO_URL)
    }

    @Test
    fun searchRoutesSupportsMoreThan42Steps() {
        val stationCount = 120
        val op = Operator(
            id = "OP_LONG",
            name = "テスト鉄道",
            isFreeWithToeiPass = false,
            badgeColor = "#166534",
            fareTable = listOf(
                FareTier(10.0, 200, 200),
                FareTier(100.0, 500, 500),
                FareTier(500.0, 1200, 1200)
            )
        )
        val line = TransitLine(id = "LINE_LONG", name = "長距離テスト線", operatorId = "OP_LONG", color = "#166534", code = "TL")
        val stations = (0 until stationCount).map { i -> Station(id = "st_$i", name = "駅$i", kana = "えき$i") }
        val edges = (1 until stationCount).map { i -> Edge(from = "st_${i - 1}", to = "st_$i", lineId = "LINE_LONG", minutes = 2, km = 1.5) }
        val longDataset = TransitDataset("2026-12-09T00:00:00Z", mapOf("OP_LONG" to op), mapOf("LINE_LONG" to line), stations, edges)
        val routes = TransitRouter(longDataset).searchRoutes("st_0", "st_${stationCount - 1}")
        assertTrue("119-step route (>42 steps) should be found", routes.isNotEmpty())
        assertEquals(stationCount, routes.first().segments.first().stops.size)
        assertEquals(1200, routes.first().totalFare)
        assertEquals((stationCount - 1) * 2, routes.first().rideMinutes)
    }

    @Test
    fun searchRoutesScalesTo9000StationNetworkQuickly() {
        val corridors = 100
        val stationsPerLine = 90
        val operators = mapOf(
            "TOEI" to Operator(id = "TOEI", name = "都営", isFreeWithToeiPass = true, badgeColor = "#16A34A"),
            "JR" to Operator(
                id = "JR",
                name = "JR",
                isFreeWithToeiPass = false,
                badgeColor = "#166534",
                fareTable = listOf(
                    FareTier(10.0, 200, 200),
                    FareTier(50.0, 600, 600),
                    FareTier(200.0, 1500, 1500)
                )
            )
        )
        val lines = LinkedHashMap<String, TransitLine>(corridors)
        val stations = ArrayList<Station>(corridors * stationsPerLine)
        val edges = ArrayList<Edge>(corridors * stationsPerLine)
        for (c in 0 until corridors) {
            val opId = if (c < 15) "TOEI" else "JR"
            val lineId = "L_$c"
            lines[lineId] = TransitLine(id = lineId, name = "Line $c", operatorId = opId, color = "#166534", code = "L$c")
            for (s in 0 until stationsPerLine) {
                val id = "st_${c}_$s"
                stations.add(Station(id = id, name = id))
                if (s > 0) edges.add(Edge(from = "st_${c}_${s - 1}", to = id, lineId = lineId, minutes = 2, km = 1.4))
            }
            if (c > 0) {
                edges.add(Edge(from = "st_${c - 1}_10", to = "st_${c}_10", lineId = lineId, minutes = 3, km = 0.5))
                edges.add(Edge(from = "st_${c - 1}_45", to = "st_${c}_45", lineId = lineId, minutes = 3, km = 0.5))
            }
        }
        val largeDataset = TransitDataset("2026-12-09T00:00:00Z", operators, lines, stations, edges)
        val largeRouter = TransitRouter(largeDataset)
        val target = "st_${corridors / 2}_${stationsPerLine - 1}"
        largeRouter.searchRoutes("st_0_0", target)

        val t0 = System.nanoTime()
        val routes = largeRouter.searchRoutes("st_0_0", target)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertTrue(routes.isNotEmpty())
        val maxSteps = routes.maxOf { r -> r.segments.sumOf { it.stops.size - 1 } }
        assertTrue("Expected >42 steps, got $maxSteps", maxSteps > 42)
        assertTrue("9000-station search took too long: ${elapsedMs}ms", elapsedMs < 350.0)
    }
}
