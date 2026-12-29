package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Elevator
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.TimeMode
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import java.util.Locale

@Composable
fun SearchFormCard(
    state: ToeiPassUiState,
    locale: Locale = Locale.getDefault(),
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onPickVia: (Int) -> Unit = {},
    onAddVia: () -> Unit = {},
    onRemoveVia: (Int) -> Unit = {},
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
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SlateText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(56.dp)
                )
                StationSelectorBox(
                    stationName = fromStationName,
                    modifier = Modifier.weight(1f),
                    onClick = onPickFrom
                )
            }

            Spacer(Modifier.height(10.dp))

            ViaStationsSection(
                viaStationIds = state.viaStationIds,
                dataset = state.dataset,
                locale = locale,
                onPickVia = onPickVia,
                onAddVia = onAddVia,
                onRemoveVia = onRemoveVia
            )

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.label_to),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SlateText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(56.dp)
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
