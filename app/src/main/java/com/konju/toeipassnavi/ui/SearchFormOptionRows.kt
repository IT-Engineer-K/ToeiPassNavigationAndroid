package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.PassMode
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
internal fun PassModeSelector(
    passMode: PassMode,
    onSelect: (PassMode) -> Unit
) {
    val options = listOf(
        PassMode.TOEI_FREE_PASS to stringResource(R.string.pass_mode_toei),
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
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(mode) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ToeiGreenLight else Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, if (selected) ToeiGreenBorder else SlateBorder)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (selected) ToeiGreenDark else SlateMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CommuterPassRow(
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
internal fun TimeModeButton(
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
internal fun OptionToggleRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) },
        shape = RoundedCornerShape(10.dp),
        color = if (checked) ToeiGreenLight else Color(0xFFF8FAFC),
        border = BorderStroke(1.dp, if (checked) ToeiGreenBorder else SlateBorder)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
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
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (checked) ToeiGreenDark else SlateMuted,
                maxLines = 2,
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
