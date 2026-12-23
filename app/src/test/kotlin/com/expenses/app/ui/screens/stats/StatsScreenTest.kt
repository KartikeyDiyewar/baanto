package com.expenses.app.ui.screens.stats

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.expenses.app.data.category.Category
import com.expenses.app.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Statistics (v0.3.3 group 08) as drawn, in both themes, with every text at least 14sp. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h2400dp")
class StatsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var dark by mutableStateOf(false)
    private val events = mutableListOf<StatsEvent>()

    private fun show(state: StatsUiState) {
        compose.setContent { AppTheme(dark = dark) { StatsScreen(state = state, onEvent = { events += it }) } }
    }

    private fun exists(vararg texts: String) = texts.forEach {
        assertTrue("\"$it\" is not shown", compose.onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    private fun absent(vararg texts: String) = texts.forEach {
        compose.onAllNodesWithText(it, useUnmergedTree = true).assertCountEquals(0)
    }

    private fun inBothThemes(check: () -> Unit) {
        for (theme in listOf(false, true)) {
            dark = theme
            compose.waitForIdle()
            check()
            val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
                .fetchSemanticsNodes()
            for (node in nodes) {
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                layouts.forEach { assertTrue("${it.layoutInput.text}", it.layoutInput.style.fontSize.value >= MIN_TEXT_SP) }
            }
        }
    }

    @Test fun byCategory40() {
        show(StatsSamples.default)
        inBothThemes {
            exists("Statistics", "Me", "This month", "Last month", "Category", "People", "Time", "SPENT", "₹18,240", "A DAY", "₹676")
            exists("BY CATEGORY", "Rent and bills", "2 expenses", "₹8,000", "44%", "Other", "6%")
        }
        // The picker reads whose it is and opens the sheet; its touch area is 48 high.
        compose.onNodeWithContentDescription("Statistics for Me. Change").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Last month").performClick()
        compose.onNodeWithText("Time").performClick()
        compose.onNode(hasText("Food") and hasClickAction()).performClick()
        assertEquals(
            listOf(
                StatsEvent.OpenScopes,
                StatsEvent.PresetChosen(StatsPreset.LAST_MONTH),
                StatsEvent.ViewChosen(StatsView.TIME),
                StatsEvent.CategoryTapped(StatsSamples.default.content!!.categories[1]),
            ),
            events,
        )
        assertEquals(Category.FOOD, (events.last() as StatsEvent.CategoryTapped).category.category)
    }

    @Test fun timeLabelsTheTallestBarAndSaysTheAverage42() {
        show(StatsSamples.time)
        inBothThemes {
            exists("SPENT EACH DAY", "Average ₹676 a day, over 27 days")
            exists("BIGGEST EXPENSES", "Rent", "1 Nov · Rent and bills", "Flat 302", "BigBasket", "Family")
        }
        // Every bar is read out with its day and amount, the tallest chosen first (its label says the same, so screen
        // readers skip the label); choosing another moves the choice.
        compose.onNodeWithContentDescription("Sun 1 Nov, ₹6,240").assertIsSelected()
        compose.onNodeWithContentDescription("Thu 26 Nov, ₹2,640").assertIsNotSelected().performClick()
        compose.onNodeWithContentDescription("Thu 26 Nov, ₹2,640").assertIsSelected()
        compose.onNodeWithContentDescription("Sun 1 Nov, ₹6,240").assertIsNotSelected()
        // The days still to come are bars at ₹0.
        compose.onAllNodesWithContentDescription("Mon 30 Nov, ₹0").assertCountEquals(1)
    }

    @Test fun peopleInAGroupShowsWhatEachPaidAndThatRepaymentsAreLeftOut46() {
        show(StatsSamples.peopleGroup)
        inBothThemes {
            exists("Flat 302", "GROUP SPENT", "EACH PERSON'S SHARE", "Arjun (you)", "Paid ₹26,450", "Kiran", "Paid ₹0")
            exists("Money paid back is not counted.")
        }
    }

    @Test fun peopleForMeIsByGroupAndByAccount43() {
        show(StatsSamples.peopleMe)
        inBothThemes {
            exists("BY GROUP", "Flat 302", "Just you", "Family", "Goa trip", "BY ACCOUNT", "HDFC Bank", "Bank account ••4521")
        }
    }

    @Test fun nobodyToCompareHasNoPicker52() {
        show(StatsSamples.nobody)
        inBothThemes {
            exists("Nobody to compare yet", "Add a group or set up Family to compare people.", "BY ACCOUNT", "No account")
            absent("Me", "BY GROUP")
        }
    }

    @Test fun nothingInTheDatesLeavesOutTheToggleAndTiles51() {
        show(StatsSamples.nothing)
        inBothThemes {
            exists("Office lunch", "Nothing in these dates", "Office lunch has no expenses from 1 to 27 Nov 2026. Try other dates.")
            absent("Category", "SPENT", "A DAY")
        }
    }

    @Test fun chooseDatesSaysWhenTheLastDayIsBeforeTheFirst49() {
        show(StatsSamples.chooseDatesWrongOrder)
        inBothThemes {
            exists("Choose dates", "The first and the last day to count, up to today.", "From", "To", "24 Nov 2026", "10 Nov 2026")
            exists("The last day is before the first day.")
            absent("15 days in all")
        }
        compose.onNodeWithText("Show").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf(StatsEvent.ShowDates, StatsEvent.CloseSheet), events)
    }

    @Test fun ownDatesAreOnTheCustomChip50() {
        show(StatsSamples.ownDatesState)
        exists("10 – 24 Nov", "₹4,282", "₹285")
        absent("Custom")
        // Custom opens Choose dates again, though it is chosen.
        compose.onNodeWithText("10 – 24 Nov").performClick()
        assertEquals(listOf(StatsEvent.PresetChosen(StatsPreset.CUSTOM)), events)
    }

    @Test fun showStatisticsForTicksTheChosenOne69() {
        show(StatsSamples.scopes)
        inBothThemes {
            exists("Show statistics for", "Flat 302", "Goa trip", "Office lunch", "Rahul", "Priya")
        }
        compose.onNodeWithText("Goa trip").performClick()
        assertEquals(listOf(StatsEvent.ScopeChosen(StatsScope.Group("goa-trip"))), events)
    }

    @Test fun exportAsCsvEndsEveryViewAndIsLeftOutWithNothingInTheDates87() {
        var shown by mutableStateOf(StatsSamples.export)
        compose.setContent { AppTheme(dark = dark) { StatsScreen(state = shown, onEvent = { events += it }) } }
        val caption = "42 expenses from 1 to 27 Nov 2026, as a file to save or share."
        inBothThemes { exists("Export as CSV", caption) }
        compose.onNode(hasText("Export as CSV") and hasClickAction()).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(StatsEvent.OpenExport), events)
        for (view in listOf(StatsSamples.time, StatsSamples.peopleMe, StatsSamples.peopleFamily, StatsSamples.nobody)) {
            shown = view
            compose.waitForIdle()
            exists("Export as CSV")
        }
        shown = StatsSamples.nothing
        compose.waitForIdle()
        absent("Export as CSV")
    }

    @Test fun theExportSheetSaysWhatTheFileHoldsAndNeverTheBankMessages88() {
        show(StatsSamples.exportSheet)
        inBothThemes {
            exists("1 to 27 Nov 2026", "Dates", "Whose expenses", "42 expenses", "One row each", "Share", "Save to Downloads")
            exists("Each row has the date, payee, category, amount, your share, account and note. Bank messages are never in the file.")
        }
        // The sheet's title and the button under it.
        compose.onAllNodesWithText("Export as CSV").assertCountEquals(2)
        compose.onNodeWithText("Share").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Save to Downloads").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(StatsEvent.ShareExport, StatsEvent.SaveExport), events)
    }

    @Test fun theExportSheetOfFamilySaysWhoPaid() {
        show(StatsSamples.peopleFamily.copy(sheet = StatsSheet.Export))
        exists("Family", "Whose expenses", "64 expenses")
        exists("Each row has the date, payee, category, amount and who paid. Bank messages are never in the file.")
    }

    @Test fun savedToDownloadsNamesTheFileWithOpen89() {
        show(StatsSamples.exportSaved)
        inBothThemes { exists("Saved to Downloads", "baanto-2026-11.csv", "Open", "Export as CSV") }
        assertTouchAtLeast48("Open")
        compose.onNodeWithText("Open").performClick()
        assertEquals(listOf(StatsEvent.OpenSaved), events)
    }

    @Test fun savedWithNoAppForCsvFilesHasNoOpen() {
        show(
            StatsSamples.exportSaved.copy(
                exportMessage = StatsExportMessage.Saved("baanto-2026-11 (1).csv", "content://x", inDownloads = true, canOpen = false),
            ),
        )
        exists("Saved to Downloads", "baanto-2026-11 (1).csv")
        absent("Open")
    }

    @Test fun couldNotSaveSaysWhyWithTryAgain90() {
        show(StatsSamples.exportCouldNotSave)
        inBothThemes { exists("Could not save", "The phone's storage is full.", "Try again") }
        assertTouchAtLeast48("Try again")
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf(StatsEvent.RetryExport), events)
    }

    /** The Medium button [label]'s face is 44 high; Compose widens where it reacts to touch to 48 around it. */
    private fun assertTouchAtLeast48(label: String) {
        val bounds = compose.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().touchBoundsInRoot
        val density = compose.density.density
        assertTrue("$label is ${bounds.width / density} x ${bounds.height / density} dp", bounds.height / density >= 48f && bounds.width / density >= 48f)
    }

    private companion object {
        const val MIN_TEXT_SP = 14f
    }
}
