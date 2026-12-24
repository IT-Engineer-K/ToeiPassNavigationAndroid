package com.konju.toeipassnavi.engine

import android.content.Context
import org.json.JSONObject

data class SavedSearchState(
    val fromStationId: String? = null,
    val toStationId: String? = null,
    val passMode: PassMode? = null,
    val accessibleTransfer: Boolean? = null,
    val includeToeiBus: Boolean? = null
)

object SearchStateCodec {

    fun encode(state: SavedSearchState): String {
        val obj = JSONObject()
        if (!state.fromStationId.isNullOrBlank()) {
            obj.put("from", state.fromStationId.trim())
        }
        if (!state.toStationId.isNullOrBlank()) {
            obj.put("to", state.toStationId.trim())
        }
        if (state.passMode != null) {
            obj.put("passMode", state.passMode.name)
        }
        if (state.accessibleTransfer != null) {
            obj.put("accessibleTransfer", state.accessibleTransfer)
        }
        if (state.includeToeiBus != null) {
            obj.put("includeToeiBus", state.includeToeiBus)
        }
        return obj.toString()
    }

    fun decode(jsonText: String): SavedSearchState {
        if (jsonText.isBlank()) return SavedSearchState()
        return try {
            val obj = JSONObject(jsonText)
            val from = obj.optString("from", "").trim().takeIf { it.isNotEmpty() }
            val to = obj.optString("to", "").trim().takeIf { it.isNotEmpty() }
            val passModeRaw = obj.optString("passMode", "").trim()
            val passMode = PassMode.entries.firstOrNull { it.name == passModeRaw }
            val accessibleTransfer = if (obj.has("accessibleTransfer")) {
                obj.optBoolean("accessibleTransfer", true)
            } else {
                null
            }
            val includeToeiBus = if (obj.has("includeToeiBus")) {
                obj.optBoolean("includeToeiBus", true)
            } else {
                null
            }
            SavedSearchState(
                fromStationId = from,
                toStationId = to,
                passMode = passMode,
                accessibleTransfer = accessibleTransfer,
                includeToeiBus = includeToeiBus
            )
        } catch (_: Exception) {
            SavedSearchState()
        }
    }
}

interface SearchStateStorage {
    fun loadState(): SavedSearchState
    fun saveState(state: SavedSearchState)
    fun clearState()
}

class InMemorySearchStateStorage(
    initialState: SavedSearchState = SavedSearchState()
) : SearchStateStorage {
    private var state: SavedSearchState = initialState

    override fun loadState(): SavedSearchState = state

    override fun saveState(state: SavedSearchState) {
        this.state = state
    }

    override fun clearState() {
        this.state = SavedSearchState()
    }
}

/**
 * 前回の検索条件（駅・乗車券モード・検索オプション）を端末ローカルの SharedPreferences へ永続化するストア。
 */
class SearchStateStore(context: Context) : SearchStateStorage {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadState(): SavedSearchState {
        val raw = prefs.getString(KEY_SEARCH_STATE, null) ?: return SavedSearchState()
        return SearchStateCodec.decode(raw)
    }

    override fun saveState(state: SavedSearchState) {
        prefs.edit().putString(KEY_SEARCH_STATE, SearchStateCodec.encode(state)).apply()
    }

    override fun clearState() {
        prefs.edit().remove(KEY_SEARCH_STATE).apply()
    }

    companion object {
        private const val PREFS_NAME = "toei_pass_navi_prefs"
        private const val KEY_SEARCH_STATE = "last_search_state_v1"
    }
}
