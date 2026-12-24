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
            passMode = PassMode.TOKYO_SUBWAY_TICKET,
            accessibleTransfer = false,
            includeToeiBus = false,
            viaStationIds = listOf("kanda", "otemachi")
        )
        val decoded = SearchStateCodec.decode(SearchStateCodec.encode(state))
        assertEquals(state, decoded)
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
