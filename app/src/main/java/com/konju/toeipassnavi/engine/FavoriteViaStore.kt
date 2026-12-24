package com.konju.toeipassnavi.engine

import android.content.Context
import org.json.JSONArray

/**
 * よく使う途中駅（お気に入り途中駅、最大5件）の JSON 変換・正規化ロジック。
 */
object FavoriteViaCodec {

    const val MAX_ITEMS = 5

    fun normalize(
        entries: List<String>,
        maxItems: Int = MAX_ITEMS,
        isValidStationId: (String) -> Boolean = { true }
    ): List<String> {
        if (maxItems <= 0 || entries.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val cleaned = ArrayList<String>(minOf(entries.size, maxItems))
        for (raw in entries) {
            val id = raw.trim()
            if (id.isEmpty()) continue
            if (!isValidStationId(id)) continue
            if (!seen.add(id)) continue
            cleaned.add(id)
            if (cleaned.size >= maxItems) break
        }
        return cleaned
    }

    fun encode(entries: List<String>): String {
        val array = JSONArray()
        for (id in entries) {
            array.put(id)
        }
        return array.toString()
    }

    fun decode(jsonText: String): List<String> {
        if (jsonText.isBlank()) return emptyList()
        return try {
            val array = JSONArray(jsonText)
            val raw = ArrayList<String>(array.length())
            for (i in 0 until array.length()) {
                val id = array.optString(i, "").trim()
                if (id.isNotEmpty()) raw.add(id)
            }
            normalize(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addFavorite(
        current: List<String>,
        stationId: String,
        maxItems: Int = MAX_ITEMS,
        isValidStationId: (String) -> Boolean = { true }
    ): List<String> {
        val id = stationId.trim()
        val normalized = normalize(current, maxItems, isValidStationId)
        if (id.isEmpty() || !isValidStationId(id)) return normalized
        if (id in normalized) return normalized
        val next = if (normalized.size >= maxItems) {
            normalized.drop(normalized.size - maxItems + 1) + id
        } else {
            normalized + id
        }
        return normalize(next, maxItems, isValidStationId)
    }

    fun removeFavorite(
        current: List<String>,
        stationId: String,
        maxItems: Int = MAX_ITEMS,
        isValidStationId: (String) -> Boolean = { true }
    ): List<String> {
        val id = stationId.trim()
        val normalized = normalize(current, maxItems, isValidStationId)
        if (id.isEmpty()) return normalized
        return normalized.filterNot { it == id }
    }

    fun toggleFavorite(
        current: List<String>,
        stationId: String,
        maxItems: Int = MAX_ITEMS,
        isValidStationId: (String) -> Boolean = { true }
    ): List<String> {
        val id = stationId.trim()
        val normalized = normalize(current, maxItems, isValidStationId)
        if (id.isEmpty() || !isValidStationId(id)) return normalized
        return if (id in normalized) {
            removeFavorite(normalized, id, maxItems, isValidStationId)
        } else {
            addFavorite(normalized, id, maxItems, isValidStationId)
        }
    }
}

interface FavoriteViaStorage {
    fun loadFavorites(): List<String>
    fun saveFavorites(stationIds: List<String>)
    fun clearFavorites()
}

class InMemoryFavoriteViaStorage(
    initialFavorites: List<String> = emptyList()
) : FavoriteViaStorage {
    private var favorites: List<String> = FavoriteViaCodec.normalize(initialFavorites)

    override fun loadFavorites(): List<String> = favorites

    override fun saveFavorites(stationIds: List<String>) {
        this.favorites = FavoriteViaCodec.normalize(stationIds)
    }

    override fun clearFavorites() {
        this.favorites = emptyList()
    }
}

/**
 * よく使う途中駅（お気に入り途中駅）を端末ローカルの SharedPreferences へ永続化するストア。
 */
class FavoriteViaStore(context: Context) : FavoriteViaStorage {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadFavorites(): List<String> {
        val raw = prefs.getString(KEY_FAVORITE_VIA, null) ?: return emptyList()
        return FavoriteViaCodec.decode(raw)
    }

    override fun saveFavorites(stationIds: List<String>) {
        val normalized = FavoriteViaCodec.normalize(stationIds)
        prefs.edit().putString(KEY_FAVORITE_VIA, FavoriteViaCodec.encode(normalized)).apply()
    }

    override fun clearFavorites() {
        prefs.edit().remove(KEY_FAVORITE_VIA).apply()
    }

    companion object {
        private const val PREFS_NAME = "toei_pass_navi_prefs"
        private const val KEY_FAVORITE_VIA = "favorite_via_stations_v1"
    }
}
