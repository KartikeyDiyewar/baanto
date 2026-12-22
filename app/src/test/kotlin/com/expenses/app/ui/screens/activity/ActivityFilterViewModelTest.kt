package com.expenses.app.ui.screens.activity

import com.expenses.app.data.category.Category
import com.expenses.app.data.model.ActivityListSort
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseSource
import com.expenses.app.data.model.ExpenseStatus
import com.expenses.app.data.model.PaidWith
import com.expenses.app.data.model.ReviewItem
import com.expenses.app.data.repository.ReviewRepository
import com.expenses.app.data.repository.nov
import com.expenses.app.groups.GroupsTestEnv
import com.expenses.app.ui.screens.family.ClearedViewModels
import com.expenses.parser.Direction
import java.time.LocalDate
import java.time.YearMonth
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Activity filters, date range, pagination, sort and search across the stored history. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ActivityFilterViewModelTest {
    private val env = GroupsTestEnv()
    private val viewModels = ClearedViewModels()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        viewModels.clear()
        Dispatchers.resetMain()
        env.close()
    }

    private fun filterTest(body: suspend TestScope.() -> Unit): TestResult = runTest {
        try {
            body()
        } finally {
            viewModels.clearInTest()
        }
    }

    private suspend fun add(
        amount: Long,
        payee: String,
        day: Int,
        month: Int = 11,
        category: Category = Category.FOOD,
        direction: Direction = Direction.DEBIT,
        note: String? = null,
    ): Long = env.expenses.insert(
        Expense(
            amountMinor = amount,
            direction = direction,
            counterparty = payee,
            category = category,
            occurredAt = if (month == 11) nov(day, 13) else LocalDate.of(2026, month, day).atTime(13, 0).atZone(env.clock.zone).toInstant(),
            source = ExpenseSource.MANUAL,
            status = ExpenseStatus.ADDED,
            paidWith = PaidWith.UPI,
            note = note,
        ),
    )

    private suspend fun TestScope.viewModel(): ActivityViewModel {
        val vm = viewModels.keep {
            ActivityViewModel(
                expenses = env.expenses,
                reviews = ReviewRepository(env.db.reviewDao()),
                clock = env.clock,
                categoryName = { if (it == Category.GROCERIES) "Groceries" else it.name },
                compute = StandardTestDispatcher(testScheduler),
            )
        }
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        vm.state.first { it != null }
        return vm
    }

    private fun ActivityUiState.rows(): List<ActivityItem> = (content as? ActivityContent.Days)?.days?.flatMap { it.items }.orEmpty()

    private fun TestScope.after(vm: ActivityViewModel, event: ActivityEvent): ActivityUiState {
        vm.onEvent(event)
        runCurrent()
        return vm.state.value!!
    }

    @Test fun olderMonthsAreReachedByRangeAndTheTilesFollowIt() = filterTest {
        add(10_000, "October", day = 5, month = 10)
        add(20_000, "November", day = 10)
        val vm = viewModel()
        vm.state.first { it!!.rows().size == 2 }
        val all = vm.state.value!!
        assertEquals(30_000L, all.spentPaise)
        after(vm, ActivityEvent.RangeSelected(ActivityDatePreset.LAST_MONTH))
        val lastMonth = vm.state.first { it!!.rows().singleOrNull()?.title == "October" }!!
        assertEquals(10_000L, lastMonth.spentPaise)
        assertEquals(ActivityDatePreset.LAST_MONTH, lastMonth.range.preset)
    }

    @Test fun extraFiltersAndClearNarrowTheList() = filterTest {
        add(10_000, "Swiggy", day = 10, category = Category.FOOD)
        add(20_000, "Blinkit", day = 11, category = Category.GROCERIES)
        add(5_000, "Refund", day = 12, direction = Direction.CREDIT)
        val vm = viewModel()
        vm.state.first { it!!.rows().size == 3 }
        after(vm, ActivityEvent.OpenFilters)
        val filtered = after(
            vm,
            ActivityEvent.ApplyFilters(ActivityExtraFilters(categories = setOf(Category.GROCERIES), direction = ActivityDirectionFilter.DEBIT)),
        )
        vm.state.first { it!!.rows().singleOrNull()?.title == "Blinkit" && it.filters.categories == setOf(Category.GROCERIES) }
        assertEquals(2, vm.state.value!!.filters.activeCount)
        assertEquals("Blinkit", filtered.rows().singleOrNull()?.title ?: vm.state.value!!.rows().single().title)
        after(vm, ActivityEvent.ClearFilters)
        vm.state.first { it!!.rows().size == 3 }
        assertEquals(0, vm.state.value!!.activeFilterCount)
    }

    @Test fun loadMorePagesPastTheFirstFifty() = filterTest {
        repeat(55) { i -> add(1_000L + i, "P$i", day = 1 + (i % 15)) }
        val vm = viewModel()
        vm.state.first { (it?.rows()?.size ?: 0) == 50 && it?.hasMore == true }
        after(vm, ActivityEvent.LoadMore)
        vm.state.first { (it?.rows()?.size ?: 0) == 55 && it?.hasMore == false }
        assertEquals(55, vm.state.value!!.rows().size)
    }

    @Test fun sortOldestAndHighestAmount() = filterTest {
        add(10_000, "Low", day = 10)
        add(50_000, "High", day = 11)
        val vm = viewModel()
        vm.state.first { it!!.rows().size == 2 }
        after(vm, ActivityEvent.ApplyFilters(ActivityExtraFilters(sort = ActivityListSort.OLDEST)))
        vm.state.first { it!!.rows().first().title == "Low" }
        after(vm, ActivityEvent.ApplyFilters(ActivityExtraFilters(sort = ActivityListSort.HIGHEST_AMOUNT)))
        vm.state.first { it!!.rows().first().title == "High" }
        assertFalse((vm.state.value!!.content as ActivityContent.Days).groupedByDay)
    }

    @Test fun reviewRowsHideWhenAFilterIsOnEvenIfSortIsNotNewest() = filterTest {
        add(10_000, "Swiggy", day = 10, category = Category.FOOD)
        add(20_000, "Blinkit", day = 11, category = Category.GROCERIES)
        ReviewRepository(env.db.reviewDao()).add(
            ReviewItem(smsId = 9, sender = "VM-HDFCBK", body = "Rs debited", receivedAt = nov(15), hint = "amount"),
        )
        val vm = viewModel()
        vm.state.first { it!!.rows().any { row -> row.detail is ActivityItemDetail.NeedsReview } }
        after(
            vm,
            ActivityEvent.ApplyFilters(
                ActivityExtraFilters(categories = setOf(Category.GROCERIES), sort = ActivityListSort.OLDEST),
            ),
        )
        val shown = vm.state.first {
            it!!.filters.categories == setOf(Category.GROCERIES) && it.filters.sort == ActivityListSort.OLDEST
        }!!
        assertEquals(listOf("Blinkit"), shown.rows().map { it.title })
        assertTrue(shown.rows().none { it.detail is ActivityItemDetail.NeedsReview })
    }

    @Test fun rangeAndFiltersStayWithTheComputedList() = filterTest {
        add(10_000, "October", day = 5, month = 10)
        add(20_000, "November", day = 10)
        val vm = viewModel()
        vm.state.first { it!!.rows().size == 2 }
        after(vm, ActivityEvent.RangeSelected(ActivityDatePreset.LAST_MONTH))
        val lastMonth = vm.state.first { it!!.range.preset == ActivityDatePreset.LAST_MONTH }!!
        assertEquals(listOf("October"), lastMonth.rows().map { it.title })
        after(vm, ActivityEvent.ApplyFilters(ActivityExtraFilters(direction = ActivityDirectionFilter.CREDIT)))
        val credits = vm.state.first { it!!.filters.direction == ActivityDirectionFilter.CREDIT }!!
        assertTrue(credits.rows().isEmpty())
        assertEquals(ActivityDatePreset.LAST_MONTH, credits.range.preset)
    }

    @Test fun lastThreeMonthsOpensTheCurrentMonth() {
        val state = ActivitySamples.default.copy(
            range = ActivityDateRange.of(ActivityDatePreset.LAST_3_MONTHS, LocalDate.of(2026, 11, 16)),
        )
        assertEquals(YearMonth.of(2026, 11), state.monthOpenedFromTiles())
        val lastMonth = state.copy(range = ActivityDateRange.of(ActivityDatePreset.LAST_MONTH, LocalDate.of(2026, 11, 16)))
        assertEquals(YearMonth.of(2026, 10), lastMonth.monthOpenedFromTiles())
    }

    @Test fun searchFindsAnOlderPaymentByAccountAndNote() = filterTest {
        add(12_000, "Metro", day = 3, month = 8, note = "airport")
        add(20_000, "Blinkit", day = 11)
        val vm = viewModel()
        vm.state.first { it!!.rows().size == 2 }
        vm.onEvent(ActivityEvent.SearchClicked)
        val found = after(vm, ActivityEvent.SearchChanged("airport"))
        vm.state.first { it?.search?.found?.count == 1 }
        assertEquals(listOf("Metro"), vm.state.value!!.rows().map { it.title })
        assertEquals("airport", found.search?.query)
        assertTrue(vm.state.value!!.rows().isNotEmpty())
    }
}
