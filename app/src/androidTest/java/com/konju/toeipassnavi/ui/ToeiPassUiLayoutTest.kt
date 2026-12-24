package com.konju.toeipassnavi.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.konju.toeipassnavi.R
import com.konju.toeipassnavi.delay.DelayLineInfo
import com.konju.toeipassnavi.engine.FareLabelType
import com.konju.toeipassnavi.engine.Operator
import com.konju.toeipassnavi.engine.RouteHistoryEntry
import com.konju.toeipassnavi.engine.RouteSegment
import com.konju.toeipassnavi.engine.Station
import com.konju.toeipassnavi.engine.StopPoint
import com.konju.toeipassnavi.engine.TransitDataset
import com.konju.toeipassnavi.engine.TransitLine
import com.konju.toeipassnavi.ui.theme.ToeiPassTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class ToeiPassUiLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val sampleDataset = TransitDataset(
        updatedAt = "2026-12-21",
        operators = mapOf(
            "JR" to Operator(
                id = "JR",
                name = "JR東日本",
                isFreeWithToeiPass = false,
                badgeColor = "#16A34A",
                flatFare = 209
            )
        ),
        lines = mapOf(
            "JR_CHUO" to TransitLine(
                id = "JR_CHUO",
                name = "JR中央線",
                operatorId = "JR",
                color = "#F97316",
                code = "JC",
                dirHint = "東京・新宿方面"
            )
        ),
        stations = listOf(
            Station(
                id = "musashi_koganei",
                name = "武蔵小金井",
                names = mapOf("en" to "Musashi-Koganei")
            ),
            Station(
                id = "higashi_nakano",
                name = "東中野",
                names = mapOf("en" to "Higashi-Nakano")
            ),
            Station(
                id = "shinjuku",
                name = "新宿",
                names = mapOf("en" to "Shinjuku")
            ),
            Station(
                id = "asakusa",
                name = "浅草",
                names = mapOf("en" to "Asakusa")
            )
        ),
        edges = emptyList()
    )

    @Test
    fun segmentDelayVotePanel_notClipped_atNarrow360dpWidth() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val locale = Locale.getDefault()
        val segment = RouteSegment(
            lineId = "JR_CHUO",
            lineName = "JR中央線",
            lineColor = "#F97316",
            lineCode = "JC",
            dirHint = "東京・新宿方面",
            operatorId = "JR",
            operatorName = "JR東日本",
            isToeiFree = false,
            fromStationId = "musashi_koganei",
            toStationId = "shinjuku",
            minutes = 22,
            km = 16.0,
            stops = listOf(
                StopPoint("musashi_koganei", 0),
                StopPoint("higashi_nakano", 18),
                StopPoint("shinjuku", 22)
            ),
            fare = 209,
            isThroughFare = false,
            fareLabel = "JR東日本 (14.0km)",
            depTime = "18:34",
            arrTime = "18:56",
            fareLabelType = FareLabelType.OPERATOR_DISTANCE,
            fareLabelKm = 14.0
        )

        composeTestRule.setContent {
            ToeiPassTheme {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("segment_container")
                ) {
                    SegmentBarRow(
                        segment = segment,
                        lineColor = Color(0xFFF97316),
                        dataset = sampleDataset,
                        locale = locale,
                        isDelayVoteConfigured = true,
                        delayInfo = DelayLineInfo(delay = 4, normal = 1),
                        cooldownMinutes = 0,
                        isVoting = false,
                        onSubmitDelayVote = { _, _ -> }
                    )
                }
            }
        }

        val badgeText = context.getString(R.string.delay_report_badge, 4)
        val delayBtnText = context.getString(R.string.delay_vote_btn_delay)
        val normalBtnText = context.getString(R.string.delay_vote_btn_normal)
        val disclaimerText = context.getString(R.string.delay_vote_disclaimer)

        val containerNode = composeTestRule.onNodeWithTag("segment_container")
        val disclaimerNode = composeTestRule.onNodeWithText(disclaimerText)

        composeTestRule.onNodeWithText(badgeText).assertIsDisplayed()
        composeTestRule.onNodeWithText(delayBtnText).assertIsDisplayed()
        composeTestRule.onNodeWithText(normalBtnText).assertIsDisplayed()
        disclaimerNode.assertIsDisplayed()

        val containerBounds = containerNode.fetchSemanticsNode().boundsInRoot
        val disclaimerBounds = disclaimerNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "免責文の下端が親コンテナからはみ出し/クリップされています: disclaimer=$disclaimerBounds container=$containerBounds",
            disclaimerBounds.bottom <= containerBounds.bottom + 1f
        )
    }

    @Test
    fun presetSection_displaysHistoryHeadingChipAndClearAction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val locale = Locale.getDefault()
        var selectedPair: Pair<String, String>? = null
        var cleared = false

        composeTestRule.setContent {
            ToeiPassTheme {
                PresetSection(
                    dataset = sampleDataset,
                    searchHistory = listOf(
                        RouteHistoryEntry("shinjuku", "asakusa", 1000L)
                    ),
                    locale = locale,
                    onSelectQuery = { from, to, _ -> selectedPair = from to to },
                    onClearHistory = { cleared = true }
                )
            }
        }

        val headingText = context.getString(R.string.presets_title)
        val clearText = context.getString(R.string.btn_clear_history)
        val expectedChipLabel = "${sampleDataset.getStationName("shinjuku", locale)} → ${sampleDataset.getStationName("asakusa", locale)}"

        composeTestRule.onNodeWithText(headingText).assertIsDisplayed()
        composeTestRule.onNodeWithText(clearText).assertIsDisplayed()
        composeTestRule.onNodeWithText(expectedChipLabel).assertIsDisplayed().performClick()
        assertTrue(selectedPair == ("shinjuku" to "asakusa"))

        composeTestRule.onNodeWithText(clearText).performClick()
        assertTrue(cleared)
    }

    @Test
    fun stationPicker_showsTokyoAtTop_forKanjiAndKatakana() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val locale = Locale.JAPANESE
        val stations = List(80) { idx ->
            Station(
                id = "area_tokyo_$idx",
                name = "駅$idx",
                kana = "えき$idx",
                area = "東京23区"
            )
        } + listOf(
            Station(
                id = "tokyo",
                name = "東京",
                kana = "とうきょう toukyou",
                area = "東京23区",
                names = mapOf("en" to "Tokyo")
            )
        )
        val pickerDataset = TransitDataset(
            updatedAt = "2026-12-24",
            operators = emptyMap(),
            lines = emptyMap(),
            stations = stations,
            edges = emptyList()
        )
        var pickedId: String? = null

        composeTestRule.setContent {
            ToeiPassTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    StationPickerSheetContent(
                        title = context.getString(R.string.picker_from_title),
                        locale = locale,
                        filterStations = { q -> pickerDataset.filterStations(q) },
                        onSelect = { pickedId = it.id }
                    )
                }
            }
        }

        val placeholder = context.getString(R.string.station_search_placeholder)
        composeTestRule.onNodeWithText(placeholder).performTextInput("トウキョウ")
        composeTestRule.waitUntil(timeoutMillis = 3_000) {
            runCatching {
                composeTestRule.onNodeWithText("東京").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeTestRule.onNodeWithText("東京").performClick()
        assertTrue("Expected Tokyo to be selected via Katakana search, got $pickedId", pickedId == "tokyo")
    }

    @Test
    fun resultsBackBar_displaysBackButtonAndViaSummaryAt360dp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val locale = Locale.JAPANESE
        var backed = false
        val uiState = ToeiPassUiState(
            isLoading = false,
            currentPage = SearchScreenPage.RESULTS,
            dataset = sampleDataset,
            searchedFromStationId = "musashi_koganei",
            searchedToStationId = "asakusa",
            searchedViaStationIds = listOf("shinjuku"),
            timeHour = 9,
            timeMinute = 5
        )

        composeTestRule.setContent {
            ToeiPassTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    ResultsBackBar(
                        state = uiState,
                        locale = locale,
                        onBackToInput = { backed = true }
                    )
                }
            }
        }

        val backLabel = context.getString(R.string.btn_back_to_search)
        val expectedSummary = context.getString(
            R.string.via_summary_format,
            "武蔵小金井",
            "新宿",
            "浅草"
        )
        composeTestRule.onNodeWithText(backLabel).assertIsDisplayed().performClick()
        assertTrue(backed)
        composeTestRule.onNodeWithText(expectedSummary).assertIsDisplayed()
    }

    @Test
    fun viaStationsSection_displaysRowsAddButtonAndFavoriteChipsAt360dp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val locale = Locale.JAPANESE
        var toggledFavId: String? = null
        var appliedFavId: String? = null
        var removedIndex: Int? = null
        var addClicked = false

        composeTestRule.setContent {
            ToeiPassTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    ViaStationsSection(
                        viaStationIds = listOf("shinjuku"),
                        favoriteViaStationIds = listOf("higashi_nakano"),
                        dataset = sampleDataset,
                        locale = locale,
                        onPickVia = {},
                        onAddVia = { addClicked = true },
                        onRemoveVia = { removedIndex = it },
                        onToggleFavoriteVia = { toggledFavId = it },
                        onApplyFavoriteVia = { appliedFavId = it },
                        onRemoveFavoriteVia = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.label_via, 1)).assertIsDisplayed()
        composeTestRule.onNodeWithText("新宿").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.btn_add_via)).assertIsDisplayed().performClick()
        assertTrue(addClicked)

        composeTestRule.onNodeWithText(context.getString(R.string.favorite_via_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText("東中野").assertIsDisplayed().performClick()
        assertTrue(appliedFavId == "higashi_nakano")

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.cd_favorite_via_add)).performClick()
        assertTrue(toggledFavId == "shinjuku")

        composeTestRule.onNodeWithContentDescription(context.getString(R.string.cd_remove_via)).performClick()
        assertTrue(removedIndex == 0)
    }
}
