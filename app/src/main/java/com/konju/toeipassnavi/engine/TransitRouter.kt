package com.konju.toeipassnavi.engine

import java.util.PriorityQueue

/**
 * 都営交通無料乗車券（乗車証）専用 ルート検索・運賃・時刻・バリアフリー計算エンジン
 * Web版 router.js のアルゴリズムを純粋 Kotlin として実装。
 */
class TransitRouter(private val dataset: TransitDataset) {

    private class SearchNode(
        val parent: SearchNode?,
        val step: RouterStep?,
        val stationIdx: Int,
        val lastLineIdx: Int,
        val currentFareGroupIdx: Int,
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

    private val fareCalculator = TransitFareCalculator(dataset)
    private val pathEvaluator = TransitPathEvaluator(dataset, fareCalculator)

    private var cachedGraphWithBus: CompiledGraph? = null
    private var cachedGraphWithoutBus: CompiledGraph? = null

    fun calculateOperatorFare(operatorId: String, km: Double, options: SearchOptions): Int =
        fareCalculator.calculateOperatorFare(operatorId, km, options)

    fun formatMinutesToTime(totalMins: Int): String =
        fareCalculator.formatMinutesToTime(totalMins)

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

        val fareGroupIdToIdx = HashMap<String, Int>()
        val tempAdj = Array(stationCount) { ArrayList<IndexedEdge>(4) }
        for (edge in dataset.edges) {
            val line = dataset.lines[edge.lineId] ?: continue
            if (!includeToeiBus && line.operatorId == "TOEI_BUS") continue
            val opIdx = opIdToIdx[line.operatorId] ?: continue
            val lineIdx = lineIdToIdx[edge.lineId] ?: continue
            val fromIdx = stationIdToIdx[edge.from] ?: continue
            val toIdx = stationIdToIdx[edge.to] ?: continue
            val fareGroupId = fareCalculator.fareGroupId(line.operatorId, edge.lineId)
            val fareGroupIdx = fareGroupIdToIdx.getOrPut(fareGroupId) { fareGroupIdToIdx.size }
            val isBus = fareCalculator.isFlatPerSegmentGroup(fareGroupId)
            tempAdj[fromIdx].add(
                IndexedEdge(toIdx, edge.to, lineIdx, edge.lineId, opIdx, fareGroupIdx, isBus, edge.minutes, edge.km)
            )
            tempAdj[toIdx].add(
                IndexedEdge(fromIdx, edge.from, lineIdx, edge.lineId, opIdx, fareGroupIdx, isBus, edge.minutes, edge.km)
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

    private fun reconstructSteps(node: SearchNode): List<RouterStep> {
        val steps = ArrayList<RouterStep>()
        var cursor: SearchNode? = node
        while (cursor != null) {
            val s = cursor.step
            if (s != null) steps.add(s)
            cursor = cursor.parent
        }
        steps.reverse()
        return steps
    }

    private fun findBestStepsByMode(
        fromIdx: Int,
        toIdx: Int,
        options: SearchOptions,
        mode: SearchMode,
        graph: CompiledGraph,
        coveredEdges: Set<CommuterPassEdge>,
        lineFree: BooleanArray,
        passMode: PassMode
    ): List<RouterStep>? {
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
                currentFareGroupIdx = -1,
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
        var bestSteps: List<RouterStep>? = null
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
                val steps = reconstructSteps(current)
                if (steps.isNotEmpty()) {
                    bestFinalScore = current.score
                    bestSteps = steps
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
                    nextCurrSegKm = if (sameLine) {
                        fareCalculator.round1(current.currSegKm + edge.km)
                    } else {
                        fareCalculator.round1(edge.km)
                    }
                    nextCurrentOpFare = if (nextBusAllCovered) {
                        0
                    } else {
                        fareCalculator.calculateOperatorFare(
                            graph.operators[edge.opIdx],
                            nextCurrSegKm,
                            options,
                            passMode,
                            edge.lineId
                        )
                    }
                } else {
                    val sameOp = current.currentFareGroupIdx == edge.fareGroupIdx
                    if (!sameOp) {
                        nextCommittedFare += current.currentOpFare
                        nextPriorSegsKm = 0.0
                        nextCurrSegKm = fareCalculator.round1(edge.km)
                        nextPriorUncoveredFare = 0
                        nextAnyCovered = stepCovered
                        nextCurrUncoveredKm = if (stepCovered) 0.0 else edge.km
                    } else {
                        if (sameLine) {
                            nextPriorSegsKm = current.opPriorSegsKm
                            nextCurrSegKm = fareCalculator.round1(current.currSegKm + edge.km)
                        } else {
                            nextPriorSegsKm = current.opPriorSegsKm + current.currSegKm
                            nextCurrSegKm = fareCalculator.round1(edge.km)
                        }
                        nextAnyCovered = current.opAnyCovered || stepCovered
                        if (stepCovered) {
                            nextPriorUncoveredFare = if (current.opCurrUncoveredKm > 0.0) {
                                current.opPriorUncoveredFare + fareCalculator.calculateOperatorFare(
                                    graph.operators[edge.opIdx],
                                    fareCalculator.round1(current.opCurrUncoveredKm),
                                    options,
                                    passMode,
                                    current.step?.lineId ?: edge.lineId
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
                        fareCalculator.calculateOperatorFare(
                            graph.operators[edge.opIdx],
                            nextPriorSegsKm + nextCurrSegKm,
                            options,
                            passMode,
                            edge.lineId
                        )
                    } else {
                        val openRunFare = if (nextCurrUncoveredKm > 0.0) {
                            fareCalculator.calculateOperatorFare(
                                graph.operators[edge.opIdx],
                                fareCalculator.round1(nextCurrUncoveredKm),
                                options,
                                passMode,
                                edge.lineId
                            )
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
                        step = RouterStep(fromStationId, edge.toId, edge.lineId, edge.minutes, edge.km),
                        stationIdx = edge.toIdx,
                        lastLineIdx = edge.lineIdx,
                        currentFareGroupIdx = edge.fareGroupIdx,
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

        return bestSteps
    }

    /**
     * 指定された通過駅（経由駅）を順番に通るルートを検索する。
     * 通過駅が空の場合は通常の searchRoutes と同一の結果を返す。
     */
    fun searchRoutesThrough(
        fromId: String,
        toId: String,
        viaStationIds: List<String>,
        options: SearchOptions = SearchOptions()
    ): List<RouteResult> {
        if (fromId.isBlank() || toId.isBlank() || fromId == toId) return emptyList()
        val cleanVias = viaStationIds
            .filter { it.isNotBlank() && it != fromId && it != toId }
            .distinct()
        if (cleanVias.isEmpty()) {
            return searchRoutes(fromId, toId, options)
        }

        val graph = getCompiledGraph(options.includeToeiBus)
        val waypoints = ArrayList<Int>(cleanVias.size + 2)
        val fromIdx = graph.stationIdToIdx[fromId] ?: return emptyList()
        waypoints.add(fromIdx)
        for (viaId in cleanVias) {
            val viaIdx = graph.stationIdToIdx[viaId] ?: return emptyList()
            waypoints.add(viaIdx)
        }
        val toIdx = graph.stationIdToIdx[toId] ?: return emptyList()
        waypoints.add(toIdx)

        val coveredEdges = fareCalculator.buildCoveredEdgeSet(options)
        val passMode = options.effectivePassMode()
        val lineFree = buildLineFreeFlags(graph, passMode)

        return buildUniqueResults { mode ->
            val combinedSteps = ArrayList<RouterStep>()
            for (leg in 0 until waypoints.lastIndex) {
                val legSteps = findBestStepsByMode(
                    fromIdx = waypoints[leg],
                    toIdx = waypoints[leg + 1],
                    options = options,
                    mode = mode,
                    graph = graph,
                    coveredEdges = coveredEdges,
                    lineFree = lineFree,
                    passMode = passMode
                ) ?: return@buildUniqueResults null
                combinedSteps.addAll(legSteps)
            }
            if (combinedSteps.isEmpty()) return@buildUniqueResults null
            pathEvaluator.evaluatePath(combinedSteps, options, coveredEdges)
        }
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
        val coveredEdges = fareCalculator.buildCoveredEdgeSet(options)
        val passMode = options.effectivePassMode()
        val lineFree = buildLineFreeFlags(graph, passMode)

        return buildUniqueResults { mode ->
            val steps = findBestStepsByMode(
                fromIdx = fromIdx,
                toIdx = toIdx,
                options = options,
                mode = mode,
                graph = graph,
                coveredEdges = coveredEdges,
                lineFree = lineFree,
                passMode = passMode
            ) ?: return@buildUniqueResults null
            pathEvaluator.evaluatePath(steps, options, coveredEdges)
        }
    }

    private fun buildLineFreeFlags(graph: CompiledGraph, passMode: PassMode): BooleanArray =
        BooleanArray(graph.lineIds.size) { idx ->
            val lineId = graph.lineIds[idx]
            val line = dataset.lines.getValue(lineId)
            fareCalculator.isLineFreeWithPass(line.operatorId, lineId, passMode)
        }

    private fun pickBestEvaluatedForMode(
        mode: SearchMode,
        candidates: List<EvaluatedPath>,
        fallback: EvaluatedPath?
    ): EvaluatedPath? {
        if (candidates.isEmpty() || mode == SearchMode.BALANCED) return fallback
        var best = fallback ?: candidates.first()
        for (c in candidates) {
            val better = when (mode) {
                SearchMode.CHEAPEST ->
                    c.totalFare < best.totalFare ||
                        (c.totalFare == best.totalFare &&
                            (c.totalMinutes < best.totalMinutes ||
                                (c.totalMinutes == best.totalMinutes && c.transferCount < best.transferCount)))
                SearchMode.FASTEST ->
                    c.totalMinutes < best.totalMinutes ||
                        (c.totalMinutes == best.totalMinutes &&
                            (c.totalFare < best.totalFare ||
                                (c.totalFare == best.totalFare && c.transferCount < best.transferCount)))
                SearchMode.EASIEST ->
                    c.transferCount < best.transferCount ||
                        (c.transferCount == best.transferCount &&
                            (c.totalMinutes < best.totalMinutes ||
                                (c.totalMinutes == best.totalMinutes && c.totalFare < best.totalFare)))
                SearchMode.BALANCED -> false
            }
            if (better) best = c
        }
        return best
    }

    private inline fun buildUniqueResults(
        evaluateForMode: (SearchMode) -> EvaluatedPath?
    ): List<RouteResult> {
        val rawByMode = HashMap<SearchMode, EvaluatedPath>()
        val candidates = ArrayList<EvaluatedPath>(SearchMode.values().size)
        for (mode in SearchMode.values()) {
            val evaluated = evaluateForMode(mode) ?: continue
            rawByMode[mode] = evaluated
            candidates.add(evaluated)
        }

        val results = ArrayList<RouteResult>()
        for (mode in SearchMode.values()) {
            val evaluated = pickBestEvaluatedForMode(mode, candidates, rawByMode[mode]) ?: continue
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
                        primaryMode = mode,
                        hasApproxFare = evaluated.segments.any { it.isApproxFare },
                        hasExpressSurcharge = evaluated.segments.any { it.requiresExpressSurcharge }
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
        fun extractCommuterPassEdges(route: RouteResult): List<CommuterPassEdge> =
            CommuterPassEdgeExtractor.extract(route)

        /**
         * 選択されたルート結果から定期券区間エッジを抽出する。
         * 快速等の飛ばしエッジ（例：神田↔上野）を含む場合は、同一事業者の各駅間エッジも補完して
         * 定期区間内の途中駅で誤って運賃が加算されないようにする。
         */
        fun extractCommuterPassEdges(
            route: RouteResult,
            dataset: TransitDataset
        ): List<CommuterPassEdge> = CommuterPassEdgeExtractor.extract(route, dataset)
    }
}
