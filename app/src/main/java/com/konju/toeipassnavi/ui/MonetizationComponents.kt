package com.konju.toeipassnavi.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import androidx.core.os.LocaleListCompat
import com.konju.toeipassnavi.BuildConfig
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.ui.theme.AccentBlue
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

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private data class AppLanguageOption(
    val tag: String,
    val label: String
)

private val APP_LANGUAGES = listOf(
    AppLanguageOption("ja", "日本語"),
    AppLanguageOption("en", "EN"),
    AppLanguageOption("zh-CN", "简"),
    AppLanguageOption("zh-TW", "繁"),
    AppLanguageOption("ko", "한")
)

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

@Composable
fun SettingsAndBillingSheetContent(
    state: ToeiPassUiState,
    onPurchaseRemoveAds: () -> Unit,
    onRestorePurchases: () -> Unit,
    onShowPrivacyOptions: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val currentTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val priceText = state.removeAdsOffer?.formattedPrice
        ?: stringResource(R.string.remove_ads_default_price)
    val isPending = state.entitlement.isPending(BuildConfig.REMOVE_ADS_PRODUCT_ID)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.settings_sheet_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = SlateText
            )
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.btn_close), fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(8.dp))

        // 広告解除買い切りセクション
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (state.entitlement.isAdFree) ToeiGreenLight else Color(0xFFF8FAFC),
            border = BorderStroke(1.dp, if (state.entitlement.isAdFree) ToeiGreenBorder else SlateBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = stringResource(R.string.remove_ads_title),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SlateText
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.remove_ads_desc),
                    fontSize = 12.sp,
                    color = SlateMuted
                )
                Spacer(Modifier.height(10.dp))

                if (state.entitlement.isAdFree) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = ToeiGreenDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.remove_ads_active_badge),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ToeiGreenDark
                        )
                    }
                    if (state.entitlement.isOfflineCached) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.remove_ads_offline_note),
                            fontSize = 11.sp,
                            color = SlateMuted
                        )
                    }
                } else {
                    if (isPending) {
                        Text(
                            text = stringResource(R.string.remove_ads_pending_note),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentBlue
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(
                        onClick = onPurchaseRemoveAds,
                        enabled = !state.isBillingBusy && !isPending,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ToeiGreen)
                    ) {
                        if (state.isBillingBusy) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.remove_ads_buy_btn, priceText),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onRestorePurchases,
                    enabled = !state.isBillingBusy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    Text(
                        text = stringResource(R.string.remove_ads_restore_btn),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlateText
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = SlateBorder)
        Spacer(Modifier.height(14.dp))

        // 表示言語切替
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Language,
                contentDescription = null,
                tint = ToeiGreen,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.language_section_title),
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                color = SlateText
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            APP_LANGUAGES.forEach { option ->
                val selected = isLanguageTagSelected(currentTags, option.tag)
                OutlinedButton(
                    onClick = {
                        AppCompatDelegate.setApplicationLocales(
                            LocaleListCompat.forLanguageTags(option.tag)
                        )
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) ToeiGreen else SlateBorder
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selected) ToeiGreenLight else Color.White,
                        contentColor = if (selected) ToeiGreenDark else SlateText
                    )
                ) {
                    Text(
                        text = option.label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = SlateBorder)
        Spacer(Modifier.height(14.dp))

        // プライバシー・特商法リンク
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.PrivacyTip,
                contentDescription = null,
                tint = SlateMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.legal_section_title),
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                color = SlateText
            )
        }
        Spacer(Modifier.height(8.dp))

        if (state.consentState.isPrivacyOptionsRequired && !state.entitlement.isAdFree) {
            LegalLinkButton(
                label = stringResource(R.string.btn_ad_privacy_options),
                onClick = onShowPrivacyOptions
            )
            Spacer(Modifier.height(6.dp))
        }

        LegalLinkButton(
            label = stringResource(R.string.btn_privacy_policy),
            onClick = { openExternalUrl(context, BuildConfig.PRIVACY_POLICY_URL) }
        )
        Spacer(Modifier.height(6.dp))
        LegalLinkButton(
            label = stringResource(R.string.btn_tokushoho),
            onClick = { openExternalUrl(context, BuildConfig.TOKUSHOHO_URL) }
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.data_source_attribution),
            fontSize = 11.sp,
            color = SlateMuted,
            lineHeight = 16.sp
        )
    }
}

@Composable
private fun LegalLinkButton(
    label: String,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = SlateText,
            modifier = Modifier.weight(1f)
        )
        Icon(
            Icons.Default.OpenInNew,
            contentDescription = null,
            tint = SlateMuted,
            modifier = Modifier.size(16.dp)
        )
    }
}

private fun isLanguageTagSelected(currentTags: String, optionTag: String): Boolean {
    if (currentTags.isBlank()) return false
    return currentTags.split(",").any { it.trim().equals(optionTag, ignoreCase = true) }
}

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
