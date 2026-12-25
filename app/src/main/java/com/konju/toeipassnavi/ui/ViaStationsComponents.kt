package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.engine.RouteHistoryCodec
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.ToeiGreenBorder
import com.konju.toeipassnavi.ui.theme.ToeiGreenDark
import java.util.Locale

@Composable
fun ViaStationsSection(
    viaStationIds: List<String>,
    dataset: TransitDataset?,
    locale: Locale,
    onPickVia: (Int) -> Unit,
    onAddVia: () -> Unit,
    onRemoveVia: (Int) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        viaStationIds.forEachIndexed { idx, stationId ->
            val stationName = dataset?.getStationName(stationId, locale) ?: stationId
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.label_via, idx + 1),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(42.dp)
                )
                StationSelectorBox(
                    stationName = stationName,
                    modifier = Modifier.weight(1f),
                    onClick = { onPickVia(idx) }
                )
                IconButton(
                    onClick = { onRemoveVia(idx) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_remove_via),
                        tint = SlateMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (viaStationIds.size < RouteHistoryCodec.MAX_VIA_STATIONS) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Spacer(Modifier.width(50.dp))
                OutlinedButton(
                    onClick = onAddVia,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp),
                    border = BorderStroke(1.dp, ToeiGreenBorder)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = ToeiGreenDark,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.btn_add_via),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = ToeiGreenDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
