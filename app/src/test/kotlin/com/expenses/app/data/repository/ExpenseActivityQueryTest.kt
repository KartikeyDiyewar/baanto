package com.expenses.app.data.repository

import com.expenses.app.data.category.Category
import com.expenses.app.data.model.AccountType
import com.expenses.app.data.model.ActivityListQuery
import com.expenses.app.data.model.ActivityListSort
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseSource
import com.expenses.app.data.model.ExpenseStatus
import com.expenses.app.data.model.PaidWith
import com.expenses.parser.Direction
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Activity's Room queries: filters, search, sort, pagination and totals. */
@RunWith(RobolectricTestRunner::class)
class ExpenseActivityQueryTest {
    private val test = TestDatabase()
    private val repo = test.expenses

    @After fun close() = test.close()

    private suspend fun add(
        amount: Long,
        payee: String,
        at: Instant = nov(10),
        category: Category = Category.FOOD,
        direction: Direction = Direction.DEBIT,
        status: ExpenseStatus = ExpenseStatus.ADDED,
        accountId: Long? = null,
        paidWith: PaidWith = PaidWith.UPI,
        note: String? = null,
        share: Long = amount,
    ): Long = repo.insert(
        Expense(
            amountMinor = amount,
            direction = direction,
            counterparty = payee,
            category = category,
            occurredAt = at,
            source = ExpenseSource.SMS,
            status = status,
            paidWith = paidWith,
            accountId = accountId,
            note = note,
            myShareMinor = share,
            smsId = at.toEpochMilli() + amount,
            smsReceivedAt = at,
        ),
    )

    private fun query(
        limit: Int = ActivityListQuery.NO_LIMIT,
        from: Instant? = null,
        to: Instant? = null,
        categories: List<Category> = emptyList(),
        accountId: Long? = null,
        direction: Direction? = null,
        min: Long? = null,
        max: Long? = null,
        words: List<String> = emptyList(),
        amountRupees: Long? = null,
        sort: ActivityListSort = ActivityListSort.NEWEST,
        labels: Map<Category, String> = mapOf(Category.FOOD to "Food", Category.GROCERIES to "Groceries"),
    ) = ActivityListQuery(
        statuses = listOf(ExpenseStatus.ADDED),
        from = from,
        to = to,
        categories = categories,
        accountId = accountId,
        direction = direction,
        minAmountMinor = min,
        maxAmountMinor = max,
        searchWords = words,
        searchAmountRupees = amountRupees,
        categoryLabels = labels,
        sort = sort,
        limit = limit,
    )

    @Test fun paginationReadsTheNextNewestRows() = runTest {
        repeat(5) { i -> add(1_000L * (i + 1), "Payee $i", at = nov(10 + i)) }
        val first = repo.observeActivity(query(limit = 2)).first()
        assertEquals(listOf("Payee 4", "Payee 3"), first.map { it.expense.counterparty })
        assertEquals(5, repo.observeActivityCount(query()).first())
        val next = repo.observeActivity(query(limit = 4)).first()
        assertEquals(4, next.size)
        assertEquals("Payee 1", next.last().expense.counterparty)
    }

    @Test fun dateCategoryAccountDirectionAndAmountFiltersCombine() = runTest {
        val hdfc = test.accounts.findOrCreate("HDFC Bank", AccountType.BANK_ACCOUNT, "4521").account
        add(45_000, "Swiggy", at = nov(10), category = Category.FOOD, accountId = hdfc.id)
        add(20_000, "Blinkit", at = nov(11), category = Category.GROCERIES, accountId = hdfc.id)
        add(80_000, "Uber", at = nov(12), category = Category.TRAVEL, paidWith = PaidWith.CASH)
        add(15_000, "Refund", at = nov(13), direction = Direction.CREDIT)
        add(9_000, "Old", at = LocalDate.of(2026, 10, 2).atStartOfDay(TestZone).toInstant(), category = Category.FOOD)

        val november = query(
            from = LocalDate.of(2026, 11, 1).atStartOfDay(TestZone).toInstant(),
            to = LocalDate.of(2026, 12, 1).atStartOfDay(TestZone).toInstant(),
        )
        assertEquals(4, repo.observeActivity(november).first().size)

        val food = repo.observeActivity(query(categories = listOf(Category.FOOD))).first()
        assertEquals(setOf("Swiggy", "Old", "Refund"), food.map { it.expense.counterparty }.toSet())

        val onHdfc = repo.observeActivity(query(accountId = hdfc.id)).first()
        assertEquals(setOf("Swiggy", "Blinkit"), onHdfc.map { it.expense.counterparty }.toSet())

        val credits = repo.observeActivity(query(direction = Direction.CREDIT)).first()
        assertEquals(listOf("Refund"), credits.map { it.expense.counterparty })

        val mid = repo.observeActivity(query(min = 20_000, max = 45_000)).first()
        assertEquals(setOf("Swiggy", "Blinkit"), mid.map { it.expense.counterparty }.toSet())
    }

    @Test fun searchMatchesPayeeNoteCategoryAmountAndAccount() = runTest {
        val hdfc = test.accounts.findOrCreate("HDFC Bank", AccountType.BANK_ACCOUNT, "4521").account
        add(45_000, "Swiggy", note = "dinner", accountId = hdfc.id)
        add(20_000, "Blinkit", category = Category.GROCERIES, note = "milk")
        add(12_000, "Metro", category = Category.TRAVEL)

        assertEquals(listOf("Swiggy"), repo.observeActivity(query(words = listOf("swig"))).first().map { it.expense.counterparty })
        assertEquals(listOf("Blinkit"), repo.observeActivity(query(words = listOf("milk"))).first().map { it.expense.counterparty })
        assertEquals(listOf("Blinkit"), repo.observeActivity(query(words = listOf("grocer"))).first().map { it.expense.counterparty })
        assertEquals(listOf("Swiggy"), repo.observeActivity(query(words = listOf("450"), amountRupees = 450)).first().map { it.expense.counterparty })
        assertEquals(listOf("Swiggy"), repo.observeActivity(query(words = listOf("4521"))).first().map { it.expense.counterparty })
        assertEquals(listOf("Swiggy"), repo.observeActivity(query(words = listOf("hdfc"))).first().map { it.expense.counterparty })
        assertTrue(repo.observeActivity(query(words = listOf("zomato"))).first().isEmpty())
        assertEquals(1, repo.observeActivityCount(query(words = listOf("swig"))).first())
    }

    @Test fun sortOrdersNewestOldestAndAmount() = runTest {
        add(10_000, "Low", at = nov(10))
        add(50_000, "High", at = nov(11))
        add(30_000, "Mid", at = nov(12))

        assertEquals(listOf("Mid", "High", "Low"), repo.observeActivity(query(sort = ActivityListSort.NEWEST)).first().map { it.expense.counterparty })
        assertEquals(listOf("Low", "High", "Mid"), repo.observeActivity(query(sort = ActivityListSort.OLDEST)).first().map { it.expense.counterparty })
        assertEquals(listOf("High", "Mid", "Low"), repo.observeActivity(query(sort = ActivityListSort.HIGHEST_AMOUNT)).first().map { it.expense.counterparty })
        assertEquals(listOf("Low", "Mid", "High"), repo.observeActivity(query(sort = ActivityListSort.LOWEST_AMOUNT)).first().map { it.expense.counterparty })
    }

    @Test fun totalsCountAddedRupeeDebitsInTheFilter() = runTest {
        add(45_000, "Swiggy", share = 15_000)
        add(20_000, "Blinkit", category = Category.GROCERIES)
        add(30_000, "Refund", direction = Direction.CREDIT)
        add(10_000, "Waiting", status = ExpenseStatus.DETECTED)
        add(8_000, "Card", category = Category.CARD_BILL)

        val totals = repo.observeActivityTotals(query()).first()
        assertEquals(15_000L + 20_000, totals.spentPaise)
        val groceries = repo.observeActivityTotals(query(categories = listOf(Category.GROCERIES))).first()
        assertEquals(20_000L, groceries.spentPaise)
    }
}
