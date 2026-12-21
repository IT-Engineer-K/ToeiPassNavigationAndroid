package com.konju.toeipassnavi.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class RouteHistoryEntry(
    val fromStationId: String,
    val toStationId: String,
    val updatedAtMs: Long
)

data class QuickRouteQuery(
    val fromStationId: String,
    val toStationId: String,
    val label: String,
    val isHistory: Boolean,
    val updatedAtMs: Long = 0L
)

/**
 * 経路検索履歴（よく使う区間・履歴）の JSON 変換・正規化・結合ロジック。
 * Web 版 history.js と同等の仕様（上限8件・重複排除・先頭昇格・壊れたデータ耐性）を提供する。
 */
object RouteHistoryCodec {

    const val MAX_ITEMS = 8

    fun encode(entries: List<RouteHistoryEntry>): String {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
            obj.put("from", entry.fromStationId)
            obj.put("to", entry.toStationId)
            obj.put("updatedAt", entry.updatedAtMs)
            array.put(obj)
        }
        return array.toString()
    }

    fun decode(jsonText: String): List<RouteHistoryEntry> {
        if (jsonText.isBlank()) return emptyList()
        return try {
            val array = JSONArray(jsonText)
            val result = ArrayList<RouteHistoryEntry>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val from = obj.optString("from", "").trim()
                val to = obj.optString("to", "").trim()
                if (from.isEmpty() || to.isEmpty()) continue
                val updatedAt = obj.optLong("updatedAt", 0L).coerceAtLeast(0L)
                result.add(RouteHistoryEntry(from, to, updatedAt))
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun normalizeEntries(
        entries: List<RouteHistoryEntry>,
        maxItems: Int = MAX_ITEMS,
        isValidStationId: (String) -> Boolean = { true }
    ): List<RouteHistoryEntry> {
        if (maxItems <= 0 || entries.isEmpty()) return emptyList()
        val seen = HashSet<Pair<String, String>>()
        val cleaned = ArrayList<RouteHistoryEntry>(minOf(entries.size, maxItems))
        for (item in entries) {
            val from = item.fromStationId.trim()
            val to = item.toStationId.trim()
            if (from.isEmpty() || to.isEmpty() || from == to) continue
            if (!isValidStationId(from) || !isValidStationId(to)) continue
            val pair = from to to
            if (!seen.add(pair)) continue
            cleaned.add(
                RouteHistoryEntry(
                    fromStationId = from,
                    toStationId = to,
                    updatedAtMs = item.updatedAtMs.coerceAtLeast(0L)
                )
            )
            if (cleaned.size >= maxItems) break
        }
        return cleaned
    }

    fun recordSearch(
        current: List<RouteHistoryEntry>,
        fromStationId: String,
        toStationId: String,
        nowMs: Long = System.currentTimeMillis(),
        maxItems: Int = MAX_ITEMS,
        isValidStationId: (String) -> Boolean = { true }
    ): List<RouteHistoryEntry> {
        val from = fromStationId.trim()
        val to = toStationId.trim()
        if (from.isEmpty() || to.isEmpty() || from == to) {
            return normalizeEntries(current, maxItems, isValidStationId)
        }
        if (!isValidStationId(from) || !isValidStationId(to)) {
            return normalizeEntries(current, maxItems, isValidStationId)
        }
        val filtered = current.filterNot {
            it.fromStationId.trim() == from && it.toStationId.trim() == to
        }
        val merged = listOf(RouteHistoryEntry(from, to, nowMs.coerceAtLeast(0L))) + filtered
        return normalizeEntries(merged, maxItems, isValidStationId)
    }

    fun buildQuickQueries(
        history: List<RouteHistoryEntry>,
        presets: List<PresetQuery>,
        getStationName: (String) -> String
    ): List<QuickRouteQuery> {
        val seen = HashSet<Pair<String, String>>()
        val merged = ArrayList<QuickRouteQuery>(history.size + presets.size)

        for (item in history) {
            val from = item.fromStationId.trim()
            val to = item.toStationId.trim()
            if (from.isEmpty() || to.isEmpty() || from == to) continue
            if (!seen.add(from to to)) continue
            merged.add(
                QuickRouteQuery(
                    fromStationId = from,
                    toStationId = to,
                    label = "${getStationName(from)} → ${getStationName(to)}",
                    isHistory = true,
                    updatedAtMs = item.updatedAtMs
                )
            )
        }

        for (preset in presets) {
            val from = preset.fromStationId.trim()
            val to = preset.toStationId.trim()
            if (from.isEmpty() || to.isEmpty() || from == to) continue
            if (!seen.add(from to to)) continue
            val fromName = getStationName(from)
            val toName = getStationName(to)
            val label = if (fromName != from || toName != to) {
                "$fromName → $toName"
            } else {
                preset.label.ifBlank { "$fromName → $toName" }
            }
            merged.add(
                QuickRouteQuery(
                    fromStationId = from,
                    toStationId = to,
                    label = label,
                    isHistory = false
                )
            )
        }

        return merged
    }
}

interface RouteHistoryStorage {
    fun loadHistory(): List<RouteHistoryEntry>
    fun saveHistory(entries: List<RouteHistoryEntry>)
    fun clearHistory()
}

class InMemoryRouteHistoryStorage(
    initialEntries: List<RouteHistoryEntry> = emptyList()
) : RouteHistoryStorage {
    private var entries: List<RouteHistoryEntry> = initialEntries.toList()

    override fun loadHistory(): List<RouteHistoryEntry> = entries

    override fun saveHistory(entries: List<RouteHistoryEntry>) {
        this.entries = entries.toList()
    }

    override fun clearHistory() {
        this.entries = emptyList()
    }
}

/**
 * 経路検索履歴を端末ローカルの SharedPreferences へ永続化するストア。
 */
class RouteHistoryStore(context: Context) : RouteHistoryStorage {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadHistory(): List<RouteHistoryEntry> {
        val raw = prefs.getString(KEY_ROUTE_HISTORY, null) ?: return emptyList()
        return RouteHistoryCodec.normalizeEntries(RouteHistoryCodec.decode(raw))
    }

    override fun saveHistory(entries: List<RouteHistoryEntry>) {
        val normalized = RouteHistoryCodec.normalizeEntries(entries)
        prefs.edit().putString(KEY_ROUTE_HISTORY, RouteHistoryCodec.encode(normalized)).apply()
    }

    override fun clearHistory() {
        prefs.edit().remove(KEY_ROUTE_HISTORY).apply()
    }

    companion object {
        private const val PREFS_NAME = "toei_pass_navi_prefs"
        private const val KEY_ROUTE_HISTORY = "route_history_v1"
    }
}
