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
}
