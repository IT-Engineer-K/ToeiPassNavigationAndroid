package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Elevator
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen

internal val TimelineLeftColumnWidth = 56.dp
internal val TimelineDotSize = 14.dp
internal val TimelineBarWidth = 5.dp
internal val TimelineContentGap = 8.dp

@Composable
internal fun StationNodeRow(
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
                .width(TimelineLeftColumnWidth)
                .padding(top = 1.dp)
        )
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .size(TimelineDotSize)
                .clip(CircleShape)
                .background(dotColor)
                .border(2.dp, Color.White, CircleShape)
        )
        Spacer(Modifier.width(TimelineContentGap))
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
internal fun RouteTimeNoticeBanner() {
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
internal fun RouteFareNoticeBanner(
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
