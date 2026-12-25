package com.konju.toeipassnavi.engine

import java.util.PriorityQueue

/**
 * 運賃・所要時間・乗換回数の重み付きダイクストラ探索を実行する内部アルゴリズム。
 */
internal object TransitDijkstraSearch {
    private const val SHINKANSEN_PENALTY_YEN = 870L
    private const val SHINKANSEN_PENALTY_MINUTES = 10L
    private const val SHINKANSEN_PENALTY_TRANSFERS = 1L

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

    fun modeWeights(mode: SearchMode): Triple<Long, Long, Long> = when (mode) {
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

    fun findWeightedSteps(
        fareCalculator: TransitFareCalculator,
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
        legContext: TransitRouter.LegContext? = null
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
}
