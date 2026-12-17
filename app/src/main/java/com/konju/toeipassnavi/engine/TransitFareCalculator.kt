package com.konju.toeipassnavi.engine

import java.util.Locale
import kotlin.math.roundToInt

/**
 * 運賃表・フリーパス・定期券適用区間・時刻表記の計算を担う内部ヘルパー。
 */
internal class TransitFareCalculator(private val dataset: TransitDataset) {

    fun buildCoveredEdgeSet(options: SearchOptions): Set<CommuterPassEdge> {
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

    fun isLineFreeWithPass(operatorId: String, lineId: String, passMode: PassMode): Boolean {
        return when (passMode) {
            PassMode.TOEI_FREE_PASS -> dataset.operators[operatorId]?.isFreeWithToeiPass == true
            PassMode.TOKYO_SUBWAY_TICKET ->
                operatorId == "METRO" || (operatorId == "TOEI" && lineId in TransitRouter.TOKYO_SUBWAY_TOEI_LINE_IDS)
            PassMode.NONE -> false
        }
    }

    fun calculateOperatorFare(operatorId: String, km: Double, options: SearchOptions): Int {
        val op = dataset.operators[operatorId] ?: return 0
        return calculateOperatorFare(op, km, options, options.effectivePassMode())
    }

    fun calculateOperatorFare(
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

    fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0

    fun isStepCovered(
        step: RouterStep,
        operatorId: String,
        coveredEdges: Set<CommuterPassEdge>
    ): Boolean {
        if (coveredEdges.isEmpty()) return false
        return CommuterPassEdge.normalized(step.from, step.to, operatorId) in coveredEdges
    }

    fun calculateUncoveredRunsFare(
        steps: List<RouterStep>,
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
}
