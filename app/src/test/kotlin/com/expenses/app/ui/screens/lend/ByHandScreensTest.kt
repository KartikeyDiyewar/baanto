package com.expenses.app.ui.screens.lend

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.expenses.app.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The words and taps of part D (design/spec/README.md, "0.4.0 merged": C 67 to C 78), on the samples the previews
 * show, on a tall screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h2400dp")
class ByHandScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { AppTheme(dark = false, reducedMotion = true) { content() } }
    }

    @Test fun theLoanFooterOpensItsActionsAndEditOpensEditLoan() {
        val events = mutableListOf<LoanEvent>()
        show { LoanScreen(state = LendSamples.loanRahulPart, onEvent = { events += it }) }
        compose.onNodeWithText("Mark as repaid").performClick()
        compose.onNodeWithText("Add a repayment").performClick()
        compose.onNodeWithText("Remind").performClick()
        compose.onNodeWithContentDescription("Remove this repayment").performClick()
        compose.onNodeWithText("Edit").performClick()
        assertEquals(
            listOf(LoanEvent.MarkRepaid, LoanEvent.AddRepayment, LoanEvent.Remind, LoanEvent.RemoveRepayment(1), LoanEvent.Edit),
            events,
        )
    }

    @Test fun markAsRepaidAsks() {
        val events = mutableListOf<LoanEvent>()
        show { LoanScreen(state = LendSamples.loanMarkRepaidAsked, onEvent = { events += it }) }
        compose.onNodeWithText("Mark as repaid?").assertExists()
        compose.onNodeWithText("Rahul gave back the ₹3,000 still out. You can take this back on the loan.").assertExists()
        compose.onNodeWithText("Not yet").performClick()
        assertEquals(listOf<LoanEvent>(LoanEvent.DismissQuestion), events)
    }

    @Test fun addARepaymentHasTheAmountTheDayAndItsButtons() {
        val events = mutableListOf<LoanEvent>()
        show { LoanScreen(state = LendSamples.loanAddRepayment, onEvent = { events += it }) }
        compose.onAllNodesWithText("Add a repayment").assertCountEquals(1)
        compose.onNodeWithText("Rahul · ₹3,000 still to come back").assertExists()
        compose.onNodeWithText("Today, 16 Nov", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Tap to change the date", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Today, 16 Nov", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Add repayment").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf(LoanEvent.PickRepaymentDate, LoanEvent.SaveRepayment, LoanEvent.CloseSheet), events)
    }

    @Test fun tooMuchSaysWhatIsStillOut() {
        show { LoanScreen(state = LendSamples.loanAddRepaymentTooMuch, onEvent = {}) }
        compose.onNodeWithText("That is more than the ₹3,000 still to come back.", useUnmergedTree = true).assertExists()
    }

    @Test fun blankSaysTypeAnAmountAboveZero() {
        show { LoanScreen(state = LendSamples.loanAddRepaymentBlank, onEvent = {}) }
        compose.onNodeWithText("Type an amount above ₹0.", useUnmergedTree = true).assertExists()
    }

    @Test fun removeARepaymentFromSmsSaysTheMoneyInStays() {
        val events = mutableListOf<LoanEvent>()
        show { LoanScreen(state = LendSamples.loanRemoveAsked, onEvent = { events += it }) }
        compose.onNodeWithText("Remove this repayment?").assertExists()
        compose.onNodeWithText("₹2,000 goes back to still to come back. The money in stays in Activity.").assertExists()
        compose.onNodeWithText("Keep it").performClick()
        assertEquals(listOf<LoanEvent>(LoanEvent.DismissQuestion), events)
    }

    @Test fun remindShowsTheMessageAndSharesIt() {
        val events = mutableListOf<LoanEvent>()
        show { LoanScreen(state = LendSamples.loanRemind, onEvent = { events += it }) }
        val message = "Hi Rahul, a reminder about the ₹5,000 I lent you on 12 Nov. ₹3,000 is still to come back. Thanks!"
        compose.onNodeWithText("Remind Rahul").assertExists()
        compose.onNodeWithText(message).assertExists()
        compose.onNodeWithText("You choose the app to send it with. No link, and nothing goes through Baanto.").assertExists()
        compose.onNodeWithText("Share reminder").performClick()
        assertEquals(listOf<LoanEvent>(LoanEvent.ShareReminder(message)), events)
    }

    @Test fun remindRahulOnHisPageIsAboutEverythingStillOut() {
        val events = mutableListOf<LentPersonEvent>()
        show { LentPersonScreen(state = LendSamples.personRemind, onEvent = { events += it }) }
        val message = "Hi Rahul, a reminder about the money I lent you. ₹4,500 is still to come back. Thanks!"
        compose.onNodeWithText(message).assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Share reminder").performClick()
        assertEquals(listOf(LentPersonEvent.CloseRemind, LentPersonEvent.ShareReminder(message)), events)
    }

    @Test fun addALoanHasEveryFieldAndAddsIt() {
        val events = mutableListOf<LoanFormEvent>()
        show { AddLoanScreen(state = LendSamples.addLoan, onEvent = { events += it }, focusAmount = false) }
        compose.onNodeWithText("Add a loan").assertExists()
        compose.onNodeWithText("Who did you lend it to?").assertExists()
        compose.onNodeWithText("₹4,500 still to come back", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Paid back everything", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Today, 16 Nov", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("A loan is not spending. It is not added to your month.").assertExists()
        compose.onAllNodesWithText("Matches the name on the payment", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("Add loan").performClick()
        assertEquals(listOf<LoanFormEvent>(LoanFormEvent.Submit), events)
    }

    @Test fun addALoanNotValidSaysBothProblems() {
        show { AddLoanScreen(state = LendSamples.addLoanNotValid, onEvent = {}, focusAmount = false) }
        compose.onNodeWithText("Type an amount above ₹0.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Choose who you lent it to.", useUnmergedTree = true).assertExists()
    }

    @Test fun editLoanFromAPaymentSaysTheAmountComesFromThePaymentAndHasNoNameOrDate() {
        val events = mutableListOf<LoanFormEvent>()
        show { EditLoanScreen(state = LendSamples.editLoanFromPayment, onEvent = { events += it }) }
        compose.onNodeWithText("Edit loan").assertExists()
        compose.onNodeWithText("₹5,000", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("12 Nov · HDFC Bank ••4521. The amount and date come from the payment.", useUnmergedTree = true).assertExists()
        compose.onAllNodesWithText("Name").assertCountEquals(0)
        compose.onAllNodesWithText("Date", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("Save changes").performClick()
        compose.onNodeWithText("Delete loan").performClick()
        assertEquals(listOf(LoanFormEvent.Submit, LoanFormEvent.Delete), events)
    }

    @Test fun editLoanByHandBelowWhatIsBackSaysSo() {
        show { EditLoanScreen(state = LendSamples.editLoanBelowBack, onEvent = {}) }
        compose.onNodeWithText("Rahul has already paid back ₹2,000. The loan cannot be less.", useUnmergedTree = true).assertExists()
    }

    @Test fun deleteByHandAsksAndCannotBeUndone() {
        val events = mutableListOf<LoanFormEvent>()
        show { EditLoanScreen(state = LendSamples.editLoanDeleteAsked, onEvent = { events += it }) }
        compose.onNodeWithText("Delete this loan?").assertExists()
        compose.onNodeWithText("The ₹1,500 lent to Rahul on 14 Nov is removed from Lent. This cannot be undone.").assertExists()
        compose.onAllNodesWithText("Delete loan").assertCountEquals(2)
        compose.onNodeWithText("Keep it").performClick()
        assertTrue(LoanFormEvent.DismissDelete in events)
    }

    @Test fun deleteOfALoanFromAPaymentAsksNotLent() {
        show { EditLoanScreen(state = LendSamples.editLoanNotLentAsked, onEvent = {}) }
        compose.onNodeWithText("Not lent after all?").assertExists()
        compose.onNodeWithText(
            "The loan to Rahul is removed. The ₹5,000 payment counts in November again. Its 1 repayment is removed too.",
        ).assertExists()
    }
}
