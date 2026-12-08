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

    private data class NeighborEdge(
        val to: String,
        val lineId: String,
        val minutes: Int,
        val km: Double
    )

    private data class QueueNode(
        val stationId: String,
        val steps: List<Step>,
        val visited: Set<String>,
        val score: Long
    ) : Comparable<QueueNode> {
        override fun compareTo(other: QueueNode): Int = score.compareTo(other.score)
    }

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

        if (op.isFreeWithToeiPass && options.effectivePassMode() == PassMode.TOEI_FREE_PASS) {
            return 0
        }

        if (operatorId == "TOEI") {
            return when {
                km <= 4.0 -> 180
                km <= 9.0 -> 220
                km <= 15.0 -> 270
                km <= 21.0 -> 320
                else -> 380
            }
        }

        if (operatorId == "TOEI_BUS" || operatorId == "KEIO_BUS") {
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

    private fun buildAdjacencyList(includeToeiBus: Boolean): Map<String, List<NeighborEdge>> {
        val adj = HashMap<String, MutableList<NeighborEdge>>(dataset.stations.size)
        for (st in dataset.stations) {
            adj[st.id] = ArrayList()
        }
        for (edge in dataset.edges) {
            val line = dataset.lines[edge.lineId] ?: continue
            if (!includeToeiBus && line.operatorId == "TOEI_BUS") {
                continue
            }
            val fromList = adj[edge.from]
            val toList = adj[edge.to]
            if (fromList != null && toList != null) {
                fromList.add(NeighborEdge(edge.to, edge.lineId, edge.minutes, edge.km))
                toList.add(NeighborEdge(edge.from, edge.lineId, edge.minutes, edge.km))
            }
        }
        return adj
    }

    private fun findBestRouteByMode(
        fromId: String,
        toId: String,
        options: SearchOptions,
        mode: SearchMode,
        adj: Map<String, List<NeighborEdge>>,
        coveredEdges: Set<CommuterPassEdge>
    ): EvaluatedPath? {
        val queue = PriorityQueue<QueueNode>()
        queue.add(
            QueueNode(
                stationId = fromId,
                steps = emptyList(),
                visited = setOf(fromId),
                score = 0L
            )
        )

        val bestScoreAtState = HashMap<String, Long>()
        var bestResult: EvaluatedPath? = null
        var bestFinalScore = Long.MAX_VALUE

        while (queue.isNotEmpty()) {
            val current = queue.poll() ?: break
            if (current.score >= bestFinalScore) continue

            if (current.stationId == toId) {
                val evaluated = evaluatePath(current.steps, options, coveredEdges)
                if (evaluated != null) {
                    bestFinalScore = current.score
                    bestResult = evaluated
                }
                continue
            }

            if (current.steps.size >= 42) continue

            val neighbors = adj[current.stationId] ?: continue
            for (edge in neighbors) {
                if (edge.to in current.visited) continue

                val nextSteps = ArrayList<Step>(current.steps.size + 1)
                nextSteps.addAll(current.steps)
                nextSteps.add(Step(current.stationId, edge.to, edge.lineId, edge.minutes, edge.km))

                val evaluated = evaluatePath(nextSteps, options, coveredEdges) ?: continue
                val score = when (mode) {
                    SearchMode.CHEAPEST ->
                        evaluated.totalFare * 1000L + evaluated.totalMinutes * 10L + evaluated.transferCount * 20L
                    SearchMode.FASTEST ->
                        evaluated.totalMinutes * 1000L + evaluated.totalFare * 2L + evaluated.transferCount * 40L
                    SearchMode.EASIEST ->
                        evaluated.transferCount * 15000L + evaluated.totalMinutes * 80L + evaluated.totalFare * 5L
                    SearchMode.BALANCED ->
                        evaluated.totalFare.toLong() + evaluated.totalMinutes * 10L + evaluated.transferCount * 45L
                }

                val stateKey = "${edge.to}__${edge.lineId}"
                val prevBest = bestScoreAtState[stateKey]
                if (prevBest != null && prevBest <= score) {
                    continue
                }
                bestScoreAtState[stateKey] = score

                val nextVisited = HashSet<String>(current.visited.size + 1)
                nextVisited.addAll(current.visited)
                nextVisited.add(edge.to)

                queue.add(
                    QueueNode(
                        stationId = edge.to,
                        steps = nextSteps,
                        visited = nextVisited,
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

        val adj = buildAdjacencyList(options.includeToeiBus)
        val coveredEdges = buildCoveredEdgeSet(options)
        val results = ArrayList<RouteResult>()

        for (mode in SearchMode.values()) {
            val evaluated = findBestRouteByMode(fromId, toId, options, mode, adj, coveredEdges) ?: continue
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
