package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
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
        assertEquals(200, dataset.stations.size)
        assertEquals(377, dataset.edges.size)
        assertEquals(34, dataset.lines.size)
        assertEquals(13, dataset.operators.size)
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
            options = SearchOptions(useToeiFreePass = false)
        ).first()

        val musashiToKinshichoWithPass = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "kinshicho",
            options = SearchOptions(useToeiFreePass = false, commuterPasses = listOf(pass))
        ).first()

        val musashiToKinshichoRegular = router.searchRoutes(
            fromId = "musashi_koganei",
            toId = "kinshicho",
            options = SearchOptions(useToeiFreePass = false)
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
}
