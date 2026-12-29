package com.konju.toeipassnavi.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.ui.theme.SlateMuted
import com.konju.toeipassnavi.ui.theme.SlateText
import com.konju.toeipassnavi.ui.theme.ToeiGreen
import java.util.Locale

internal data class SupportedLanguageItem(
    val tag: String,
    val nativeLabel: String,
    val englishName: String
)

private val SUPPORTED_LANGUAGE_ITEMS: List<SupportedLanguageItem> = listOf(
    "en" to "English",
    "en-GB" to "English (UK)",
    "ja" to "Japanese",
    "zh-CN" to "Chinese (Simplified)",
    "zh-TW" to "Chinese (Traditional, TW)",
    "zh-HK" to "Chinese (Traditional, HK)",
    "ko" to "Korean",
    "af" to "Afrikaans",
    "am" to "Amharic",
    "ar" to "Arabic",
    "az" to "Azerbaijani",
    "be" to "Belarusian",
    "bg" to "Bulgarian",
    "bn" to "Bengali",
    "ca" to "Catalan",
    "cs" to "Czech",
    "da" to "Danish",
    "de" to "German",
    "el" to "Greek",
    "es" to "Spanish",
    "es-419" to "Spanish (Latin America)",
    "es-ES" to "Spanish (Spain)",
    "es-US" to "Spanish (US)",
    "et" to "Estonian",
    "eu" to "Basque",
    "fa" to "Persian",
    "fil" to "Filipino",
    "fi" to "Finnish",
    "fr" to "French",
    "fr-CA" to "French (Canada)",
    "gl" to "Galician",
    "gu" to "Gujarati",
    "hi" to "Hindi",
    "hr" to "Croatian",
    "hu" to "Hungarian",
    "hy" to "Armenian",
    "id" to "Indonesian",
    "is" to "Icelandic",
    "it" to "Italian",
    "iw" to "Hebrew",
    "ka" to "Georgian",
    "kk" to "Kazakh",
    "km" to "Khmer",
    "kn" to "Kannada",
    "ky" to "Kyrgyz",
    "lo" to "Lao",
    "lt" to "Lithuanian",
    "lv" to "Latvian",
    "mk" to "Macedonian",
    "ml" to "Malayalam",
    "mn" to "Mongolian",
    "mr" to "Marathi",
    "ms" to "Malay",
    "my" to "Burmese",
    "nb" to "Norwegian Bokmål",
    "ne" to "Nepali",
    "nl" to "Dutch",
    "pa" to "Punjabi",
    "pl" to "Polish",
    "pt" to "Portuguese",
    "pt-BR" to "Portuguese (Brazil)",
    "pt-PT" to "Portuguese (Portugal)",
    "rm" to "Romansh",
    "ro" to "Romanian",
    "ru" to "Russian",
    "si" to "Sinhala",
    "sk" to "Slovak",
    "sl" to "Slovenian",
    "sq" to "Albanian",
    "sr" to "Serbian",
    "sv" to "Swedish",
    "sw" to "Swahili",
    "ta" to "Tamil",
    "te" to "Telugu",
    "th" to "Thai",
    "tl" to "Tagalog",
    "tr" to "Turkish",
    "uk" to "Ukrainian",
    "ur" to "Urdu",
    "vi" to "Vietnamese",
    "zu" to "Zulu"
).map { (tag, enName) ->
    val loc = Locale.forLanguageTag(tag)
    val autonym = loc.getDisplayName(loc).replaceFirstChar {
        if (it.isLowerCase()) it.titlecase(loc) else it.toString()
    }
    SupportedLanguageItem(tag = tag, nativeLabel = autonym.ifBlank { enName }, englishName = enName)
}

@Composable
internal fun LanguagePickerDialog(
    currentTags: String,
    onSelectTag: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) {
            SUPPORTED_LANGUAGE_ITEMS
        } else {
            SUPPORTED_LANGUAGE_ITEMS.filter {
                it.nativeLabel.lowercase(Locale.ROOT).contains(q) ||
                    it.englishName.lowercase(Locale.ROOT).contains(q) ||
                    it.tag.lowercase(Locale.ROOT).contains(q)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text(
                text = stringResource(R.string.language_picker_title),
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                color = SlateText
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(stringResource(R.string.language_search_placeholder), fontSize = 13.sp)
                    },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    item(key = "system_default") {
                        val isSystem = currentTags.isBlank()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectTag(null)
                                    onDismiss()
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.language_system_default),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSystem) ToeiGreen else SlateText
                            )
                            if (isSystem) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = ToeiGreen)
                            }
                        }
                        HorizontalDivider(color = Color(0xFFF1F5F9))
                    }
                    items(filtered, key = { it.tag }) { item ->
                        val selected = currentTags.split(",").any {
                            it.trim().equals(item.tag, ignoreCase = true)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectTag(item.tag)
                                    onDismiss()
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.nativeLabel,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) ToeiGreen else SlateText
                                )
                                Text(
                                    text = "${item.englishName} (${item.tag})",
                                    fontSize = 11.sp,
                                    color = SlateMuted
                                )
                            }
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = ToeiGreen)
                            }
                        }
                        HorizontalDivider(color = Color(0xFFF1F5F9))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_close), fontWeight = FontWeight.Bold)
            }
        }
    )
}
