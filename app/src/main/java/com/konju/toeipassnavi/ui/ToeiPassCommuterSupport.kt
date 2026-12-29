package com.konju.toeipassnavi.ui

import android.app.Application
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.CommuterPass
import com.konju.toeipassnavi.engine.RouteResult
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLocale
import com.konju.toeipassnavi.engine.TransitRouter
import java.util.Locale
import java.util.UUID

/**
 * 候補ルートから定期券オブジェクトと登録完了メッセージを生成する補助関数群。
 */
internal object ToeiPassCommuterSupport {
    fun buildCommuterPass(
        application: Application,
        dataset: TransitDataset?,
        locale: Locale,
        fromStationId: String,
        toStationId: String,
        route: RouteResult,
        viaStationIds: List<String>
    ): Pair<CommuterPass, String>? {
        val edges = if (dataset != null) {
            TransitRouter.extractCommuterPassEdges(route, dataset)
        } else {
            TransitRouter.extractCommuterPassEdges(route)
        }
        if (edges.isEmpty()) return null

        val lineSummary = route.segments.joinToString(" → ") {
            dataset?.getLineName(it.lineId, locale) ?: it.lineName
        }
        val highlightViaIds = extractRouteHighlightViaStationIds(route, viaStationIds)
        val fullSummary = if (highlightViaIds.isNotEmpty()) {
            val viaSep = if (TransitLocale.isJapanese(locale)) "・" else ", "
            val viaNames = highlightViaIds.joinToString(viaSep) { id ->
                dataset?.getStationName(id, locale) ?: id
            }
            val viaText = if (application.resources != null) {
                runCatching { application.getString(R.string.commuter_via_summary, viaNames) }.getOrNull()
            } else {
                null
            } ?: if (TransitLocale.isJapanese(locale)) "経由：$viaNames" else "Via: $viaNames"
            if (TransitLocale.isJapanese(locale)) "$lineSummary（$viaText）" else "$lineSummary ($viaText)"
        } else {
            lineSummary
        }
        val operators = route.segments.map {
            dataset?.getOperatorName(it.operatorId, locale) ?: it.operatorName
        }.distinct()
        val pass = CommuterPass(
            id = UUID.randomUUID().toString(),
            fromStationId = fromStationId,
            toStationId = toStationId,
            summary = fullSummary,
            operatorNames = operators,
            edges = edges,
            enabled = true
        )
        val fromName = dataset?.getStationName(fromStationId, locale) ?: fromStationId
        val toName = dataset?.getStationName(toStationId, locale) ?: toStationId
        val addedMsg = application.getString(R.string.status_commuter_added, fromName, toName)
        return pass to addedMsg
    }
}
