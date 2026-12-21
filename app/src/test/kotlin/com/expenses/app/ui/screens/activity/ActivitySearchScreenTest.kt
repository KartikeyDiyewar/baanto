package com.expenses.app.ui.screens.activity

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.expenses.app.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What Activity shows for search (v0.3.3 72 to 75): the button, the field in the tiles' place, the line, nothing found. */
@RunWith(RobolectricTestRunner::class)
class ActivitySearchScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<ActivityEvent>()

    private fun show(state: ActivityUiState) {
        compose.setContent { AppTheme(dark = true) { ActivityScreen(state = state, onEvent = { events += it }) } }
    }

    @Test fun theSearchButtonSitsBesideAddAndOpensSearch() {
        show(ActivitySamples.default)
        compose.onAllNodesWithText("SPENT IN NOV", useUnmergedTree = true).onFirst().assertExists()
        compose.onNodeWithContentDescription("Search payments").performClick()
        assertEquals(listOf<ActivityEvent>(ActivityEvent.SearchClicked), events)
    }

    @Test fun nothingAddedYetHasNoSearchButton() {
        show(ActivitySamples.empty)
        compose.onNodeWithContentDescription("Search payments").assertDoesNotExist()
    }

    @Test fun searchingSwapsTheTilesForTheFieldAndSaysWhatMatches() {
        show(ActivitySamples.search)
        compose.onNodeWithContentDescription("Search payments").assertDoesNotExist()
        compose.onAllNodesWithText("SPENT IN NOV", useUnmergedTree = true).assertCountEquals(0)
        compose.onNode(hasSetTextAction() and hasText("Swiggy")).assertExists()
        compose.onNodeWithText("3 expenses match · ₹750 in all").assertIsDisplayed()
    }

    @Test fun oneMatchThatCountsForNothingLeavesTheTotalOut() {
        show(ActivitySamples.search.copy(search = ActivitySearch("Refund", ActivityFound(count = 1, countedPaise = 0))))
        compose.onNodeWithText("1 expense matches").assertIsDisplayed()
    }

    @Test fun nothingFoundNamesTheChipAndClearsTheSearch() {
        show(ActivitySamples.searchNothingFound)
        compose.onNodeWithText("No payments match").assertIsDisplayed()
        compose.onNodeWithText("Nothing in All matches \"Zomato\". Try a payee, a note, a category, an amount or an account.").assertExists()
        compose.onNodeWithText("Clear search").performScrollTo().performClick()
        assertEquals(listOf<ActivityEvent>(ActivityEvent.SearchCleared), events)
    }
}
