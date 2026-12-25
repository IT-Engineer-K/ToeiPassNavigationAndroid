package com.konju.toeipassnavi.engine

import java.text.Normalizer
import java.util.Locale

object TransitLocale {
    const val JA = "ja"
    const val EN = "en"
    const val ZH_HANS = "zh-Hans"
    const val ZH_HANT = "zh-Hant"
    const val KO = "ko"

    val SUPPORTED_KEYS = listOf(JA, EN, ZH_HANS, ZH_HANT, KO)

    fun keyFor(locale: Locale = Locale.getDefault()): String {
        return when (locale.language.lowercase(Locale.US)) {
            "ja" -> JA
            "en" -> EN
            "ko" -> KO
            "zh" -> {
                val script = locale.script
                val country = locale.country.uppercase(Locale.US)
                if (script.equals("Hant", ignoreCase = true) || country in setOf("TW", "HK", "MO")) {
                    ZH_HANT
                } else {
                    ZH_HANS
                }
            }
            else -> EN
        }
    }

    fun isJapanese(locale: Locale = Locale.getDefault()): Boolean =
        locale.language.equals("ja", ignoreCase = true)
}

private fun resolveLocalizedText(
    localizedMap: Map<String, String>,
    fallback: String,
    locale: Locale
): String {
    if (localizedMap.isEmpty()) return fallback
    val key = TransitLocale.keyFor(locale)
    val direct = localizedMap[key]?.takeIf { it.isNotBlank() }
    if (direct != null) return direct
    if (key != TransitLocale.JA) {
        val en = localizedMap[TransitLocale.EN]?.takeIf { it.isNotBlank() }
        if (en != null) return en
    }
    return fallback
}

data class FareTier(
    val maxKm: Double,
    val ic: Int,
    val ticket: Int
)

data class SpecialFare(
    val from: String,
    val to: String,
    val ic: Int,
    val ticket: Int,
    val lines: List<String>? = null
)

data class BfZoneAddOn(
    val fare: Int,
    val stations: Set<String>
)

data class Operator(
    val id: String,
    val name: String,
    val isFreeWithToeiPass: Boolean,
    val badgeColor: String,
    val flatFare: Int? = null,
    val fareTable: List<FareTier> = emptyList(),
    val localFareTable: List<FareTier> = emptyList(),
    val urbanFareTable: List<FareTier> = emptyList(),
    val specialFares: List<SpecialFare> = emptyList(),
    val bfZoneAddOn: BfZoneAddOn? = null,
    val names: Map<String, String> = emptyMap(),
    val fareAccuracy: String = ""
) {
    val isEstimatedFare: Boolean
        get() = fareAccuracy == "estimated"

    fun localizedName(locale: Locale = Locale.getDefault()): String =
        resolveLocalizedText(names, name, locale)
}

data class TransitLine(
    val id: String,
    val name: String,
    val operatorId: String,
    val color: String,
    val code: String,
    val dirHint: String = "",
    val names: Map<String, String> = emptyMap(),
    val dirHints: Map<String, String> = emptyMap(),
    val isShinkansen: Boolean = false,
    val requiresExpressSurcharge: Boolean = false,
    val fareClass: String? = null,
    val fareTable: List<FareTier> = emptyList(),
    val addOnTable: List<FareTier> = emptyList(),
    val separateFareGroup: Boolean = false,
    val fareAccuracy: String = ""
) {
    val needsExpressSurcharge: Boolean
        get() = isShinkansen || requiresExpressSurcharge

    fun localizedName(locale: Locale = Locale.getDefault()): String =
        resolveLocalizedText(names, name, locale)

    fun localizedDirHint(locale: Locale = Locale.getDefault()): String =
        resolveLocalizedText(dirHints, dirHint, locale)
}

data class Station(
    val id: String,
    val name: String,
    val kana: String = "",
    val area: String = "",
    val barrierFree: String = "",
    val names: Map<String, String> = emptyMap(),
    val areas: Map<String, String> = emptyMap(),
    val barrierFrees: Map<String, String> = emptyMap()
) {
    fun localizedName(locale: Locale = Locale.getDefault()): String =
        resolveLocalizedText(names, name, locale)

    fun localizedArea(locale: Locale = Locale.getDefault()): String =
        resolveLocalizedText(areas, area, locale)

    fun localizedBarrierFree(locale: Locale = Locale.getDefault()): String =
        resolveLocalizedText(barrierFrees, barrierFree, locale)
}

data class Edge(
    val from: String,
    val to: String,
    val lineId: String,
    val minutes: Int,
    val km: Double,
    val addOnIc: Int = 0,
    val addOnTicket: Int = 0,
    val addOnGroup: String = "",
    val addOnMax: Int = 0
)

data class TransitDataset(
    val updatedAt: String,
    val operators: Map<String, Operator>,
    val lines: Map<String, TransitLine>,
    val stations: List<Station>,
    val edges: List<Edge>
) {
    private val stationMap: Map<String, Station> = stations.associateBy { it.id }

    private val searchIndex: List<IndexedStation> by lazy {
        stations.mapIndexed { index, station ->
            IndexedStation.from(station, index)
        }
    }

    fun getStation(id: String): Station? = stationMap[id]

    fun getStationName(id: String, locale: Locale = Locale.getDefault()): String =
        stationMap[id]?.localizedName(locale) ?: id

    fun getStationArea(id: String, locale: Locale = Locale.getDefault()): String =
        stationMap[id]?.localizedArea(locale).orEmpty()

    fun getStationBarrierFree(id: String, locale: Locale = Locale.getDefault()): String =
        stationMap[id]?.localizedBarrierFree(locale).orEmpty()

    fun getLineName(id: String, locale: Locale = Locale.getDefault()): String =
        lines[id]?.localizedName(locale) ?: id

    fun getLineDirHint(id: String, locale: Locale = Locale.getDefault()): String =
        lines[id]?.localizedDirHint(locale).orEmpty()

    fun getOperatorName(id: String, locale: Locale = Locale.getDefault()): String =
        operators[id]?.localizedName(locale) ?: id

    fun filterStations(query: String): List<Station> {
        val q = StationSearchMatcher.normalize(query)
        if (q.isEmpty()) return stations
        val scored = ArrayList<ScoredStation>(64)
        for (entry in searchIndex) {
            val score = StationSearchMatcher.score(entry, q)
            if (score >= 0) {
                scored.add(ScoredStation(entry, score))
            }
        }
        scored.sortWith(
            compareBy<ScoredStation>(
                { it.score },
                { it.entry.regionTier },
                { it.entry.nameLength },
                { it.entry.originalIndex }
            )
        )
        return scored.map { it.entry.station }
    }
}

private data class IndexedStation(
    val station: Station,
    val originalIndex: Int,
    val regionTier: Int,
    val nameLength: Int,
    val normName: String,
    val baseName: String,
    val normNames: List<String>,
    val baseNames: List<String>,
    val kanaTokens: List<String>,
    val normKana: String,
    val normArea: String,
    val normAreas: List<String>
) {
    companion object {
        fun from(station: Station, originalIndex: Int): IndexedStation {
            val normName = StationSearchMatcher.normalize(station.name)
            val baseName = StationSearchMatcher.normalize(StationSearchMatcher.stripParen(station.name))
            val normNames = station.names.values.map { StationSearchMatcher.normalize(it) }.filter { it.isNotEmpty() }
            val baseNames = station.names.values
                .map { StationSearchMatcher.normalize(StationSearchMatcher.stripParen(it)) }
                .filter { it.isNotEmpty() }
            val normKana = StationSearchMatcher.normalize(station.kana)
            val kanaTokens = if (normKana.isEmpty()) emptyList() else normKana.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val normArea = StationSearchMatcher.normalize(station.area)
            val normAreas = station.areas.values.map { StationSearchMatcher.normalize(it) }.filter { it.isNotEmpty() }
            return IndexedStation(
                station = station,
                originalIndex = originalIndex,
                regionTier = StationSearchMatcher.regionTier(station.area),
                nameLength = station.name.length,
                normName = normName,
                baseName = baseName,
                normNames = normNames,
                baseNames = baseNames,
                kanaTokens = kanaTokens,
                normKana = normKana,
                normArea = normArea,
                normAreas = normAreas
            )
        }
    }
}

private data class ScoredStation(
    val entry: IndexedStation,
    val score: Int
)

private object StationSearchMatcher {
    private val parenPattern = Regex("[（(].*?[)）]")
    private val toeiCoreAreas = setOf(
        "東京・銀座・新橋",
        "港・六本木・赤坂",
        "千代田・文京・飯田橋",
        "新宿・中野・杉並",
        "世田谷・渋谷・目黒",
        "品川・五反田・目黒",
        "上野・浅草・押上・江東",
        "湾岸・豊洲・お台場",
        "池袋・板橋・練馬・北",
        "多摩・中央線・京王線"
    )
    private val tokyoAreas = setOf("東京23区", "東京都", "東京・多摩")
    private val kantoAreas = setOf(
        "埼玉", "埼玉県", "神奈川", "神奈川県", "千葉", "千葉県",
        "首都圏近郊", "神奈川・埼玉・千葉", "茨城県", "栃木県", "群馬県"
    )

    fun regionTier(area: String): Int = when (area.trim()) {
        in toeiCoreAreas -> 0
        in tokyoAreas -> 1
        in kantoAreas -> 2
        else -> 3
    }

    fun stripParen(text: String): String =
        parenPattern.replace(text, "").trim()

    fun normalize(text: String): String {
        if (text.isBlank()) return ""
        val nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val sb = StringBuilder(nfkc.length)
        for (ch in nfkc) {
            val mapped = if (ch in '\u30A1'..'\u30F6') {
                (ch.code - 0x60).toChar()
            } else {
                ch
            }
            sb.append(mapped)
        }
        return sb.toString().trim().lowercase(Locale.ROOT)
    }

    fun score(entry: IndexedStation, q: String): Int {
        if (entry.normName == q) return 0
        if (entry.baseName == q) return 1
        if (q in entry.normNames || q in entry.baseNames) return 2
        if (entry.kanaTokens.firstOrNull() == q) return 3
        if (q in entry.kanaTokens) return 4
        if (entry.normName.startsWith(q)) return 5
        if (entry.normNames.any { it.startsWith(q) }) return 6
        if (entry.kanaTokens.firstOrNull()?.startsWith(q) == true) return 7
        if (entry.kanaTokens.any { it.startsWith(q) }) return 8
        if (entry.normName.contains(q)) return 9
        if (entry.normNames.any { it.contains(q) }) return 10
        if (entry.normKana.contains(q)) return 11
        if (entry.normArea.contains(q) || entry.normAreas.any { it.contains(q) }) return 12
        return -1
    }
}

enum class FareType {
    IC, TICKET
}

enum class TimeMode {
    DEPARTURE, ARRIVAL
}

enum class PassMode {
    TOEI_FREE_PASS,
    NONE
}

enum class FareLabelType {
    TOEI_FREE_PASS,
    COMMUTER_PASS,
    COMMUTER_OUT_OF_RANGE,
    THROUGH_FARE,
    COMMUTER_THROUGH_FARE,
    OPERATOR_DISTANCE,
    OPERATOR_FLAT
}

enum class SearchMode(
    val badgeText: String,
    val badgeColorHex: String,
    val label: String
) {
    CHEAPEST("安", "#16A34A", "最安（都営無料区間を優先）"),
    FASTEST("早", "#EA580C", "最速（所要時間を優先）"),
    EASIEST("楽", "#0284C7", "乗換少（移動負担を軽減）"),
    BALANCED("標準", "#475569", "時間・運賃バランス")
}

data class CommuterPassEdge(
    val stationA: String,
    val stationB: String,
    val operatorId: String
) {
    companion object {
        /**
         * 駅IDの順序を正規化した無向エッジキーを生成する。
         */
        fun normalized(from: String, to: String, operatorId: String): CommuterPassEdge {
            return if (from <= to) {
                CommuterPassEdge(from, to, operatorId)
            } else {
                CommuterPassEdge(to, from, operatorId)
            }
        }
    }
}

data class CommuterPass(
    val id: String,
    val fromStationId: String,
    val toStationId: String,
    val summary: String,
    val operatorNames: List<String> = emptyList(),
    val edges: List<CommuterPassEdge>,
    val enabled: Boolean = true
)

data class SearchOptions(
    val useToeiFreePass: Boolean = true,
    val passMode: PassMode? = null,
    val useCommuterPass: Boolean = true,
    val commuterPasses: List<CommuterPass> = emptyList(),
    val accessibleTransfer: Boolean = true,
    val includeToeiBus: Boolean = true,
    val fareType: FareType = FareType.IC,
    val timeMode: TimeMode = TimeMode.DEPARTURE,
    val baseTimeMinutes: Int = 9 * 60
) {
    fun effectivePassMode(): PassMode =
        passMode ?: if (useToeiFreePass) PassMode.TOEI_FREE_PASS else PassMode.NONE
}

data class StopPoint(
    val stationId: String,
    val minutesFromStart: Int
)

data class RouteSegment(
    val lineId: String,
    val lineName: String,
    val lineColor: String,
    val lineCode: String,
    val dirHint: String,
    val operatorId: String,
    val operatorName: String,
    val isToeiFree: Boolean,
    val fromStationId: String,
    val toStationId: String,
    val minutes: Int,
    val km: Double,
    val stops: List<StopPoint>,
    val fare: Int,
    val isThroughFare: Boolean,
    val fareLabel: String,
    val depTime: String,
    val arrTime: String,
    val transferWaitMinutes: Int? = null,
    val isCommuterPassApplied: Boolean = false,
    val fareLabelType: FareLabelType = FareLabelType.OPERATOR_DISTANCE,
    val fareLabelKm: Double = km,
    val isPassCoveredFree: Boolean = false,
    val isApproxFare: Boolean = false,
    val requiresExpressSurcharge: Boolean = false
)

data class RouteBadge(
    val text: String,
    val colorHex: String,
    val mode: SearchMode = SearchMode.BALANCED
)

data class RouteResult(
    val segments: List<RouteSegment>,
    val totalFare: Int,
    val rideMinutes: Int,
    val transferCount: Int,
    val transferMargin: Int,
    val totalMinutes: Int,
    val departTime: String,
    val arriveTime: String,
    val totalKm: Double,
    val signature: String,
    val label: String,
    val badges: List<RouteBadge>,
    val primaryMode: SearchMode = SearchMode.BALANCED,
    val hasApproxFare: Boolean = segments.any { it.isApproxFare },
    val hasExpressSurcharge: Boolean = segments.any { it.requiresExpressSurcharge }
) {
    val isShortUrbanExpress: Boolean
        get() {
            if (!hasExpressSurcharge) return false
            val expressKm = segments.asSequence()
                .filter { it.requiresExpressSurcharge }
                .sumOf { it.km }
            return expressKm > 0.0 && expressKm <= 25.0
        }
}

data class PresetQuery(
    val fromStationId: String,
    val toStationId: String,
    val label: String,
    val viaStationIds: List<String> = emptyList()
)

object DefaultPresets {
    const val DEFAULT_FROM_STATION_ID = "shinjuku"
    const val DEFAULT_TO_STATION_ID = "roppongi"
    const val INBOUND_DEFAULT_FROM_STATION_ID = "shinjuku"
    const val INBOUND_DEFAULT_TO_STATION_ID = "asakusa"

    val list: List<PresetQuery> = listOf(
        PresetQuery("shinjuku", "asakusa", "新宿 → 浅草"),
        PresetQuery("tokyo", "roppongi", "東京 → 六本木"),
        PresetQuery("shibuya", "higashi_ginza", "渋谷 → 東銀座"),
        PresetQuery("asakusa", "daiba", "浅草 → お台場"),
        PresetQuery("shinjuku", "haneda_airport", "新宿 → 羽田空港"),
        PresetQuery("ikebukuro", "otemachi", "池袋 → 大手町")
    )

    val inboundList: List<PresetQuery> = listOf(
        PresetQuery("shinjuku", "asakusa", "Shinjuku → Asakusa"),
        PresetQuery("otemachi", "roppongi", "Otemachi (Tokyo Sta.) → Roppongi"),
        PresetQuery("shibuya", "higashi_ginza", "Shibuya → Higashi-ginza (Ginza)"),
        PresetQuery("asakusa", "daiba", "Asakusa → Odaiba"),
        PresetQuery("haneda_airport", "shinjuku", "Haneda Airport → Shinjuku"),
        PresetQuery("oshiage", "ueno_okachimachi", "Oshiage (Skytree) → Ueno-okachimachi"),
        PresetQuery("shinjuku", "akabanebashi", "Shinjuku → Akabanebashi (Tokyo Tower)"),
        PresetQuery("harajuku", "iwamotocho", "Harajuku → Iwamotocho (Akihabara)")
    )

    fun presetsFor(locale: Locale = Locale.getDefault()): List<PresetQuery> =
        if (TransitLocale.isJapanese(locale)) list else inboundList

    fun defaultFromStationId(locale: Locale = Locale.getDefault()): String =
        if (TransitLocale.isJapanese(locale)) DEFAULT_FROM_STATION_ID else INBOUND_DEFAULT_FROM_STATION_ID

    fun defaultToStationId(locale: Locale = Locale.getDefault()): String =
        if (TransitLocale.isJapanese(locale)) DEFAULT_TO_STATION_ID else INBOUND_DEFAULT_TO_STATION_ID
}
