package com.konju.toeipassnavi.billing

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * オフライン起動時に広告解除状態を保持するための永続化境界。
 */
interface EntitlementStore {
    fun load(): EntitlementState?
    fun save(state: EntitlementState)
    fun clear()
}

class InMemoryEntitlementStore(
    initialState: EntitlementState? = null
) : EntitlementStore {
    @Volatile
    private var state: EntitlementState? = initialState

    override fun load(): EntitlementState? = state
    override fun save(state: EntitlementState) {
        this.state = state
    }
    override fun clear() {
        this.state = null
    }
}

internal object EntitlementStateCodec {
    private const val KEY_ACTIVE_IDS = "activeProductIds"
    private const val KEY_IS_AD_FREE = "isAdFree"
    private const val KEY_PENDING_IDS = "pendingProductIds"
    private const val KEY_LAST_SYNCED = "lastSyncedEpochMs"

    fun encode(state: EntitlementState): String {
        val root = JSONObject()
        root.put(KEY_ACTIVE_IDS, JSONArray(state.activeProductIds.sorted()))
        root.put(KEY_IS_AD_FREE, state.isAdFree)
        root.put(KEY_PENDING_IDS, JSONArray(state.pendingProductIds.sorted()))
        root.put(KEY_LAST_SYNCED, state.lastSyncedEpochMs)
        return root.toString()
    }

    fun decode(raw: String?): EntitlementState? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            EntitlementState(
                activeProductIds = readStringSet(root.optJSONArray(KEY_ACTIVE_IDS)),
                isAdFree = root.optBoolean(KEY_IS_AD_FREE, false),
                pendingProductIds = readStringSet(root.optJSONArray(KEY_PENDING_IDS)),
                isOfflineCached = true,
                lastSyncedEpochMs = root.optLong(KEY_LAST_SYNCED, 0L)
            )
        } catch (_: JSONException) {
            null
        }
    }

    private fun readStringSet(array: JSONArray?): Set<String> {
        if (array == null) return emptySet()
        val result = LinkedHashSet<String>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optString(i, "")
            if (item.isNotBlank()) result.add(item)
        }
        return result
    }
}

class PrefsEntitlementStore(
    context: Context,
    prefsName: String = DEFAULT_PREFS_NAME
) : EntitlementStore {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun load(): EntitlementState? =
        EntitlementStateCodec.decode(prefs.getString(KEY_ENTITLEMENT_JSON, null))

    override fun save(state: EntitlementState) {
        prefs.edit().putString(KEY_ENTITLEMENT_JSON, EntitlementStateCodec.encode(state)).apply()
    }

    override fun clear() {
        prefs.edit().remove(KEY_ENTITLEMENT_JSON).apply()
    }

    companion object {
        const val DEFAULT_PREFS_NAME = "toeipass_billing_entitlements"
        private const val KEY_ENTITLEMENT_JSON = "entitlement_state_json"
    }
}
