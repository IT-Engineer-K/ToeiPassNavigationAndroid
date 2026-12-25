package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.delay.DelayLineInfo
import com.konju.toeipassnavi.delay.DelayVoteCodec
import com.konju.toeipassnavi.engine.RouteResult
import com.konju.toeipassnavi.engine.RouteSegment
import com.konju.toeipassnavi.engine.RouteSortOption
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.ui.theme.SlateBg
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import com.konju.toeipassnavi.ui.theme.parseHexColor
import java.util.Locale

private const val TRANSFER_WALK_LINE_ID = "TRANSFER_WALK_LINE"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteListSection(
    routes: List<RouteResult>,
    dataset: TransitDataset,
    locale: Locale,
    sortOption: RouteSortOption,
    isDelayVoteConfigured: Boolean,
    delayStatusByLine: Map<String, DelayLineInfo>,
    onSelectSortOption: (RouteSortOption) -> Unit,
    onSelectRoute: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = stringResource(R.string.results_candidate_count, routes.size),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = SlateMuted
            )
            Text(
                text = stringResource(R.string.results_time_estimate_short),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = SlateMuted
            )
        }

        RouteSortTabsBar(
            sortOption = sortOption,
            onSelectSortOption = onSelectSortOption
        )

        routes.forEachIndexed { idx, route ->
            val hasDelay = isDelayVoteConfigured && route.segments.any { seg ->
                seg.lineId != TRANSFER_WALK_LINE_ID &&
                    DelayVoteCodec.isLineSupported(seg.lineId) &&
                    delayStatusByLine[seg.lineId] != null
            }
            RouteListCard(
                rank = idx + 1,
                route = route,
                dataset = dataset,
                locale = locale,
                hasDelay = hasDelay,
                onClick = { onSelectRoute(idx) }
            )
        }
    }
}

@Composable
fun RouteSortTabsBar(
    sortOption: RouteSortOption,
    onSelectSortOption: (RouteSortOption) -> Unit
) {
    val tabs = listOf(
        RouteSortOption.CHEAPEST to stringResource(R.string.sort_tab_cheapest),
        RouteSortOption.FASTEST to stringResource(R.string.sort_tab_fastest),
        RouteSortOption.EASIEST to stringResource(R.string.sort_tab_easiest)
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFE2E8F0),
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tabs.forEach { (option, label) ->
                val isSelected = option == sortOption
                val sortCd = stringResource(R.string.cd_sort_by, label)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) ToeiGreen else Color.White,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectSortOption(option) }
                        .semantics {
                            selected = isSelected
                            role = Role.Tab
                            contentDescription = sortCd
                        }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Bold,
                            color = if (isSelected) Color.White else SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteListCard(
    rank: Int,
    route: RouteResult,
    dataset: TransitDataset,
    locale: Locale,
    hasDelay: Boolean,
    onClick: () -> Unit
) {
    val fareText = stringResource(
        if (route.hasApproxFare) R.string.fare_yen_approx else R.string.fare_yen,
        route.totalFare
    )
    val cardA11ySummary = stringResource(
        R.string.cd_route_list_item,
        rank,
        route.departTime,
        route.arriveTime,
        route.totalMinutes,
        fareText,
        route.transferCount
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = cardA11ySummary
                role = Role.Button
            },
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, SlateBorder),
        shadowElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (rank == 1) ToeiGreen else SlateBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = rank.toString(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (rank == 1) Color.White else Color(0xFF334155)
                        )
                    }

                    Text(
                        text = stringResource(
                            R.string.route_list_time_range,
                            route.departTime,
                            route.arriveTime
                        ),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        color = SlateText,
                        maxLines = 1
                    )

                    Surface(
                        color = Color(0xFFE2E8F0),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.minutes_short, route.totalMinutes),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF1E293B),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    if (hasDelay) {
                        Surface(
                            color = Color(0xFFFEF3C7),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, Color(0xFFFCD34D))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = Color(0xFFB45309),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(R.string.route_list_delay_label),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF92400E)
                                )
                            }
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = fareText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = if (route.totalFare == 0) ToeiGreen else SlateText
                    )

                    if (route.hasApproxFare) {
                        SmallMetaTag(
                            text = stringResource(R.string.tab_approx_tag),
                            bgColor = Color(0xFFFFEDD5),
                            borderColor = Color(0xFFFDBA74),
                            textColor = Color(0xFF9A3412)
                        )
                    }

                    if (route.hasExpressSurcharge) {
                        SmallMetaTag(
                            text = stringResource(R.string.route_list_surcharge_tag),
                            bgColor = Color(0xFFE0F2FE),
                            borderColor = Color(0xFF7DD3FC),
                            textColor = Color(0xFF075985)
                        )
                    }

                    Text(
                        text = stringResource(R.string.route_list_transfer_count, route.transferCount),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlateMuted
                    )

                    route.badges.forEach { badge ->
                        RouteBadgeChip(badge)
                    }
                }

                RouteLineSummaryBand(
                    segments = route.segments,
                    dataset = dataset,
                    locale = locale
                )
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = Color(0xFF64748B),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SmallMetaTag(
    text: String,
    bgColor: Color,
    borderColor: Color,
    textColor: Color
) {
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = textColor,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteLineSummaryBand(
    segments: List<RouteSegment>,
    dataset: TransitDataset,
    locale: Locale
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        segments.forEachIndexed { idx, seg ->
            val lineColor = parseHexColor(seg.lineColor)
            val isWalk = seg.lineId == TRANSFER_WALK_LINE_ID
            Surface(
                color = Color(0xFFF8FAFC),
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, Color(0xFFE2E8F0))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    if (isWalk) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                            contentDescription = null,
                            tint = SlateMuted,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = stringResource(R.string.route_list_walk_short),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateMuted,
                            maxLines = 1
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .width(3.5.dp)
                                .height(13.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(lineColor)
                        )
                        if (seg.lineCode.isNotEmpty()) {
                            Surface(
                                color = lineColor,
                                shape = RoundedCornerShape(3.dp)
                            ) {
                                Text(
                                    text = seg.lineCode,
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.dp)
                                )
                            }
                        }
                        Text(
                            text = dataset.getLineName(seg.lineId, locale),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 170.dp)
                        )
                    }
                }
            }

            if (idx < segments.lastIndex) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = Color(0xFF94A3B8),
                    modifier = Modifier
                        .size(14.dp)
                        .align(Alignment.CenterVertically)
                )
                Text(
                    text = dataset.getStationName(seg.toStationId, locale),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 130.dp)
                        .align(Alignment.CenterVertically)
                )
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = Color(0xFF94A3B8),
                    modifier = Modifier
                        .size(14.dp)
                        .align(Alignment.CenterVertically)
                )
            }
        }
    }
}
