package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import com.konju.toeipassnavi.engine.RouteSortOption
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
    onBackToList: () -> Unit = {},
    onSelectSortOption: (RouteSortOption) -> Unit = {},
    onSelectRouteTab: (Int) -> Unit,
    onSubmitDelayVote: (String, DelayVoteStatus) -> Unit
) {
    ResultsBackBar(
        state = state,
        locale = locale,
        onBackToInput = onBackToInput,
        onBackToList = onBackToList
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
        val dataset = state.dataset
        if (state.resultViewMode == ResultViewMode.LIST) {
            if (dataset != null) {
                RouteListSection(
                    routes = state.routes,
                    dataset = dataset,
                    locale = locale,
                    sortOption = state.sortOption,
                    isDelayVoteConfigured = state.isDelayVoteConfigured,
                    delayStatusByLine = state.delayStatusByLine,
                    onSelectSortOption = onSelectSortOption,
                    onSelectRoute = onSelectRouteTab
                )
            }
        } else {
            val activeRoute = state.activeRoute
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
}

@Composable
fun ResultsBackBar(
    state: ToeiPassUiState,
    locale: Locale,
    onBackToInput: () -> Unit,
    onBackToList: () -> Unit = {}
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
            PassMode.NONE -> R.string.pass_mode_none
        }
    )
    val metaParts = buildList {
        add(timeText)
        add(passLabel)
        if (state.accessibleTransfer) add(stringResource(R.string.option_accessible_transfer))
        if (state.includeToeiBus) add(stringResource(R.string.option_toei_bus))
    }

    val isDetailBack = state.resultViewMode == ResultViewMode.DETAIL && state.routes.isNotEmpty()
    val backLabel = stringResource(
        if (isDetailBack) R.string.btn_back_to_route_list else R.string.btn_back_to_search
    )
    val onBackAction = if (isDetailBack) onBackToList else onBackToInput

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, SlateBorder),
        shadowElevation = 1.dp
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isVeryNarrow = maxWidth < 336.dp
            if (isVeryNarrow) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    ResultsBackButton(
                        label = backLabel,
                        onClick = onBackAction
                    )
                    ResultsConditionSummary(
                        summaryText = summaryText,
                        metaText = metaParts.joinToString(" ・ ")
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    ResultsBackButton(
                        label = backLabel,
                        onClick = onBackAction,
                        modifier = Modifier.widthIn(max = 160.dp)
                    )
                    ResultsConditionSummary(
                        summaryText = summaryText,
                        metaText = metaParts.joinToString(" ・ "),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ResultsBackButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = modifier.heightIn(min = 48.dp),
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
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ResultsConditionSummary(
    summaryText: String,
    metaText: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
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
            text = metaText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
