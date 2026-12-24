package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteHistoryStoreTest {

    private val validStations = setOf(
        "musashi_koganei",
        "roppongi",
        "shinjuku",
        "kanda",
        "asakusa",
        "otemachi",
        "daiba",
        "shibuya",
        "ueno"
    )

    private val stationNames = mapOf(
        "musashi_koganei" to "武蔵小金井",
        "roppongi" to "六本木",
        "shinjuku" to "新宿",
        "kanda" to "神田",
        "asakusa" to "浅草",
        "otemachi" to "大手町"
    )

    @Test
    fun rejectsSameStationBlankAndInvalidIds() {
        var history = emptyList<RouteHistoryEntry>()
        history = RouteHistoryCodec.recordSearch(history, "shinjuku", "shinjuku", 100L) { it in validStations }
        history = RouteHistoryCodec.recordSearch(history, "unknown", "shinjuku", 101L) { it in validStations }
        history = RouteHistoryCodec.recordSearch(history, "", "shinjuku", 102L) { it in validStations }
        assertTrue(history.isEmpty())
    }

    @Test
    fun recordsNewestFirstDeduplicatesPromotesAndCapsAtEight() {
        var history = emptyList<RouteHistoryEntry>()
        val pairs = listOf(
            "musashi_koganei" to "roppongi",
            "shinjuku" to "kanda",
            "kanda" to "asakusa",
            "asakusa" to "otemachi",
            "otemachi" to "daiba",
            "daiba" to "shibuya",
            "shibuya" to "ueno",
            "ueno" to "shinjuku",
            "roppongi" to "daiba"
        )
        pairs.forEachIndexed { idx, (from, to) ->
            history = RouteHistoryCodec.recordSearch(
                current = history,
                fromStationId = from,
                toStationId = to,
                nowMs = (idx + 1) * 1000L,
                isValidStationId = { it in validStations }
            )
        }
        assertEquals(RouteHistoryCodec.MAX_ITEMS, history.size)
        assertEquals("roppongi" to "daiba", history.first().fromStationId to history.first().toStationId)
        assertEquals("shinjuku" to "kanda", history.last().fromStationId to history.last().toStationId)

        // 既存ペアの再検索は先頭へ昇格し重複しない
        history = RouteHistoryCodec.recordSearch(
            current = history,
            fromStationId = "shinjuku",
            toStationId = "kanda",
            nowMs = 99_000L,
            isValidStationId = { it in validStations }
        )
        assertEquals(RouteHistoryCodec.MAX_ITEMS, history.size)
        assertEquals("shinjuku" to "kanda", history.first().fromStationId to history.first().toStationId)
        assertEquals(1, history.count { it.fromStationId == "shinjuku" && it.toStationId == "kanda" })
    }

    @Test
    fun recordsViaStationsDeduplicatesByRouteKeyAndMaintainsBackwardCompatibility() {
        var history = emptyList<RouteHistoryEntry>()
        // 同じ from->to でも経由が違えば別エントリとして保存される
        history = RouteHistoryCodec.recordSearch(
            current = history,
            fromStationId = "musashi_koganei",
            toStationId = "asakusa",
            viaStationIds = emptyList(),
            nowMs = 1000L,
            isValidStationId = { it in validStations }
        )
        history = RouteHistoryCodec.recordSearch(
            current = history,
            fromStationId = "musashi_koganei",
            toStationId = "asakusa",
            viaStationIds = listOf("kanda", "otemachi", "kanda", "musashi_koganei", "roppongi", "daiba"),
            nowMs = 2000L,
            isValidStationId = { it in validStations }
        )
        assertEquals(2, history.size)
        assertEquals(listOf("kanda", "otemachi", "roppongi"), history[0].viaStationIds)
        assertTrue(history[1].viaStationIds.isEmpty())

        // 同じ経由付きルートを再検索すると先頭へ昇格する
        history = RouteHistoryCodec.recordSearch(
            current = history,
            fromStationId = "musashi_koganei",
            toStationId = "asakusa",
            viaStationIds = emptyList(),
            nowMs = 3000L,
            isValidStationId = { it in validStations }
        )
        assertEquals(2, history.size)
        assertTrue(history[0].viaStationIds.isEmpty())

        // via なしの旧JSON形式でも安全にデコードできる
        val legacyDecoded = RouteHistoryCodec.decode("""[{"from":"shinjuku","to":"kanda","updatedAt":500}]""")
        assertEquals(1, legacyDecoded.size)
        assertTrue(legacyDecoded[0].viaStationIds.isEmpty())

        // via ありのラベル生成
        val merged = RouteHistoryCodec.buildQuickQueries(
            history = history,
            presets = emptyList(),
            getStationName = { stationNames[it] ?: it },
            viaPrefix = "経由"
        )
        assertEquals("武蔵小金井 → 浅草", merged[0].label)
        assertEquals("武蔵小金井 → (経由: 神田・大手町・六本木) → 浅草", merged[1].label)
        assertEquals(listOf("kanda", "otemachi", "roppongi"), merged[1].viaStationIds)
    }

    @Test
    fun buildQuickQueriesMergesHistoryBeforePresetsWithoutDuplicates() {
        val history = listOf(
            RouteHistoryEntry("asakusa", "otemachi", 3000L),
            RouteHistoryEntry("musashi_koganei", "roppongi", 2000L)
        )
        val presets = listOf(
            PresetQuery("musashi_koganei", "roppongi", "武蔵小金井 → 六本木"),
            PresetQuery("musashi_koganei", "asakusa", "武蔵小金井 → 浅草")
        )
        val merged = RouteHistoryCodec.buildQuickQueries(
            history = history,
            presets = presets,
            getStationName = { stationNames[it] ?: it }
        )

        assertEquals(3, merged.size)
        assertTrue(merged[0].isHistory)
        assertEquals("浅草 → 大手町", merged[0].label)
        assertTrue(merged[1].isHistory)
        assertEquals("武蔵小金井 → 六本木", merged[1].label)
        assertEquals(false, merged[2].isHistory)
        assertEquals("武蔵小金井 → 浅草", merged[2].label)
    }

    @Test
    fun encodeAndDecodeHandlesCorruptedJsonSafely() {
        assertTrue(RouteHistoryCodec.decode("{broken json").isEmpty())
        val entries = listOf(
            RouteHistoryEntry("shinjuku", "kanda", 1234L),
            RouteHistoryEntry("asakusa", "otemachi", 5678L, listOf("kanda"))
        )
        val decoded = RouteHistoryCodec.decode(RouteHistoryCodec.encode(entries))
        assertEquals(entries, decoded)
    }
}
