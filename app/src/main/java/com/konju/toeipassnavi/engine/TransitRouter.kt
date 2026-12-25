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
        val opCurrUncoveredKm100: Int,
        val opAnyCovered: Boolean,
        val opPriorSegsKm100: Int,
        val currSegKm100: Int,
        val opStartStationIdx: Int,
        val opSingleLineIdx: Int,
        val opClassCode: Int,
        val opAddOnFare: Int,
        val lastAddOnGroup: String,
        val groupAddOnFare: Int,
        val addOnTableRef: List<FareTier>?,
        val addOnTableKm100: Int,
        val addOnTableFare: Int,
        val busSegAllCovered: Boolean,
        val lastIsWalk: Boolean,
        val hasUsedTransit: Boolean,
        val rideMinutes: Int,
        val transferCount: Int,
        val marginWaitCount: Int,
        val cumPenalty: Long = 0L,
        val score: Long
    ) : Comparable<SearchNode> {
        override fun compareTo(other: SearchNode): Int = score.compareTo(other.score)
    }

    internal data class LegContext(
        val lastLineIdx: Int,
        val prevStationIdx: Int,
        val lastIsWalk: Boolean,
        val hasUsedTransit: Boolean
    )

    internal val fareCalculator = TransitFareCalculator(dataset)
    internal val pathEvaluator = TransitPathEvaluator(dataset, fareCalculator)

    private var cachedGraphWithBus: CompiledGraph? = null
    private var cachedGraphWithoutBus: CompiledGraph? = null

    fun calculateOperatorFare(
        operatorId: String,
        km: Double,
        options: SearchOptions,
        lineId: String? = null,
        fareClass: String? = TransitFareCalculator.FARE_CLASS_INHERIT
    ): Int = fareCalculator.calculateOperatorFare(operatorId, km, options, lineId, fareClass)

    fun formatMinutesToTime(totalMins: Int): String =
        fareCalculator.formatMinutesToTime(totalMins)

    internal fun getCompiledGraph(includeToeiBus: Boolean): CompiledGraph {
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

        val opSpecialFares = Array<Map<Long, List<SpecialFare>>?>(opIds.size) { idx ->
            val sfList = operators[idx].specialFares
            if (sfList.isEmpty()) {
                null
            } else {
                val sfMap = HashMap<Long, MutableList<SpecialFare>>()
                for (sf in sfList) {
                    val idxA = stationIdToIdx[sf.from] ?: continue
                    val idxB = stationIdToIdx[sf.to] ?: continue
                    val a = minOf(idxA, idxB)
                    val b = maxOf(idxA, idxB)
                    val key = (a.toLong() shl 20) or b.toLong()
                    sfMap.getOrPut(key) { ArrayList(2) }.add(sf)
                }
                sfMap
            }
        }

        val opBfZoneSets = Array<BooleanArray?>(opIds.size) { idx ->
            val bf = operators[idx].bfZoneAddOn
            if (bf == null || bf.fare <= 0 || bf.stations.isEmpty()) {
                null
            } else {
                val flags = BooleanArray(stationCount)
                for (sid in bf.stations) {
                    val sIdx = stationIdToIdx[sid]
                    if (sIdx != null) flags[sIdx] = true
                }
                flags
            }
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
            val isWalk = edge.lineId == TransitPathEvaluator.TRANSFER_WALK_LINE_ID
            val isNonMergeable = edge.lineId in TransitPathEvaluator.NON_MERGEABLE_LINE_IDS
            val isExpressSurcharge = line.needsExpressSurcharge
            val km100 = fareCalculator.kmToKm100(edge.km)
            val fareClassCode = when (line.fareClass) {
                "local" -> 1
                "urban" -> 2
                else -> 0
            }
            val addOnTable = if (line.addOnTable.isNotEmpty()) line.addOnTable else null
            tempAdj[fromIdx].add(
                IndexedEdge(
                    toIdx = toIdx,
                    toId = edge.to,
                    lineIdx = lineIdx,
                    lineId = edge.lineId,
                    opIdx = opIdx,
                    fareGroupIdx = fareGroupIdx,
                    fareClassCode = fareClassCode,
                    addOnIc = edge.addOnIc,
                    addOnTicket = edge.addOnTicket,
                    addOnGroup = edge.addOnGroup,
                    addOnMax = edge.addOnMax,
                    addOnTable = addOnTable,
                    isBus = isBus,
                    isWalk = isWalk,
                    isNonMergeable = isNonMergeable,
                    isExpressSurcharge = isExpressSurcharge,
                    minutes = edge.minutes,
                    km = edge.km,
                    km100 = km100
                )
            )
            tempAdj[toIdx].add(
                IndexedEdge(
                    toIdx = fromIdx,
                    toId = edge.from,
                    lineIdx = lineIdx,
                    lineId = edge.lineId,
                    opIdx = opIdx,
                    fareGroupIdx = fareGroupIdx,
                    fareClassCode = fareClassCode,
                    addOnIc = edge.addOnIc,
                    addOnTicket = edge.addOnTicket,
                    addOnGroup = edge.addOnGroup,
                    addOnMax = edge.addOnMax,
                    addOnTable = addOnTable,
                    isBus = isBus,
                    isWalk = isWalk,
                    isNonMergeable = isNonMergeable,
                    isExpressSurcharge = isExpressSurcharge,
                    minutes = edge.minutes,
                    km = edge.km,
                    km100 = km100
                )
            )
        }

        val adj = Array(stationCount) { idx -> tempAdj[idx].toTypedArray() }
        val built = CompiledGraph(stationIdToIdx, lineIds, lineIdToIdx, operators, opSpecialFares, opBfZoneSets, adj)
        if (includeToeiBus) {
            cachedGraphWithBus = built
        } else {
            cachedGraphWithoutBus = built
        }
        return built
    }

    private fun modeWeights(mode: SearchMode): Triple<Long, Long, Long> = when (mode) {
        SearchMode.CHEAPEST -> Triple(1000L, 10L, 20L)
        SearchMode.FASTEST -> Triple(2L, 1000L, 40L)
        SearchMode.EASIEST -> Triple(5L, 80L, 15000L)
        SearchMode.BALANCED -> Triple(1L, 10L, 45L)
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

    internal fun findBestStepsByMode(
        fromIdx: Int,
        toIdx: Int,
        options: SearchOptions,
        mode: SearchMode,
        graph: CompiledGraph,
        coveredEdges: Set<CommuterPassEdge>,
        lineFree: BooleanArray,
        passMode: PassMode,
        legContext: LegContext? = null
    ): List<RouterStep>? {
        val (fareW, timeW, transferW) = modeWeights(mode)
        return findWeightedSteps(
            fromIdx = fromIdx,
            toIdx = toIdx,
            options = options,
            fareW = fareW,
            timeW = timeW,
            transferW = transferW,
            graph = graph,
            coveredEdges = coveredEdges,
            lineFree = lineFree,
            passMode = passMode,
            legContext = legContext
        )
    }

    internal fun findWeightedSteps(
        fromIdx: Int,
        toIdx: Int,
        options: SearchOptions,
        fareW: Long,
        timeW: Long,
        transferW: Long,
        graph: CompiledGraph,
        coveredEdges: Set<CommuterPassEdge>,
        lineFree: BooleanArray,
        passMode: PassMode,
        linePenalties: IntArray? = null,
        deadlineNanos: Long = 0L,
        legContext: LegContext? = null
    ): List<RouterStep>? {
        if (fromIdx == toIdx) return emptyList()
        val transferMargin = if (options.accessibleTransfer) 9 else 5
        val isTicket = options.fareType == FareType.TICKET
        val hasCommuterPass = coveredEdges.isNotEmpty()
        val expressEntryPenalty =
            SHINKANSEN_PENALTY_YEN * fareW +
                SHINKANSEN_PENALTY_MINUTES * timeW +
                SHINKANSEN_PENALTY_TRANSFERS * transferW
        val initialLineIdx = legContext?.lastLineIdx ?: -1
        val initialPrevStationIdx = legContext?.prevStationIdx ?: -1
        val initialIsWalk = legContext?.lastIsWalk ?: false
        val initialHasUsedTransit = legContext?.hasUsedTransit ?: false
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
                lastLineIdx = initialLineIdx,
                currentFareGroupIdx = -1,
                committedFare = 0,
                currentOpFare = 0,
                opPriorUncoveredFare = 0,
                opCurrUncoveredKm100 = 0,
                opAnyCovered = false,
                opPriorSegsKm100 = 0,
                currSegKm100 = 0,
                opStartStationIdx = fromIdx,
                opSingleLineIdx = -1,
                opClassCode = 0,
                opAddOnFare = 0,
                lastAddOnGroup = "",
                groupAddOnFare = 0,
                addOnTableRef = null,
                addOnTableKm100 = 0,
                addOnTableFare = 0,
                busSegAllCovered = false,
                lastIsWalk = initialIsWalk,
                hasUsedTransit = initialHasUsedTransit,
                rideMinutes = 0,
                transferCount = 0,
                marginWaitCount = 0,
                score = 0L
            )
        )

        val bestScoreAtState = HashMap<Long, Long>(256)
        var bestSteps: List<RouterStep>? = null
        var bestFinalScore = Long.MAX_VALUE
        var popCount = 0

        while (queue.isNotEmpty()) {
            if ((++popCount and 511) == 0 && deadlineNanos > 0L && System.nanoTime() >= deadlineNanos) break
            val current = queue.poll() ?: break
            if (current.score >= bestFinalScore) break

            if (current.parent != null && current.lastLineIdx != -1) {
                val currentKey = (current.stationIdx.toLong() shl 21) or
                    (current.lastLineIdx.toLong() shl 1) or
                    (if (current.hasUsedTransit) 1L else 0L)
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
                if (current.lastIsWalk && edge.isWalk) continue

                val isInitialUTurn = current.parent == null &&
                    initialPrevStationIdx >= 0 &&
                    edge.toIdx == initialPrevStationIdx &&
                    current.lastLineIdx == edge.lineIdx
                val sameLine = current.lastLineIdx == edge.lineIdx &&
                    !edge.isNonMergeable &&
                    !isInitialUTurn

                var nextTransferCount = current.transferCount
                var nextMarginWaitCount = current.marginWaitCount
                var nextHasUsedTransit = current.hasUsedTransit
                if (!edge.isWalk) {
                    if (current.hasUsedTransit && !sameLine) {
                        nextTransferCount += 1
                        if (!current.lastIsWalk) {
                            nextMarginWaitCount += 1
                        }
                    }
                    nextHasUsedTransit = true
                }
                val nextRideMinutes = current.rideMinutes + edge.minutes
                val nextTotalMinutes = nextRideMinutes + nextMarginWaitCount * transferMargin

                val stepCovered = lineFree[edge.lineIdx] || (
                    hasCommuterPass &&
                        CommuterPassEdge.normalized(fromStationId, edge.toId, graph.operators[edge.opIdx].id) in coveredEdges
                    )

                var nextCommittedFare = current.committedFare
                var nextCurrentOpFare = 0
                var nextPriorUncoveredFare = 0
                var nextCurrUncoveredKm100 = 0
                var nextAnyCovered = false
                var nextPriorSegsKm100 = 0
                var nextCurrSegKm100 = 0
                var nextOpStartStationIdx = current.opStartStationIdx
                var nextOpSingleLineIdx = current.opSingleLineIdx
                var nextOpClassCode = current.opClassCode
                var nextOpAddOnFare = 0
                var nextLastAddOnGroup = ""
                var nextGroupAddOnFare = 0
                var nextAddOnTableRef: List<FareTier>? = null
                var nextAddOnTableKm100 = 0
                var nextAddOnTableFare = 0
                var nextBusAllCovered = false

                if (edge.isBus) {
                    if (sameLine) {
                        nextBusAllCovered = current.busSegAllCovered && stepCovered
                    } else {
                        nextCommittedFare += current.currentOpFare
                        nextOpStartStationIdx = current.stationIdx
                        nextBusAllCovered = stepCovered
                    }
                    nextOpSingleLineIdx = edge.lineIdx
                    nextOpClassCode = 0
                    nextCurrSegKm100 = if (sameLine) current.currSegKm100 + edge.km100 else edge.km100
                    nextCurrentOpFare = if (nextBusAllCovered) {
                        0
                    } else {
                        fareCalculator.calculateOperatorFare(
                            graph.operators[edge.opIdx],
                            fareCalculator.km100ToRound1(nextCurrSegKm100),
                            options,
                            passMode,
                            edge.lineId,
                            null
                        )
                    }
                } else {
                    val sameOp = current.currentFareGroupIdx == edge.fareGroupIdx
                    val edgeAddOn = if (isTicket) edge.addOnTicket else edge.addOnIc
                    if (!sameOp) {
                        nextCommittedFare += current.currentOpFare
                        nextPriorSegsKm100 = 0
                        nextCurrSegKm100 = edge.km100
                        nextOpStartStationIdx = current.stationIdx
                        nextOpSingleLineIdx = edge.lineIdx
                        nextOpClassCode = edge.fareClassCode
                        nextOpAddOnFare = edgeAddOn
                        nextLastAddOnGroup = edge.addOnGroup
                        nextGroupAddOnFare = if (edge.addOnGroup.isNotEmpty()) edgeAddOn else 0
                        nextAddOnTableRef = edge.addOnTable
                        nextAddOnTableKm100 = if (edge.addOnTable != null) edge.km100 else 0
                        nextAddOnTableFare = if (edge.addOnTable != null) {
                            fareCalculator.lookupFareTable(
                                edge.addOnTable,
                                fareCalculator.km100ToRound1(edge.km100),
                                isTicket
                            )
                        } else {
                            0
                        }
                        nextPriorUncoveredFare = 0
                        nextAnyCovered = stepCovered
                        nextCurrUncoveredKm100 = if (stepCovered) 0 else edge.km100
                    } else {
                        if (sameLine) {
                            nextPriorSegsKm100 = current.opPriorSegsKm100
                            nextCurrSegKm100 = current.currSegKm100 + edge.km100
                        } else {
                            nextPriorSegsKm100 = current.opPriorSegsKm100 + current.currSegKm100
                            nextCurrSegKm100 = edge.km100
                        }
                        nextOpSingleLineIdx = if (current.opSingleLineIdx == edge.lineIdx) edge.lineIdx else -1
                        nextOpClassCode = if (current.opClassCode == edge.fareClassCode) current.opClassCode else 0
                        if (edgeAddOn > 0) {
                            if (edge.addOnGroup.isNotEmpty() && current.lastAddOnGroup == edge.addOnGroup) {
                                val rawGroup = current.groupAddOnFare + edgeAddOn
                                val cappedGroup = if (edge.addOnMax > 0) minOf(edge.addOnMax, rawGroup) else rawGroup
                                nextOpAddOnFare = current.opAddOnFare - current.groupAddOnFare + cappedGroup
                                nextLastAddOnGroup = edge.addOnGroup
                                nextGroupAddOnFare = cappedGroup
                            } else {
                                nextOpAddOnFare = current.opAddOnFare + edgeAddOn
                                nextLastAddOnGroup = edge.addOnGroup
                                nextGroupAddOnFare = if (edge.addOnGroup.isNotEmpty()) edgeAddOn else 0
                            }
                        } else {
                            nextOpAddOnFare = current.opAddOnFare
                            nextLastAddOnGroup = current.lastAddOnGroup
                            nextGroupAddOnFare = current.groupAddOnFare
                        }
                        if (edge.addOnTable != null) {
                            nextAddOnTableRef = edge.addOnTable
                            nextAddOnTableKm100 = (if (current.addOnTableRef === edge.addOnTable) current.addOnTableKm100 else 0) + edge.km100
                            nextAddOnTableFare = fareCalculator.lookupFareTable(
                                edge.addOnTable,
                                fareCalculator.km100ToRound1(nextAddOnTableKm100),
                                isTicket
                            )
                        } else {
                            nextAddOnTableRef = current.addOnTableRef
                            nextAddOnTableKm100 = current.addOnTableKm100
                            nextAddOnTableFare = current.addOnTableFare
                        }

                        nextAnyCovered = current.opAnyCovered || stepCovered
                        if (stepCovered) {
                            nextPriorUncoveredFare = if (current.opCurrUncoveredKm100 > 0) {
                                current.opPriorUncoveredFare + fareCalculator.calculateOperatorFare(
                                    graph.operators[edge.opIdx],
                                    fareCalculator.km100ToRound1(current.opCurrUncoveredKm100),
                                    options,
                                    passMode,
                                    current.step?.lineId ?: edge.lineId
                                )
                            } else {
                                current.opPriorUncoveredFare
                            }
                            nextCurrUncoveredKm100 = 0
                        } else {
                            nextPriorUncoveredFare = current.opPriorUncoveredFare
                            nextCurrUncoveredKm100 = current.opCurrUncoveredKm100 + edge.km100
                        }
                    }

                    if (nextAnyCovered) {
                        val openRunFare = if (nextCurrUncoveredKm100 > 0) {
                            fareCalculator.calculateOperatorFare(
                                graph.operators[edge.opIdx],
                                fareCalculator.km100ToRound1(nextCurrUncoveredKm100),
                                options,
                                passMode,
                                edge.lineId
                            )
                        } else {
                            0
                        }
                        nextCurrentOpFare = nextPriorUncoveredFare + openRunFare
                    } else {
                        val sfMap = graph.opSpecialFares[edge.opIdx]
                        var matchedSpecialFare: SpecialFare? = null
                        if (sfMap != null) {
                            val sa = minOf(nextOpStartStationIdx, edge.toIdx)
                            val sb = maxOf(nextOpStartStationIdx, edge.toIdx)
                            val candidates = sfMap[(sa.toLong() shl 20) or sb.toLong()]
                            if (candidates != null) {
                                val singleLineId = if (nextOpSingleLineIdx >= 0) graph.lineIds[nextOpSingleLineIdx] else null
                                for (sf in candidates) {
                                    if (sf.lines == null || (singleLineId != null && singleLineId in sf.lines)) {
                                        matchedSpecialFare = sf
                                        break
                                    }
                                }
                            }
                        }

                        if (matchedSpecialFare != null) {
                            nextCurrentOpFare = if (isTicket) matchedSpecialFare.ticket else matchedSpecialFare.ic
                        } else {
                            val combinedKm100 = nextPriorSegsKm100 + nextCurrSegKm100
                            val fareClassArg = when (nextOpClassCode) {
                                1 -> "local"
                                2 -> "urban"
                                else -> null
                            }
                            val bfSet = graph.opBfZoneSets[edge.opIdx]
                            val bfAddOn = if (bfSet != null && bfSet[nextOpStartStationIdx] && bfSet[edge.toIdx]) {
                                graph.operators[edge.opIdx].bfZoneAddOn?.fare ?: 0
                            } else {
                                0
                            }
                            nextCurrentOpFare = fareCalculator.calculateOperatorFare(
                                graph.operators[edge.opIdx],
                                fareCalculator.km100ToRound1(combinedKm100),
                                options,
                                passMode,
                                edge.lineId,
                                fareClassArg
                            ) + nextOpAddOnFare + nextAddOnTableFare + bfAddOn
                        }
                    }
                }

                val nextTotalFare = nextCommittedFare + nextCurrentOpFare
                val routePenalty = if (!sameLine && linePenalties != null) linePenalties[edge.lineIdx].toLong() else 0L
                val expressPenalty = if (!edge.isWalk && !sameLine && edge.isExpressSurcharge) expressEntryPenalty else 0L
                val nextCumPenalty = current.cumPenalty + routePenalty + expressPenalty
                val score = nextTotalFare * fareW + nextTotalMinutes * timeW + nextTransferCount * transferW + nextCumPenalty
                if (score >= bestFinalScore) continue

                val stateKey = (edge.toIdx.toLong() shl 21) or
                    (edge.lineIdx.toLong() shl 1) or
                    (if (nextHasUsedTransit) 1L else 0L)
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
                        opCurrUncoveredKm100 = nextCurrUncoveredKm100,
                        opAnyCovered = nextAnyCovered,
                        opPriorSegsKm100 = nextPriorSegsKm100,
                        currSegKm100 = nextCurrSegKm100,
                        opStartStationIdx = nextOpStartStationIdx,
                        opSingleLineIdx = nextOpSingleLineIdx,
                        opClassCode = nextOpClassCode,
                        opAddOnFare = nextOpAddOnFare,
                        lastAddOnGroup = nextLastAddOnGroup,
                        groupAddOnFare = nextGroupAddOnFare,
                        addOnTableRef = nextAddOnTableRef,
                        addOnTableKm100 = nextAddOnTableKm100,
                        addOnTableFare = nextAddOnTableFare,
                        busSegAllCovered = nextBusAllCovered,
                        lastIsWalk = edge.isWalk,
                        hasUsedTransit = nextHasUsedTransit,
                        rideMinutes = nextRideMinutes,
                        transferCount = nextTransferCount,
                        marginWaitCount = nextMarginWaitCount,
                        cumPenalty = nextCumPenalty,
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
        val from = fromId.trim()
        val to = toId.trim()
        if (from.isEmpty() || to.isEmpty() || from == to) return emptyList()
        val cleanVias = viaStationIds
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != from && it != to }
            .distinct()
            .take(MAX_VIA_STATIONS)
            .toList()
        if (cleanVias.isEmpty()) {
            return searchRoutes(from, to, options)
        }

        val graph = getCompiledGraph(options.includeToeiBus)
        val waypoints = ArrayList<Int>(cleanVias.size + 2)
        val fromIdx = graph.stationIdToIdx[from] ?: return emptyList()
        waypoints.add(fromIdx)
        for (viaId in cleanVias) {
            val viaIdx = graph.stationIdToIdx[viaId] ?: return emptyList()
            waypoints.add(viaIdx)
        }
        val toIdx = graph.stationIdToIdx[to] ?: return emptyList()
        waypoints.add(toIdx)

        val coveredEdges = fareCalculator.buildCoveredEdgeSet(options)
        val passMode = options.effectivePassMode()
        val lineFree = buildLineFreeFlags(graph, passMode)

        return buildUniqueResults { mode ->
            val combinedSteps = ArrayList<RouterStep>()
            var legContext: LegContext? = null
            for (leg in 0 until waypoints.lastIndex) {
                val legSteps = findBestStepsByMode(
                    fromIdx = waypoints[leg],
                    toIdx = waypoints[leg + 1],
                    options = options,
                    mode = mode,
                    graph = graph,
                    coveredEdges = coveredEdges,
                    lineFree = lineFree,
                    passMode = passMode,
                    legContext = legContext
                ) ?: return@buildUniqueResults null
                combinedSteps.addAll(legSteps)
                val lastStep = combinedSteps.lastOrNull()
                if (lastStep != null) {
                    val lastLineIdx = graph.lineIdToIdx[lastStep.lineId] ?: -1
                    val prevStationIdx = graph.stationIdToIdx[lastStep.from] ?: -1
                    legContext = LegContext(
                        lastLineIdx = lastLineIdx,
                        prevStationIdx = prevStationIdx,
                        lastIsWalk = lastStep.lineId == TransitPathEvaluator.TRANSFER_WALK_LINE_ID,
                        hasUsedTransit = combinedSteps.any { it.lineId != TransitPathEvaluator.TRANSFER_WALK_LINE_ID }
                    )
                }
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

    internal fun buildLineFreeFlags(graph: CompiledGraph, passMode: PassMode): BooleanArray =
        BooleanArray(graph.lineIds.size) { idx ->
            val lineId = graph.lineIds[idx]
            val line = dataset.lines.getValue(lineId)
            fareCalculator.isLineFreeWithPass(line.operatorId, passMode)
        }

    internal fun isShortUrbanExpressPath(evaluated: EvaluatedPath): Boolean {
        val expressKm = evaluated.segments.asSequence()
            .filter { it.requiresExpressSurcharge }
            .sumOf { it.km }
        return expressKm > 0.0 && expressKm <= TransitPathEvaluator.SHORT_SHINKANSEN_MAX_KM
    }

    internal fun pickBestEvaluatedForMode(
        mode: SearchMode,
        candidates: List<EvaluatedPath>,
        fallback: EvaluatedPath?
    ): EvaluatedPath? {
        if (candidates.isEmpty() || mode == SearchMode.BALANCED) return fallback
        val nonShortExpress = candidates.filterNot { isShortUrbanExpressPath(it) }
        val pool = if (nonShortExpress.isNotEmpty()) nonShortExpress else candidates
        var best = if (fallback != null && (nonShortExpress.isEmpty() || !isShortUrbanExpressPath(fallback))) {
            fallback
        } else {
            pool.first()
        }
        for (c in pool) {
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
        const val MAX_VIA_STATIONS = 3
        private const val SHINKANSEN_PENALTY_YEN = 870L
        private const val SHINKANSEN_PENALTY_MINUTES = 10L
        private const val SHINKANSEN_PENALTY_TRANSFERS = 1L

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
