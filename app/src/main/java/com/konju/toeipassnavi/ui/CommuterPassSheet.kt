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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.konju.toeipassnavi.engine.Station
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.ui.theme.AccentBlue
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import java.util.Locale

private sealed interface PassStationTarget {
    data object From : PassStationTarget
    data object To : PassStationTarget
    data class Via(val index: Int) : PassStationTarget
    data object AddVia : PassStationTarget
}

private const val MAX_VIA_STATIONS = 3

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
fun CommuterPassSheetContent(
    dataset: TransitDataset,
    locale: Locale = Locale.getDefault(),
    passes: List<CommuterPass>,
    defaultFromStationId: String,
    filterStations: (String) -> List<Station>,
    findCandidates: (String, String, List<String>) -> List<RouteResult>,
    onAddPass: (String, String, RouteResult, List<String>) -> Unit,
    onTogglePass: (String, Boolean) -> Unit,
    onRemovePass: (String) -> Unit,
    onClose: () -> Unit
) {
    var pickingTarget by remember { mutableStateOf<PassStationTarget?>(null) }
    var newFromId by remember { mutableStateOf(defaultFromStationId) }
    var newToId by remember { mutableStateOf<String?>(null) }
    var viaStationIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedCandidateIdx by remember { mutableIntStateOf(0) }

    val activePicker = pickingTarget
    if (activePicker != null) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp)
            ) {
                IconButton(onClick = { pickingTarget = null }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
                Text(
                    text = stringResource(R.string.commuter_back_label),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateMuted
                )
            }
            StationPickerSheetContent(
                title = stringResource(
                    when (activePicker) {
                        PassStationTarget.From -> R.string.commuter_pick_from
                        PassStationTarget.To -> R.string.commuter_pick_to
                        is PassStationTarget.Via, PassStationTarget.AddVia -> R.string.commuter_pick_via
                    }
                ),
                locale = locale,
                filterStations = filterStations,
                onSelect = { station ->
                    when (activePicker) {
                        PassStationTarget.From -> newFromId = station.id
                        PassStationTarget.To -> newToId = station.id
                        PassStationTarget.AddVia -> {
                            if (station.id !in viaStationIds && viaStationIds.size < MAX_VIA_STATIONS) {
                                viaStationIds = viaStationIds + station.id
                            }
                        }
                        is PassStationTarget.Via -> {
                            val idx = activePicker.index
                            if (idx in viaStationIds.indices) {
                                viaStationIds = viaStationIds.toMutableList().apply {
                                    set(idx, station.id)
                                }.distinct()
                            }
                        }
                    }
                    selectedCandidateIdx = 0
                    pickingTarget = null
                }
            )
        }
        return
    }

    val candidates by produceState<List<RouteResult>>(
        initialValue = emptyList(),
        key1 = newFromId,
        key2 = newToId,
        key3 = viaStationIds
    ) {
        val toId = newToId
        value = if (toId != null && toId != newFromId) {
            withContext(Dispatchers.Default) { findCandidates(newFromId, toId, viaStationIds) }
        } else {
            emptyList()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.ConfirmationNumber,
                    contentDescription = null,
                    tint = AccentBlue,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.commuter_sheet_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SlateText
                )
            }
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.btn_close), fontWeight = FontWeight.Bold)
            }
        }

        Text(
            text = stringResource(R.string.commuter_sheet_desc),
            fontSize = 12.sp,
            color = SlateMuted
        )

        Spacer(Modifier.height(14.dp))

        if (passes.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFF8FAFC),
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.commuter_empty),
                    fontSize = 13.sp,
                    color = SlateMuted,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            Text(
                text = stringResource(R.string.commuter_registered_count, passes.size),
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = SlateText
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                passes.forEach { pass ->
                    RegisteredPassCard(
                        pass = pass,
                        dataset = dataset,
                        locale = locale,
                        onToggle = { enabled -> onTogglePass(pass.id, enabled) },
                        onDelete = { onRemovePass(pass.id) }
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        HorizontalDivider(color = SlateBorder)
        Spacer(Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.commuter_add_title),
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            color = SlateText
        )
        Spacer(Modifier.height(10.dp))

        PassStationPickerField(
            label = stringResource(R.string.commuter_from_label),
            value = dataset.getStationName(newFromId, locale),
            onClick = { pickingTarget = PassStationTarget.From }
        )

        viaStationIds.forEachIndexed { idx, viaId ->
            Spacer(Modifier.height(8.dp))
            PassStationPickerField(
                label = stringResource(R.string.commuter_via_label, idx + 1),
                value = dataset.getStationName(viaId, locale),
                onClick = { pickingTarget = PassStationTarget.Via(idx) },
                onRemove = {
                    viaStationIds = viaStationIds.filterIndexed { i, _ -> i != idx }
                    selectedCandidateIdx = 0
                }
            )
        }

        if (viaStationIds.size < MAX_VIA_STATIONS) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                Spacer(Modifier.width(52.dp))
                OutlinedButton(
                    onClick = { pickingTarget = PassStationTarget.AddVia },
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.5f)),
                    modifier = Modifier.height(34.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.commuter_add_via),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentBlue
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        PassStationPickerField(
            label = stringResource(R.string.commuter_to_label),
            value = newToId?.let { dataset.getStationName(it, locale) }
                ?: stringResource(R.string.commuter_select_station),
            isPlaceholder = newToId == null,
            onClick = { pickingTarget = PassStationTarget.To }
        )

        if (newToId != null && newToId == newFromId) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.commuter_same_station_error),
                fontSize = 12.sp,
                color = Color(0xFFDC2626)
            )
        } else if (newToId != null && candidates.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.commuter_no_candidates),
                fontSize = 12.sp,
                color = Color(0xFFDC2626)
            )
        } else if (candidates.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.commuter_select_route),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = SlateMuted
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                candidates.forEachIndexed { idx, route ->
                    val selected = idx == selectedCandidateIdx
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
                            .clickable { selectedCandidateIdx = idx }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { selectedCandidateIdx = idx },
                                colors = RadioButtonDefaults.colors(selectedColor = AccentBlue)
                            )
                            Spacer(Modifier.width(4.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                if (highlightViaIds.isNotEmpty()) {
                                    val viaNames = highlightViaIds.joinToString("・") { id ->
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
            }

            Spacer(Modifier.height(12.dp))
            val chosenRoute = candidates.getOrNull(selectedCandidateIdx)
            val toStation = newToId
            Button(
                onClick = {
                    if (chosenRoute != null && toStation != null) {
                        onAddPass(newFromId, toStation, chosenRoute, viaStationIds)
                        newToId = null
                        viaStationIds = emptyList()
                        selectedCandidateIdx = 0
                    }
                },
                enabled = chosenRoute != null && toStation != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ToeiGreen)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.commuter_add_button),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun RegisteredPassCard(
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
private fun PassStationPickerField(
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
