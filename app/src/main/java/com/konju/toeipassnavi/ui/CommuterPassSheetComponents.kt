package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.CommuterPass
import com.konju.toeipassnavi.engine.RouteResult
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLocale
import com.konju.toeipassnavi.ui.theme.AccentBlue
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import java.util.Locale

/**
 * 候補ルート上の主要な経由駅（乗換駅＋ユーザー指定の通過駅）を通過順で抽出する。
 */
internal fun extractRouteHighlightViaStationIds(
    route: RouteResult,
    explicitViaIds: List<String> = emptyList()
): List<String> {
    if (route.segments.isEmpty()) return emptyList()
    val startId = route.segments.first().fromStationId
    val endId = route.segments.last().toStationId
    val targetSet = LinkedHashSet<String>()
    for (i in 1 until route.segments.size) {
        targetSet.add(route.segments[i].fromStationId)
    }
    for (viaId in explicitViaIds) {
        if (viaId.isNotBlank()) targetSet.add(viaId)
    }
    targetSet.remove(startId)
    targetSet.remove(endId)
    if (targetSet.isEmpty()) return emptyList()

    val ordered = LinkedHashSet<String>()
    for (seg in route.segments) {
        for (stop in seg.stops) {
            if (stop.stationId in targetSet) {
                ordered.add(stop.stationId)
            }
        }
    }
    for (id in targetSet) {
        ordered.add(id)
    }
    return ordered.toList()
}

@Composable
internal fun CommuterPassCandidateCard(
    route: RouteResult,
    selected: Boolean,
    viaStationIds: List<String>,
    dataset: TransitDataset,
    locale: Locale,
    onSelect: () -> Unit
) {
    val highlightViaIds = extractRouteHighlightViaStationIds(route, viaStationIds)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) Color(0xFFE0F2FE) else Color(0xFFF8FAFC),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) AccentBlue else SlateBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            RadioButton(
                selected = selected,
                onClick = onSelect,
                colors = RadioButtonDefaults.colors(selectedColor = AccentBlue)
            )
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (highlightViaIds.isNotEmpty()) {
                    val viaSep = if (TransitLocale.isJapanese(locale)) "・" else ", "
                    val viaNames = highlightViaIds.joinToString(viaSep) { id ->
                        dataset.getStationName(id, locale)
                    }
                    Text(
                        text = stringResource(R.string.commuter_via_summary, viaNames),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AccentBlue
                    )
                }
                Text(
                    text = route.segments.joinToString(" → ") {
                        dataset.getLineName(it.lineId, locale)
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateText
                )
                Text(
                    text = stringResource(
                        R.string.commuter_candidate_meta,
                        route.segments.map { dataset.getOperatorName(it.operatorId, locale) }
                            .distinct()
                            .joinToString(" / "),
                        route.totalKm,
                        route.totalMinutes
                    ),
                    fontSize = 11.sp,
                    color = SlateMuted
                )
            }
        }
    }
}

@Composable
internal fun RegisteredPassCard(
    pass: CommuterPass,
    dataset: TransitDataset,
    locale: Locale,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val fromName = dataset.getStationName(pass.fromStationId, locale)
    val toName = dataset.getStationName(pass.toStationId, locale)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (pass.enabled) Color(0xFFF0F9FF) else Color(0xFFF8FAFC),
        border = BorderStroke(1.dp, if (pass.enabled) Color(0xFFBAE6FD) else SlateBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (pass.enabled) AccentBlue else SlateMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$fromName ↔ $toName",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SlateText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (pass.summary.isNotEmpty()) {
                    Text(
                        text = pass.summary,
                        fontSize = 11.sp,
                        color = SlateMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Switch(
                checked = pass.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedTrackColor = AccentBlue)
            )
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Default.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete),
                    tint = SlateMuted
                )
            }
        }
    }
}

@Composable
internal fun PassStationPickerField(
    label: String,
    value: String,
    isPlaceholder: Boolean = false,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = SlateText,
            modifier = Modifier.width(44.dp)
        )
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(10.dp),
            color = Color.White,
            border = BorderStroke(1.dp, SlateBorder)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Text(
                    text = value,
                    fontSize = 14.sp,
                    fontWeight = if (isPlaceholder) FontWeight.Normal else FontWeight.Bold,
                    color = if (isPlaceholder) SlateMuted else SlateText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    tint = SlateMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        if (onRemove != null) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(R.string.cd_delete),
                    tint = SlateMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
