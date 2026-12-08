package com.konju.toeipassnavi.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 定期券データの JSON シリアライズ／デシリアライズを行う純粋 Kotlin コーデック。
 */
object CommuterPassCodec {

    fun encode(passes: List<CommuterPass>): String {
        val array = JSONArray()
        for (pass in passes) {
            val obj = JSONObject()
            obj.put("id", pass.id)
            obj.put("fromStationId", pass.fromStationId)
            obj.put("toStationId", pass.toStationId)
            obj.put("summary", pass.summary)
            obj.put("enabled", pass.enabled)

            val opArray = JSONArray()
            for (op in pass.operatorNames) {
                opArray.put(op)
            }
            obj.put("operatorNames", opArray)

            val edgesArray = JSONArray()
            for (edge in pass.edges) {
                val eObj = JSONObject()
                eObj.put("a", edge.stationA)
                eObj.put("b", edge.stationB)
                eObj.put("op", edge.operatorId)
                edgesArray.put(eObj)
            }
            obj.put("edges", edgesArray)
            array.put(obj)
        }
        return array.toString()
    }

    fun decode(jsonText: String): List<CommuterPass> {
        if (jsonText.isBlank()) return emptyList()
        return try {
            val array = JSONArray(jsonText)
            val result = ArrayList<CommuterPass>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val opNames = ArrayList<String>()
                val opArray = obj.optJSONArray("operatorNames")
                if (opArray != null) {
                    for (j in 0 until opArray.length()) {
                        opNames.add(opArray.getString(j))
                    }
                }
                val edges = ArrayList<CommuterPassEdge>()
                val edgesArray = obj.optJSONArray("edges")
                if (edgesArray != null) {
                    for (j in 0 until edgesArray.length()) {
                        val eObj = edgesArray.getJSONObject(j)
                        edges.add(
                            CommuterPassEdge.normalized(
                                from = eObj.getString("a"),
                                to = eObj.getString("b"),
                                operatorId = eObj.getString("op")
                            )
                        )
                    }
                }
                result.add(
                    CommuterPass(
                        id = obj.getString("id"),
                        fromStationId = obj.getString("fromStationId"),
                        toStationId = obj.getString("toStationId"),
                        summary = obj.optString("summary", ""),
                        operatorNames = opNames,
                        edges = edges,
                        enabled = obj.optBoolean("enabled", true)
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }
}

interface CommuterPassStorage {
    fun loadPasses(): List<CommuterPass>
    fun savePasses(passes: List<CommuterPass>)
    fun loadUseCommuterPass(): Boolean
    fun saveUseCommuterPass(enabled: Boolean)
}

/**
 * 定期券設定を端末ローカルの SharedPreferences へ永続化するストア。
 */
class CommuterPassStore(context: Context) : CommuterPassStorage {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadPasses(): List<CommuterPass> {
        val raw = prefs.getString(KEY_PASSES, null) ?: return emptyList()
        return CommuterPassCodec.decode(raw)
    }

    override fun savePasses(passes: List<CommuterPass>) {
        prefs.edit().putString(KEY_PASSES, CommuterPassCodec.encode(passes)).apply()
    }

    override fun loadUseCommuterPass(): Boolean {
        return prefs.getBoolean(KEY_USE_COMMUTER_PASS, true)
    }

    override fun saveUseCommuterPass(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_COMMUTER_PASS, enabled).apply()
    }

    companion object {
        private const val PREFS_NAME = "toei_pass_navi_prefs"
        private const val KEY_PASSES = "commuter_passes_v1"
        private const val KEY_USE_COMMUTER_PASS = "use_commuter_pass_v1"
    }
}
