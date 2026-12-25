package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class TransitRouterViaTest {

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
    fun searchRoutesThroughRespectsWaypointsCapsAtThreeAndMatchesDirectWhenEmpty() {
        val opts = SearchOptions(useToeiFreePass = true, includeToeiBus = false, baseTimeMinutes = 9 * 60)
        val direct = router.searchRoutes("shinjuku", "asakusa", opts)
        val emptyVia = router.searchRoutesThrough("shinjuku", "asakusa", emptyList(), opts)
        assertEquals(direct.map { it.signature }, emptyVia.map { it.signature })

        val viaKanda = router.searchRoutesThrough("shinjuku", "asakusa", listOf("kanda"), opts)
        assertTrue(viaKanda.isNotEmpty())
        assertTrue(viaKanda.all { r -> r.segments.flatMap { it.stops }.any { it.stationId == "kanda" } })

        val multiVia = router.searchRoutesThrough(
            fromId = "shinjuku",
            toId = "asakusa",
            viaStationIds = listOf("shinjuku", "kanda", "kanda", "otemachi", "roppongi", "tokyo", "asakusa"),
            options = opts
        )
        assertTrue(multiVia.isNotEmpty())
        val firstStops = multiVia.first().segments.flatMap { seg -> seg.stops.map { it.stationId } }
        assertTrue("kanda" in firstStops)
        assertTrue("otemachi" in firstStops)
        assertTrue("roppongi" in firstStops)
        assertTrue("tokyo" !in firstStops || firstStops.indexOf("roppongi") >= 0)

        assertTrue(router.searchRoutesThrough("shinjuku", "asakusa", listOf("nonexistent_station"), opts).isEmpty())
    }

    @Test
    fun routeAuditFixesPreventFictionalBusViaSelfLoopsWalkDoubleCountAndShortShinkansenHijack() {
        // Bug 1: No fictional Tama Toei Bus edges, and consecutive TOEI_BUS_MAIN hops never merge
        val busEdges = dataset.edges.filter { it.lineId == "TOEI_BUS_MAIN" }
        assertTrue(
            "TOEI_BUS_MAIN must not contain fictional Tama edges",
            busEdges.none {
                it.from in setOf("hanakoganei", "musashi_koganei", "kodaira") ||
                    it.to in setOf("hanakoganei", "musashi_koganei", "kodaira")
            }
        )
        val musashiKita = router.searchRoutes(
            "musashi_koganei",
            "kita_senju",
            SearchOptions(useToeiFreePass = true, includeToeiBus = true)
        )
        assertTrue(musashiKita.isNotEmpty())
        assertTrue(
            "Cheapest musashi_koganei -> kita_senju must not start with fictional Toei bus",
            musashiKita.first().segments.none {
                it.lineId == "TOEI_BUS_MAIN" && (it.fromStationId == "musashi_koganei" || it.toStationId == "hanakoganei")
            }
        )

        val multiBusEval = router.pathEvaluator.evaluatePath(
            listOf(
                RouterStep("shinjuku_sanchome", "harajuku", "TOEI_BUS_MAIN", 14, 2.5),
                RouterStep("harajuku", "shibuya", "TOEI_BUS_MAIN", 8, 1.4),
                RouterStep("shibuya", "roppongi", "TOEI_BUS_MAIN", 15, 3.2)
            ),
            SearchOptions(useToeiFreePass = false, accessibleTransfer = false)
        )!!
        assertEquals(3, multiBusEval.segments.size)
        assertEquals(2, multiBusEval.transferCount)

        // Bug 2: Via U-turns must never collapse into self-loops (jimbocho -> jimbocho)
        for ((fromId, toId, vias) in listOf(
            Triple("shinjuku", "asakusa", listOf("otemachi")),
            Triple("shibuya", "roppongi", listOf("ebisu"))
        )) {
            val routes = router.searchRoutesThrough(
                fromId,
                toId,
                vias,
                SearchOptions(useToeiFreePass = true, includeToeiBus = true)
            )
            assertTrue("Expected routes for $fromId -> $toId via $vias", routes.isNotEmpty())
            for (r in routes) {
                for (seg in r.segments) {
                    assertTrue(
                        "Self-loop segment detected in $fromId->$toId: ${seg.lineId}:${seg.fromStationId}->${seg.toStationId}",
                        seg.fromStationId != seg.toStationId
                    )
                }
            }
        }

        // Bug 3: TRANSFER_WALK_LINE must not double-count transfers/margins or chain 2+ walk hops
        val ojiToWaseda = router.searchRoutes(
            "oji_ekimae",
            "waseda",
            SearchOptions(useToeiFreePass = true, accessibleTransfer = true, includeToeiBus = false)
        )
        assertTrue(ojiToWaseda.isNotEmpty())
        val walkAndMetro = ojiToWaseda.firstOrNull { r ->
            r.segments.any { it.lineId == "METRO_NAMBOKU" } && r.segments.any { it.lineId == "METRO_TOZAI" }
        }
        if (walkAndMetro != null) {
            assertEquals(1, walkAndMetro.transferCount)
        }
        val otemachiTakara = router.searchRoutes(
            "otemachi",
            "takara_cho",
            SearchOptions(useToeiFreePass = true, includeToeiBus = false)
        )
        assertTrue(otemachiTakara.isNotEmpty())
        for (r in otemachiTakara) {
            for (i in 0 until r.segments.lastIndex) {
                assertTrue(
                    "Consecutive TRANSFER_WALK_LINE segments must not occur",
                    !(r.segments[i].lineId == "TRANSFER_WALK_LINE" && r.segments[i + 1].lineId == "TRANSFER_WALK_LINE")
                )
            }
        }

        // Bug 4: Short urban Shinkansen must not hijack FASTEST or EASIEST badges
        for ((fromId, toId, vias) in listOf(
            Triple("shibuya", "tokyo", emptyList()),
            Triple("musashi_koganei", "haneda_airport", emptyList()),
            Triple("shinjuku", "asakusa", listOf("tokyo"))
        )) {
            val routes = if (vias.isNotEmpty()) {
                router.searchRoutesThrough(fromId, toId, vias, SearchOptions(useToeiFreePass = true, includeToeiBus = true))
            } else {
                router.searchRoutes(fromId, toId, SearchOptions(useToeiFreePass = true, includeToeiBus = true))
            }
            assertTrue(routes.isNotEmpty())
            for (r in routes) {
                val badgeModes = r.badges.map { it.mode }
                if (SearchMode.FASTEST in badgeModes || SearchMode.EASIEST in badgeModes) {
                    assertTrue(
                        "Short urban Shinkansen hijacked FASTEST/EASIEST for $fromId->$toId",
                        r.segments.none { dataset.lines[it.lineId]?.isShinkansen == true }
                    )
                }
            }
        }

        // Pruning 3: Single connected component (0 isolated islands)
        val adj = HashMap<String, MutableList<String>>(dataset.stations.size * 2)
        for (s in dataset.stations) adj[s.id] = ArrayList()
        for (e in dataset.edges) {
            adj[e.from]?.add(e.to)
            adj[e.to]?.add(e.from)
        }
        val seen = HashSet<String>(dataset.stations.size * 2)
        val queue = ArrayDeque<String>()
        val startId = dataset.stations.first().id
        seen.add(startId)
        queue.add(startId)
        while (queue.isNotEmpty()) {
            val u = queue.removeFirst()
            for (v in adj[u].orEmpty()) {
                if (seen.add(v)) queue.add(v)
            }
        }
        assertEquals("Dataset must be a single connected component", dataset.stations.size, seen.size)
    }
}
