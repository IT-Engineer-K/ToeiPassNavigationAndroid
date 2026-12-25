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

/**
 * ステップ列をセグメント単位の運賃・乗継通算・発着時刻へ変換する内部評価器。
 */
internal class TransitPathEvaluator(
    private val dataset: TransitDataset,
    private val fareCalculator: TransitFareCalculator
) {

    private data class AddOnStep(
        val fare: Int,
        val group: String,
        val max: Int
    )

    private data class MutableSegment(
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
        val addOnSteps: MutableList<AddOnStep>,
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

    private val edgeMetaMap: Map<String, Edge> by lazy {
        val map = HashMap<String, Edge>()
        for (e in dataset.edges) {
            if (e.addOnIc > 0 || e.addOnTicket > 0) {
                map[edgeMetaKey(e.from, e.to, e.lineId)] = e
            }
        }
        map
    }

    private fun edgeMetaKey(from: String, to: String, lineId: String): String =
        if (from <= to) "$from|$to|$lineId" else "$to|$from|$lineId"

    fun evaluatePath(
        steps: List<RouterStep>,
        options: SearchOptions,
        coveredEdges: Set<CommuterPassEdge> = fareCalculator.buildCoveredEdgeSet(options)
    ): EvaluatedPath? {
        if (steps.isEmpty()) return null
        val isTicketEval = options.fareType == FareType.TICKET
        val segments = buildMutableSegments(steps, isTicketEval) ?: return null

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
        val transitSegmentCount = segments.count { it.lineId != TRANSFER_WALK_LINE_ID }
        val transferCount = maxOf(0, transitSegmentCount - 1)
        var marginWaitCount = 0
        for (idx in 0 until segments.lastIndex) {
            if (segments[idx].lineId != TRANSFER_WALK_LINE_ID &&
                segments[idx + 1].lineId != TRANSFER_WALK_LINE_ID
            ) {
                marginWaitCount++
            }
        }
        val totalMinutes = rideMinutes + marginWaitCount * transferMargin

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
            totalKm = fareCalculator.km100ToRound1(segments.sumOf { it.rawKm100 })
        )
    }

    private fun buildMutableSegments(
        steps: List<RouterStep>,
        isTicketEval: Boolean
    ): ArrayList<MutableSegment>? {
        val segments = ArrayList<MutableSegment>()
        for (step in steps) {
            val lineObj = dataset.lines[step.lineId] ?: return null
            val opObj = dataset.operators[lineObj.operatorId] ?: return null
            val stepKm100 = fareCalculator.kmToKm100(step.km)

            var stepAddOn = 0
            var stepAddOnGroup = ""
            var stepAddOnMax = 0
            if (edgeMetaMap.isNotEmpty()) {
                val meta = edgeMetaMap[edgeMetaKey(step.from, step.to, step.lineId)]
                if (meta != null) {
                    stepAddOn = if (isTicketEval) meta.addOnTicket else meta.addOnIc
                    stepAddOnGroup = meta.addOnGroup
                    stepAddOnMax = meta.addOnMax
                }
            }

            val lastSeg = segments.lastOrNull()
            val canMergeIntoLast = lastSeg != null &&
                lastSeg.lineId == step.lineId &&
                step.lineId !in NON_MERGEABLE_LINE_IDS &&
                lastSeg.stops.none { it.stationId == step.to }
            if (canMergeIntoLast) {
                lastSeg.toStationId = step.to
                lastSeg.minutes += step.minutes
                lastSeg.rawKm100 += stepKm100
                lastSeg.km = fareCalculator.km100ToRound1(lastSeg.rawKm100)
                if (stepAddOn > 0) {
                    lastSeg.addOnSteps.add(AddOnStep(stepAddOn, stepAddOnGroup, stepAddOnMax))
                }
                lastSeg.stops.add(StopPoint(step.to, lastSeg.minutes))
                lastSeg.steps.add(step)
            } else {
                val roundedKm = fareCalculator.km100ToRound1(stepKm100)
                segments.add(
                    MutableSegment(
                        lineId = step.lineId,
                        lineName = lineObj.name,
                        lineColor = lineObj.color,
                        lineCode = lineObj.code,
                        fareClass = lineObj.fareClass,
                        fareAccuracy = fareCalculator.resolveLineFareAccuracy(opObj, lineObj),
                        dirHint = lineObj.dirHint,
                        operatorId = lineObj.operatorId,
                        operatorName = opObj.name,
                        isToeiFree = opObj.isFreeWithToeiPass,
                        fromStationId = step.from,
                        toStationId = step.to,
                        minutes = step.minutes,
                        rawKm100 = stepKm100,
                        km = roundedKm,
                        addOnSteps = if (stepAddOn > 0) {
                            mutableListOf(AddOnStep(stepAddOn, stepAddOnGroup, stepAddOnMax))
                        } else {
                            mutableListOf()
                        },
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
        val isFreePassApplied = fareCalculator.isLineFreeWithPass(currentOp, passMode)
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
            fare > 0 && seg.fareAccuracy == "estimated"
        seg.fareLabelType = when {
            isFreePassApplied -> FareLabelType.TOEI_FREE_PASS
            isPassCovered -> FareLabelType.COMMUTER_PASS
            else -> FareLabelType.OPERATOR_FLAT
        }
        seg.fareLabel = when (seg.fareLabelType) {
            FareLabelType.TOEI_FREE_PASS -> "都営無料乗車券"
            FareLabelType.COMMUTER_PASS -> "定期券適用"
            else -> if (seg.lineId == "TOEI_ARAKAWA") seg.lineName else opName
        }
        return fare
    }

    private fun calculateGroupAddOns(
        segments: List<MutableSegment>,
        startIdx: Int,
        endIdx: Int,
        opObj: Operator?,
        isTicketEval: Boolean
    ): Int {
        var addOnTotal = 0
        val groupSums = HashMap<String, Int>()
        val groupMaxes = HashMap<String, Int>()
        val lineAddOnKms100 = HashMap<String, Int>()

        for (k in startIdx until endIdx) {
            val seg = segments[k]
            val segLine = dataset.lines[seg.lineId]
            if (segLine != null && segLine.addOnTable.isNotEmpty()) {
                lineAddOnKms100[seg.lineId] = (lineAddOnKms100[seg.lineId] ?: 0) + seg.rawKm100
            }
            for (ao in seg.addOnSteps) {
                if (ao.group.isNotEmpty()) {
                    groupSums[ao.group] = (groupSums[ao.group] ?: 0) + ao.fare
                    if (ao.max > 0) groupMaxes[ao.group] = ao.max
                } else {
                    addOnTotal += ao.fare
                }
            }
        }
        for ((grp, gSum) in groupSums) {
            val gMax = groupMaxes[grp] ?: 0
            addOnTotal += if (gMax > 0) minOf(gMax, gSum) else gSum
        }
        for ((lid, lKm100) in lineAddOnKms100) {
            val table = dataset.lines[lid]?.addOnTable ?: continue
            if (table.isNotEmpty()) {
                addOnTotal += fareCalculator.lookupFareTable(
                    table,
                    fareCalculator.km100ToRound1(lKm100),
                    isTicketEval
                )
            }
        }
        val bf = opObj?.bfZoneAddOn
        if (bf != null && bf.fare > 0 &&
            segments[startIdx].fromStationId in bf.stations &&
            segments[endIdx - 1].toStationId in bf.stations
        ) {
            addOnTotal += bf.fare
        }
        return addOnTotal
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
        var combinedKm100 = 0
        var uniformClass = segments[startIdx].fareClass
        var hasLocalClass = segments[startIdx].fareClass == "local"
        var hasNonLocalClass = segments[startIdx].fareClass != "local"
        for (idx in startIdx until endIdx) {
            combinedKm100 += segments[idx].rawKm100
            if (idx > startIdx) {
                val segClass = segments[idx].fareClass
                if (segClass != uniformClass) uniformClass = null
                if (segClass == "local") hasLocalClass = true else hasNonLocalClass = true
            }
        }
        val roundedCombinedKm = fareCalculator.km100ToRound1(combinedKm100)
        val groupSteps = segments.subList(startIdx, endIdx).flatMap { it.steps }
        val allPassFree = groupSteps.all { fareCalculator.isLineFreeWithPass(currentOp, passMode) }
        val anyPassFree = groupSteps.any { fareCalculator.isLineFreeWithPass(currentOp, passMode) }
        val allCommuterCovered = !allPassFree &&
            groupSteps.all {
                fareCalculator.isLineFreeWithPass(currentOp, passMode) ||
                    fareCalculator.isStepCovered(it, currentOp, coveredEdges)
            }
        val anyCommuterCovered = groupSteps.any {
            !fareCalculator.isLineFreeWithPass(currentOp, passMode) &&
                fareCalculator.isStepCovered(it, currentOp, coveredEdges)
        }

        val opObj = dataset.operators[currentOp]
        val headSeg = segments[startIdx]
        val singleLineId = if (endIdx == startIdx + 1) headSeg.lineId else null
        val isTicketEval = options.fareType == FareType.TICKET

        val fare: Int
        val primaryLabel: String
        val primaryLabelType: FareLabelType
        var primaryLabelKm = roundedCombinedKm
        var appliedSpecialFare: SpecialFare? = null

        when {
            allPassFree -> {
                fare = 0
                primaryLabelType = FareLabelType.TOEI_FREE_PASS
                primaryLabel = "都営無料乗車券"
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
                headSeg.isPassCoveredFree = fareCalculator.isLineFreeWithPass(currentOp, passMode)
            }
            else -> {
                appliedSpecialFare = fareCalculator.findSpecialFare(
                    opObj,
                    headSeg.fromStationId,
                    segments[endIdx - 1].toStationId,
                    singleLineId
                )
                fare = if (appliedSpecialFare != null) {
                    if (isTicketEval) appliedSpecialFare.ticket else appliedSpecialFare.ic
                } else {
                    val baseFare = if (opObj != null) {
                        fareCalculator.calculateOperatorFare(
                            opObj,
                            roundedCombinedKm,
                            options,
                            passMode,
                            headSeg.lineId,
                            uniformClass
                        )
                    } else {
                        fareCalculator.calculateOperatorFare(
                            currentOp,
                            roundedCombinedKm,
                            options,
                            headSeg.lineId,
                            uniformClass
                        )
                    }
                    baseFare + calculateGroupAddOns(segments, startIdx, endIdx, opObj, isTicketEval)
                }
                primaryLabelType = FareLabelType.OPERATOR_DISTANCE
                primaryLabel = String.format(Locale.US, "%s (%.1fkm)", opName, roundedCombinedKm)
            }
        }
        headSeg.fare = fare
        headSeg.fareLabel = primaryLabel
        headSeg.fareLabelType = primaryLabelType
        headSeg.fareLabelKm = primaryLabelKm

        val isMixedJr = !allPassFree && !allCommuterCovered &&
            appliedSpecialFare == null &&
            currentOp == "JR" && hasLocalClass && hasNonLocalClass
        headSeg.isApproxFare = !allPassFree && !allCommuterCovered && fare > 0 &&
            (headSeg.fareAccuracy == "estimated" || isMixedJr)

        for (k in (startIdx + 1) until endIdx) {
            val segK = segments[k]
            val segPassFree = segK.steps.all { fareCalculator.isLineFreeWithPass(currentOp, passMode) }
            val segAllCommuter = !segPassFree &&
                segK.steps.all {
                    fareCalculator.isLineFreeWithPass(currentOp, passMode) ||
                        fareCalculator.isStepCovered(it, currentOp, coveredEdges)
                }
            val segAnyCommuter = segK.steps.any {
                !fareCalculator.isLineFreeWithPass(currentOp, passMode) &&
                    fareCalculator.isStepCovered(it, currentOp, coveredEdges)
            }
            segK.fare = 0
            segK.isThroughFare = true
            segK.isCommuterPassApplied = segAnyCommuter
            segK.isPassCoveredFree = segPassFree
            segK.isApproxFare = !segPassFree && !segAllCommuter && fare > 0 &&
                (segK.fareAccuracy == "estimated" || isMixedJr)
            segK.fareLabelType = when {
                segPassFree -> FareLabelType.TOEI_FREE_PASS
                segAllCommuter -> FareLabelType.COMMUTER_PASS
                segAnyCommuter -> FareLabelType.COMMUTER_THROUGH_FARE
                else -> FareLabelType.THROUGH_FARE
            }
            segK.fareLabel = when (segK.fareLabelType) {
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
            if (idx < segments.lastIndex &&
                seg.lineId != TRANSFER_WALK_LINE_ID &&
                segments[idx + 1].lineId != TRANSFER_WALK_LINE_ID
            ) {
                seg.transferWaitMinutes = transferMargin
                cursorMins += transferMargin
            }
        }
    }

    companion object {
        const val TRANSFER_WALK_LINE_ID = "TRANSFER_WALK_LINE"
        const val TOEI_BUS_MAIN_LINE_ID = "TOEI_BUS_MAIN"
        const val SHORT_SHINKANSEN_MAX_KM = 25.0
        val NON_MERGEABLE_LINE_IDS = setOf(TOEI_BUS_MAIN_LINE_ID, TRANSFER_WALK_LINE_ID)
    }
}
