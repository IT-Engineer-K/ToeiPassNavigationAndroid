package com.konju.toeipassnavi.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteViaStoreTest {

    private val validStations = setOf(
        "shinjuku",
        "kanda",
        "asakusa",
        "otemachi",
        "roppongi",
        "daiba",
        "shibuya"
    )

    @Test
    fun capsAtFiveDropsOldestAndDeduplicates() {
        var favorites = emptyList<String>()
        val ids = listOf("shinjuku", "kanda", "asakusa", "otemachi", "roppongi", "daiba")
        for (id in ids) {
            favorites = FavoriteViaCodec.addFavorite(favorites, id) { it in validStations }
        }
        assertEquals(FavoriteViaCodec.MAX_ITEMS, favorites.size)
        assertEquals(listOf("kanda", "asakusa", "otemachi", "roppongi", "daiba"), favorites)

        // 重複追加は順序や件数を変えない
        favorites = FavoriteViaCodec.addFavorite(favorites, "asakusa") { it in validStations }
        assertEquals(listOf("kanda", "asakusa", "otemachi", "roppongi", "daiba"), favorites)

        // 無効駅・空白は無視する
        favorites = FavoriteViaCodec.addFavorite(favorites, "unknown") { it in validStations }
        favorites = FavoriteViaCodec.addFavorite(favorites, "   ") { it in validStations }
        assertEquals(listOf("kanda", "asakusa", "otemachi", "roppongi", "daiba"), favorites)
    }

    @Test
    fun toggleAndRemoveUpdateFavoritesSafely() {
        var favorites = FavoriteViaCodec.toggleFavorite(emptyList(), "kanda") { it in validStations }
        assertEquals(listOf("kanda"), favorites)

        favorites = FavoriteViaCodec.toggleFavorite(favorites, "otemachi") { it in validStations }
        assertEquals(listOf("kanda", "otemachi"), favorites)

        favorites = FavoriteViaCodec.toggleFavorite(favorites, "kanda") { it in validStations }
        assertEquals(listOf("otemachi"), favorites)

        favorites = FavoriteViaCodec.removeFavorite(favorites, "otemachi")
        assertTrue(favorites.isEmpty())
    }

    @Test
    fun encodeAndDecodeHandlesCorruptedJsonSafely() {
        assertTrue(FavoriteViaCodec.decode("{broken").isEmpty())
        assertTrue(FavoriteViaCodec.decode("").isEmpty())
        val items = listOf("kanda", "otemachi", "roppongi")
        val decoded = FavoriteViaCodec.decode(FavoriteViaCodec.encode(items))
        assertEquals(items, decoded)
    }
}
