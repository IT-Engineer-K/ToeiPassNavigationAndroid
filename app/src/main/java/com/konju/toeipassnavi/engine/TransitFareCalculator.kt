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

    fun fareGroupId(operatorId: String, lineId: String): String {
        if (operatorId == "TOEI") {
            when (lineId) {
                "TOEI_ARAKAWA" -> return "TOEI_ARAKAWA"
                "TOEI_TONERI" -> return "TOEI_TONERI"
            }
        }
        if (dataset.lines[lineId]?.separateFareGroup == true) {
            return lineId
        }
        return operatorId
    }

    fun isFlatPerSegmentGroup(fareGroupId: String): Boolean =
        fareGroupId == "TOEI_BUS" || fareGroupId == "KEIO_BUS" || fareGroupId == "TOEI_ARAKAWA"

    fun resolveLineFareAccuracy(op: Operator?, line: TransitLine?): String {
        if (line != null && line.fareAccuracy.isNotEmpty()) return line.fareAccuracy
        if (op != null && op.fareAccuracy.isNotEmpty()) return op.fareAccuracy
        return "exact"
    }

    fun isLineFreeWithPass(operatorId: String, lineId: String, passMode: PassMode): Boolean {
        return when (passMode) {
            PassMode.TOEI_FREE_PASS -> dataset.operators[operatorId]?.isFreeWithToeiPass == true
            PassMode.TOKYO_SUBWAY_TICKET ->
                operatorId == "METRO" || (operatorId == "TOEI" && lineId in TransitRouter.TOKYO_SUBWAY_TOEI_LINE_IDS)
            PassMode.NONE -> false
        }
    }

    fun lookupFareTable(table: List<FareTier>, roundedKm: Double, isTicket: Boolean): Int {
        val row = table.firstOrNull { roundedKm <= it.maxKm } ?: table.last()
        return if (isTicket) row.ticket else row.ic
    }

    fun findSpecialFare(
        op: Operator?,
        fromId: String,
        toId: String,
        singleLineId: String?
    ): SpecialFare? {
        val list = op?.specialFares ?: return null
        if (list.isEmpty()) return null
        for (sf in list) {
            if ((sf.from == fromId && sf.to == toId) || (sf.from == toId && sf.to == fromId)) {
                if (sf.lines == null || (singleLineId != null && singleLineId in sf.lines)) {
                    return sf
                }
            }
        }
        return null
    }

    fun calculateOperatorFare(
        operatorId: String,
        km: Double,
        options: SearchOptions,
        lineId: String? = null,
        fareClass: String? = FARE_CLASS_INHERIT
    ): Int {
        val op = dataset.operators[operatorId] ?: return 0
        return calculateOperatorFare(op, km, options, options.effectivePassMode(), lineId, fareClass)
    }

    fun calculateOperatorFare(
        op: Operator,
        km: Double,
        options: SearchOptions,
        passMode: PassMode,
        lineId: String? = null,
        fareClass: String? = FARE_CLASS_INHERIT
    ): Int {
        val isFree = if (lineId != null) {
            isLineFreeWithPass(op.id, lineId, passMode)
        } else {
            op.isFreeWithToeiPass && passMode == PassMode.TOEI_FREE_PASS
        }
        if (isFree) {
            return 0
        }

        if (op.id == "TRANSFER_WALK") {
            return 0
        }

        val isTicket = options.fareType == FareType.TICKET
        val roundedKm = round1(km)

        if (op.id == "TOEI_BUS" || op.id == "KEIO_BUS") {
            return op.flatFare ?: 210
        }

        if (op.id == "TOEI") {
            if (lineId == "TOEI_ARAKAWA") {
                return if (isTicket) 170 else 168
            }
            if (lineId == "TOEI_TONERI") {
                return when {
                    roundedKm <= 2.0 -> if (isTicket) 170 else 168
                    roundedKm <= 4.0 -> if (isTicket) 240 else 231
                    roundedKm <= 7.0 -> if (isTicket) 290 else 283
                    else -> if (isTicket) 340 else 335
                }
            }
            return when {
                roundedKm <= 4.0 -> if (isTicket) 180 else 178
                roundedKm <= 9.0 -> 220
                roundedKm <= 15.0 -> if (isTicket) 280 else 272
                roundedKm <= 21.0 -> if (isTicket) 330 else 325
                roundedKm <= 27.0 -> if (isTicket) 380 else 377
                else -> 430
            }
        }

        val lineObj = if (lineId != null) dataset.lines[lineId] else null
        if (lineObj != null && lineObj.fareTable.isNotEmpty()) {
            return lookupFareTable(lineObj.fareTable, roundedKm, isTicket)
        }

        val effectiveClass = if (fareClass === FARE_CLASS_INHERIT) lineObj?.fareClass else fareClass
        if (effectiveClass == "local" && op.localFareTable.isNotEmpty()) {
            return lookupFareTable(op.localFareTable, roundedKm, isTicket)
        }
        if (effectiveClass == "urban" && op.urbanFareTable.isNotEmpty()) {
            return lookupFareTable(op.urbanFareTable, roundedKm, isTicket)
        }

        if (op.fareTable.isNotEmpty()) {
            return lookupFareTable(op.fareTable, roundedKm, isTicket)
        }

        if (op.flatFare != null) {
            return op.flatFare
        }

        if (op.isEstimatedFare) {
            return lookupFareTable(STANDARD_LOCAL_RAIL_FARE_TABLE, roundedKm, isTicket)
        }

        return 0
    }

    companion object {
        const val FARE_CLASS_INHERIT = "__INHERIT__"

        // Web版 scripts/nationwide-fare-tables.js の STANDARD_LOCAL_RAIL_FARE と同一フォールバック表
        val STANDARD_LOCAL_RAIL_FARE_TABLE: List<FareTier> = listOf(
            FareTier(3.0, 180, 180),
            FareTier(6.0, 230, 230),
            FareTier(10.0, 290, 290),
            FareTier(15.0, 360, 360),
            FareTier(20.0, 440, 440),
            FareTier(30.0, 580, 580),
            FareTier(45.0, 790, 790),
            FareTier(65.0, 1080, 1080),
            FareTier(90.0, 1420, 1420),
            FareTier(130.0, 1880, 1880)
        )
    }

    fun formatMinutesToTime(totalMins: Int): String {
        val normalized = ((totalMins % 1440) + 1440) % 1440
        val hh = normalized / 60
        val mm = normalized % 60
        return String.format(Locale.US, "%02d:%02d", hh, mm)
    }

    fun kmToKm100(km: Double): Int = ((km + 1e-9) * 100.0).roundToInt()

    fun round1(value: Double): Double = ((value + 1e-12) * 10.0).roundToInt() / 10.0

    fun km100ToRound1(km100: Int): Double = round1(km100 / 100.0)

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
        var uncoveredKm100Total = 0
        var runKm100 = 0
        var runLineId: String? = null
        var runUniformClass: String? = null
        var hasRunClass = false
        val op = dataset.operators[operatorId]
        for (step in steps) {
            val isCovered = isLineFreeWithPass(operatorId, step.lineId, passMode) ||
                isStepCovered(step, operatorId, coveredEdges)
            if (!isCovered) {
                val stepClass = dataset.lines[step.lineId]?.fareClass
                if (!hasRunClass) {
                    runLineId = step.lineId
                    runUniformClass = stepClass
                    hasRunClass = true
                } else if (stepClass != runUniformClass) {
                    runUniformClass = null
                }
                val stepKm100 = kmToKm100(step.km)
                runKm100 += stepKm100
                uncoveredKm100Total += stepKm100
            } else if (runKm100 > 0) {
                val roundedRunKm = km100ToRound1(runKm100)
                fareSum += if (op != null) {
                    calculateOperatorFare(op, roundedRunKm, options, passMode, runLineId, runUniformClass)
                } else {
                    calculateOperatorFare(operatorId, roundedRunKm, options, runLineId, runUniformClass)
                }
                runKm100 = 0
                runLineId = null
                runUniformClass = null
                hasRunClass = false
            }
        }
        if (runKm100 > 0) {
            val roundedRunKm = km100ToRound1(runKm100)
            fareSum += if (op != null) {
                calculateOperatorFare(op, roundedRunKm, options, passMode, runLineId, runUniformClass)
            } else {
                calculateOperatorFare(operatorId, roundedRunKm, options, runLineId, runUniformClass)
            }
        }
        return fareSum to km100ToRound1(uncoveredKm100Total)
    }
}
