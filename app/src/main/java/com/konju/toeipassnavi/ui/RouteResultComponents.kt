package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Elevator
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.konju.toeipassnavi.delay.DelayLineInfo
import com.konju.toeipassnavi.delay.DelayVoteStatus
import com.konju.toeipassnavi.engine.RouteBadge
import com.konju.toeipassnavi.engine.RouteResult
import com.konju.toeipassnavi.engine.SearchMode
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import com.konju.toeipassnavi.ui.theme.ToeiGreenDark
import com.konju.toeipassnavi.ui.theme.ToeiGreenLight
import com.konju.toeipassnavi.ui.theme.parseHexColor
import java.util.Locale

@Composable
fun RouteTabsRow(
    routes: List<RouteResult>,
    activeIndex: Int,
    onSelectTab: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        routes.forEachIndexed { idx, route ->
            val isSelected = idx == activeIndex
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) ToeiGreenLight else Color.White,
                border = BorderStroke(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) ToeiGreen else SlateBorder
                ),
                modifier = Modifier
                    .widthIn(min = 140.dp)
                    .clickable { onSelectTab(idx) }
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.route_tab_title, idx + 1),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isSelected) ToeiGreenDark else SlateMuted
                        )
                        route.badges.forEach { badge ->
                            RouteBadgeChip(badge)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.fare_yen, route.totalFare),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            color = if (route.totalFare == 0) ToeiGreen else SlateText
                        )
                        if (route.hasApproxFare) {
                            Surface(
                                color = Color(0xFFFFEDD5),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.tab_approx_tag),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFF9A3412),
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    val summaryBase = stringResource(
                        R.string.route_summary_short,
                        route.totalMinutes,
                        route.transferCount
                    )
                    val summaryText = if (route.hasExpressSurcharge) {
                        summaryBase + stringResource(R.string.tab_express_surcharge_suffix)
                    } else {
                        summaryBase
                    }
                    Text(
                        text = summaryText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateMuted
                    )
                }
            }
        }
    }
}

@Composable
fun RouteBadgeChip(badge: RouteBadge) {
    val badgeRes = when (badge.mode) {
        SearchMode.CHEAPEST -> R.string.mode_badge_cheapest
        SearchMode.FASTEST -> R.string.mode_badge_fastest
        SearchMode.EASIEST -> R.string.mode_badge_easiest
        SearchMode.BALANCED -> R.string.mode_badge_balanced
    }
    Surface(
        color = parseHexColor(badge.colorHex),
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = stringResource(badgeRes),
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
fun RouteDetailCard(
    route: RouteResult,
    dataset: TransitDataset,
    locale: Locale = Locale.getDefault(),
    isDelayVoteConfigured: Boolean = false,
    delayStatusByLine: Map<String, DelayLineInfo> = emptyMap(),
    delayCooldownMinutesByLine: Map<String, Int> = emptyMap(),
    votingLineIds: Set<String> = emptySet(),
    onSubmitDelayVote: ((String, DelayVoteStatus) -> Unit)? = null
) {
    val modeLabelRes = when (route.primaryMode) {
        SearchMode.CHEAPEST -> R.string.mode_label_cheapest
        SearchMode.FASTEST -> R.string.mode_label_fastest
        SearchMode.EASIEST -> R.string.mode_label_easiest
        SearchMode.BALANCED -> R.string.mode_label_balanced
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, SlateBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF8FAFC))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        route.badges.forEach { RouteBadgeChip(it) }
                        Text(
                            text = stringResource(modeLabelRes),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.route_depart_arrive,
                                route.departTime,
                                route.arriveTime
                            ),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            color = SlateText
                        )
                        Surface(
                            color = Color(0xFFE2E8F0),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.minutes_short, route.totalMinutes),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = SlateText,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(
                            if (route.hasApproxFare) R.string.fare_yen_approx else R.string.fare_yen,
                            route.totalFare
                        ),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        color = ToeiGreen
                    )
                    val headlineNoteRes = when {
                        route.hasApproxFare && route.hasExpressSurcharge ->
                            R.string.fare_headline_approx_and_surcharge
                        route.hasApproxFare -> R.string.fare_headline_approx_only
                        route.hasExpressSurcharge -> R.string.fare_headline_surcharge_only
                        else -> null
                    }
                    if (headlineNoteRes != null) {
                        Text(
                            text = stringResource(headlineNoteRes),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF9A3412)
                        )
                    }
                }
            }

            HorizontalDivider(color = SlateBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.ride_minutes, route.rideMinutes),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateMuted
                )
                Text(
                    text = stringResource(
                        R.string.transfer_count_margin,
                        route.transferCount,
                        route.transferMargin
                    ),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateMuted
                )
                Text(
                    text = stringResource(R.string.distance_km, route.totalKm),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateMuted
                )
            }

            RouteTimeNoticeBanner()

            if (route.hasApproxFare || route.hasExpressSurcharge) {
                RouteFareNoticeBanner(
                    hasApproxFare = route.hasApproxFare,
                    hasExpressSurcharge = route.hasExpressSurcharge
                )
            }

            HorizontalDivider(color = Color(0xFFE2E8F0))

            Column(modifier = Modifier.padding(14.dp)) {
                route.segments.forEachIndexed { idx, seg ->
                    val lineColor = parseHexColor(seg.lineColor)
                    if (idx == 0) {
                        StationNodeRow(
                            time = seg.depTime,
                            stationName = dataset.getStationName(seg.fromStationId, locale),
                            barrierFree = dataset.getStationBarrierFree(seg.fromStationId, locale),
                            dotColor = lineColor,
                            transferWaitMinutes = null
                        )
                    }

                    SegmentBarRow(
                        segment = seg,
                        lineColor = lineColor,
                        dataset = dataset,
                        locale = locale,
                        isDelayVoteConfigured = isDelayVoteConfigured,
                        delayInfo = delayStatusByLine[seg.lineId],
                        cooldownMinutes = delayCooldownMinutesByLine[seg.lineId] ?: 0,
                        isVoting = seg.lineId in votingLineIds,
                        onSubmitDelayVote = onSubmitDelayVote
                    )

                    StationNodeRow(
                        time = seg.arrTime,
                        stationName = dataset.getStationName(seg.toStationId, locale),
                        barrierFree = dataset.getStationBarrierFree(seg.toStationId, locale),
                        dotColor = lineColor,
                        transferWaitMinutes = seg.transferWaitMinutes
                    )
                }
            }
        }
    }
}

@Composable
private fun StationNodeRow(
    time: String,
    stationName: String,
    barrierFree: String,
    dotColor: Color,
    transferWaitMinutes: Int?
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = time,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = SlateText,
            modifier = Modifier
                .width(46.dp)
                .padding(top = 1.dp)
        )
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .size(14.dp)
                .clip(CircleShape)
                .background(dotColor)
                .border(2.dp, Color.White, CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stationName,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                color = SlateText
            )
            if (barrierFree.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Surface(
                    color = Color(0xFFF0FDF4),
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, Color(0xFFBBF7D0))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Elevator,
                            contentDescription = null,
                            tint = ToeiGreen,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = barrierFree,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = ToeiGreen
                        )
                    }
                }
            }
            if (transferWaitMinutes != null) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.transfer_wait_minutes, transferWaitMinutes),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SlateMuted
                )
            }
        }
    }
}

@Composable
private fun RouteTimeNoticeBanner() {
    Surface(
        color = Color(0xFFF8FAFC),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.AccessTime,
                contentDescription = null,
                tint = SlateMuted,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.route_time_notice),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = SlateMuted,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun RouteFareNoticeBanner(
    hasApproxFare: Boolean,
    hasExpressSurcharge: Boolean
) {
    Surface(
        color = Color(0xFFFFFBEB),
        border = BorderStroke(1.dp, Color(0xFFFDE68A)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = Color(0xFFB45309),
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(15.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (hasApproxFare) {
                    Text(
                        text = stringResource(R.string.fare_notice_approx),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF92400E),
                        lineHeight = 15.sp
                    )
                }
                if (hasExpressSurcharge) {
                    Text(
                        text = stringResource(R.string.fare_notice_shinkansen),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF075985),
                        lineHeight = 15.sp
                    )
                }
            }
        }
    }
}
