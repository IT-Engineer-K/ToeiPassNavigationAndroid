package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.delay.DelayVoteStatus
import com.konju.toeipassnavi.engine.PassMode
import com.konju.toeipassnavi.engine.TimeMode
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import com.konju.toeipassnavi.ui.theme.ToeiGreenBorder
import com.konju.toeipassnavi.ui.theme.ToeiGreenDark
import com.konju.toeipassnavi.ui.theme.ToeiGreenLight
import java.util.Locale

@Composable
fun SearchResultPage(
    state: ToeiPassUiState,
    locale: Locale,
    onBackToInput: () -> Unit,
    onSelectRouteTab: (Int) -> Unit,
    onSubmitDelayVote: (String, DelayVoteStatus) -> Unit
) {
    ResultsBackBar(
        state = state,
        locale = locale,
        onBackToInput = onBackToInput
    )

    if (state.isSearching) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = ToeiGreen, modifier = Modifier.size(28.dp))
        }
    } else if (state.searchedFromStationId == state.searchedToStationId) {
        EmptyMessageCard(stringResource(R.string.empty_same_station))
    } else if (state.routes.isEmpty()) {
        EmptyMessageCard(stringResource(R.string.empty_no_routes))
    } else {
        RouteTabsRow(
            routes = state.routes,
            activeIndex = state.activeRouteIndex,
            onSelectTab = onSelectRouteTab
        )

        val activeRoute = state.activeRoute
        val dataset = state.dataset
        if (activeRoute != null && dataset != null) {
            RouteDetailCard(
                route = activeRoute,
                dataset = dataset,
                locale = locale,
                isDelayVoteConfigured = state.isDelayVoteConfigured,
                delayStatusByLine = state.delayStatusByLine,
                delayCooldownMinutesByLine = state.delayCooldownMinutesByLine,
                votingLineIds = state.votingLineIds,
                onSubmitDelayVote = onSubmitDelayVote
            )
        }
    }
}

@Composable
fun ResultsBackBar(
    state: ToeiPassUiState,
    locale: Locale,
    onBackToInput: () -> Unit
) {
    val dataset = state.dataset
    val fromName = dataset?.getStationName(state.searchedFromStationId, locale) ?: state.searchedFromStationId
    val toName = dataset?.getStationName(state.searchedToStationId, locale) ?: state.searchedToStationId
    val summaryText = if (state.searchedViaStationIds.isNotEmpty()) {
        val viaNames = state.searchedViaStationIds.joinToString("・") { id ->
            dataset?.getStationName(id, locale) ?: id
        }
        stringResource(R.string.via_summary_format, fromName, viaNames, toName)
    } else {
        stringResource(R.string.route_depart_arrive, fromName, toName)
    }

    val timeSuffix = stringResource(
        if (state.timeMode == TimeMode.ARRIVAL) {
            R.string.results_meta_time_arr_suffix
        } else {
            R.string.results_meta_time_dep_suffix
        }
    )
    val timeText = stringResource(R.string.results_condition_meta_time, state.formattedTime, timeSuffix)
    val passLabel = stringResource(
        when (state.passMode) {
            PassMode.TOEI_FREE_PASS -> R.string.pass_mode_toei
            PassMode.TOKYO_SUBWAY_TICKET -> R.string.pass_mode_tst
            PassMode.NONE -> R.string.pass_mode_none
        }
    )
    val metaParts = buildList {
        add(timeText)
        add(passLabel)
        if (state.accessibleTransfer) add(stringResource(R.string.option_accessible_transfer))
        if (state.includeToeiBus) add(stringResource(R.string.option_toei_bus))
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, SlateBorder),
        shadowElevation = 1.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            OutlinedButton(
                onClick = onBackToInput,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(38.dp),
                border = BorderStroke(1.dp, ToeiGreenBorder),
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                    containerColor = ToeiGreenLight,
                    contentColor = ToeiGreenDark
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.btn_back_to_search),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SlateText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = metaParts.joinToString(" ・ "),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyMessageCard(message: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Text(
            text = message,
            color = SlateMuted,
            fontSize = 14.sp,
            modifier = Modifier.padding(20.dp)
        )
    }
}
