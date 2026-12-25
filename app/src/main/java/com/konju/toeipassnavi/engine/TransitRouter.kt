package com.konju.toeipassnavi.engine

/**
 * 都営交通無料乗車券（乗車証）専用 ルート検索・運賃・時刻・バリアフリー計算エンジン
 * Web版 router.js のアルゴリズムを純粋 Kotlin として実装。
 */
class TransitRouter(private val dataset: TransitDataset) {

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
        val built = TransitGraphCompiler.compile(dataset, fareCalculator, includeToeiBus)
        if (includeToeiBus) {
            cachedGraphWithBus = built
        } else {
            cachedGraphWithoutBus = built
        }
        return built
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
        val (fareW, timeW, transferW) = TransitDijkstraSearch.modeWeights(mode)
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
    ): List<RouterStep>? = TransitDijkstraSearch.findWeightedSteps(
        fareCalculator = fareCalculator,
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
        linePenalties = linePenalties,
        deadlineNanos = deadlineNanos,
        legContext = legContext
    )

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
