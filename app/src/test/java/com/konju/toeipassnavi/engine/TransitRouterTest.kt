package com.konju.toeipassnavi.engine

import com.konju.toeipassnavi.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Locale

class TransitRouterTest {

    private lateinit var dataset: TransitDataset
    private lateinit var router: TransitRouter

    @Before
    fun setUp() {
        val assetFile = listOf(
            File("src/main/assets/transit-data.json"),
            File("app/src/main/assets/transit-data.json")
        ).firstOrNull { it.exists() }
        assertNotNull("transit-data.json should exist in assets", assetFile)
        val jsonText = assetFile!!.readText(Charsets.UTF_8)
        dataset = TransitDataParser.parse(jsonText)
        router = TransitRouter(dataset)
    }

    @Test
    fun datasetLoadsExpectedCounts() {
        assertTrue("Expected >= 9000 stations", dataset.stations.size >= 9000)
        assertTrue("Expected >= 10000 edges", dataset.edges.size >= 10000)
        assertTrue("Expected >= 590 lines", dataset.lines.size >= 590)
        assertTrue("Expected >= 170 operators", dataset.operators.size >= 170)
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
    fun tokyoSubwayTicketMakesMetroAndToeiSubwayFreeButNotToeiBusOrToneri() {
        // 渋谷 -> 六本木（東京メトロ等）が Tokyo Subway Ticket で 0円
        val metroRoute = router.searchRoutes(
            fromId = "shibuya",
            toId = "roppongi",
            options = SearchOptions(passMode = PassMode.TOKYO_SUBWAY_TICKET, includeToeiBus = false)
        ).first()
        assertEquals(0, metroRoute.totalFare)

        // 日暮里 -> 舎人（日暮里・舎人ライナー）は Tokyo Subway Ticket 対象外のため有料
        val toneriWithTst = router.searchRoutes(
            fromId = "nippori",
            toId = "toneri",
            options = SearchOptions(passMode = PassMode.TOKYO_SUBWAY_TICKET, includeToeiBus = false)
        ).first()
        assertTrue(toneriWithTst.totalFare > 0)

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
                assertTrue(
                    "Operator ${op.id} missing name for $lang",
                    !op.names[lang].isNullOrBlank()
                )
            }
        }

        for (line in dataset.lines.values) {
            for (lang in requiredKeys) {
                assertTrue(
                    "Line ${line.id} missing name for $lang",
                    !line.names[lang].isNullOrBlank()
                )
                if (line.dirHint.isNotBlank()) {
                    assertTrue(
                        "Line ${line.id} missing dirHint for $lang",
                        !line.dirHints[lang].isNullOrBlank()
                    )
                }
            }
        }

        for (station in dataset.stations) {
            for (lang in requiredKeys) {
                assertTrue(
                    "Station ${station.id} missing name for $lang",
                    !station.names[lang].isNullOrBlank()
                )
                if (station.area.isNotBlank()) {
                    assertTrue(
                        "Station ${station.id} missing area for $lang",
                        !station.areas[lang].isNullOrBlank()
                    )
                }
                if (station.barrierFree.isNotBlank()) {
                    assertTrue(
                        "Station ${station.id} missing barrierFree for $lang",
                        !station.barrierFrees[lang].isNullOrBlank()
                    )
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
        // 非対応ロケールは英語フォールバック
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
        assertEquals("musashi_koganei", DefaultPresets.defaultFromStationId(Locale.JAPANESE))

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
        assertEquals(
            "https://toei-pass-navi.web.app/privacypolicy.html",
            BuildConfig.PRIVACY_POLICY_URL
        )
        assertEquals(
            "https://toei-pass-navi.web.app/tokushoho.html",
            BuildConfig.TOKUSHOHO_URL
        )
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
        val line = TransitLine(
            id = "LINE_LONG",
            name = "長距離テスト線",
            operatorId = "OP_LONG",
            color = "#166534",
            code = "TL"
        )
        val stations = (0 until stationCount).map { i ->
            Station(id = "st_$i", name = "駅$i", kana = "えき$i")
        }
        val edges = (1 until stationCount).map { i ->
            Edge(from = "st_${i - 1}", to = "st_$i", lineId = "LINE_LONG", minutes = 2, km = 1.5)
        }
        val longDataset = TransitDataset(
            updatedAt = "2026-12-09T00:00:00Z",
            operators = mapOf("OP_LONG" to op),
            lines = mapOf("LINE_LONG" to line),
            stations = stations,
            edges = edges
        )
        val longRouter = TransitRouter(longDataset)
        val routes = longRouter.searchRoutes("st_0", "st_${stationCount - 1}")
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
                if (s > 0) {
                    edges.add(Edge(from = "st_${c}_${s - 1}", to = id, lineId = lineId, minutes = 2, km = 1.4))
                }
            }
            if (c > 0) {
                edges.add(Edge(from = "st_${c - 1}_10", to = "st_${c}_10", lineId = lineId, minutes = 3, km = 0.5))
                edges.add(Edge(from = "st_${c - 1}_45", to = "st_${c}_45", lineId = lineId, minutes = 3, km = 0.5))
            }
        }
        val largeDataset = TransitDataset(
            updatedAt = "2026-12-09T00:00:00Z",
            operators = operators,
            lines = lines,
            stations = stations,
            edges = edges
        )
        val largeRouter = TransitRouter(largeDataset)
        val target = "st_${corridors / 2}_${stationsPerLine - 1}"
        // Warmup graph compilation + JIT
        largeRouter.searchRoutes("st_0_0", target)

        val t0 = System.nanoTime()
        val routes = largeRouter.searchRoutes("st_0_0", target)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertTrue(routes.isNotEmpty())
        val maxSteps = routes.maxOf { r -> r.segments.sumOf { it.stops.size - 1 } }
        assertTrue("Expected >42 steps, got $maxSteps", maxSteps > 42)
        assertTrue("9000-station search took too long: ${elapsedMs}ms", elapsedMs < 350.0)
    }

    @Test
    fun nationwideRoutesExposeApproxFareAndShinkansenSurchargeFlags() {
        val kantoRoutes = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "roppongi",
            options = SearchOptions(useToeiFreePass = true)
        )
        assertTrue(kantoRoutes.isNotEmpty())
        assertFalse(kantoRoutes.first().hasApproxFare)
        assertFalse(kantoRoutes.first().hasExpressSurcharge)

        val takadaToTokyo = router.searchRoutes(
            fromId = "takada_2",
            toId = "tokyo",
            options = SearchOptions(useToeiFreePass = true, includeToeiBus = false)
        )
        assertTrue("takada_2 -> tokyo should return routes", takadaToTokyo.isNotEmpty())
        assertTrue(
            "Expected at least one route with Shinkansen surcharge flag",
            takadaToTokyo.any { it.hasExpressSurcharge }
        )
        assertTrue(
            "Expected estimated fare flag from Echigo Tokimeki Railway",
            takadaToTokyo.any { it.hasApproxFare }
        )

        val okinawaRoutes = router.searchRoutes(
            fromId = "naha_airport",
            toId = "shuri",
            options = SearchOptions(useToeiFreePass = false, includeToeiBus = false)
        )
        assertTrue("naha_airport -> shuri should return routes", okinawaRoutes.isNotEmpty())
        assertFalse(okinawaRoutes.first().hasExpressSurcharge)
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
            Triple("tokyo", "hakata", false),
            Triple("tokyo", "sapporo", true),
            Triple("etchuunakajima", "kaizaki", false)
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
        val subwayTicketIc = SearchOptions(
            useToeiFreePass = false,
            passMode = PassMode.TOKYO_SUBWAY_TICKET,
            fareType = FareType.IC
        )

        // Tokyo Sakura Tram (Toden Arakawa Line): flat 168 IC / 170 ticket, NOT free with Tokyo Subway Ticket
        assertEquals(168, calc.calculateOperatorFare("TOEI", 5.1, noPassIc, "TOEI_ARAKAWA"))
        assertEquals(170, calc.calculateOperatorFare("TOEI", 5.1, noPassTicket, "TOEI_ARAKAWA"))
        assertEquals(168, calc.calculateOperatorFare("TOEI", 5.1, subwayTicketIc, "TOEI_ARAKAWA"))

        // Nippori-Toneri Liner
        assertEquals(168, calc.calculateOperatorFare("TOEI", 1.8, noPassIc, "TOEI_TONERI"))
        assertEquals(231, calc.calculateOperatorFare("TOEI", 3.5, noPassIc, "TOEI_TONERI"))
        assertEquals(290, calc.calculateOperatorFare("TOEI", 6.0, noPassTicket, "TOEI_TONERI"))
        assertEquals(335, calc.calculateOperatorFare("TOEI", 9.0, noPassIc, "TOEI_TONERI"))
        assertEquals(335, calc.calculateOperatorFare("TOEI", 9.0, subwayTicketIc, "TOEI_TONERI"))

        // Toei Subway
        assertEquals(178, calc.calculateOperatorFare("TOEI", 3.0, noPassIc, "TOEI_OEDO"))
        assertEquals(272, calc.calculateOperatorFare("TOEI", 12.0, noPassIc, "TOEI_OEDO"))
        assertEquals(280, calc.calculateOperatorFare("TOEI", 12.0, noPassTicket, "TOEI_OEDO"))
        assertEquals(430, calc.calculateOperatorFare("TOEI", 30.0, noPassIc, "TOEI_OEDO"))
        assertEquals(0, calc.calculateOperatorFare("TOEI", 12.0, subwayTicketIc, "TOEI_OEDO"))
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

        val searchedIc = router.searchRoutes(
            "musashi_koganei",
            "kita_senju",
            SearchOptions(useToeiFreePass = true, fareType = FareType.IC, includeToeiBus = true, accessibleTransfer = true)
        )
        val txRoute = searchedIc.firstOrNull { r -> r.segments.any { it.lineId == "MIR_TX" } }
        assertNotNull("searchRoutes(musashi_koganei -> kita_senju) must include TX route", txRoute)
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
    fun jrWestUrbanAndJrCentralNagoyaBfAndSpecialFares() {
        val noPassIc = SearchOptions(useToeiFreePass = false, fareType = FareType.IC)

        val osakaSannomiya = evaluateSteps(
            findLineRestrictedSteps("osaka", "sannomiya_2", setOf("JR_WEST_TOUKAIDOUSEN")),
            noPassIc
        )
        assertEquals(590, osakaSannomiya.totalFare)
        assertTrue(osakaSannomiya.segments.first().isApproxFare)

        val osakaKyoto = evaluateSteps(
            findLineRestrictedSteps("osaka", "kyoto", setOf("JR_WEST_TOUKAIDOUSEN")),
            noPassIc
        )
        assertEquals(760, osakaKyoto.totalFare)

        assertEquals(180, evaluateSteps(findLineRestrictedSteps("nagoya", "kanayama", setOf("JR_CENTRAL_TOUKAIDOUSEN")), noPassIc).totalFare)
        assertEquals(480, evaluateSteps(findLineRestrictedSteps("nagoya", "gifu", setOf("JR_CENTRAL_TOUKAIDOUSEN")), noPassIc).totalFare)
        assertEquals(690, evaluateSteps(findLineRestrictedSteps("nagoya", "tajimi", setOf("JR_CENTRAL_CHUUOUSEN")), noPassIc).totalFare)
        assertEquals(340, evaluateSteps(findLineRestrictedSteps("obu", "taketoyo", setOf("JR_CENTRAL_TAKETOYOSEN")), noPassIc).totalFare)
        assertEquals(1340, evaluateSteps(findLineRestrictedSteps("shizuoka", "hamamatsu", setOf("JR_CENTRAL_TOUKAIDOUSEN")), noPassIc).totalFare)

        val jrcSearch = router.searchRoutes("nagoya", "tajimi", noPassIc)
        assertTrue("searchRoutes(名古屋->多治見) must include 690", jrcSearch.any { it.totalFare == 690 })
    }

    @Test
    fun keihanKintetsuKeihannaNankaiKixAndKeiseiAddOns() {
        val noPassIc = SearchOptions(useToeiFreePass = false, fareType = FareType.IC)
        val noPassTicket = SearchOptions(useToeiFreePass = false, fareType = FareType.TICKET)

        // 京阪 +60円加算 & 通し上限60円
        assertEquals(550, evaluateSteps(findLineRestrictedSteps("yodoyabashi", "demachiyanagi", setOf("KEIHAN_KEIHANHONSEN", "KEIHAN_OUTOUSEN")), noPassIc).totalFare)
        assertEquals(300, evaluateSteps(findLineRestrictedSteps("kyobashi_2", "nakanoshima_3", setOf("KEIHAN_KEIHANHONSEN", "KEIHAN_NAKANOSHIMASEN")), noPassIc).totalFare)
        val keihanThrough = findLineRestrictedSteps("demachiyanagi", "sanjo", setOf("KEIHAN_OUTOUSEN")) +
            findLineRestrictedSteps("sanjo", "temmabashi", setOf("KEIHAN_KEIHANHONSEN")) +
            findLineRestrictedSteps("temmabashi", "nakanoshima_3", setOf("KEIHAN_NAKANOSHIMASEN"))
        assertEquals(560, evaluateSteps(keihanThrough, noPassIc).totalFare)

        // 近鉄けいはんな線 addOnTable
        assertEquals(220, evaluateSteps(findLineRestrictedSteps("nagata_2", "aramoto", setOf("KINTETSU_KEIHANNASEN")), noPassIc).totalFare)
        assertEquals(540, evaluateSteps(findLineRestrictedSteps("aramoto", "gakken_nara_tomigaoka", setOf("KINTETSU_KEIHANNASEN")), noPassIc).totalFare)
        assertEquals(620, evaluateSteps(findLineRestrictedSteps("nagata_2", "gakken_nara_tomigaoka", setOf("KINTETSU_KEIHANNASEN")), noPassIc).totalFare)
        val keihannaSearch = router.searchRoutes("nagata_2", "gakken_nara_tomigaoka", noPassIc)
        assertTrue("searchRoutes(長田->学研奈良登美ヶ丘) must include 620", keihannaSearch.any { it.totalFare == 620 })

        // 南海関空 & 京成成田 & 東京メトロ綾瀬-北千住 & JR新宿-八王子
        assertEquals(370, evaluateSteps(findLineRestrictedSteps("rinku_town", "kansai_airport", setOf("NANKAI_KUUKOUSEN")), noPassIc).totalFare)
        assertEquals(520, evaluateSteps(findLineRestrictedSteps("izumisano", "kansai_airport", setOf("NANKAI_KUUKOUSEN")), noPassIc).totalFare)
        assertEquals(970, evaluateSteps(findLineRestrictedSteps("namba_2", "kansai_airport", setOf("NANKAI_NANKAIHONSEN", "NANKAI_KUUKOUSEN")), noPassIc).totalFare)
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

        assertEquals("estimated", dataset.lines["NANKAI_SEMBOKUSEN"]?.fareAccuracy)
        assertEquals("exact", dataset.operators["NANKAI"]?.fareAccuracy)
        assertTrue(dataset.lines["KEISEI_MATSUDO"]?.separateFareGroup == true)
    }
}
