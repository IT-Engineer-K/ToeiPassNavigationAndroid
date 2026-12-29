package com.konju.toeipassnavi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.regex.Pattern
import javax.xml.parsers.DocumentBuilderFactory

class I18nStringsValidationTest {

    companion object {
        private val NON_TRANSLATABLE_KEYS = setOf(
            "header_title",
            "remove_ads_default_price"
        )

        private val EXPECTED_82_DIRS = listOf(
            "values", "values-ja",
            "values-zh-rCN", "values-zh-rTW", "values-zh-rHK",
            "values-cs", "values-de", "values-es", "values-fr", "values-hi",
            "values-hu", "values-id", "values-ko", "values-ms", "values-pt",
            "values-ro", "values-ru", "values-tl", "values-tr", "values-uk", "values-vi",
            "values-it", "values-nl", "values-pl", "values-da", "values-fi", "values-nb", "values-sv",
            "values-el", "values-sk", "values-sl", "values-hr", "values-sr", "values-bg", "values-ca",
            "values-et", "values-lv", "values-lt", "values-is", "values-sq", "values-mk", "values-be",
            "values-eu", "values-gl", "values-th", "values-fil", "values-my", "values-km", "values-lo",
            "values-mn", "values-pt-rBR", "values-pt-rPT", "values-b+es+419", "values-es-rES",
            "values-es-rUS", "values-fr-rCA", "values-en-rGB",
            "values-ar", "values-iw", "values-fa", "values-ur",
            "values-bn", "values-ta", "values-te", "values-mr", "values-gu",
            "values-kn", "values-ml", "values-pa", "values-si", "values-ne",
            "values-az", "values-hy", "values-ka", "values-kk", "values-ky",
            "values-af", "values-am", "values-sw", "values-zu",
            "values-rm", "values-in"
        )

        private val PLACEHOLDER_PATTERN = Pattern.compile("%(?:\\d+\\$)?[\\d.]*[sdf]")
        private val HALF_WIDTH_KANA_PATTERN = Pattern.compile("[\\uFF61-\\uFF9F]")

        // Keys that are intentionally identical to English (e.g. brand name)
        private val ENGLISH_ALLOW_SAME_KEYS = setOf("app_name")

        // Keys checked for English leakage across major non-English languages
        private val LEAK_CHECK_KEYS = listOf(
            "header_badge_toei",
            "header_badge_standard",
            "btn_search_routes",
            "option_accessible_transfer",
            "option_toei_bus",
            "btn_privacy_policy",
            "btn_tokushoho",
            "settings_sheet_title",
            "commuter_sheet_title",
            "language_section_title"
        )
    }

    @Test
    fun requiredLocaleDirectoriesExist_andLegacyFoldersAbsent() {
        val resDir = resolveResDir()
        assertFalse("values-en must not exist when values/ is English default", File(resDir, "values-en").exists())
        assertFalse("Legacy values-zh must not exist", File(resDir, "values-zh").exists())
        assertFalse("Use values-iw instead of values-he", File(resDir, "values-he").exists())
        assertFalse("Use values-b+es+419 instead of values-es-r419", File(resDir, "values-es-r419").exists())

        for (dirName in EXPECTED_82_DIRS) {
            val f = File(resDir, "$dirName/strings.xml")
            assertTrue("Missing $dirName/strings.xml", f.isFile)
        }
        val resProps = File(resDir, "resources.properties")
        assertTrue("Missing res/resources.properties for unqualifiedResLocale", resProps.isFile)
    }

    @Test
    fun defaultValuesIsEnglish_andNuanceFixesApplied() {
        val resDir = resolveResDir()
        val enMap = parseStrings(File(resDir, "values/strings.xml"), includeNonTranslatable = true)
        assertEquals("ToeiPassNavi", enMap["app_name"])
        assertEquals("Add via station", enMap["btn_add_via"])
        assertEquals("Select Via Station", enMap["picker_via_title"])
        assertEquals("Accessible Transfer", enMap["option_accessible_transfer"])
        assertEquals("Legal Notice (Japan)", enMap["btn_tokushoho"])
        assertFalse("Default values/ must not contain stopover", enMap.values.any { it.contains("stopover", ignoreCase = true) })

        val koMap = parseStrings(File(resDir, "values-ko/strings.xml"), includeNonTranslatable = false)
        assertFalse("KO must not use direct translation '여유 환승'", koMap["option_accessible_transfer"] == "여유 환승")
        assertTrue("KO tokushoho must clarify legal notice/Japan", koMap["btn_tokushoho"]!!.contains("일본") || koMap["btn_tokushoho"]!!.contains("법적"))

        val zhCnMap = parseStrings(File(resDir, "values-zh-rCN/strings.xml"), includeNonTranslatable = false)
        assertFalse("zh-rCN must not contain 东京Metro", zhCnMap["header_subtitle"]!!.contains("Metro"))
        assertFalse("zh-rCN must not use Japanese loanword 定期券", zhCnMap.values.any { it.contains("定期券") })

        val zhTwMap = parseStrings(File(resDir, "values-zh-rTW/strings.xml"), includeNonTranslatable = false)
        assertFalse("zh-rTW must not contain 東京Metro", zhTwMap["header_subtitle"]!!.contains("Metro"))
        assertFalse("zh-rTW must not use Japanese 定期券", zhTwMap.values.any { it.contains("定期券") })
    }

    @Test
    fun allLanguagesStringsXml_passStructurePlaceholdersScriptsAndLeakageChecks() {
        val resDir = resolveResDir()
        val baseFile = File(resDir, "values/strings.xml")
        val baseAll = parseStrings(baseFile, includeNonTranslatable = true)
        val baseTranslatable = parseStrings(baseFile, includeNonTranslatable = false)

        for (nonTrans in NON_TRANSLATABLE_KEYS) {
            assertTrue("Expected $nonTrans in base strings.xml", baseAll.containsKey(nonTrans))
            assertFalse("$nonTrans must have translatable=\"false\"", baseTranslatable.containsKey(nonTrans))
        }

        val valuesDirs = resDir.listFiles { f ->
            f.isDirectory && f.name.startsWith("values") && f.name != "values-night"
        }?.toList().orEmpty()
        assertTrue("Expected >= 82 values* directories, got ${valuesDirs.size}", valuesDirs.size >= 82)

        val basePlaceholders = baseTranslatable.mapValues { (_, v) -> extractPlaceholders(v) }

        for (dir in valuesDirs) {
            val stringsFile = File(dir, "strings.xml")
            assertTrue("Missing strings.xml in ${dir.name}", stringsFile.isFile)

            val rawXml = String(Files.readAllBytes(stringsFile.toPath()), StandardCharsets.UTF_8)
            assertFalse("Stray period after </string> in ${dir.name}",
                Pattern.compile("</string>\\s*\\.").matcher(rawXml).find())

            val isBase = dir.name == "values"
            val map = parseStrings(stringsFile, includeNonTranslatable = isBase)
            if (!isBase) {
                for (nonTrans in NON_TRANSLATABLE_KEYS) {
                    assertFalse("Non-translatable key $nonTrans must not be duplicated in ${dir.name}",
                        map.containsKey(nonTrans))
                }
                assertEquals("Key mismatch in ${dir.name}", baseTranslatable.keys, map.keys)
            }

            for ((key, value) in map) {
                assertFalse("Empty value for $key in ${dir.name}", value.trim().isEmpty())
                if (key == "tab_express_surcharge_suffix") {
                    assertEquals("Trailing whitespace for $key in ${dir.name}", value.trimEnd(), value)
                } else {
                    assertEquals("Leading/trailing whitespace for $key in ${dir.name}", value.trim(), value)
                }
                assertFalse("Half-width katakana not allowed for $key in ${dir.name}",
                    HALF_WIDTH_KANA_PATTERN.matcher(value).find())
                assertFalse("Unicode emoji not allowed in strings.xml ($key in ${dir.name}): $value",
                    containsEmoji(value))
                if (!isBase && key in basePlaceholders) {
                    assertEquals(
                        "Placeholder mismatch for $key in ${dir.name}",
                        basePlaceholders[key],
                        extractPlaceholders(value)
                    )
                }
            }
        }

        // Indonesian legacy/modern consistency
        val idMap = parseStrings(File(resDir, "values-id/strings.xml"), includeNonTranslatable = false)
        val inMap = parseStrings(File(resDir, "values-in/strings.xml"), includeNonTranslatable = false)
        assertEquals("values-in must match values-id", idMap, inMap)

        // RTL must not contain Japanese full-width nakaguro
        for (rtlDir in listOf("values-ar", "values-iw", "values-fa", "values-ur")) {
            val rtlMap = parseStrings(File(resDir, "$rtlDir/strings.xml"), includeNonTranslatable = false)
            for ((k, v) in rtlMap) {
                assertFalse("Japanese nakaguro not allowed in RTL $rtlDir key $k", v.contains("・"))
            }
        }

        // Chinese Simplified vs Traditional cross-script check (strictly differing characters only)
        val strictTradInCn = "鎖設預體圖編顯記備錄牆畫顏選擇對齊縮動確認讀僅條項刪寫換復單標籤點點擊線邊隱鐘導雙調類樣視覺車鐵轉價費達時歷啟關購廣語隱權條數國鐵"
        val strictSimpInTw = "锁设预体图编显记备录墙画颜选择对齐缩动确认读仅条项删写换复单标签点点击线边隐钟导双调类样视觉车铁转价费达时历启关购广语隐权条数国铁"

        val cnMap = parseStrings(File(resDir, "values-zh-rCN/strings.xml"), includeNonTranslatable = false)
        for ((k, v) in cnMap) {
            for (c in v) {
                assertFalse("Traditional char '$c' found in zh-rCN key $k: $v", strictTradInCn.indexOf(c) >= 0)
            }
        }
        for (tradDir in listOf("values-zh-rTW", "values-zh-rHK")) {
            val tradMap = parseStrings(File(resDir, "$tradDir/strings.xml"), includeNonTranslatable = false)
            for ((k, v) in tradMap) {
                for (c in v) {
                    assertFalse("Simplified char '$c' found in $tradDir key $k: $v", strictSimpInTw.indexOf(c) >= 0)
                }
            }
        }

        // Check major non-English languages do not leak raw English
        for (dir in valuesDirs) {
            if (dir.name == "values" || dir.name.startsWith("values-en")) continue
            val map = parseStrings(File(dir, "strings.xml"), includeNonTranslatable = false)
            for (key in LEAK_CHECK_KEYS) {
                if (key in ENGLISH_ALLOW_SAME_KEYS) continue
                assertFalse(
                    "English leakage for $key in ${dir.name}: ${map[key]}",
                    baseTranslatable[key].equals(map[key], ignoreCase = true)
                )
            }
        }
    }

    private fun containsEmoji(text: String): Boolean {
        return text.codePoints().anyMatch { cp ->
            cp in 0x1F000..0x1FFFF || cp in 0x2600..0x27BF
        }
    }

    private fun extractPlaceholders(value: String): List<String> {
        val m = PLACEHOLDER_PATTERN.matcher(value)
        val list = mutableListOf<String>()
        while (m.find()) {
            list.add(m.group())
        }
        return list.sorted()
    }

    private fun parseStrings(stringsFile: File, includeNonTranslatable: Boolean): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stringsFile)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            val name = e.getAttribute("name")
            assertFalse("Duplicate key $name in ${stringsFile.parentFile?.name}", map.containsKey(name))
            if (includeNonTranslatable || e.getAttribute("translatable") != "false") {
                map[name] = e.textContent
            }
        }
        return map
    }

    private fun resolveResDir(): File {
        val fromApp = File("src/main/res")
        if (fromApp.isDirectory) return fromApp
        val fromRoot = File("app/src/main/res")
        if (fromRoot.isDirectory) return fromRoot
        throw IllegalStateException("Could not locate src/main/res")
    }
}
