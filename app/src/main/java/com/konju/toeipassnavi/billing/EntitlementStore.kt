package com.konju.toeipassnavi.billing

import android.content.Context
import io.github.itengineerk.billing.core.EntitlementState
import io.github.itengineerk.billing.core.EntitlementStore
import io.github.itengineerk.billing.core.PrefsEntitlementStore
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Legacy SharedPreferences (`toeipass_billing_entitlements`) から
 * `android-play-billing-kit` 標準の [PrefsEntitlementStore] へ無停止移行するストア。
 */
class MigratingEntitlementStore(
    context: Context,
    private val delegate: EntitlementStore = PrefsEntitlementStore(context),
    legacyPrefsName: String = LEGACY_PREFS_NAME
) : EntitlementStore {

    private val legacyPrefs = context.applicationContext.getSharedPreferences(
        legacyPrefsName,
        Context.MODE_PRIVATE
    )

    override fun load(): EntitlementState? {
        delegate.load()?.let { return it }
        val legacyRaw = legacyPrefs.getString(LEGACY_KEY_ENTITLEMENT_JSON, null) ?: return null
        val migrated = decodeLegacyState(legacyRaw) ?: return null
        delegate.save(migrated)
        legacyPrefs.edit().remove(LEGACY_KEY_ENTITLEMENT_JSON).apply()
        return migrated
    }

    override fun save(state: EntitlementState) {
        delegate.save(state)
    }

    override fun clear() {
        delegate.clear()
        legacyPrefs.edit().remove(LEGACY_KEY_ENTITLEMENT_JSON).apply()
    }

    internal companion object {
        const val LEGACY_PREFS_NAME = "toeipass_billing_entitlements"
        const val LEGACY_KEY_ENTITLEMENT_JSON = "entitlement_state_json"

        fun decodeLegacyState(raw: String?): EntitlementState? {
            if (raw.isNullOrBlank()) return null
            return try {
                val root = JSONObject(raw)
                EntitlementState(
                    activeProductIds = readStringSet(root.optJSONArray("activeProductIds")),
                    isAdFree = root.optBoolean("isAdFree", false),
                    pendingProductIds = readStringSet(root.optJSONArray("pendingProductIds")),
                    isOfflineCached = true,
                    lastSyncedEpochMs = root.optLong("lastSyncedEpochMs", 0L)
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
}
