package com.konju.toeipassnavi.engine

import java.util.PriorityQueue

/**
 * 選択されたルート結果から定期券区間エッジを抽出する内部ヘルパー。
 * 快速等の飛ばしエッジを含む場合は同一事業者の各駅間エッジも補完する。
 */
internal object CommuterPassEdgeExtractor {

    private data class ExpansionNode(
        val station: String,
        val km: Double,
        val hops: Int,
        val path: List<String>
    ) : Comparable<ExpansionNode> {
        override fun compareTo(other: ExpansionNode): Int {
            val cmp = km.compareTo(other.km)
            return if (cmp != 0) cmp else other.hops.compareTo(hops)
        }
    }

    fun extract(route: RouteResult): List<CommuterPassEdge> {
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

    fun extract(route: RouteResult, dataset: TransitDataset): List<CommuterPassEdge> {
        val result = LinkedHashSet<CommuterPassEdge>()
        val opAdjCache = HashMap<String, Map<String, List<Pair<String, Double>>>>()

        for (seg in route.segments) {
            for (k in 0 until seg.stops.lastIndex) {
                val a = seg.stops[k].stationId
                val b = seg.stops[k + 1].stationId
                result.add(CommuterPassEdge.normalized(a, b, seg.operatorId))
                val directKm = dataset.edges
                    .filter { e ->
                        e.lineId == seg.lineId &&
                            ((e.from == a && e.to == b) || (e.from == b && e.to == a))
                    }
                    .minOfOrNull { it.km }
                if (directKm != null && directKm > 0.0) {
                    val adj = opAdjCache.getOrPut(seg.operatorId) {
                        buildOperatorAdjacency(dataset, seg.operatorId)
                    }
                    expandLocalEdges(a, b, seg.operatorId, directKm, adj, result)
                }
            }
        }
        return result.toList()
    }

    private fun buildOperatorAdjacency(
        dataset: TransitDataset,
        operatorId: String
    ): Map<String, List<Pair<String, Double>>> {
        val map = HashMap<String, MutableList<Pair<String, Double>>>()
        for (e in dataset.edges) {
            val line = dataset.lines[e.lineId] ?: continue
            if (line.operatorId != operatorId) continue
            map.getOrPut(e.from) { ArrayList() }.add(e.to to e.km)
            map.getOrPut(e.to) { ArrayList() }.add(e.from to e.km)
        }
        return map
    }

    private fun expandLocalEdges(
        from: String,
        to: String,
        operatorId: String,
        directKm: Double,
        adj: Map<String, List<Pair<String, Double>>>,
        result: LinkedHashSet<CommuterPassEdge>
    ) {
        val maxKm = directKm + 0.35
        val pq = PriorityQueue<ExpansionNode>()
        pq.add(ExpansionNode(from, 0.0, 0, listOf(from)))
        val bestAt = HashMap<Pair<String, Int>, Double>()
        var bestMultiHopPath: List<String>? = null
        var bestMultiHopHops = 1

        while (pq.isNotEmpty()) {
            val cur = pq.poll() ?: break
            if (cur.km > maxKm) break
            if (cur.station == to && cur.hops >= 2) {
                if (cur.hops > bestMultiHopHops) {
                    bestMultiHopHops = cur.hops
                    bestMultiHopPath = cur.path
                }
                continue
            }
            if (cur.hops >= 6) continue
            for ((nxt, km) in adj[cur.station].orEmpty()) {
                if (cur.hops == 0 && nxt == to) continue
                if (nxt in cur.path) continue
                val nextKm = cur.km + km
                if (nextKm > maxKm) continue
                val nextHops = cur.hops + 1
                val key = nxt to nextHops
                val prev = bestAt[key]
                if (prev != null && prev <= nextKm) continue
                bestAt[key] = nextKm
                pq.add(ExpansionNode(nxt, nextKm, nextHops, cur.path + nxt))
            }
        }

        val expanded = bestMultiHopPath ?: return
        for (i in 0 until expanded.lastIndex) {
            result.add(CommuterPassEdge.normalized(expanded[i], expanded[i + 1], operatorId))
        }
    }
}
