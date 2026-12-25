package com.konju.toeipassnavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.ui.theme.SlateBorder
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import com.konju.toeipassnavi.ui.theme.ToeiGreenBorder
import com.konju.toeipassnavi.ui.theme.ToeiGreenDark
import com.konju.toeipassnavi.ui.theme.ToeiGreenLight
import io.github.itengineerk.ads.compose.AdaptiveBannerWithHouseFallback
import io.github.itengineerk.ads.core.AdManager
import io.github.itengineerk.ads.house.HouseAdController
import io.github.itengineerk.ads.house.HouseAdCooldownTracker
import io.github.itengineerk.ads.house.HouseAdFormat
import io.github.itengineerk.ads.house.HouseAdItem
import java.util.Locale

/**
 * 画面下部に配置するアダプティブバナー広告（AdMob プライマリ＋`:ads-house-catalog` 自社広告フォールバック）。
 * 課金解除済み (isAdFree == true) または同意未取得時は呼び出し元で描画をスキップする。
 */
@Composable
fun AdBannerBar(
    adManager: AdManager?,
    houseAdController: HouseAdController?,
    cooldownTracker: HouseAdCooldownTracker?,
    locale: Locale,
    onOpenRemoveAds: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (adManager == null || houseAdController == null) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color.White,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ToeiGreenLight,
                    border = BorderStroke(1.dp, ToeiGreenBorder),
                    onClick = onOpenRemoveAds
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            Icons.Default.Block,
                            contentDescription = null,
                            tint = ToeiGreenDark,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.remove_ads_banner_cta),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = ToeiGreenDark
                        )
                    }
                }
            }
            AdaptiveBannerWithHouseFallback(
                adManager = adManager,
                adUnitId = BuildConfig.ADMOB_BANNER_AD_UNIT_ID,
                houseAdController = houseAdController,
                modifier = Modifier.fillMaxWidth(),
                cooldownTracker = cooldownTracker,
                houseAdFormat = HouseAdFormat.BANNER,
                locale = locale,
                houseContent = { item, _ ->
                    ToeiHouseBannerContent(item = item)
                }
            )
        }
    }
}

@Composable
private fun ToeiHouseBannerContent(item: HouseAdItem) {
    val descriptionText = buildString {
        if (item.badgeText.isNotBlank()) {
            append(item.badgeText)
            append(": ")
        }
        append(item.title)
        if (item.description.isNotBlank()) {
            append(". ")
            append(item.description)
        }
    }

    Surface(
        color = Color(0xFFF8FAFC),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .defaultMinSize(minHeight = 52.dp)
            .border(1.dp, SlateBorder, RoundedCornerShape(8.dp))
            .semantics {
                role = Role.Button
                contentDescription = descriptionText
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (item.iconResId != 0) {
                Image(
                    painter = painterResource(id = item.iconResId),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (item.badgeText.isNotBlank()) {
                        Text(
                            text = item.badgeText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = ToeiGreenDark,
                            modifier = Modifier
                                .background(ToeiGreenLight, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = item.title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlateText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (item.description.isNotBlank()) {
                    Text(
                        text = item.description,
                        fontSize = 11.sp,
                        color = SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (item.ctaText.isNotBlank()) {
                Text(
                    text = item.ctaText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier
                        .background(ToeiGreen, RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}
