package com.konju.toeipassnavi.engine

import org.json.JSONArray
import org.json.JSONObject

object TransitDataParser {

    private fun parseLocaleMap(obj: JSONObject, key: String): Map<String, String> {
        val mapObj = obj.optJSONObject(key) ?: return emptyMap()
        val result = LinkedHashMap<String, String>()
        val keys = mapObj.keys()
        while (keys.hasNext()) {
            val lang = keys.next()
            val text = mapObj.optString(lang, "")
            if (text.isNotEmpty()) {
                result[lang] = text
            }
        }
        return result
    }

    private fun parseFareTable(obj: JSONObject, key: String): List<FareTier> {
        val fareArray: JSONArray = obj.optJSONArray(key) ?: return emptyList()
        val tiers = ArrayList<FareTier>(fareArray.length())
        for (i in 0 until fareArray.length()) {
            val row = fareArray.getJSONObject(i)
            tiers.add(
                FareTier(
                    maxKm = row.getDouble("maxKm"),
                    ic = row.getInt("ic"),
                    ticket = row.getInt("ticket")
                )
            )
        }
        return tiers
    }

    private fun parseSpecialFares(obj: JSONObject): List<SpecialFare> {
        val arr = obj.optJSONArray("specialFares") ?: return emptyList()
        val list = ArrayList<SpecialFare>(arr.length())
        for (i in 0 until arr.length()) {
            val row = arr.getJSONObject(i)
            val linesArr = row.optJSONArray("lines")
            val lines = if (linesArr != null) {
                List(linesArr.length()) { idx -> linesArr.getString(idx) }
            } else {
                null
            }
            list.add(
                SpecialFare(
                    from = row.getString("from"),
                    to = row.getString("to"),
                    ic = row.getInt("ic"),
                    ticket = row.getInt("ticket"),
                    lines = lines
                )
            )
        }
        return list
    }

    private fun parseBfZoneAddOn(obj: JSONObject): BfZoneAddOn? {
        val bfObj = obj.optJSONObject("bfZoneAddOn") ?: return null
        val fare = bfObj.optInt("fare", 0)
        val arr = bfObj.optJSONArray("stations") ?: return null
        val stations = HashSet<String>(arr.length() * 2)
        for (i in 0 until arr.length()) {
            stations.add(arr.getString(i))
        }
        if (fare <= 0 || stations.isEmpty()) return null
        return BfZoneAddOn(fare = fare, stations = stations)
    }

    fun parse(jsonText: String): TransitDataset {
        val root = JSONObject(jsonText)
        val updatedAt = root.optString("updatedAt", "")

        val operatorsObj = root.getJSONObject("operators")
        val operators = LinkedHashMap<String, Operator>()
        val opKeys = operatorsObj.keys()
        while (opKeys.hasNext()) {
            val key = opKeys.next()
            val obj = operatorsObj.getJSONObject(key)
            operators[key] = Operator(
                id = obj.optString("id", key),
                name = obj.getString("name"),
                isFreeWithToeiPass = obj.optBoolean("isFreeWithToeiPass", false),
                badgeColor = obj.optString("badgeColor", "#475569"),
                flatFare = if (obj.has("flatFare") && !obj.isNull("flatFare")) obj.getInt("flatFare") else null,
                fareTable = parseFareTable(obj, "fareTable"),
                localFareTable = parseFareTable(obj, "localFareTable"),
                urbanFareTable = parseFareTable(obj, "urbanFareTable"),
                specialFares = parseSpecialFares(obj),
                bfZoneAddOn = parseBfZoneAddOn(obj),
                names = parseLocaleMap(obj, "names"),
                fareAccuracy = obj.optString("fareAccuracy", "")
            )
        }

        val linesObj = root.getJSONObject("lines")
        val lines = LinkedHashMap<String, TransitLine>()
        val lineKeys = linesObj.keys()
        while (lineKeys.hasNext()) {
            val key = lineKeys.next()
            val obj = linesObj.getJSONObject(key)
            lines[key] = TransitLine(
                id = obj.optString("id", key),
                name = obj.getString("name"),
                operatorId = obj.getString("operator"),
                color = obj.optString("color", "#64748B"),
                code = obj.optString("code", ""),
                dirHint = obj.optString("dirHint", ""),
                names = parseLocaleMap(obj, "names"),
                dirHints = parseLocaleMap(obj, "dirHints"),
                isShinkansen = obj.optBoolean("isShinkansen", false),
                requiresExpressSurcharge = obj.optBoolean("requiresExpressSurcharge", false),
                fareClass = obj.optString("fareClass", "").takeIf { it.isNotEmpty() },
                fareTable = parseFareTable(obj, "fareTable"),
                addOnTable = parseFareTable(obj, "addOnTable"),
                separateFareGroup = obj.optBoolean("separateFareGroup", false),
                fareAccuracy = obj.optString("fareAccuracy", "")
            )
        }

        val stationsArray = root.getJSONArray("stations")
        val stations = ArrayList<Station>(stationsArray.length())
        for (i in 0 until stationsArray.length()) {
            val obj = stationsArray.getJSONObject(i)
            stations.add(
                Station(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    kana = obj.optString("kana", ""),
                    area = obj.optString("area", ""),
                    barrierFree = obj.optString("barrierFree", ""),
                    names = parseLocaleMap(obj, "names"),
                    areas = parseLocaleMap(obj, "areas"),
                    barrierFrees = parseLocaleMap(obj, "barrierFrees")
                )
            )
        }

        val edgesArray = root.getJSONArray("edges")
        val edges = ArrayList<Edge>(edgesArray.length())
        for (i in 0 until edgesArray.length()) {
            val obj = edgesArray.getJSONObject(i)
            edges.add(
                Edge(
                    from = obj.getString("from"),
                    to = obj.getString("to"),
                    lineId = obj.getString("line"),
                    minutes = obj.getInt("minutes"),
                    km = obj.getDouble("km"),
                    addOnIc = obj.optInt("addOnIc", 0),
                    addOnTicket = obj.optInt("addOnTicket", 0),
                    addOnGroup = obj.optString("addOnGroup", ""),
                    addOnMax = obj.optInt("addOnMax", 0)
                )
            )
        }

        return TransitDataset(
            updatedAt = updatedAt,
            operators = operators,
            lines = lines,
            stations = stations,
            edges = edges
        )
    }
}
