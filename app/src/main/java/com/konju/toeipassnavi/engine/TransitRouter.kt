package com.konju.toeipassnavi.engine

import java.util.Locale
import java.util.PriorityQueue
import kotlin.math.roundToInt

/**
 * 都営交通無料乗車券（乗車証）専用 ルート検索・運賃・時刻・バリアフリー計算エンジン
 * Web版 router.js のアルゴリズムを純粋 Kotlin として実装。
 */
class TransitRouter(private val dataset: TransitDataset) {

    private data class Step(
        val from: String,
        val to: String,
        val lineId: String,
        val minutes: Int,
        val km: Double
    )

    private data class IndexedEdge(
        val toIdx: Int,
        val toId: String,
        val lineIdx: Int,
        val lineId: String,
        val opIdx: Int,
        val isBus: Boolean,
        val minutes: Int,
        val km: Double
    )

    private class CompiledGraph(
        val stationIdToIdx: Map<String, Int>,
        val lineIds: Array<String>,
        val operators: Array<Operator>,
        val adj: Array<Array<IndexedEdge>>
    )

    private class SearchNode(
        val parent: SearchNode?,
        val step: Step?,
        val stationIdx: Int,
        val lastLineIdx: Int,
        val currentOpIdx: Int,
        val committedFare: Int,
        val currentOpFare: Int,
        val opPriorUncoveredFare: Int,
        val opCurrUncoveredKm: Double,
        val opAnyCovered: Boolean,
        val opPriorSegsKm: Double,
        val currSegKm: Double,
        val busSegAllCovered: Boolean,
        val rideMinutes: Int,
        val transferCount: Int,
        val score: Long
    ) : Comparable<SearchNode> {
        override fun compareTo(other: SearchNode): Int = score.compareTo(other.score)
    }

    private var cachedGraphWithBus: CompiledGraph? = null
    private var cachedGraphWithoutBus: CompiledGraph? = null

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
        val steps: MutableList<Step>,
        var fare: Int = 0,
        var isThroughFare: Boolean = false,
        var fareLabel: String = "",
        var depTime: String = "",
        var arrTime: String = "",
        var transferWaitMinutes: Int? = null,
        var isCommuterPassApplied: Boolean = false,
        var fareLabelType: FareLabelType = FareLabelType.OPERATOR_DISTANCE,
        var fareLabelKm: Double = km,
        var isPassCoveredFree: Boolean = false
    )

    private data class EvaluatedPath(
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

    private fun buildCoveredEdgeSet(options: SearchOptions): Set<CommuterPassEdge> {
        if (!options.useCommuterPass || options.commuterPasses.isEmpty()) return emptySet()
        val set = HashSet<CommuterPassEdge>()
        for (pass in options.commuterPasses) {
            if (!pass.enabled) continue
            for (edge in pass.edges) {
                set.add(CommuterPassEdge.normalized(edge.stationA, edge.stationB, edge.operatorId))
            }
        }
        return set
    }

    private fun isLineFreeWithPass(operatorId: String, lineId: String, passMode: PassMode): Boolean {
        return when (passMode) {
            PassMode.TOEI_FREE_PASS -> dataset.operators[operatorId]?.isFreeWithToeiPass == true
            PassMode.TOKYO_SUBWAY_TICKET ->
                operatorId == "METRO" || (operatorId == "TOEI" && lineId in TOKYO_SUBWAY_TOEI_LINE_IDS)
            PassMode.NONE -> false
        }
    }

    fun calculateOperatorFare(operatorId: String, km: Double, options: SearchOptions): Int {
        val op = dataset.operators[operatorId] ?: return 0
        return calculateOperatorFare(op, km, options, options.effectivePassMode())
    }

    private fun calculateOperatorFare(
        op: Operator,
        km: Double,
        options: SearchOptions,
        passMode: PassMode
    ): Int {
        if (op.isFreeWithToeiPass && passMode == PassMode.TOEI_FREE_PASS) {
            return 0
        }

        if (op.id == "TOEI") {
            return when {
                km <= 4.0 -> 180
                km <= 9.0 -> 220
                km <= 15.0 -> 270
                km <= 21.0 -> 320
                else -> 380
            }
        }

        if (op.id == "TOEI_BUS" || op.id == "KEIO_BUS") {
            return op.flatFare ?: 210
        }

        if (op.fareTable.isNotEmpty()) {
            val row = op.fareTable.firstOrNull { km <= it.maxKm } ?: op.fareTable.last()
            return if (options.fareType == FareType.TICKET) row.ticket else row.ic
        }

        return 0
    }

    fun formatMinutesToTime(totalMins: Int): String {
        val normalized = ((totalMins % 1440) + 1440) % 1440
        val hh = normalized / 60
        val mm = normalized % 60
        return String.format(Locale.US, "%02d:%02d", hh, mm)
    }

    private fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0

    private fun isStepCovered(
        step: Step,
        operatorId: String,
        coveredEdges: Set<CommuterPassEdge>
    ): Boolean {
        if (coveredEdges.isEmpty()) return false
        return CommuterPassEdge.normalized(step.from, step.to, operatorId) in coveredEdges
    }

    private fun calculateUncoveredRunsFare(
        steps: List<Step>,
        operatorId: String,
        options: SearchOptions,
        coveredEdges: Set<CommuterPassEdge>,
        passMode: PassMode
    ): Pair<Int, Double> {
        var fareSum = 0
        var uncoveredKmTotal = 0.0
        var runKm = 0.0
        for (step in steps) {
            val isCovered = isLineFreeWithPass(operatorId, step.lineId, passMode) ||
                isStepCovered(step, operatorId, coveredEdges)
            if (!isCovered) {
                runKm += step.km
                uncoveredKmTotal += step.km
            } else if (runKm > 0.0) {
                fareSum += calculateOperatorFare(operatorId, round1(runKm), options)
                runKm = 0.0
            }
        }
        if (runKm > 0.0) {
            fareSum += calculateOperatorFare(operatorId, round1(runKm), options)
        }
        return fareSum to round1(uncoveredKmTotal)
    }

    private fun evaluatePath(
        steps: List<Step>,
        options: SearchOptions,
        coveredEdges: Set<CommuterPassEdge> = buildCoveredEdgeSet(options)
    ): EvaluatedPath? {
        if (steps.isEmpty()) return null

        val segments = ArrayList<MutableSegment>()
        for (step in steps) {
            val lineObj = dataset.lines[step.lineId] ?: return null
            val opObj = dataset.operators[lineObj.operatorId] ?: return null
            val lastSeg = segments.lastOrNull()
            if (lastSeg != null && lastSeg.lineId == step.lineId) {
                lastSeg.toStationId = step.to
                lastSeg.minutes += step.minutes
                lastSeg.km = round1(lastSeg.km + step.km)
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
                        km = round1(step.km),
                        stops = mutableListOf(
                            StopPoint(step.from, 0),
                            StopPoint(step.to, step.minutes)
                        ),
                        steps = mutableListOf(step)
                    )
                )
            }
        }

        val passMode = options.effectivePassMode()
        var totalFare = 0
        var i = 0
        while (i < segments.size) {
            val currentOp = segments[i].operatorId
            val opObj = dataset.operators[currentOp]
            val opName = opObj?.name ?: currentOp

            if (currentOp == "TOEI_BUS" || currentOp == "KEIO_BUS") {
                val seg = segments[i]
                val isFreePassApplied = isLineFreeWithPass(currentOp, seg.lineId, passMode)
                val isPassCovered = !isFreePassApplied &&
                    seg.steps.all { isStepCovered(it, currentOp, coveredEdges) }
                val fare = if (isFreePassApplied || isPassCovered) {
                    0
                } else {
                    calculateOperatorFare(currentOp, seg.km, options)
                }
                seg.fare = fare
                seg.isCommuterPassApplied = isPassCovered
                seg.isPassCoveredFree = isFreePassApplied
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
                    else -> opName
                }
                totalFare += fare
                i++
            } else {
                var combinedKm = segments[i].km
                var j = i + 1
                while (j < segments.size && segments[j].operatorId == currentOp) {
                    combinedKm += segments[j].km
                    j++
                }
                val groupSteps = segments.subList(i, j).flatMap { it.steps }
                val allPassFree = groupSteps.all { isLineFreeWithPass(currentOp, it.lineId, passMode) }
                val anyPassFree = groupSteps.any { isLineFreeWithPass(currentOp, it.lineId, passMode) }
                val allCommuterCovered = !allPassFree &&
                    groupSteps.all { isLineFreeWithPass(currentOp, it.lineId, passMode) || isStepCovered(it, currentOp, coveredEdges) }
                val anyCommuterCovered = groupSteps.any {
                    !isLineFreeWithPass(currentOp, it.lineId, passMode) && isStepCovered(it, currentOp, coveredEdges)
                }

                val fare: Int
                val primaryLabel: String
                val primaryLabelType: FareLabelType
                var primaryLabelKm = round1(combinedKm)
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
                        segments[i].isPassCoveredFree = true
                    }
                    allCommuterCovered -> {
                        fare = 0
                        primaryLabelType = FareLabelType.COMMUTER_PASS
                        primaryLabel = "定期券適用"
                        segments[i].isCommuterPassApplied = true
                    }
                    anyPassFree || anyCommuterCovered -> {
                        val (uncoveredFare, uncoveredKm) = calculateUncoveredRunsFare(
                            groupSteps,
                            currentOp,
                            options,
                            coveredEdges,
                            passMode
                        )
                        fare = uncoveredFare
                        primaryLabelKm = uncoveredKm
                        primaryLabelType = FareLabelType.COMMUTER_OUT_OF_RANGE
                        primaryLabel = String.format(
                            Locale.US,
                            "%s 定期区間外 (%.1fkm)",
                            opName,
                            uncoveredKm
                        )
                        segments[i].isCommuterPassApplied = anyCommuterCovered
                        segments[i].isPassCoveredFree = isLineFreeWithPass(currentOp, segments[i].lineId, passMode)
                    }
                    else -> {
                        fare = calculateOperatorFare(currentOp, combinedKm, options)
                        primaryLabelType = FareLabelType.OPERATOR_DISTANCE
                        primaryLabel = String.format(Locale.US, "%s (%.1fkm)", opName, combinedKm)
                    }
                }
                segments[i].fare = fare
                segments[i].fareLabel = primaryLabel
                segments[i].fareLabelType = primaryLabelType
                segments[i].fareLabelKm = primaryLabelKm

                for (k in (i + 1) until j) {
                    val segK = segments[k]
                    val segPassFree = segK.steps.all { isLineFreeWithPass(currentOp, it.lineId, passMode) }
                    val segAllCommuter = !segPassFree &&
                        segK.steps.all { isLineFreeWithPass(currentOp, it.lineId, passMode) || isStepCovered(it, currentOp, coveredEdges) }
                    val segAnyCommuter = segK.steps.any {
                        !isLineFreeWithPass(currentOp, it.lineId, passMode) && isStepCovered(it, currentOp, coveredEdges)
                    }
                    segK.fare = 0
                    segK.isThroughFare = true
                    segK.isCommuterPassApplied = segAnyCommuter
                    segK.isPassCoveredFree = segPassFree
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
                totalFare += fare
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

        var cursorMins = departTotalMins
        for (idx in segments.indices) {
            val seg = segments[idx]
            seg.depTime = formatMinutesToTime(cursorMins)
            cursorMins += seg.minutes
            seg.arrTime = formatMinutesToTime(cursorMins)
            if (idx < segments.lastIndex) {
                seg.transferWaitMinutes = transferMargin
                cursorMins += transferMargin
            }
        }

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
                isPassCoveredFree = s.isPassCoveredFree
            )
        }

        return EvaluatedPath(
            segments = immutableSegments,
            totalFare = totalFare,
            rideMinutes = rideMinutes,
            transferCount = transferCount,
            transferMargin = transferMargin,
            totalMinutes = totalMinutes,
            departTime = formatMinutesToTime(departTotalMins),
            arriveTime = formatMinutesToTime(arriveTotalMins),
            totalKm = round1(segments.sumOf { it.km })
        )
    }

    private fun getCompiledGraph(includeToeiBus: Boolean): CompiledGraph {
        val cached = if (includeToeiBus) cachedGraphWithBus else cachedGraphWithoutBus
        if (cached != null) return cached

        val stationCount = dataset.stations.size
        val stationIdToIdx = HashMap<String, Int>(stationCount * 2)
        for (i in dataset.stations.indices) {
            stationIdToIdx[dataset.stations[i].id] = i
        }

        val opIds = dataset.operators.keys.toTypedArray()
        val opIdToIdx = HashMap<String, Int>(opIds.size * 2)
        val operators = Array(opIds.size) { idx ->
            opIdToIdx[opIds[idx]] = idx
            dataset.operators.getValue(opIds[idx])
        }

        val lineIds = dataset.lines.keys.toTypedArray()
        val lineIdToIdx = HashMap<String, Int>(lineIds.size * 2)
        for (i in lineIds.indices) {
            lineIdToIdx[lineIds[i]] = i
        }

        val tempAdj = Array(stationCount) { ArrayList<IndexedEdge>(4) }
        for (edge in dataset.edges) {
            val line = dataset.lines[edge.lineId] ?: continue
            if (!includeToeiBus && line.operatorId == "TOEI_BUS") continue
            val opIdx = opIdToIdx[line.operatorId] ?: continue
            val lineIdx = lineIdToIdx[edge.lineId] ?: continue
            val fromIdx = stationIdToIdx[edge.from] ?: continue
            val toIdx = stationIdToIdx[edge.to] ?: continue
            val isBus = line.operatorId == "TOEI_BUS" || line.operatorId == "KEIO_BUS"
            tempAdj[fromIdx].add(
                IndexedEdge(toIdx, edge.to, lineIdx, edge.lineId, opIdx, isBus, edge.minutes, edge.km)
            )
            tempAdj[toIdx].add(
                IndexedEdge(fromIdx, edge.from, lineIdx, edge.lineId, opIdx, isBus, edge.minutes, edge.km)
            )
        }

        val adj = Array(stationCount) { idx -> tempAdj[idx].toTypedArray() }
        val built = CompiledGraph(stationIdToIdx, lineIds, operators, adj)
        if (includeToeiBus) {
            cachedGraphWithBus = built
        } else {
            cachedGraphWithoutBus = built
        }
        return built
    }

    private fun computeModeScore(
        mode: SearchMode,
        totalFare: Int,
        totalMinutes: Int,
        transferCount: Int
    ): Long {
        return when (mode) {
            SearchMode.CHEAPEST ->
                totalFare * 1000L + totalMinutes * 10L + transferCount * 20L
            SearchMode.FASTEST ->
                totalMinutes * 1000L + totalFare * 2L + transferCount * 40L
            SearchMode.EASIEST ->
                transferCount * 15000L + totalMinutes * 80L + totalFare * 5L
            SearchMode.BALANCED ->
                totalFare.toLong() + totalMinutes * 10L + transferCount * 45L
        }
    }

    private fun reconstructSteps(node: SearchNode): List<Step> {
        val steps = ArrayList<Step>()
        var cursor: SearchNode? = node
        while (cursor != null) {
            val s = cursor.step
            if (s != null) steps.add(s)
            cursor = cursor.parent
        }
        steps.reverse()
        return steps
    }

    private fun findBestRouteByMode(
        fromIdx: Int,
        toIdx: Int,
        options: SearchOptions,
        mode: SearchMode,
        graph: CompiledGraph,
        coveredEdges: Set<CommuterPassEdge>,
        lineFree: BooleanArray,
        passMode: PassMode
    ): EvaluatedPath? {
        val transferMargin = if (options.accessibleTransfer) 9 else 5
        val hasCommuterPass = coveredEdges.isNotEmpty()
        val stationIdByIdx = Array(graph.adj.size) { "" }
        for ((id, idx) in graph.stationIdToIdx) {
            stationIdByIdx[idx] = id
        }

        val queue = PriorityQueue<SearchNode>()
        queue.add(
            SearchNode(
                parent = null,
                step = null,
                stationIdx = fromIdx,
                lastLineIdx = -1,
                currentOpIdx = -1,
                committedFare = 0,
                currentOpFare = 0,
                opPriorUncoveredFare = 0,
                opCurrUncoveredKm = 0.0,
                opAnyCovered = false,
                opPriorSegsKm = 0.0,
                currSegKm = 0.0,
                busSegAllCovered = false,
                rideMinutes = 0,
                transferCount = 0,
                score = 0L
            )
        )

        val bestScoreAtState = HashMap<Long, Long>(256)
        var bestResult: EvaluatedPath? = null
        var bestFinalScore = Long.MAX_VALUE

        while (queue.isNotEmpty()) {
            val current = queue.poll() ?: break
            if (current.score >= bestFinalScore) break

            if (current.lastLineIdx != -1) {
                val currentKey = (current.stationIdx.toLong() shl 20) or current.lastLineIdx.toLong()
                val recorded = bestScoreAtState[currentKey]
                if (recorded != null && current.score > recorded) continue
            }

            if (current.stationIdx == toIdx) {
                val evaluated = evaluatePath(reconstructSteps(current), options, coveredEdges)
                if (evaluated != null) {
                    bestFinalScore = current.score
                    bestResult = evaluated
                }
                continue
            }

            val parentStationIdx = current.parent?.stationIdx ?: -1
            val fromStationId = stationIdByIdx[current.stationIdx]
            val neighbors = graph.adj[current.stationIdx]
            for (edge in neighbors) {
                if (edge.toIdx == parentStationIdx) continue

                val sameLine = current.lastLineIdx == edge.lineIdx
                val nextTransferCount =
                    if (current.lastLineIdx != -1 && !sameLine) current.transferCount + 1 else current.transferCount
                val nextRideMinutes = current.rideMinutes + edge.minutes
                val nextTotalMinutes = nextRideMinutes + nextTransferCount * transferMargin

                val stepCovered = lineFree[edge.lineIdx] || (
                    hasCommuterPass &&
                        CommuterPassEdge.normalized(fromStationId, edge.toId, graph.operators[edge.opIdx].id) in coveredEdges
                    )

                var nextCommittedFare = current.committedFare
                var nextCurrentOpFare = 0
                var nextPriorUncoveredFare = 0
                var nextCurrUncoveredKm = 0.0
                var nextAnyCovered = false
                var nextPriorSegsKm = 0.0
                var nextCurrSegKm = 0.0
                var nextBusAllCovered = false

                if (edge.isBus) {
                    if (sameLine) {
                        nextBusAllCovered = current.busSegAllCovered && stepCovered
                    } else {
                        nextCommittedFare += current.currentOpFare
                        nextBusAllCovered = stepCovered
                    }
                    nextCurrSegKm = if (sameLine) round1(current.currSegKm + edge.km) else round1(edge.km)
                    nextCurrentOpFare = if (nextBusAllCovered) {
                        0
                    } else {
                        calculateOperatorFare(graph.operators[edge.opIdx], nextCurrSegKm, options, passMode)
                    }
                } else {
                    val sameOp = current.currentOpIdx == edge.opIdx
                    if (!sameOp) {
                        nextCommittedFare += current.currentOpFare
                        nextPriorSegsKm = 0.0
                        nextCurrSegKm = round1(edge.km)
                        nextPriorUncoveredFare = 0
                        nextAnyCovered = stepCovered
                        nextCurrUncoveredKm = if (stepCovered) 0.0 else edge.km
                    } else {
                        if (sameLine) {
                            nextPriorSegsKm = current.opPriorSegsKm
                            nextCurrSegKm = round1(current.currSegKm + edge.km)
                        } else {
                            nextPriorSegsKm = current.opPriorSegsKm + current.currSegKm
                            nextCurrSegKm = round1(edge.km)
                        }
                        nextAnyCovered = current.opAnyCovered || stepCovered
                        if (stepCovered) {
                            nextPriorUncoveredFare = if (current.opCurrUncoveredKm > 0.0) {
                                current.opPriorUncoveredFare + calculateOperatorFare(
                                    graph.operators[edge.opIdx],
                                    round1(current.opCurrUncoveredKm),
                                    options,
                                    passMode
                                )
                            } else {
                                current.opPriorUncoveredFare
                            }
                            nextCurrUncoveredKm = 0.0
                        } else {
                            nextPriorUncoveredFare = current.opPriorUncoveredFare
                            nextCurrUncoveredKm = current.opCurrUncoveredKm + edge.km
                        }
                    }

                    nextCurrentOpFare = if (!nextAnyCovered) {
                        calculateOperatorFare(graph.operators[edge.opIdx], nextPriorSegsKm + nextCurrSegKm, options, passMode)
                    } else {
                        val openRunFare = if (nextCurrUncoveredKm > 0.0) {
                            calculateOperatorFare(graph.operators[edge.opIdx], round1(nextCurrUncoveredKm), options, passMode)
                        } else {
                            0
                        }
                        nextPriorUncoveredFare + openRunFare
                    }
                }

                val nextTotalFare = nextCommittedFare + nextCurrentOpFare
                val score = computeModeScore(mode, nextTotalFare, nextTotalMinutes, nextTransferCount)
                if (score >= bestFinalScore) continue

                val stateKey = (edge.toIdx.toLong() shl 20) or edge.lineIdx.toLong()
                val prevBest = bestScoreAtState[stateKey]
                if (prevBest != null && prevBest <= score) continue

                var p = current.parent
                var visited = false
                while (p != null) {
                    if (p.stationIdx == edge.toIdx) {
                        visited = true
                        break
                    }
                    p = p.parent
                }
                if (visited) continue

                bestScoreAtState[stateKey] = score

                queue.add(
                    SearchNode(
                        parent = current,
                        step = Step(fromStationId, edge.toId, edge.lineId, edge.minutes, edge.km),
                        stationIdx = edge.toIdx,
                        lastLineIdx = edge.lineIdx,
                        currentOpIdx = edge.opIdx,
                        committedFare = nextCommittedFare,
                        currentOpFare = nextCurrentOpFare,
                        opPriorUncoveredFare = nextPriorUncoveredFare,
                        opCurrUncoveredKm = nextCurrUncoveredKm,
                        opAnyCovered = nextAnyCovered,
                        opPriorSegsKm = nextPriorSegsKm,
                        currSegKm = nextCurrSegKm,
                        busSegAllCovered = nextBusAllCovered,
                        rideMinutes = nextRideMinutes,
                        transferCount = nextTransferCount,
                        score = score
                    )
                )
            }
        }

        return bestResult
    }

    fun searchRoutes(
        fromId: String,
        toId: String,
        options: SearchOptions = SearchOptions()
    ): List<RouteResult> {
        if (fromId.isBlank() || toId.isBlank() || fromId == toId) return emptyList()

        val graph = getCompiledGraph(options.includeToeiBus)
        val fromIdx = graph.stationIdToIdx[fromId] ?: return emptyList()
        val toIdx = graph.stationIdToIdx[toId] ?: return emptyList()
        val coveredEdges = buildCoveredEdgeSet(options)
        val passMode = options.effectivePassMode()
        val lineFree = BooleanArray(graph.lineIds.size) { idx ->
            val lineId = graph.lineIds[idx]
            val line = dataset.lines.getValue(lineId)
            isLineFreeWithPass(line.operatorId, lineId, passMode)
        }
        val results = ArrayList<RouteResult>()

        for (mode in SearchMode.values()) {
            val evaluated = findBestRouteByMode(
                fromIdx = fromIdx,
                toIdx = toIdx,
                options = options,
                mode = mode,
                graph = graph,
                coveredEdges = coveredEdges,
                lineFree = lineFree,
                passMode = passMode
            ) ?: continue
            val signature = evaluated.segments.joinToString("|") {
                "${it.lineId}:${it.fromStationId}->${it.toStationId}"
            }

            val existingIdx = results.indexOfFirst { it.signature == signature }
            if (existingIdx >= 0) {
                val existing = results[existingIdx]
                if (existing.badges.none { it.mode == mode }) {
                    results[existingIdx] = existing.copy(
                        badges = existing.badges + RouteBadge(mode.badgeText, mode.badgeColorHex, mode)
                    )
                }
            } else {
                results.add(
                    RouteResult(
                        segments = evaluated.segments,
                        totalFare = evaluated.totalFare,
                        rideMinutes = evaluated.rideMinutes,
                        transferCount = evaluated.transferCount,
                        transferMargin = evaluated.transferMargin,
                        totalMinutes = evaluated.totalMinutes,
                        departTime = evaluated.departTime,
                        arriveTime = evaluated.arriveTime,
                        totalKm = evaluated.totalKm,
                        signature = signature,
                        label = mode.label,
                        badges = listOf(RouteBadge(mode.badgeText, mode.badgeColorHex, mode)),
                        primaryMode = mode
                    )
                )
            }
        }

        return results
    }

    companion object {
        val TOKYO_SUBWAY_TOEI_LINE_IDS = setOf(
            "TOEI_ASAKUSA",
            "TOEI_MITA",
            "TOEI_SHINJUKU",
            "TOEI_OEDO"
        )
        /**
         * 選択されたルート結果から定期券区間として登録するエッジ一覧を抽出する。
         */
        fun extractCommuterPassEdges(route: RouteResult): List<CommuterPassEdge> {
            val edges = ArrayList<CommuterPassEdge>()
            for (seg in route.segments) {
                for (k in 0 until seg.stops.lastIndex) {
                    val a = seg.stops[k].stationId
                    val b = seg.stops[k + 1].stationId
                    edges.add(CommuterPassEdge.normalized(a, b, seg.operatorId))
                }
            }
            return edges.distinct()
        }
    }
}
