package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Elevator
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.DefaultPresets
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.RouteHistoryCodec
import com.konju.toeipassnavi.engine.RouteHistoryEntry
import com.konju.toeipassnavi.engine.TimeMode
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.ui.theme.AccentBlue
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import com.konju.toeipassnavi.ui.theme.ToeiGreenBorder
import com.konju.toeipassnavi.ui.theme.ToeiGreenDark
import com.konju.toeipassnavi.ui.theme.ToeiGreenLight
import java.util.Locale

@Composable
fun AppHeader(
    passMode: PassMode,
    onOpenSettings: () -> Unit
) {
    val badgeRes = when (passMode) {
        PassMode.TOEI_FREE_PASS -> R.string.header_badge_toei
        PassMode.TOKYO_SUBWAY_TICKET -> R.string.header_badge_tst
        PassMode.NONE -> R.string.header_badge_standard
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
            .background(Brush.linearGradient(colors = listOf(ToeiGreenDark, ToeiGreen)))
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = stringResource(badgeRes),
                            color = ToeiGreenDark,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 11.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.header_title),
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = stringResource(R.string.cd_settings_billing),
                        tint = Color.White
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.header_subtitle),
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 12.sp
            )
        }
    }
}

@Composable
fun SearchFormCard(
    state: ToeiPassUiState,
    locale: Locale = Locale.getDefault(),
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onPickVia: (Int) -> Unit = {},
    onAddVia: () -> Unit = {},
    onRemoveVia: (Int) -> Unit = {},
    onToggleFavoriteVia: (String) -> Unit = {},
    onApplyFavoriteVia: (String) -> Unit = {},
    onRemoveFavoriteVia: (String) -> Unit = {},
    onHomeClick: () -> Unit,
    onSwapClick: () -> Unit,
    onPickTime: () -> Unit,
    onNowClick: () -> Unit,
    onTimeModeChange: (TimeMode) -> Unit,
    onPassModeChange: (PassMode) -> Unit,
    onToggleCommuterPass: (Boolean) -> Unit,
    onOpenCommuterPassSheet: () -> Unit,
    onToggleAccessible: (Boolean) -> Unit,
    onToggleBus: (Boolean) -> Unit,
    onSearchClick: () -> Unit
) {
    val fromStationName = state.dataset?.getStationName(state.fromStationId, locale) ?: state.fromStationId
    val toStationName = state.dataset?.getStationName(state.toStationId, locale) ?: state.toStationId

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, SlateBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.label_from),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SlateText,
                    modifier = Modifier.width(42.dp)
                )
                StationSelectorBox(
                    stationName = fromStationName,
                    modifier = Modifier.weight(1f),
                    onClick = onPickFrom
                )
                OutlinedButton(
                    onClick = onHomeClick,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(44.dp),
                    border = BorderStroke(1.dp, ToeiGreenBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = ToeiGreenLight,
                        contentColor = ToeiGreenDark
                    )
                ) {
                    Icon(Icons.Default.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.btn_home), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            ViaStationsSection(
                viaStationIds = state.viaStationIds,
                favoriteViaStationIds = state.favoriteViaStationIds,
                dataset = state.dataset,
                locale = locale,
                onPickVia = onPickVia,
                onAddVia = onAddVia,
                onRemoveVia = onRemoveVia,
                onToggleFavoriteVia = onToggleFavoriteVia,
                onApplyFavoriteVia = onApplyFavoriteVia,
                onRemoveFavoriteVia = onRemoveFavoriteVia
            )

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.label_to),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SlateText,
                    modifier = Modifier.width(42.dp)
                )
                StationSelectorBox(
                    stationName = toStationName,
                    modifier = Modifier.weight(1f),
                    onClick = onPickTo
                )
                OutlinedButton(
                    onClick = onSwapClick,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(44.dp),
                    border = BorderStroke(1.dp, SlateBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(0xFFF8FAFC),
                        contentColor = SlateText
                    )
                ) {
                    Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.btn_swap), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, SlateBorder),
                    modifier = Modifier
                        .height(40.dp)
                        .clickable(onClick = onPickTime)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        Icon(
                            Icons.Default.AccessTime,
                            contentDescription = stringResource(R.string.cd_select_time),
                            tint = ToeiGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = state.formattedTime,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateText
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFE2E8F0))
                        .padding(2.dp)
                ) {
                    TimeModeButton(
                        label = stringResource(R.string.time_mode_departure),
                        selected = state.timeMode == TimeMode.DEPARTURE,
                        onClick = { onTimeModeChange(TimeMode.DEPARTURE) }
                    )
                    TimeModeButton(
                        label = stringResource(R.string.time_mode_arrival),
                        selected = state.timeMode == TimeMode.ARRIVAL,
                        onClick = { onTimeModeChange(TimeMode.ARRIVAL) }
                    )
                }

                Spacer(Modifier.weight(1f))

                OutlinedButton(
                    onClick = onNowClick,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(40.dp),
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    Text(
                        stringResource(R.string.btn_now),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlateText
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            PassModeSelector(
                passMode = state.passMode,
                onSelect = onPassModeChange
            )

            Spacer(Modifier.height(8.dp))

            CommuterPassRow(
                state = state,
                locale = locale,
                onToggleCommuterPass = onToggleCommuterPass,
                onOpenCommuterPassSheet = onOpenCommuterPassSheet
            )

            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OptionToggleRow(
                    icon = Icons.Default.Elevator,
                    label = stringResource(R.string.option_accessible_transfer),
                    checked = state.accessibleTransfer,
                    onCheckedChange = onToggleAccessible,
                    modifier = Modifier.weight(1f)
                )
                OptionToggleRow(
                    icon = Icons.Default.DirectionsBus,
                    label = stringResource(R.string.option_toei_bus),
                    checked = state.includeToeiBus,
                    onCheckedChange = onToggleBus,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(12.dp))

            Button(
                onClick = onSearchClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ToeiGreen)
            ) {
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.btn_search_routes),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun PassModeSelector(
    passMode: PassMode,
    onSelect: (PassMode) -> Unit
) {
    val options = listOf(
        PassMode.TOEI_FREE_PASS to stringResource(R.string.pass_mode_toei),
        PassMode.TOKYO_SUBWAY_TICKET to stringResource(R.string.pass_mode_tst),
        PassMode.NONE to stringResource(R.string.pass_mode_none)
    )
    Column {
        Text(
            text = stringResource(R.string.pass_mode_label),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = SlateMuted,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            options.forEach { (mode, label) ->
                val selected = passMode == mode
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(mode) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ToeiGreenLight else Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, if (selected) ToeiGreenBorder else SlateBorder)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (selected) ToeiGreenDark else SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommuterPassRow(
    state: ToeiPassUiState,
    locale: Locale,
    onToggleCommuterPass: (Boolean) -> Unit,
    onOpenCommuterPassSheet: () -> Unit
) {
    val activePasses = state.commuterPasses.filter { it.enabled }
    val firstPass = activePasses.firstOrNull() ?: state.commuterPasses.firstOrNull()
    val dataset: TransitDataset? = state.dataset
    val summaryText = when {
        state.commuterPasses.isEmpty() -> stringResource(R.string.commuter_none)
        firstPass != null && dataset != null -> {
            val fromName = dataset.getStationName(firstPass.fromStationId, locale)
            val toName = dataset.getStationName(firstPass.toStationId, locale)
            when {
                activePasses.size > 1 -> stringResource(
                    R.string.commuter_multi,
                    fromName,
                    toName,
                    activePasses.size - 1
                )
                activePasses.isEmpty() -> stringResource(R.string.commuter_paused, state.commuterPasses.size)
                else -> stringResource(R.string.commuter_single, fromName, toName)
            }
        }
        else -> stringResource(R.string.commuter_count, activePasses.size)
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (state.commuterPasses.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenCommuterPassSheet),
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFFF8FAFC),
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        Icons.Default.ConfirmationNumber,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = summaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlateText,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(R.string.commuter_register),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AccentBlue
                    )
                }
            }
        } else {
            val checked = state.useCommuterPass && activePasses.isNotEmpty()
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onToggleCommuterPass(!state.useCommuterPass) },
                shape = RoundedCornerShape(10.dp),
                color = if (checked) Color(0xFFE0F2FE) else Color(0xFFF8FAFC),
                border = BorderStroke(1.dp, if (checked) Color(0xFF7DD3FC) else SlateBorder)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                ) {
                    Text(
                        text = summaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (checked) AccentBlue else SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Checkbox(
                        checked = state.useCommuterPass,
                        onCheckedChange = onToggleCommuterPass,
                        colors = CheckboxDefaults.colors(checkedColor = AccentBlue),
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenCommuterPassSheet,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(38.dp),
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Text(
                    stringResource(R.string.commuter_settings),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateText
                )
            }
        }
    }
}

@Composable
internal fun StationSelectorBox(
    stationName: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(44.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        border = BorderStroke(1.5.dp, SlateBorder)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = stationName,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = SlateText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Default.Search,
                contentDescription = stringResource(R.string.cd_search_station),
                tint = SlateMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun TimeModeButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (selected) ToeiGreenDark else SlateMuted
        )
    }
}

@Composable
private fun OptionToggleRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) },
        shape = RoundedCornerShape(10.dp),
        color = if (checked) ToeiGreenLight else Color(0xFFF8FAFC),
        border = BorderStroke(1.dp, if (checked) ToeiGreenBorder else SlateBorder)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) ToeiGreenDark else SlateMuted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (checked) ToeiGreenDark else SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Checkbox(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = CheckboxDefaults.colors(checkedColor = ToeiGreen),
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

@Composable
fun PresetSection(
    dataset: TransitDataset?,
    searchHistory: List<RouteHistoryEntry> = emptyList(),
    locale: Locale = Locale.getDefault(),
    onSelectQuery: (fromStationId: String, toStationId: String, viaStationIds: List<String>) -> Unit,
    onClearHistory: () -> Unit = {}
) {
    val presets = DefaultPresets.presetsFor(locale)
    val viaPrefix = stringResource(R.string.via_summary_prefix)
    val quickQueries = RouteHistoryCodec.buildQuickQueries(
        history = searchHistory,
        presets = presets,
        getStationName = { id -> dataset?.getStationName(id, locale) ?: id },
        viaPrefix = viaPrefix
    )
    val hasHistory = quickQueries.any { it.isHistory }

    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.presets_title),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = SlateMuted,
                modifier = Modifier.weight(1f)
            )
            if (hasHistory) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, SlateBorder),
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onClearHistory)
                ) {
                    Text(
                        text = stringResource(R.string.btn_clear_history),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlateMuted,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickQueries.forEach { query ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (query.isHistory) Color(0xFFF0FDF4) else Color.White,
                    border = BorderStroke(
                        1.dp,
                        if (query.isHistory) ToeiGreenBorder else SlateBorder
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            onSelectQuery(
                                query.fromStationId,
                                query.toStationId,
                                query.viaStationIds
                            )
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        if (query.isHistory) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = ToeiGreenDark,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = query.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (query.isHistory) ToeiGreenDark else SlateText
                        )
                    }
                }
            }
        }
    }
}
