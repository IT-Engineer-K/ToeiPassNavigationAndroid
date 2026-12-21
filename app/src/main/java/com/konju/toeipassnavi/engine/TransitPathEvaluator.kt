package com.konju.toeipassnavi.engine

import java.util.Locale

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
    val isBus: Boolean,
    val minutes: Int,
    val km: Double
)

internal class CompiledGraph(
    val stationIdToIdx: Map<String, Int>,
    val lineIds: Array<String>,
    val operators: Array<Operator>,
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

/**
 * ステップ列をセグメント単位の運賃・乗継通算・発着時刻へ変換する内部評価器。
 */
internal class TransitPathEvaluator(
    private val dataset: TransitDataset,
    private val fareCalculator: TransitFareCalculator
) {

    private data class MutableSegment(
        val lineId: String,
        val lineName: String,
        val lineColor: String,
        val lineCode: String,
        val dirHint: String,
        val operatorId: String,
        val operatorName: String,
        val isToeiFree: Boolean,
        val fromStationId: String,
        var toStationId: String,
        var minutes: Int,
        var km: Double,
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

    fun evaluatePath(
        steps: List<RouterStep>,
        options: SearchOptions,
        coveredEdges: Set<CommuterPassEdge> = fareCalculator.buildCoveredEdgeSet(options)
    ): EvaluatedPath? {
        if (steps.isEmpty()) return null
        val segments = buildMutableSegments(steps) ?: return null

        val passMode = options.effectivePassMode()
        var totalFare = 0
        var i = 0
        while (i < segments.size) {
            val currentOp = segments[i].operatorId
            val currentFareGroup = fareCalculator.fareGroupId(currentOp, segments[i].lineId)
            val opName = dataset.operators[currentOp]?.name ?: currentOp

            if (fareCalculator.isFlatPerSegmentGroup(currentFareGroup)) {
                totalFare += assignBusSegmentFare(segments[i], currentOp, opName, options, coveredEdges, passMode)
                i++
            } else {
                var j = i + 1
                while (
                    j < segments.size &&
                    fareCalculator.fareGroupId(segments[j].operatorId, segments[j].lineId) == currentFareGroup
                ) {
                    j++
                }
                totalFare += assignRailGroupFare(segments, i, j, currentOp, opName, options, coveredEdges, passMode)
                i = j
            }
        }

        val transferMargin = if (options.accessibleTransfer) 9 else 5
        val rideMinutes = segments.sumOf { it.minutes }
        val transferCount = maxOf(0, segments.size - 1)
        val totalMinutes = rideMinutes + transferCount * transferMargin

        val baseMins = options.baseTimeMinutes
        val isArrivalMode = options.timeMode == TimeMode.ARRIVAL
        val departTotalMins = if (isArrivalMode) baseMins - totalMinutes else baseMins
        val arriveTotalMins = if (isArrivalMode) baseMins else baseMins + totalMinutes

        assignScheduleTimes(segments, departTotalMins, transferMargin)

        val immutableSegments = segments.map { s ->
            RouteSegment(
                lineId = s.lineId,
                lineName = s.lineName,
                lineColor = s.lineColor,
                lineCode = s.lineCode,
                dirHint = s.dirHint,
                operatorId = s.operatorId,
                operatorName = s.operatorName,
                isToeiFree = s.isToeiFree,
                fromStationId = s.fromStationId,
                toStationId = s.toStationId,
                minutes = s.minutes,
                km = s.km,
                stops = s.stops.toList(),
                fare = s.fare,
                isThroughFare = s.isThroughFare,
                fareLabel = s.fareLabel,
                depTime = s.depTime,
                arrTime = s.arrTime,
                transferWaitMinutes = s.transferWaitMinutes,
                isCommuterPassApplied = s.isCommuterPassApplied,
                fareLabelType = s.fareLabelType,
                fareLabelKm = s.fareLabelKm,
                isPassCoveredFree = s.isPassCoveredFree,
                isApproxFare = s.isApproxFare,
                requiresExpressSurcharge = s.requiresExpressSurcharge
            )
        }

        return EvaluatedPath(
            segments = immutableSegments,
            totalFare = totalFare,
            rideMinutes = rideMinutes,
            transferCount = transferCount,
            transferMargin = transferMargin,
            totalMinutes = totalMinutes,
            departTime = fareCalculator.formatMinutesToTime(departTotalMins),
            arriveTime = fareCalculator.formatMinutesToTime(arriveTotalMins),
            totalKm = fareCalculator.round1(segments.sumOf { it.km })
        )
    }

    private fun buildMutableSegments(steps: List<RouterStep>): ArrayList<MutableSegment>? {
        val segments = ArrayList<MutableSegment>()
        for (step in steps) {
            val lineObj = dataset.lines[step.lineId] ?: return null
            val opObj = dataset.operators[lineObj.operatorId] ?: return null
            val lastSeg = segments.lastOrNull()
            if (lastSeg != null && lastSeg.lineId == step.lineId) {
                lastSeg.toStationId = step.to
                lastSeg.minutes += step.minutes
                lastSeg.km = fareCalculator.round1(lastSeg.km + step.km)
                lastSeg.stops.add(StopPoint(step.to, lastSeg.minutes))
                lastSeg.steps.add(step)
            } else {
                segments.add(
                    MutableSegment(
                        lineId = step.lineId,
                        lineName = lineObj.name,
                        lineColor = lineObj.color,
                        lineCode = lineObj.code,
                        dirHint = lineObj.dirHint,
                        operatorId = lineObj.operatorId,
                        operatorName = opObj.name,
                        isToeiFree = opObj.isFreeWithToeiPass,
                        fromStationId = step.from,
                        toStationId = step.to,
                        minutes = step.minutes,
                        km = fareCalculator.round1(step.km),
                        stops = mutableListOf(
                            StopPoint(step.from, 0),
                            StopPoint(step.to, step.minutes)
                        ),
                        steps = mutableListOf(step),
                        requiresExpressSurcharge = lineObj.needsExpressSurcharge
                    )
                )
            }
        }
        return segments
    }

    private fun assignBusSegmentFare(
        seg: MutableSegment,
        currentOp: String,
        opName: String,
        options: SearchOptions,
        coveredEdges: Set<CommuterPassEdge>,
        passMode: PassMode
    ): Int {
        val isFreePassApplied = fareCalculator.isLineFreeWithPass(currentOp, seg.lineId, passMode)
        val isPassCovered = !isFreePassApplied &&
            seg.steps.all { fareCalculator.isStepCovered(it, currentOp, coveredEdges) }
        val fare = if (isFreePassApplied || isPassCovered) {
            0
        } else {
            fareCalculator.calculateOperatorFare(currentOp, seg.km, options, seg.lineId)
        }
        seg.fare = fare
        seg.isCommuterPassApplied = isPassCovered
        seg.isPassCoveredFree = isFreePassApplied
        seg.isApproxFare = !isFreePassApplied && !isPassCovered &&
            fare > 0 && (dataset.operators[currentOp]?.isEstimatedFare == true)
        seg.fareLabelType = when {
            isFreePassApplied && passMode == PassMode.TOKYO_SUBWAY_TICKET -> FareLabelType.TOKYO_SUBWAY_TICKET
            isFreePassApplied -> FareLabelType.TOEI_FREE_PASS
            isPassCovered -> FareLabelType.COMMUTER_PASS
            else -> FareLabelType.OPERATOR_FLAT
        }
        seg.fareLabel = when (seg.fareLabelType) {
            FareLabelType.TOKYO_SUBWAY_TICKET -> "Tokyo Subway Ticket"
            FareLabelType.TOEI_FREE_PASS -> "都営無料乗車券"
            FareLabelType.COMMUTER_PASS -> "定期券適用"
            else -> if (seg.lineId == "TOEI_ARAKAWA") seg.lineName else opName
        }
        return fare
    }

    private fun assignRailGroupFare(
        segments: List<MutableSegment>,
        startIdx: Int,
        endIdx: Int,
        currentOp: String,
        opName: String,
        options: SearchOptions,
        coveredEdges: Set<CommuterPassEdge>,
        passMode: PassMode
    ): Int {
        var combinedKm = 0.0
        for (idx in startIdx until endIdx) {
            combinedKm += segments[idx].km
        }
        val groupSteps = segments.subList(startIdx, endIdx).flatMap { it.steps }
        val allPassFree = groupSteps.all { fareCalculator.isLineFreeWithPass(currentOp, it.lineId, passMode) }
        val anyPassFree = groupSteps.any { fareCalculator.isLineFreeWithPass(currentOp, it.lineId, passMode) }
        val allCommuterCovered = !allPassFree &&
            groupSteps.all {
                fareCalculator.isLineFreeWithPass(currentOp, it.lineId, passMode) ||
                    fareCalculator.isStepCovered(it, currentOp, coveredEdges)
            }
        val anyCommuterCovered = groupSteps.any {
            !fareCalculator.isLineFreeWithPass(currentOp, it.lineId, passMode) &&
                fareCalculator.isStepCovered(it, currentOp, coveredEdges)
        }

        val headSeg = segments[startIdx]
        val fare: Int
        val primaryLabel: String
        val primaryLabelType: FareLabelType
        var primaryLabelKm = fareCalculator.round1(combinedKm)
        when {
            allPassFree -> {
                fare = 0
                primaryLabelType = if (passMode == PassMode.TOKYO_SUBWAY_TICKET) {
                    FareLabelType.TOKYO_SUBWAY_TICKET
                } else {
                    FareLabelType.TOEI_FREE_PASS
                }
                primaryLabel = if (passMode == PassMode.TOKYO_SUBWAY_TICKET) {
                    "Tokyo Subway Ticket"
                } else {
                    "都営無料乗車券"
                }
                headSeg.isPassCoveredFree = true
            }
            allCommuterCovered -> {
                fare = 0
                primaryLabelType = FareLabelType.COMMUTER_PASS
                primaryLabel = "定期券適用"
                headSeg.isCommuterPassApplied = true
            }
            anyPassFree || anyCommuterCovered -> {
                val (uncoveredFare, uncoveredKm) = fareCalculator.calculateUncoveredRunsFare(
                    groupSteps,
                    currentOp,
                    options,
                    coveredEdges,
                    passMode
                )
                fare = uncoveredFare
                primaryLabelKm = uncoveredKm
                primaryLabelType = FareLabelType.COMMUTER_OUT_OF_RANGE
                primaryLabel = String.format(Locale.US, "%s 定期区間外 (%.1fkm)", opName, uncoveredKm)
                headSeg.isCommuterPassApplied = anyCommuterCovered
                headSeg.isPassCoveredFree = fareCalculator.isLineFreeWithPass(currentOp, headSeg.lineId, passMode)
            }
            else -> {
                fare = fareCalculator.calculateOperatorFare(currentOp, combinedKm, options, headSeg.lineId)
                primaryLabelType = FareLabelType.OPERATOR_DISTANCE
                primaryLabel = String.format(Locale.US, "%s (%.1fkm)", opName, combinedKm)
            }
        }
        headSeg.fare = fare
        headSeg.fareLabel = primaryLabel
        headSeg.fareLabelType = primaryLabelType
        headSeg.fareLabelKm = primaryLabelKm
        val isEstimatedOp = dataset.operators[currentOp]?.isEstimatedFare == true
        headSeg.isApproxFare = isEstimatedOp && fare > 0 && !allPassFree && !allCommuterCovered

        for (k in (startIdx + 1) until endIdx) {
            val segK = segments[k]
            val segPassFree = segK.steps.all { fareCalculator.isLineFreeWithPass(currentOp, it.lineId, passMode) }
            val segAllCommuter = !segPassFree &&
                segK.steps.all {
                    fareCalculator.isLineFreeWithPass(currentOp, it.lineId, passMode) ||
                        fareCalculator.isStepCovered(it, currentOp, coveredEdges)
                }
            val segAnyCommuter = segK.steps.any {
                !fareCalculator.isLineFreeWithPass(currentOp, it.lineId, passMode) &&
                    fareCalculator.isStepCovered(it, currentOp, coveredEdges)
            }
            segK.fare = 0
            segK.isThroughFare = true
            segK.isCommuterPassApplied = segAnyCommuter
            segK.isPassCoveredFree = segPassFree
            segK.isApproxFare = isEstimatedOp && fare > 0 && !segPassFree && !segAllCommuter
            segK.fareLabelType = when {
                segPassFree && passMode == PassMode.TOKYO_SUBWAY_TICKET -> FareLabelType.TOKYO_SUBWAY_TICKET
                segPassFree -> FareLabelType.TOEI_FREE_PASS
                segAllCommuter -> FareLabelType.COMMUTER_PASS
                segAnyCommuter -> FareLabelType.COMMUTER_THROUGH_FARE
                else -> FareLabelType.THROUGH_FARE
            }
            segK.fareLabel = when (segK.fareLabelType) {
                FareLabelType.TOKYO_SUBWAY_TICKET -> "Tokyo Subway Ticket"
                FareLabelType.TOEI_FREE_PASS -> "都営無料乗車券"
                FareLabelType.COMMUTER_PASS -> "定期券適用"
                FareLabelType.COMMUTER_THROUGH_FARE -> "$opName 乗継通算(定期適用)"
                else -> "$opName 乗継通算"
            }
        }
        return fare
    }

    private fun assignScheduleTimes(
        segments: List<MutableSegment>,
        departTotalMins: Int,
        transferMargin: Int
    ) {
        var cursorMins = departTotalMins
        for (idx in segments.indices) {
            val seg = segments[idx]
            seg.depTime = fareCalculator.formatMinutesToTime(cursorMins)
            cursorMins += seg.minutes
            seg.arrTime = fareCalculator.formatMinutesToTime(cursorMins)
            if (idx < segments.lastIndex) {
                seg.transferWaitMinutes = transferMargin
                cursorMins += transferMargin
            }
        }
    }
}
