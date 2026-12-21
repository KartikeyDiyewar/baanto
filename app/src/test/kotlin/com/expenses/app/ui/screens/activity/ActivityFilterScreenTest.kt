package com.expenses.app.ui.screens.activity

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.expenses.app.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Activity's date chips, Filters chip, waiting banner and older-SMS banner. */
@RunWith(RobolectricTestRunner::class)
class ActivityFilterScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<ActivityEvent>()

    private fun show(state: ActivityUiState) {
        compose.setContent { AppTheme(dark = true) { ActivityScreen(state = state, onEvent = { events += it }) } }
    }

    @Test fun dateChipsAndFiltersAreOnTheList() {
        show(ActivitySamples.default)
        compose.onNodeWithText("All time").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("This month").assertIsDisplayed()
        compose.onNodeWithText("Filters · 1").performScrollTo().performClick()
        assertEquals(listOf<ActivityEvent>(ActivityEvent.OpenFilters), events)
    }

    @Test fun waitingAndOlderSmsBannersAreShown() {
        show(ActivitySamples.default.copy(waitingCount = 3, canScanOlder = true))
        compose.onNodeWithText("3 payments waiting").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Review").performClick()
        compose.onNodeWithText("Scan older SMS").performScrollTo().performClick()
        assertEquals(
            listOf<ActivityEvent>(ActivityEvent.ReviewWaitingClicked, ActivityEvent.ScanOlderClicked),
            events,
        )
    }

    @Test fun clearFiltersShowsWhenAFilterIsOn() {
        show(
            ActivitySamples.default.copy(
                range = ActivityDateRange.allTime(),
                filters = ActivityExtraFilters(direction = ActivityDirectionFilter.CREDIT),
            ),
        )
        compose.onNodeWithText("Filters · 1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Clear filters").performScrollTo().performClick()
        assertEquals(listOf<ActivityEvent>(ActivityEvent.ClearFilters), events)
    }
}
