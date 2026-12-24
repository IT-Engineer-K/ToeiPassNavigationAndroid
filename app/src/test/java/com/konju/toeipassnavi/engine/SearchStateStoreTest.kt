package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchStateStoreTest {

    @Test
    fun encodeAndDecodeRoundTripsAllFields() {
        val state = SavedSearchState(
            fromStationId = "tokyo",
            toStationId = "roppongi",
            passMode = PassMode.TOKYO_SUBWAY_TICKET,
            accessibleTransfer = false,
            includeToeiBus = false
        )
        val decoded = SearchStateCodec.decode(SearchStateCodec.encode(state))
        assertEquals(state, decoded)
    }

    @Test
    fun decodeHandlesCorruptedJsonAndUnknownPassModeSafely() {
        assertEquals(SavedSearchState(), SearchStateCodec.decode("{broken"))
        val partial = SearchStateCodec.decode("""{"from":"shinjuku","passMode":"UNKNOWN_MODE","includeToeiBus":false}""")
        assertEquals("shinjuku", partial.fromStationId)
        assertNull(partial.toStationId)
        assertNull(partial.passMode)
        assertNull(partial.accessibleTransfer)
        assertEquals(false, partial.includeToeiBus)
    }
}
