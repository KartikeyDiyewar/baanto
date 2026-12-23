package com.expenses.app.ui.screens.activity

import com.expenses.app.data.category.Category
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseScope
import com.expenses.app.data.model.ExpenseSource
import com.expenses.app.data.model.ExpenseStatus
import com.expenses.app.data.model.PaidWith
import com.expenses.app.data.repository.ReviewRepository
import com.expenses.app.data.repository.nov
import com.expenses.app.groups.GroupsTestEnv
import com.expenses.app.lend.LendRepository
import com.expenses.app.lend.PersonChoice
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.screens.family.ClearedViewModels
import com.expenses.parser.Direction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Activity and lending (design/spec/screens/02-everyday 274, 277): a lent payment is listed under All and Me as "Lent
 * to Priya", never under Family, Splits or Ignored; it counts for nothing, and search finds it by the friend's name and
 * the loan's note.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ActivityLentTest {
    private val env = GroupsTestEnv()
    private val loans = LendRepository(env.db.lendDao(), env.expenses, env.transactions, env.clock)
    private val viewModels = ClearedViewModels()
    private var lent = 0L
    private var blinkit = 0L

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        viewModels.clear()
        Dispatchers.resetMain()
        env.close()
    }

    private fun lentTest(body: suspend TestScope.() -> Unit): TestResult = runTest {
        try {
            body()
        } finally {
            viewModels.clearInTest()
        }
    }

    /** ₹200 at Blinkit (added) and ₹2,500 to Priya Nair lent to Kiran, a Family payment before, with the note "Rent share". */
    private suspend fun TestScope.viewModel(): ActivityViewModel {
        blinkit = env.smsPayment(20_000, "Blinkit", status = ExpenseStatus.ADDED)
        lent = env.expenses.insert(
            Expense(
                amountMinor = 250_000, direction = Direction.DEBIT, counterparty = "Priya Nair", category = Category.OTHER,
                occurredAt = nov(16, 9, 12), source = ExpenseSource.SMS, status = ExpenseStatus.ADDED, paidWith = PaidWith.UPI,
                scope = ExpenseScope.FAMILY,
            ),
        )
        loans.lendPayment(lent, PersonChoice.Typed("Kiran"), "Rent share")
        val vm = viewModels.keep {
            ActivityViewModel(
                expenses = env.expenses,
                reviews = ReviewRepository(env.db.reviewDao()),
                clock = env.clock,
                compute = StandardTestDispatcher(testScheduler),
                lendLabels = loans.observePaymentLabels(),
            )
        }
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        vm.state.first { state -> state?.rows()?.any { (it.detail as? ActivityItemDetail.Lent)?.friend != null } == true }
        return vm
    }

    private fun ActivityUiState.rows(): List<ActivityItem> = (content as? ActivityContent.Days)?.days?.flatMap { it.items }.orEmpty()

    private fun TestScope.after(vm: ActivityViewModel, event: ActivityEvent): ActivityUiState {
        vm.onEvent(event)
        runCurrent()
        return vm.state.value!!
    }

    @Test fun aLentPaymentIsListedUnderAllAndMeAsLentToItsFriendAndCountsForNothing() = lentTest {
        val vm = viewModel()
        val all = vm.state.value!!
        val row = all.rows().first { it.id == ActivityItemId.Expense(lent) }
        assertEquals(AppIcon.Cash, row.icon)
        assertEquals("Priya Nair", row.title)
        assertEquals(ActivityItemDetail.Lent("Kiran", PaidWithLabel.Method(PaidWith.UPI)), row.detail)
        // The tile counts Blinkit only.
        assertEquals(20_000L, all.spentPaise)

        val me = after(vm, ActivityEvent.FilterSelected(ActivityFilter.Me))
        assertTrue(me.rows().any { it.id == ActivityItemId.Expense(lent) })
        for (filter in listOf(ActivityFilter.Family, ActivityFilter.Splits, ActivityFilter.Ignored)) {
            after(vm, ActivityEvent.FilterSelected(filter))
            val shown = vm.state.first { (it?.content as? ActivityContent.Days)?.selectedFilter == filter }!!
            assertTrue("$filter lists the lent payment", shown.rows().none { it.id == ActivityItemId.Expense(lent) })
        }
    }

    @Test fun searchFindsALentPaymentByTheFriendsNameAndTheLoansNoteAndAddsNothing() = lentTest {
        val vm = viewModel()
        vm.onEvent(ActivityEvent.SearchClicked)
        for (query in listOf("kiran", "rent share")) {
            val found = after(vm, ActivityEvent.SearchChanged(query))
            assertEquals(listOf(ActivityItemId.Expense(lent)), found.rows().map { it.id })
            assertEquals(ActivityFound(count = 1, countedPaise = 0), found.search?.found)
        }
    }
}
