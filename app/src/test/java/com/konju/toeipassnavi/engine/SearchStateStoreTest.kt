package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchStateStoreTest {

    @Test
    fun encodeAndDecodeRoundTripsAllFieldsIncludingViaStations() {
        val state = SavedSearchState(
            fromStationId = "tokyo",
            toStationId = "roppongi",
            passMode = PassMode.NONE,
            accessibleTransfer = false,
            includeToeiBus = false,
            viaStationIds = listOf("kanda", "otemachi")
        )
        val decoded = SearchStateCodec.decode(SearchStateCodec.encode(state))
        assertEquals(state, decoded)
    }

    @Test
    fun decodeHandlesLegacyTokyoSubwayTicketPassModeSafely() {
        val legacy = SearchStateCodec.decode("""{"from":"tokyo","to":"roppongi","passMode":"TOKYO_SUBWAY_TICKET"}""")
        assertEquals("tokyo", legacy.fromStationId)
        assertEquals("roppongi", legacy.toStationId)
        assertNull(legacy.passMode)
    }

    @Test
    fun decodeHandlesCorruptedJsonUnknownPassModeAndLegacyNoViaSafely() {
        assertEquals(SavedSearchState(), SearchStateCodec.decode("{broken"))
        val partial = SearchStateCodec.decode("""{"from":"shinjuku","passMode":"UNKNOWN_MODE","includeToeiBus":false}""")
        assertEquals("shinjuku", partial.fromStationId)
        assertNull(partial.toStationId)
        assertNull(partial.passMode)
        assertNull(partial.accessibleTransfer)
        assertEquals(false, partial.includeToeiBus)
        assertEquals(emptyList<String>(), partial.viaStationIds)
    }
}
