package com.konju.toeipassnavi.engine

import java.text.Normalizer
import java.util.Locale

internal data class IndexedStation(
    val station: Station,
    val originalIndex: Int,
    val regionTier: Int,
    val nameLength: Int,
    val normName: String,
    val baseName: String,
    val normNames: List<String>,
    val baseNames: List<String>,
    val kanaTokens: List<String>,
    val normKana: String,
    val normArea: String,
    val normAreas: List<String>
) {
    companion object {
        fun from(station: Station, originalIndex: Int): IndexedStation {
            val normName = StationSearchMatcher.normalize(station.name)
            val baseName = StationSearchMatcher.normalize(StationSearchMatcher.stripParen(station.name))
            val normNames = station.names.values.map { StationSearchMatcher.normalize(it) }.filter { it.isNotEmpty() }
            val baseNames = station.names.values
                .map { StationSearchMatcher.normalize(StationSearchMatcher.stripParen(it)) }
                .filter { it.isNotEmpty() }
            val normKana = StationSearchMatcher.normalize(station.kana)
            val kanaTokens = if (normKana.isEmpty()) emptyList() else normKana.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val normArea = StationSearchMatcher.normalize(station.area)
            val normAreas = station.areas.values.map { StationSearchMatcher.normalize(it) }.filter { it.isNotEmpty() }
            return IndexedStation(
                station = station,
                originalIndex = originalIndex,
                regionTier = StationSearchMatcher.regionTier(station.area),
                nameLength = station.name.length,
                normName = normName,
                baseName = baseName,
                normNames = normNames,
                baseNames = baseNames,
                kanaTokens = kanaTokens,
                normKana = normKana,
                normArea = normArea,
                normAreas = normAreas
            )
        }
    }
}

internal data class ScoredStation(
    val entry: IndexedStation,
    val score: Int
)

/**
 * 駅名・かな・多言語名・エリア名による正規化および地域優先度付きマッチングを行う。
 */
internal object StationSearchMatcher {
    private val parenPattern = Regex("[（(].*?[)）]")
    private val toeiCoreAreas = setOf(
        "東京・銀座・新橋",
        "港・六本木・赤坂",
        "千代田・文京・飯田橋",
        "新宿・中野・杉並",
        "世田谷・渋谷・目黒",
        "品川・五反田・目黒",
        "上野・浅草・押上・江東",
        "湾岸・豊洲・お台場",
        "池袋・板橋・練馬・北",
        "多摩・中央線・京王線"
    )
    private val tokyoAreas = setOf("東京23区", "東京都", "東京・多摩")
    private val kantoAreas = setOf(
        "埼玉", "埼玉県", "神奈川", "神奈川県", "千葉", "千葉県",
        "首都圏近郊", "神奈川・埼玉・千葉", "茨城県", "栃木県", "群馬県"
    )

    fun regionTier(area: String): Int = when (area.trim()) {
        in toeiCoreAreas -> 0
        in tokyoAreas -> 1
        in kantoAreas -> 2
        else -> 3
    }

    fun stripParen(text: String): String =
        parenPattern.replace(text, "").trim()

    fun normalize(text: String): String {
        if (text.isBlank()) return ""
        val nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val sb = StringBuilder(nfkc.length)
        for (ch in nfkc) {
            val mapped = if (ch in '\u30A1'..'\u30F6') {
                (ch.code - 0x60).toChar()
            } else {
                ch
            }
            sb.append(mapped)
        }
        return sb.toString().trim().lowercase(Locale.ROOT)
    }

    fun score(entry: IndexedStation, q: String): Int {
        if (entry.normName == q) return 0
        if (entry.baseName == q) return 1
        if (q in entry.normNames || q in entry.baseNames) return 2
        if (entry.kanaTokens.firstOrNull() == q) return 3
        if (q in entry.kanaTokens) return 4
        if (entry.normName.startsWith(q)) return 5
        if (entry.normNames.any { it.startsWith(q) }) return 6
        if (entry.kanaTokens.firstOrNull()?.startsWith(q) == true) return 7
        if (entry.kanaTokens.any { it.startsWith(q) }) return 8
        if (entry.normName.contains(q)) return 9
        if (entry.normNames.any { it.contains(q) }) return 10
        if (entry.normKana.contains(q)) return 11
        if (entry.normArea.contains(q) || entry.normAreas.any { it.contains(q) }) return 12
        return -1
    }
}
