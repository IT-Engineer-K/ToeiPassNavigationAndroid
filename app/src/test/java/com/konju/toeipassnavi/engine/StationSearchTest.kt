package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class StationSearchTest {

    private lateinit var dataset: TransitDataset

    @Before
    fun setUp() {
        val assetFile = listOf(
            File("src/main/assets/transit-data.json"),
            File("app/src/main/assets/transit-data.json")
        ).firstOrNull { it.exists() }
        requireNotNull(assetFile) { "transit-data.json should exist in assets" }
        dataset = TransitDataParser.parse(assetFile.readText(Charsets.UTF_8))
    }

    @Test
    fun stationSearchRanksExactAndPrefixMatchesAboveAreaAndNormalizesKatakana() {
        val tokyoResults = dataset.filterStations("東京")
        assertTrue("東京 search must match stations", tokyoResults.isNotEmpty())
        assertEquals("tokyo", tokyoResults.first().id)

        val katakanaResults = dataset.filterStations("トウキョウ")
        assertTrue("カタカナ トウキョウ must not return 0 results", katakanaResults.isNotEmpty())
        assertEquals("tokyo", katakanaResults.first().id)

        val halfWidthKatakanaResults = dataset.filterStations("ﾄｳｷｮｳ")
        assertTrue(halfWidthKatakanaResults.isNotEmpty())
        assertEquals("tokyo", halfWidthKatakanaResults.first().id)

        val englishResults = dataset.filterStations("Tokyo")
        assertTrue(englishResults.isNotEmpty())
        assertEquals("tokyo", englishResults.first().id)

        assertEquals("ueno", dataset.filterStations("上野").first().id)
        assertEquals("ikebukuro", dataset.filterStations("池袋").first().id)
        assertEquals("shinjuku", dataset.filterStations("新宿").first().id)
        assertEquals("shinagawa", dataset.filterStations("品川").first().id)

        // area（"東京23区"）のみ一致する駅は名前一致駅より後ろに配置される
        val bigSightIdx = tokyoResults.indexOfFirst { it.id == "tokyo_big_sight" }
        val shibuyaIdx = tokyoResults.indexOfFirst { it.id == "shibuya" }
        assertTrue(bigSightIdx in 1 until tokyoResults.size)
        if (shibuyaIdx >= 0) {
            assertTrue("area-only match must rank after name prefix match", bigSightIdx < shibuyaIdx)
        }
    }
}
