package com.konju.toeipassnavi.engine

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
