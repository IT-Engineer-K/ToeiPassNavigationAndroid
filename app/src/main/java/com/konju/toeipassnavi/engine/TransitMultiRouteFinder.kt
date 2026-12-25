package com.konju.toeipassnavi.engine

enum class RouteSortOption {
    CHEAPEST,
    FASTEST,
    EASIEST
}

internal data class WeightedProfile(
    val fareW: Long,
    val timeW: Long,
    val transferW: Long
)

internal data class CandidateEntry(
    val route: RouteResult,
    val collapsedSignature: String,
    val isAnchor: Boolean
)

/**
 * 4アンカー保証・パレート重みスウィープ・中間路線ソフトペナルティ探索・有界サニティフィルタにより
 * 多様な複数ルート候補（目標 5〜8件、上限 10件）を取得し、ソートするエンジン。
 */
class TransitMultiRouteFinder(
    private val dataset: TransitDataset,
    private val router: TransitRouter = TransitRouter(dataset)
) {

    fun searchRoutesList(
        fromId: String,
        toId: String,
        viaStationIds: List<String> = emptyList(),
        options: SearchOptions = SearchOptions(),
        maxResults: Int = DEFAULT_MAX_RESULTS,
        sortBy: RouteSortOption = RouteSortOption.CHEAPEST
    ): List<RouteResult> {
        val from = fromId.trim()
        val to = toId.trim()
        if (from.isEmpty() || to.isEmpty() || from == to) return emptyList()

        val graph = router.getCompiledGraph(options.includeToeiBus)
        val fromIdx = graph.stationIdToIdx[from] ?: return emptyList()
        val toIdx = graph.stationIdToIdx[to] ?: return emptyList()

        val cleanViaIdxs = cleanViaStationIndices(from, to, viaStationIds, graph)
        val waypoints = ArrayList<Int>(cleanViaIdxs.size + 2).apply {
            add(fromIdx)
            addAll(cleanViaIdxs)
            add(toIdx)
        }

        val cappedMax = maxResults.coerceIn(4, HARD_CAP_RESULTS)
        val coveredEdges = router.fareCalculator.buildCoveredEdgeSet(options)
        val passMode = options.effectivePassMode()
        val lineFree = router.buildLineFreeFlags(graph, passMode)
        val lineIdToIdx = buildLineIdToIdx(graph)

        val pool = ArrayList<CandidateEntry>(16)
        val indexBySig = HashMap<String, Int>(24)

        fun addCandidate(
            evaluated: EvaluatedPath,
            isAnchor: Boolean,
            label: String,
            badge: RouteBadge?,
            primaryMode: SearchMode
        ): Boolean {
            val sig = buildSignature(evaluated.segments)
            val existingIdx = indexBySig[sig]
            if (existingIdx != null) {
                if (isAnchor) {
                    val prev = pool[existingIdx]
                    val nextBadges = if (badge != null && prev.route.badges.none { it.mode == badge.mode }) {
                        prev.route.badges + badge
                    } else {
                        prev.route.badges
                    }
                    pool[existingIdx] = prev.copy(
                        isAnchor = true,
                        route = prev.route.copy(badges = nextBadges)
                    )
                }
                return false
            }

            val route = RouteResult(
                segments = evaluated.segments,
                totalFare = evaluated.totalFare,
                rideMinutes = evaluated.rideMinutes,
                transferCount = evaluated.transferCount,
                transferMargin = evaluated.transferMargin,
                totalMinutes = evaluated.totalMinutes,
                departTime = evaluated.departTime,
                arriveTime = evaluated.arriveTime,
                totalKm = evaluated.totalKm,
                signature = sig,
                label = label,
                badges = if (badge != null) listOf(badge) else emptyList(),
                primaryMode = primaryMode,
                hasApproxFare = evaluated.segments.any { it.isApproxFare },
                hasExpressSurcharge = evaluated.segments.any { it.requiresExpressSurcharge }
            )
            indexBySig[sig] = pool.size
            pool.add(
                CandidateEntry(
                    route = route,
                    collapsedSignature = buildCollapsedSignature(evaluated.segments),
                    isAnchor = isAnchor
                )
            )
            return true
        }

        // Phase A: 4 anchor modes
        val rawByMode = HashMap<SearchMode, EvaluatedPath>(4)
        val anchorCandidates = ArrayList<EvaluatedPath>(4)
        for (mode in SearchMode.values()) {
            val evaluated = evaluateWaypoints(waypoints, graph, options, coveredEdges) { legFrom, legTo, legCtx ->
                router.findBestStepsByMode(
                    fromIdx = legFrom,
                    toIdx = legTo,
                    options = options,
                    mode = mode,
                    graph = graph,
                    coveredEdges = coveredEdges,
                    lineFree = lineFree,
                    passMode = passMode,
                    legContext = legCtx
                )
            }
            if (evaluated != null) {
                rawByMode[mode] = evaluated
                anchorCandidates.add(evaluated)
            }
        }

        for (mode in SearchMode.values()) {
            val picked = router.pickBestEvaluatedForMode(mode, anchorCandidates, rawByMode[mode]) ?: continue
            addCandidate(
                evaluated = picked,
                isAnchor = true,
                label = mode.label,
                badge = RouteBadge(mode.badgeText, mode.badgeColorHex, mode),
                primaryMode = mode
            )
        }

        if (pool.isEmpty()) return emptyList()

        // Start diversification budget after Phase A so cold ART JIT in Phase A never skips Phase B/C.
        val deadlineNanos = System.nanoTime() + TIME_BUDGET_NS

        // Phase B: Pareto trade-off weight sweep (3 profiles always run to guarantee mid-tier diversity)
        for (profile in PARETO_PROFILES) {
            val evaluated = evaluateWaypoints(waypoints, graph, options, coveredEdges) { legFrom, legTo, legCtx ->
                router.findWeightedSteps(
                    fromIdx = legFrom,
                    toIdx = legTo,
                    options = options,
                    fareW = profile.fareW,
                    timeW = profile.timeW,
                    transferW = profile.transferW,
                    graph = graph,
                    coveredEdges = coveredEdges,
                    lineFree = lineFree,
                    passMode = passMode,
                    linePenalties = null,
                    deadlineNanos = 0L,
                    legContext = legCtx
                )
            } ?: continue
            addCandidate(
                evaluated = evaluated,
                isAnchor = false,
                label = DEFAULT_CANDIDATE_LABEL,
                badge = null,
                primaryMode = SearchMode.BALANCED
            )
        }

        // Phase C: Intermediate-line soft penalty rounds (max 6 rounds)
        var consecutiveNoNew = 0
        for (round in 0 until MAX_PENALTY_ROUNDS) {
            if (System.nanoTime() >= deadlineNanos) break
            if (filterSanityCandidates(pool, HARD_CAP_RESULTS).size >= HARD_CAP_RESULTS) break
            if (consecutiveNoNew >= 2) break

            val penalties = computeLinePenalties(pool, graph.lineIds.size, lineIdToIdx)
            val profile = PENALTY_BASE_PROFILES[round % PENALTY_BASE_PROFILES.size]
            val evaluated = evaluateWaypoints(waypoints, graph, options, coveredEdges) { legFrom, legTo, legCtx ->
                router.findWeightedSteps(
                    fromIdx = legFrom,
                    toIdx = legTo,
                    options = options,
                    fareW = profile.fareW,
                    timeW = profile.timeW,
                    transferW = profile.transferW,
                    graph = graph,
                    coveredEdges = coveredEdges,
                    lineFree = lineFree,
                    passMode = passMode,
                    linePenalties = penalties,
                    deadlineNanos = deadlineNanos,
                    legContext = legCtx
                )
            }
            val added = if (evaluated != null) {
                addCandidate(
                    evaluated = evaluated,
                    isAnchor = false,
                    label = DEFAULT_CANDIDATE_LABEL,
                    badge = null,
                    primaryMode = SearchMode.BALANCED
                )
            } else {
                false
            }
            consecutiveNoNew = if (added) 0 else consecutiveNoNew + 1
        }

        // Phase D: Bounded sanity filter + requested sort
        val filtered = filterSanityCandidates(pool, cappedMax)
        return sortRoutesList(filtered, sortBy)
    }

    private inline fun evaluateWaypoints(
        waypoints: List<Int>,
        graph: CompiledGraph,
        options: SearchOptions,
        coveredEdges: Set<CommuterPassEdge>,
        legFinder: (Int, Int, TransitRouter.LegContext?) -> List<RouterStep>?
    ): EvaluatedPath? {
        val combinedSteps = ArrayList<RouterStep>()
        var legContext: TransitRouter.LegContext? = null
        for (wi in 0 until waypoints.lastIndex) {
            val legSteps = legFinder(waypoints[wi], waypoints[wi + 1], legContext) ?: return null
            if (legSteps.isEmpty()) return null
            combinedSteps.addAll(legSteps)
            val lastStep = combinedSteps.lastOrNull()
            if (lastStep != null) {
                val lastLineIdx = graph.lineIdToIdx[lastStep.lineId] ?: -1
                val prevStationIdx = graph.stationIdToIdx[lastStep.from] ?: -1
                legContext = TransitRouter.LegContext(
                    lastLineIdx = lastLineIdx,
                    prevStationIdx = prevStationIdx,
                    lastIsWalk = lastStep.lineId == TransitPathEvaluator.TRANSFER_WALK_LINE_ID,
                    hasUsedTransit = combinedSteps.any { it.lineId != TransitPathEvaluator.TRANSFER_WALK_LINE_ID }
                )
            }
        }
        if (combinedSteps.isEmpty()) return null
        return router.pathEvaluator.evaluatePath(combinedSteps, options, coveredEdges)
    }

    private fun cleanViaStationIndices(
        fromId: String,
        toId: String,
        viaStationIds: List<String>,
        graph: CompiledGraph
    ): List<Int> {
        if (viaStationIds.isEmpty()) return emptyList()
        val seen = HashSet<String>(viaStationIds.size)
        val result = ArrayList<Int>(TransitRouter.MAX_VIA_STATIONS)
        for (raw in viaStationIds) {
            val id = raw.trim()
            if (id.isEmpty() || id == fromId || id == toId) continue
            val idx = graph.stationIdToIdx[id] ?: continue
            if (!seen.add(id)) continue
            result.add(idx)
            if (result.size >= TransitRouter.MAX_VIA_STATIONS) break
        }
        return result
    }

    private fun buildLineIdToIdx(graph: CompiledGraph): Map<String, Int> {
        val map = HashMap<String, Int>(graph.lineIds.size * 2)
        for (i in graph.lineIds.indices) {
            map[graph.lineIds[i]] = i
        }
        return map
    }

    private fun computeLinePenalties(
        pool: List<CandidateEntry>,
        lineCount: Int,
        lineIdToIdx: Map<String, Int>
    ): IntArray {
        val penalties = IntArray(lineCount)
        for (entry in pool) {
            val segs = entry.route.segments
            val len = segs.size
            for (si in segs.indices) {
                val lineIdx = lineIdToIdx[segs[si].lineId] ?: continue
                penalties[lineIdx] += when {
                    len == 1 -> 1500
                    si == 0 || si == len - 1 -> 700
                    else -> 3000
                }
            }
        }
        return penalties
    }

    companion object {
        const val DEFAULT_MAX_RESULTS = 8
        const val HARD_CAP_RESULTS = 10
        const val TIME_BUDGET_MS = 450L
        private const val TIME_BUDGET_NS = TIME_BUDGET_MS * 1_000_000L
        const val MAX_PENALTY_ROUNDS = 6
        private const val DEFAULT_CANDIDATE_LABEL = "候補ルート"

        private val PARETO_PROFILES = listOf(
            WeightedProfile(1L, 35L, 80L),
            WeightedProfile(5L, 12L, 30L),
            WeightedProfile(1L, 25L, 600L)
        )

        private val PENALTY_BASE_PROFILES = listOf(
            WeightedProfile(1L, 10L, 45L),
            WeightedProfile(1L, 35L, 80L),
            WeightedProfile(5L, 12L, 30L),
            WeightedProfile(1L, 20L, 120L),
            WeightedProfile(2L, 15L, 45L),
            WeightedProfile(1L, 10L, 300L)
        )

        internal fun buildSignature(segments: List<RouteSegment>): String =
            segments.joinToString("|") { "${it.lineId}:${it.fromStationId}->${it.toStationId}" }

        internal fun buildCollapsedSignature(segments: List<RouteSegment>): String {
            if (segments.isEmpty()) return ""
            val parts = ArrayList<String>(segments.size)
            var curLine = segments[0].lineId
            var curFrom = segments[0].fromStationId
            var curTo = segments[0].toStationId
            for (i in 1 until segments.size) {
                val seg = segments[i]
                if (seg.lineId == curLine) {
                    curTo = seg.toStationId
                } else {
                    parts.add("$curLine:$curFrom->$curTo")
                    curLine = seg.lineId
                    curFrom = seg.fromStationId
                    curTo = seg.toStationId
                }
            }
            parts.add("$curLine:$curFrom->$curTo")
            return parts.joinToString("|")
        }

        internal fun filterSanityCandidates(
            pool: List<CandidateEntry>,
            maxResults: Int
        ): List<RouteResult> {
            if (pool.isEmpty()) return emptyList()

            var minFare = Int.MAX_VALUE
            var fastestMinutes = Int.MAX_VALUE
            var nonExpressFastestMinutes = Int.MAX_VALUE
            var hasNonShortExpress = false
            for (entry in pool) {
                val r = entry.route
                if (r.totalFare < minFare) minFare = r.totalFare
                if (r.totalMinutes < fastestMinutes) fastestMinutes = r.totalMinutes
                if (!r.hasExpressSurcharge && r.totalMinutes < nonExpressFastestMinutes) {
                    nonExpressFastestMinutes = r.totalMinutes
                }
                if (!r.isShortUrbanExpress) {
                    hasNonShortExpress = true
                }
            }

            val anchors = ArrayList<RouteResult>(4)
            val extras = ArrayList<RouteResult>(pool.size)
            val seenSig = HashSet<String>(pool.size * 2)
            val seenCollapsed = HashSet<String>(pool.size * 2)

            for (entry in pool) {
                if (!entry.isAnchor) continue
                val r = entry.route
                if (!seenSig.add(r.signature)) continue
                seenCollapsed.add(entry.collapsedSignature)
                anchors.add(r)
            }

            for (entry in pool) {
                if (entry.isAnchor) continue
                val r = entry.route
                if (r.signature in seenSig || entry.collapsedSignature in seenCollapsed) continue
                if (r.isShortUrbanExpress && hasNonShortExpress) continue
                if (r.hasExpressSurcharge && r.totalMinutes >= nonExpressFastestMinutes) continue
                if (r.totalFare > minFare * 2.2 + 200.0 && r.totalMinutes > fastestMinutes * 1.5 + 10.0) continue
                if (r.totalMinutes > fastestMinutes * 1.9 + 20.0 && r.totalFare >= minFare) continue
                seenSig.add(r.signature)
                seenCollapsed.add(entry.collapsedSignature)
                extras.add(r)
            }

            extras.sortWith(
                compareBy<RouteResult>(
                    { it.totalFare + it.totalMinutes * 15 + it.transferCount * 60 },
                    { it.totalMinutes },
                    { it.totalFare }
                )
            )

            val combined = ArrayList<RouteResult>(minOf(maxResults, anchors.size + extras.size))
            for (i in 0 until minOf(maxResults, anchors.size)) {
                combined.add(anchors[i])
            }
            for (extra in extras) {
                if (combined.size >= maxResults) break
                combined.add(extra)
            }
            return combined
        }

        fun sortRoutesList(
            routes: List<RouteResult>,
            sortBy: RouteSortOption = RouteSortOption.CHEAPEST
        ): List<RouteResult> {
            if (routes.size <= 1) return routes.toList()
            val comparator = when (sortBy) {
                RouteSortOption.CHEAPEST -> compareBy<RouteResult>(
                    { it.totalFare },
                    { it.totalMinutes },
                    { it.transferCount }
                )
                RouteSortOption.FASTEST -> compareBy<RouteResult>(
                    { it.totalMinutes },
                    { it.totalFare },
                    { it.transferCount }
                )
                RouteSortOption.EASIEST -> compareBy<RouteResult>(
                    { it.transferCount },
                    { it.totalMinutes },
                    { it.totalFare }
                )
            }
            return routes.sortedWith(comparator)
        }
    }
}
