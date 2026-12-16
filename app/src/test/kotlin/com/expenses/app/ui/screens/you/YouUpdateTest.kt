package com.expenses.app.ui.screens.you

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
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

/** v0.3.3 57 to 59: the update banner at the top of You and the App version row under MORE. */
@RunWith(RobolectricTestRunner::class)
class YouUpdateTest {
    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<YouEvent>()

    private fun show(state: YouUiState) {
        compose.setContent { AppTheme(dark = true) { YouScreen(state = state, onEvent = { events += it }) } }
    }

    @Test fun aNewVersionShowsTheBannerAndTheRowBothOpenAppUpdate() {
        show(YouSamples.updateAvailable)
        compose.onNodeWithText("Update available", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Baanto 0.3.4", useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Update") and hasClickAction()).performClick()
        compose.onNode(hasText("0.3.3 · 0.3.4 is ready", substring = true) and hasClickAction()).performScrollTo().performClick()
        assertEquals(listOf<YouEvent>(YouEvent.OpenAppUpdate, YouEvent.OpenAppUpdate), events)
    }

    @Test fun upToDateHasTheRowAndNoBanner() {
        show(YouSamples.upToDate)
        compose.onNodeWithText("Update available", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("0.3.3 · Up to date", useUnmergedTree = true).assertExists()
    }

    @Test fun checkingOffSaysSo() {
        show(YouSamples.notChecking)
        compose.onNodeWithText("0.3.3 · Not checking for updates", useUnmergedTree = true).assertExists()
    }

    @Test fun beforeAnyAnswerItDoesNotClaimUpToDate() {
        show(YouSamples.upToDate.copy(update = YouSamples.upToDate.update?.copy(checked = false)))
        compose.onNodeWithText("0.3.3 · Not checked yet", useUnmergedTree = true).assertExists()
    }

    @Test fun aBuildThatDoesNotCheckHasNoRow() {
        show(YouSamples.default)
        compose.onNodeWithText("App version", useUnmergedTree = true).assertDoesNotExist()
    }
}
