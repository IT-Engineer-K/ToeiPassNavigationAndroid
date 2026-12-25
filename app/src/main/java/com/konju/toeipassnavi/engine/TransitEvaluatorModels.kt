package com.konju.toeipassnavi.engine

internal data class RouterStep(
    val from: String,
    val to: String,
    val lineId: String,
    val minutes: Int,
    val km: Double
)

internal data class IndexedEdge(
    val toIdx: Int,
    val toId: String,
    val lineIdx: Int,
    val lineId: String,
    val opIdx: Int,
    val fareGroupIdx: Int,
    val fareClassCode: Int,
    val addOnIc: Int,
    val addOnTicket: Int,
    val addOnGroup: String,
    val addOnMax: Int,
    val addOnTable: List<FareTier>?,
    val isBus: Boolean,
    val isWalk: Boolean,
    val isNonMergeable: Boolean,
    val isExpressSurcharge: Boolean,
    val minutes: Int,
    val km: Double,
    val km100: Int
)

internal class CompiledGraph(
    val stationIdToIdx: Map<String, Int>,
    val lineIds: Array<String>,
    val lineIdToIdx: Map<String, Int>,
    val operators: Array<Operator>,
    val opSpecialFares: Array<Map<Long, List<SpecialFare>>?>,
    val opBfZoneSets: Array<BooleanArray?>,
    val adj: Array<Array<IndexedEdge>>
)

internal data class EvaluatedPath(
    val segments: List<RouteSegment>,
    val totalFare: Int,
    val rideMinutes: Int,
    val transferCount: Int,
    val transferMargin: Int,
    val totalMinutes: Int,
    val departTime: String,
    val arriveTime: String,
    val totalKm: Double
)

internal data class EvaluatorAddOnStep(
    val fare: Int,
    val group: String,
    val max: Int
)

internal data class MutableSegment(
    val lineId: String,
    val lineName: String,
    val lineColor: String,
    val lineCode: String,
    val fareClass: String?,
    val fareAccuracy: String,
    val dirHint: String,
    val operatorId: String,
    val operatorName: String,
    val isToeiFree: Boolean,
    val fromStationId: String,
    var toStationId: String,
    var minutes: Int,
    var rawKm100: Int,
    var km: Double,
    val addOnSteps: MutableList<EvaluatorAddOnStep>,
    val stops: MutableList<StopPoint>,
    val steps: MutableList<RouterStep>,
    var fare: Int = 0,
    var isThroughFare: Boolean = false,
    var fareLabel: String = "",
    var depTime: String = "",
    var arrTime: String = "",
    var transferWaitMinutes: Int? = null,
    var isCommuterPassApplied: Boolean = false,
    var fareLabelType: FareLabelType = FareLabelType.OPERATOR_DISTANCE,
    var fareLabelKm: Double = km,
    var isPassCoveredFree: Boolean = false,
    var isApproxFare: Boolean = false,
    val requiresExpressSurcharge: Boolean = false
)
