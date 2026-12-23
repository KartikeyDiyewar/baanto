package com.expenses.app.ui.screens.activity

import com.expenses.app.data.category.Category
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseSource
import com.expenses.app.data.model.ExpenseStatus
import com.expenses.app.data.model.PaidWith
import com.expenses.app.data.repository.ReviewRepository
import com.expenses.app.data.repository.nov
import com.expenses.app.groups.G1
import com.expenses.app.groups.GroupsTestEnv
import com.expenses.app.groups.M_ME
import com.expenses.app.groups.M_PRIYA
import com.expenses.app.groups.M_RAHUL
import com.expenses.app.ui.screens.family.ClearedViewModels
import com.expenses.parser.Direction
import com.expenses.splits.SplitMethod
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Search in Activity (v0.3.3 suggestion 2): what it finds, the line under the chips, and opening and closing it.
 *
 * The Search field takes what is typed at once and the list follows from `compute`. Here `compute` is the test's own
 * scheduler, so [after] runs the list's work for an event to its end before the tab is read; waiting for the field's
 * text alone would read the list worked out for the text before.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ActivitySearchViewModelTest {
    private val env = GroupsTestEnv()

    /** Cleared before Main is reset, so no ViewModel's reads go on into the next test. */
    private val viewModels = ClearedViewModels()
    private var swiggy = 0L
    private var swiggyEarlier = 0L
    private var blinkit = 0L
    private var decathlon = 0L
    private var refund = 0L
    private var cardBill = 0L

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        viewModels.clear()
        Dispatchers.resetMain()
        env.close()
    }

    /** [runTest] that clears its ViewModels at the end, while the scheduler their list is worked out on still runs. */
    private fun searchTest(body: suspend TestScope.() -> Unit): TestResult = runTest {
        try {
            body()
        } finally {
            viewModels.clearInTest()
        }
    }

    private suspend fun add(
        amountMinor: Long,
        payee: String?,
        category: Category,
        day: Int,
        direction: Direction = Direction.DEBIT,
        note: String? = null,
        originalMessage: String? = null,
    ): Long = env.expenses.insert(
        Expense(
            amountMinor = amountMinor,
            direction = direction,
            counterparty = payee,
            category = category,
            occurredAt = nov(day, 13),
            source = ExpenseSource.MANUAL,
            status = ExpenseStatus.ADDED,
            paidWith = PaidWith.UPI,
            note = note,
            originalMessage = originalMessage,
        ),
    )

    /**
     * ₹450 at Swiggy split three ways in Flat 302 (the person's share ₹150), ₹320 at Swiggy on 12 Nov, ₹200 at Blinkit
     * (Groceries, a note), ₹450 at Decathlon (Shopping), ₹450 back from Decathlon (money in) and a ₹450 card bill
     * payment.
     */
    private suspend fun TestScope.viewModel(compute: CoroutineDispatcher = StandardTestDispatcher(testScheduler)): ActivityViewModel {
        env.seedGroup(G1)
        swiggy = env.smsPayment(45_000, "Swiggy")
        env.groups.splitPayment(swiggy, G1, SplitMethod.EQUAL, mapOf(M_ME to null, M_RAHUL to null, M_PRIYA to null), rememberRule = false, auto = false)
        swiggyEarlier = add(32_000, "Swiggy", Category.FOOD, day = 12)
        blinkit = add(20_000, "Blinkit", Category.GROCERIES, day = 11, note = "milk and eggs", originalMessage = "Sent Rs.200 to blinkit Ref 998877")
        decathlon = add(45_000, "Decathlon", Category.SHOPPING, day = 3)
        refund = add(45_000, "Decathlon", Category.SHOPPING, day = 4, direction = Direction.CREDIT)
        cardBill = add(45_000, "HDFC Credit Card", Category.CARD_BILL, day = 5)
        val names = mapOf(Category.FOOD to "Food", Category.GROCERIES to "Groceries", Category.SHOPPING to "Shopping")
        val vm = viewModels.keep {
            ActivityViewModel(
                expenses = env.expenses,
                reviews = ReviewRepository(env.db.reviewDao()),
                clock = env.clock,
                splitLabels = env.groups.observeSplitLabels(),
                categoryName = { names[it] ?: it.name },
                compute = compute,
            )
        }
        backgroundScope.launch { vm.state.collect {} }
        vm.state.first { state -> state?.rows()?.any { it.detail is ActivityItemDetail.Split } == true }
        return vm
    }

    private fun ActivityUiState.rows(): List<ActivityItem> = (content as ActivityContent.Days).days.flatMap { it.items }

    private fun ActivityUiState.ids(): Set<ActivityItemId> = rows().map { it.id }.toSet()

    private fun id(expenseId: Long) = ActivityItemId.Expense(expenseId)

    /** Sends [event] to [vm] and returns the tab once the list is worked out from it (all `compute` holds has run). */
    private fun TestScope.after(vm: ActivityViewModel, event: ActivityEvent): ActivityUiState {
        vm.onEvent(event)
        runCurrent()
        return vm.state.value!!
    }

    /** Opens search on [vm] and types [query]: the tab once the list is worked out from it. */
    private fun TestScope.search(vm: ActivityViewModel, query: String): ActivityUiState {
        vm.onEvent(ActivityEvent.SearchClicked)
        return after(vm, ActivityEvent.SearchChanged(query)).also { assertEquals(query, it.search?.query) }
    }

    @Test fun searchIsClosedAtFirstAndOpensBlankWithEveryPayment() = searchTest {
        val vm = viewModel()
        assertNull(vm.state.value!!.search)
        val open = after(vm, ActivityEvent.SearchClicked)
        assertEquals(ActivitySearch(query = "", found = null), open.search)
        assertEquals(6, open.rows().size)
    }

    @Test fun aPayeeFindsItsPaymentsWithWhatTheyCount() = searchTest {
        val state = search(viewModel(), "swig")
        assertEquals(setOf(id(swiggy), id(swiggyEarlier)), state.ids())
        // ₹150, the share of the split, and ₹320.
        assertEquals(ActivityFound(count = 2, countedPaise = 47_000), state.search!!.found)
    }

    @Test fun aNumberFindsTheWholePaymentOrTheShare() = searchTest {
        val vm = viewModel()
        val byWhole = search(vm, "₹450")
        assertEquals(setOf(id(swiggy), id(decathlon), id(refund), id(cardBill)), byWhole.ids())
        // Money in and the card bill payment count nothing: ₹150 + ₹450.
        assertEquals(ActivityFound(count = 4, countedPaise = 60_000), byWhole.search!!.found)
        val byShare = search(vm, "150")
        assertEquals(setOf(id(swiggy)), byShare.ids())
    }

    @Test fun aCategoryOrANoteFindsPayments() = searchTest {
        val vm = viewModel()
        assertEquals(setOf(id(blinkit)), search(vm, "grocer").ids())
        assertEquals(setOf(id(blinkit)), search(vm, "EGGS").ids())
        // Money in names no category, so Shopping finds only the payment.
        assertEquals(setOf(id(decathlon)), search(vm, "shopping").ids())
    }

    @Test fun theSmsTextIsNeverSearched() = searchTest {
        val state = search(viewModel(), "998877")
        assertEquals(emptySet<ActivityItemId>(), state.ids())
        assertEquals(ActivityFound(count = 0, countedPaise = 0), state.search!!.found)
    }

    @Test fun theChipsStillApply() = searchTest {
        val vm = viewModel()
        search(vm, "swiggy")
        vm.onEvent(ActivityEvent.FilterSelected(ActivityFilter.Splits))
        val splits = vm.state.first { (it?.content as? ActivityContent.Days)?.selectedFilter == ActivityFilter.Splits }!!
        assertEquals(ActivityFilter.Splits, (splits.content as ActivityContent.Days).selectedFilter)
        assertEquals(setOf(id(swiggy)), splits.ids())
        assertEquals(ActivityFound(count = 1, countedPaise = 15_000), splits.search!!.found)
    }

    @Test fun clearSearchShowsEveryPaymentAndKeepsTheField() = searchTest {
        val vm = viewModel()
        search(vm, "Zomato")
        val cleared = after(vm, ActivityEvent.SearchCleared)
        assertEquals("", cleared.search!!.query)
        assertNull(cleared.search!!.found)
        assertEquals(6, cleared.rows().size)
    }

    @Test fun theFieldsTextDoesNotWaitForTheList() = searchTest {
        val executor = Executors.newSingleThreadExecutor()
        val gate = CountDownLatch(1)
        try {
            val vm = viewModel(compute = executor.asCoroutineDispatcher())
            vm.onEvent(ActivityEvent.SearchClicked)
            vm.state.first { it?.search != null }
            // The list is being worked out (held here); the field already has what was typed, so a key typed next
            // lands after it. Typing waits until the hold has started: until then the executor may still be handing
            // an earlier list to the tab (Main runs where it is resumed in tests), which would take the text in later.
            val held = CompletableDeferred<Unit>()
            executor.execute {
                held.complete(Unit)
                gate.await()
            }
            held.await()
            vm.onEvent(ActivityEvent.SearchChanged("swig"))
            assertEquals("swig", vm.state.value!!.search!!.query)
            assertEquals(6, vm.state.value!!.rows().size)
            gate.countDown()
            val found = vm.state.first { it?.search?.found != null }!!
            assertEquals(setOf(id(swiggy), id(swiggyEarlier)), found.ids())
        } finally {
            // The ViewModel's work on the executor ends before the executor stops, so none of it is dropped.
            gate.countDown()
            viewModels.clearInTest()
            executor.shutdown()
        }
    }

    @Test fun backClosesSearch() = searchTest {
        val vm = viewModel()
        search(vm, "swiggy")
        val closed = after(vm, ActivityEvent.SearchClosed)
        assertNull(closed.search)
        assertEquals(6, closed.rows().size)
        // Typing after it closed changes nothing.
        assertNull(after(vm, ActivityEvent.SearchChanged("blinkit")).search)
        // Opening again starts blank.
        assertEquals("", after(vm, ActivityEvent.SearchClicked).search!!.query)
    }
}
