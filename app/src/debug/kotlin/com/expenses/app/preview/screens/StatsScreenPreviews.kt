package com.expenses.app.preview.screens

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import com.expenses.app.preview.PreviewEntry
import com.expenses.app.ui.screens.stats.StatsExportAction
import com.expenses.app.ui.screens.stats.StatsExportMessage
import com.expenses.app.ui.screens.stats.StatsCategoryScreen
import com.expenses.app.ui.screens.stats.StatsSamples
import com.expenses.app.ui.screens.stats.StatsScreen
import com.expenses.app.ui.screens.stats.StatsSheet
import com.expenses.app.ui.screens.stats.StatsUiState

/**
 * Statistics, v0.3.3 group 08, for `design/tools/capture.sh`: "stats" (40), "stats-scopes" (69), "stats-category" (41),
 * "stats-time" (42), "stats-people-me" (43; 44 is the same scrolled to its end), "stats-people-family" (45),
 * "stats-people-group" (46), "stats-last-3-months" (47), "stats-choose-dates" (48), "stats-choose-dates-wrong-order"
 * (49), "stats-own-dates" (50), "stats-nothing" (51), "stats-nobody" (52) and "stats-category-family" (not drawn: one
 * category on Family). The Group page with its Statistics row (53) is "group-page-owes-you" scrolled to its end.
 * Export as CSV (suggestion 8), each scrolled to the end of the list: "stats-export" (87), "stats-export-sheet" (88),
 * "stats-export-saved" (89), "stats-export-could-not-save" (90); not drawn: "stats-export-sheet-family",
 * "stats-export-saved-no-open", "stats-export-could-not-share".
 */
val statsScreenPreviews: List<PreviewEntry> = listOf(
    statsPreview("stats", StatsSamples.default),
    statsPreview("stats-scopes", StatsSamples.scopes),
    statsPreview("stats-time", StatsSamples.time),
    statsPreview("stats-people-me", StatsSamples.peopleMe),
    statsPreview("stats-people-family", StatsSamples.peopleFamily),
    statsPreview("stats-people-group", StatsSamples.peopleGroup),
    statsPreview("stats-last-3-months", StatsSamples.lastThree),
    statsPreview("stats-choose-dates", StatsSamples.chooseDates),
    statsPreview("stats-choose-dates-wrong-order", StatsSamples.chooseDatesWrongOrder),
    statsPreview("stats-own-dates", StatsSamples.ownDatesState),
    statsPreview("stats-nothing", StatsSamples.nothing),
    statsPreview("stats-nobody", StatsSamples.nobody),
    statsEndPreview("stats-export", StatsSamples.export),
    statsEndPreview("stats-export-sheet", StatsSamples.exportSheet),
    statsEndPreview("stats-export-saved", StatsSamples.exportSaved),
    statsEndPreview("stats-export-could-not-save", StatsSamples.exportCouldNotSave),
    statsEndPreview("stats-export-sheet-family", StatsSamples.peopleFamily.copy(sheet = StatsSheet.Export)),
    statsEndPreview(
        "stats-export-saved-no-open",
        StatsSamples.exportSaved.copy(
            exportMessage = StatsExportMessage.Saved("baanto-2026-09-01-to-2026-11-27.csv", "content://media/external/downloads/43", true, canOpen = false),
        ),
    ),
    statsEndPreview(
        "stats-export-could-not-share",
        StatsSamples.exportSaved.copy(exportMessage = StatsExportMessage.Failed(StatsExportAction.SHARE, storageFull = false)),
    ),
    PreviewEntry(name = "stats-category", fullScreen = true) {
        StatsCategoryScreen(state = StatsSamples.oneCategory, onBack = {}, onOpen = {})
    },
    PreviewEntry(name = "stats-category-family", fullScreen = true) {
        StatsCategoryScreen(state = StatsSamples.oneCategoryFamily, onBack = {}, onOpen = {})
    },
)

private fun statsPreview(name: String, state: StatsUiState): PreviewEntry =
    PreviewEntry(name = name, fullScreen = true) { StatsScreen(state = state) }

/** [state] with its list scrolled to the end, where "Export as CSV" is (v0.3.3 87 to 90). */
private fun statsEndPreview(name: String, state: StatsUiState): PreviewEntry =
    PreviewEntry(name = name, fullScreen = true) {
        val list = rememberLazyListState()
        LaunchedEffect(list) {
            withFrameNanos { }
            list.scrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
        }
        StatsScreen(state = state, listState = list)
    }
