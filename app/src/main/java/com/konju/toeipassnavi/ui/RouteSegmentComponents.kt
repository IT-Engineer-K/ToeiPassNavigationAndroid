package com.konju.toeipassnavi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.FareLabelType
import com.konju.toeipassnavi.engine.RouteSegment
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLocale
import com.konju.toeipassnavi.ui.theme.AccentBlue
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import com.konju.toeipassnavi.ui.theme.ToeiGreenDark
import com.konju.toeipassnavi.ui.theme.ToeiGreenLight
import java.util.Locale

@Composable
fun SegmentBarRow(
    segment: RouteSegment,
    lineColor: Color,
    dataset: TransitDataset,
    locale: Locale = Locale.getDefault()
) {
    var expanded by remember(segment.lineId, segment.fromStationId, segment.toStationId) {
        mutableStateOf(false)
    }
    val intermediateStops = if (segment.stops.size > 2) {
        segment.stops.subList(1, segment.stops.size - 1)
    } else {
        emptyList()
    }
    val totalStopSteps = (segment.stops.size - 1).coerceAtLeast(1)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .drawBehind {
                val dotCenterPx = (TimelineLeftColumnWidth + TimelineDotSize / 2).toPx()
                val barWidthPx = TimelineBarWidth.toPx()
                val barX = dotCenterPx - barWidthPx / 2f
                val radius = 3.dp.toPx()
                drawRoundRect(
                    color = lineColor,
                    topLeft = Offset(barX, 0f),
                    size = Size(barWidthPx, size.height),
                    cornerRadius = CornerRadius(radius, radius)
                )
            }
    ) {
        Box(
            modifier = Modifier.width(TimelineLeftColumnWidth),
            contentAlignment = Alignment.TopStart
        ) {
            if (intermediateStops.isNotEmpty()) {
                SegmentStopsToggleButton(
                    stopCount = totalStopSteps,
                    intermediateCount = intermediateStops.size,
                    expanded = expanded,
                    onToggle = { expanded = !expanded }
                )
            }
        }
        Spacer(Modifier.width(TimelineDotSize + TimelineContentGap))
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (segment.lineCode.isNotEmpty()) {
                        Surface(
                            color = lineColor,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = segment.lineCode,
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = dataset.getLineName(segment.lineId, locale),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = SlateText
                    )
                }
                Spacer(Modifier.height(2.dp))
                val rideText = stringResource(R.string.segment_ride_km, segment.minutes, segment.km)
                val localizedDirHint = dataset.getLineDirHint(segment.lineId, locale)
                val subSep = if (TransitLocale.isJapanese(locale)) "・" else " · "
                val subText = if (localizedDirHint.isNotEmpty()) {
                    "$localizedDirHint$subSep$rideText"
                } else {
                    rideText
                }
                Text(
                    text = subText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = SlateMuted
                )

                if (intermediateStops.isNotEmpty()) {
                    val bulletPrefix = if (TransitLocale.isJapanese(locale)) "・" else "• "
                    AnimatedVisibility(visible = expanded) {
                        Column(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFF8FAFC))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            intermediateStops.forEach { stop ->
                                Text(
                                    text = "$bulletPrefix${dataset.getStationName(stop.stationId, locale)}",
                                    fontSize = 11.sp,
                                    color = SlateMuted
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.segment_direct),
                        fontSize = 11.sp,
                        color = SlateMuted
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            SegmentFareColumn(segment = segment, dataset = dataset, locale = locale)
        }
    }
}

@Composable
private fun SegmentStopsToggleButton(
    stopCount: Int,
    intermediateCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val actionCd = stringResource(
        if (expanded) R.string.cd_segment_stops_collapse else R.string.cd_segment_stops_expand,
        stopCount,
        intermediateCount
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 4.dp)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .semantics {
                role = Role.Button
                contentDescription = actionCd
            }
    ) {
        Surface(
            color = if (expanded) ToeiGreenLight else Color(0xFFF1F5F9),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
                width = 1.dp,
                color = if (expanded) ToeiGreen else SlateBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp)
                .clearAndSetSemantics {}
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 3.dp, vertical = 4.dp)
            ) {
                Text(
                    text = stringResource(R.string.segment_stops_short, stopCount),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (expanded) ToeiGreenDark else Color(0xFF334155),
                    lineHeight = 12.sp,
                    maxLines = 2,
                    textAlign = TextAlign.Center
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = if (expanded) ToeiGreenDark else SlateMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun SegmentFareColumn(
    segment: RouteSegment,
    dataset: TransitDataset,
    locale: Locale
) {
    Column(horizontalAlignment = Alignment.End) {
        val isPassZero = segment.fare == 0 && segment.isCommuterPassApplied
        val isFreeHighlight = segment.fare == 0 && (segment.isPassCoveredFree || !segment.isThroughFare)
        val priceText = when {
            segment.isThroughFare && (segment.isPassCoveredFree || isPassZero) ->
                stringResource(R.string.fare_free)
            segment.isThroughFare -> stringResource(R.string.fare_through)
            else -> stringResource(R.string.fare_yen, segment.fare)
        }

        when {
            isPassZero -> {
                Surface(
                    color = Color(0xFFE0F2FE),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = priceText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        color = AccentBlue,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            isFreeHighlight -> {
                Surface(
                    color = ToeiGreenLight,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = priceText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        color = ToeiGreenDark,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            else -> {
                Text(
                    text = priceText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    color = SlateText
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = localizedFareLabel(segment, dataset, locale),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (segment.isCommuterPassApplied) AccentBlue else SlateMuted
        )
        if (segment.isApproxFare) {
            Spacer(Modifier.height(3.dp))
            SegmentFareNoticeBadge(
                text = stringResource(R.string.segment_badge_approx),
                containerColor = Color(0xFFFFEDD5),
                borderColor = Color(0xFFFDBA74),
                textColor = Color(0xFF9A3412)
            )
        }
        if (segment.requiresExpressSurcharge) {
            Spacer(Modifier.height(3.dp))
            SegmentFareNoticeBadge(
                text = stringResource(R.string.segment_badge_shinkansen_surcharge),
                containerColor = Color(0xFFE0F2FE),
                borderColor = Color(0xFF7DD3FC),
                textColor = Color(0xFF075985)
            )
        }
    }
}

@Composable
private fun SegmentFareNoticeBadge(
    text: String,
    containerColor: Color,
    borderColor: Color,
    textColor: Color
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = text,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun localizedFareLabel(
    segment: RouteSegment,
    dataset: TransitDataset,
    locale: Locale
): String {
    val opName = dataset.getOperatorName(segment.operatorId, locale)
    return when (segment.fareLabelType) {
        FareLabelType.TOEI_FREE_PASS -> stringResource(R.string.fare_label_toei_free)
        FareLabelType.COMMUTER_PASS -> stringResource(R.string.fare_label_commuter)
        FareLabelType.COMMUTER_OUT_OF_RANGE -> stringResource(
            R.string.fare_label_commuter_out,
            opName,
            segment.fareLabelKm
        )
        FareLabelType.THROUGH_FARE -> stringResource(R.string.fare_label_through, opName)
        FareLabelType.COMMUTER_THROUGH_FARE -> stringResource(
            R.string.fare_label_commuter_through,
            opName
        )
        FareLabelType.OPERATOR_DISTANCE -> stringResource(
            R.string.fare_label_operator_distance,
            opName,
            segment.fareLabelKm
        )
        FareLabelType.OPERATOR_FLAT -> opName
    }
}
