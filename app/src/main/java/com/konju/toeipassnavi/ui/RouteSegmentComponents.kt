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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.FareLabelType
import com.konju.toeipassnavi.engine.RouteSegment
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.ui.theme.AccentBlue
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .drawBehind {
                val barX = 51.dp.toPx()
                val barWidth = 5.dp.toPx()
                val radius = 3.dp.toPx()
                drawRoundRect(
                    color = lineColor,
                    topLeft = Offset(barX, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = CornerRadius(radius, radius)
                )
            }
    ) {
        Spacer(Modifier.width(70.dp))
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
                val subText = if (localizedDirHint.isNotEmpty()) {
                    "$localizedDirHint・$rideText"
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
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = Color(0xFFF1F5F9),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable { expanded = !expanded }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = SlateMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = stringResource(
                                    R.string.segment_stops_count,
                                    segment.stops.size - 1,
                                    intermediateStops.size
                                ),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF334155)
                            )
                        }
                    }

                    AnimatedVisibility(visible = expanded) {
                        Column(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFF8FAFC))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            intermediateStops.forEach { stop ->
                                Text(
                                    text = "・${dataset.getStationName(stop.stationId, locale)}",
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
