package com.konju.toeipassnavi.engine

/**
 * 経路探索用のコンパイル済みグラフを構築するビルダー。
 */
internal object TransitGraphCompiler {
    fun compile(
        dataset: TransitDataset,
        fareCalculator: TransitFareCalculator,
        includeToeiBus: Boolean
    ): CompiledGraph {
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
        return CompiledGraph(stationIdToIdx, lineIds, lineIdToIdx, operators, opSpecialFares, opBfZoneSets, adj)
    }
}
