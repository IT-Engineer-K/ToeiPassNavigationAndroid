package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLocale
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import com.konju.toeipassnavi.ui.theme.ToeiGreenBorder
import com.konju.toeipassnavi.ui.theme.ToeiGreenDark
import java.util.Locale

@Composable
fun AppHeader(
    passMode: PassMode,
    onOpenSettings: () -> Unit
) {
    val badgeRes = when (passMode) {
        PassMode.TOEI_FREE_PASS -> R.string.header_badge_toei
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
fun PresetSection(
    dataset: TransitDataset?,
    searchHistory: List<RouteHistoryEntry> = emptyList(),
    locale: Locale = Locale.getDefault(),
    onSelectQuery: (fromStationId: String, toStationId: String, viaStationIds: List<String>) -> Unit,
    onClearHistory: () -> Unit = {}
) {
    val presets = DefaultPresets.presetsFor(locale)
    val viaPrefix = stringResource(R.string.via_summary_prefix)
    val viaSeparator = if (TransitLocale.isJapanese(locale)) "・" else ", "
    val quickQueries = RouteHistoryCodec.buildQuickQueries(
        history = searchHistory,
        presets = presets,
        getStationName = { id -> dataset?.getStationName(id, locale) ?: id },
        viaPrefix = viaPrefix,
        viaSeparator = viaSeparator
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
