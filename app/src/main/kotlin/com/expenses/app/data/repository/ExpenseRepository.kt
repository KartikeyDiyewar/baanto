package com.expenses.app.data.repository

import com.expenses.app.data.category.Category
import com.expenses.app.data.category.CategoryChoice
import com.expenses.app.data.category.CategoryGuesser
import com.expenses.app.data.db.ActivityListSql
import com.expenses.app.data.db.CategoryRuleDao
import com.expenses.app.data.db.ExpenseDao
import com.expenses.app.data.model.ActivityListQuery
import com.expenses.app.data.model.ActivityListTotals
import com.expenses.app.data.model.CategoryRule
import com.expenses.app.data.model.CategoryTotal
import com.expenses.app.data.model.DayExpenses
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseScope
import com.expenses.app.data.model.ExpenseSource
import com.expenses.app.data.model.ExpenseStatus
import com.expenses.app.data.model.ExpenseWithAccount
import com.expenses.app.data.model.OwnPayment
import com.expenses.app.data.model.PaidWith
import com.expenses.app.data.model.payee
import com.expenses.app.lend.LendMath
import com.expenses.parser.Direction
import com.expenses.parser.Duplicates
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Expenses and payments: what the person spent, what waits for a decision, and every change they make.
 *
 * Reads are [Flow]s that emit again whenever the data changes; writes are main-safe suspend functions. Months and
 * days are in the time zone of [clock].
 *
 * Month rule: a month's spending is the sum of [Expense.myShareMinor] over expenses that are ADDED, DEBIT and in
 * rupees, whose [Expense.occurredAt] falls in the month. DETECTED and IGNORED payments never count. Credits
 * (refunds, cashback, money received) are listed but never count, and never reduce the total. Payments of a card bill
 * (category Card bill) are listed but never count: what the card bought is already counted. Both scopes count:
 * a FAMILY expense also counts in the payer's own month.
 *
 * Categories of the person's own: every write checks, in its own transaction, that the one it is given still exists
 * ([live]); one deleted meanwhile (a screen still held it in a draft) is written as its fallback, Other, "Do this
 * every time" with it ends the payee's rule ([rememberCategory]), and a rule that still names one is not followed
 * ([ruleFor]). Nothing in the database links the two.
 *
 * Sharing (docs/family.md 7.4): every write that can change whether a payment is shared in the family month, or what
 * is shared of it, tells [personalChanges] inside its own transaction ([PersonalChangeListener.onChanged]), and
 * [delete] and [deleteSmsBefore] tell it before rows go ([PersonalChangeListener.onDeleting]).
 *
 * Lent to a friend (0.4.0): a payment marked as lent has the status [ExpenseStatus.LENT]. Every total and list above
 * asks for ADDED (or DETECTED, or IGNORED), so a lent payment is in none of them and never counts; the lists that show
 * it read [observeLentMonth] and [observeLatestLent]. [markLent] and [unmarkLent] are called by
 * [com.expenses.app.lend.LendRepository] inside its transaction.
 *
 * @param personalChanges the listener, read on each write (the app's is made after this repository).
 * @param afterDeleting runs inside the transaction of [delete] and [deleteSmsBefore], after the rows are gone: the app
 * clears the ids loans and repayments keep of them ([com.expenses.app.lend.LendDao.clearMissingPayments]).
 */
class ExpenseRepository(
    private val expenses: ExpenseDao,
    private val rules: CategoryRuleDao,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val personalChanges: () -> PersonalChangeListener = { PersonalChangeListener.None },
    private val afterDeleting: suspend () -> Unit = {},
) {
    /** What the person spent in [month], in paise (see the month rule above). */
    fun observeMonthTotal(month: YearMonth): Flow<Long> {
        val (from, to) = bounds(month)
        return expenses.observeSpent(from, to, Expense.INR)
    }

    /** Every ADDED expense of [month], debits and credits, newest first. */
    fun observeMonth(month: YearMonth): Flow<List<ExpenseWithAccount>> {
        val (from, to) = bounds(month)
        return expenses.observeAdded(from, to)
    }

    /**
     * Every ADDED expense from [from] to [to], both days included (days in the time zone of the clock), debits and
     * credits, newest first: what Statistics counts with the month rule (v0.3.3 item 9). A month read here gives the
     * same rows as [observeMonth].
     */
    fun observeAddedBetween(from: LocalDate, to: LocalDate): Flow<List<ExpenseWithAccount>> {
        val (start, end) = bounds(from, to)
        return expenses.observeAdded(start, end)
    }

    /**
     * The day (in the time zone of the clock) of the earliest ADDED expense, or null when nothing was added: the first
     * day Statistics' Choose dates offers, with the tracking start.
     */
    fun observeFirstAddedDay(): Flow<LocalDate?> =
        expenses.observeFirstAddedAt().map { first -> first?.atZone(clock.zone)?.toLocalDate() }

    /**
     * The month (in the time zone of the clock) of the earliest ADDED expense, or null when nothing was added: with the
     * tracking start, the first month Month view goes back to.
     */
    fun observeFirstAddedMonth(): Flow<YearMonth?> =
        expenses.observeFirstAddedAt().map { first -> first?.let { YearMonth.from(it.atZone(clock.zone)) } }

    /** The ADDED expenses of [month] grouped by day, newest day first; days with no expense are left out. */
    fun observeByDay(month: YearMonth): Flow<List<DayExpenses>> = observeMonth(month).map { list ->
        list.groupBy { it.expense.occurredAt.atZone(clock.zone).toLocalDate() }
            .map { (date, items) -> DayExpenses(date, items, items.sumOf { spentShare(it.expense) }) }
    }

    /**
     * The counted spending of [month] per category, largest first. Categories with nothing spent are left out, and so
     * are card bill payments ([observeNotCountedTotals]).
     */
    fun observeCategoryTotals(month: YearMonth): Flow<List<CategoryTotal>> {
        val (from, to) = bounds(month)
        return expenses.observeCategoryTotals(from, to, Expense.INR)
    }

    /**
     * The ADDED rupee debits of [month] in categories that are not spending (Card bill, [Category.countsAsSpending]),
     * per category, largest first: Month view lists them under "Not counted in spending".
     */
    fun observeNotCountedTotals(month: YearMonth): Flow<List<CategoryTotal>> {
        val (from, to) = bounds(month)
        return expenses.observeNotCountedTotals(from, to, Expense.INR)
    }

    /** The newest [limit] ADDED expenses, debits and credits. */
    fun observeLatest(limit: Int): Flow<List<ExpenseWithAccount>> = expenses.observeLatest(limit)

    /**
     * Activity's list: payments that match [query]'s filters, search and sort, at most [ActivityListQuery.limit]
     * of them. Search reads the whole stored history, never a newest-N slice, and never the SMS text.
     */
    fun observeActivity(query: ActivityListQuery): Flow<List<ExpenseWithAccount>> =
        expenses.observeActivity(ActivityListSql.list(query))

    /** How many payments match [query], ignoring its limit: whether Activity has more to load. */
    fun observeActivityCount(query: ActivityListQuery): Flow<Int> =
        expenses.observeActivityCount(ActivityListSql.count(query.copy(limit = ActivityListQuery.NO_LIMIT)))

    /** Counted spending of the payments that match [query], for Activity's tiles. */
    fun observeActivityTotals(query: ActivityListQuery): Flow<ActivityListTotals> =
        expenses.observeActivityTotals(ActivityListSql.totals(query.copy(limit = ActivityListQuery.NO_LIMIT)))

    /**
     * Every expense of account [accountId] that happened from [from] (included) to [to] (excluded), oldest first, of
     * every direction and status: the card payments and card credits of a card bill (docs/card-bills.md 2.1).
     */
    fun observeOnAccount(accountId: Long, from: Instant, to: Instant): Flow<List<Expense>> =
        expenses.observeOnAccount(accountId, from, to)

    /**
     * Every Card bill payment that happened from [from] (included) to [to] (excluded), oldest first, with its account:
     * rupee debits in the Card bill category, of every status, not made on a credit card (docs/card-bills.md 2.2, Card
     * bill payments).
     */
    fun observeCardBillPayments(from: Instant, to: Instant): Flow<List<ExpenseWithAccount>> =
        expenses.observeCardBillPayments(from, to)

    /**
     * The person said the payments [ids] did not pay the bill they were matched to ("Undo" on Home's "Bill marked as
     * paid", D29): from now on they pay no bill, and the bill is open again unless something else paid it.
     */
    suspend fun undoBillMatch(ids: Collection<Long>) = transactions.run {
        ids.distinct().chunked(MAX_IDS_PER_QUERY).forEach { expenses.undoBillMatch(it) }
    }

    /** The newest [limit] payments the person ignored. */
    fun observeIgnored(limit: Int): Flow<List<ExpenseWithAccount>> = expenses.observeIgnored(limit)

    /**
     * Payments read from SMS that wait for Add, Split or Ignore, newest first. Payments from an account the person
     * switched off are left out (and come back if it is switched on again).
     */
    fun observeDetected(): Flow<List<ExpenseWithAccount>> = expenses.observeDetected()

    /**
     * The Review payments stack: debits read from SMS that wait for a decision, oldest first. Like [observeDetected],
     * payments of an account the person switched off are left out; money in is never in it.
     */
    fun observeWaiting(): Flow<List<ExpenseWithAccount>> = expenses.observeWaitingDebits()

    /**
     * Adds the waiting payments [ids] to the person's expenses in one transaction, each with the category it has now
     * (the suggested one, or the one the person chose on the card). Ids that are no longer waiting debits (added or
     * ignored elsewhere meanwhile, deleted, or money in) are left alone.
     *
     * @return the ids that were added; pass them to [backToWaiting] to undo.
     */
    suspend fun addWaiting(ids: Collection<Long>): List<Long> = transactions.run {
        val waiting = ids.distinct().chunked(MAX_IDS_PER_QUERY).flatMap { expenses.waitingDebitsAmong(it) }
        waiting.chunked(MAX_IDS_PER_QUERY).forEach { expenses.setStatusAll(it, ExpenseStatus.ADDED) }
        changed(waiting)
        waiting
    }

    /**
     * Ignores the waiting payments [ids] in one transaction, dropping their SMS text as [ignore] does. Ids that are
     * no longer waiting debits are left alone.
     *
     * @return the ids that were ignored; pass them to [backToWaiting] to undo.
     */
    suspend fun ignoreWaiting(ids: Collection<Long>): List<Long> = transactions.run {
        val waiting = ids.distinct().chunked(MAX_IDS_PER_QUERY).flatMap { expenses.waitingDebitsAmong(it) }
        waiting.chunked(MAX_IDS_PER_QUERY).forEach { expenses.ignoreAll(it) }
        changed(waiting)
        waiting
    }

    /**
     * Undo on Review payments: the payments [ids] read from SMS that were added or ignored are DETECTED again, with
     * the category they had. Their notification does not come back. An ignored payment comes back without its SMS
     * text: it was dropped when it was ignored and is not kept anywhere for an undo.
     *
     * @return the ids that are waiting again.
     */
    suspend fun backToWaiting(ids: Collection<Long>): List<Long> = transactions.run {
        val decided = ids.distinct().chunked(MAX_IDS_PER_QUERY).flatMap { expenses.decidedSmsAmong(it) }
        decided.chunked(MAX_IDS_PER_QUERY).forEach { expenses.setStatusAll(it, ExpenseStatus.DETECTED) }
        changed(decided)
        decided
    }

    /** One expense with its account; emits null once it is deleted or when the id is unknown. */
    fun observe(id: Long): Flow<ExpenseWithAccount?> = expenses.observe(id)

    /** One expense, or null. */
    suspend fun get(id: Long): Expense? = expenses.get(id)

    /**
     * The personal row linked to group expense [groupExpenseId] (the person's own payment, or the mirror of their
     * share when someone else paid), or null when the person has no row for it (they neither paid nor have a share).
     * The Group page opens Expense detail of this row.
     */
    suspend fun findByGroupExpense(groupExpenseId: String): Expense? = expenses.findByGroupExpense(groupExpenseId)

    /**
     * Stores a new expense as given and returns its id. Used by the SMS reader for detected payments. Throws
     * [android.database.sqlite.SQLiteConstraintException] when an expense from the same SMS is already stored.
     */
    suspend fun insert(expense: Expense): Long =
        if (expense.customCategoryId == null) expenses.insert(expense) else transactions.run { expenses.insert(live(expense)) }

    /**
     * Adds a detected payment to the person's expenses with their choices from Add to expenses. When
     * [alwaysThisCategory] is true and the payment names a payee (a name, or else its UPI ID, as the screen shows it),
     * later payments to that payee get [category] and wait with [scope] pre-selected ("Swiggy is always Food · Family",
     * docs/family.md 8.5).
     *
     * @param customCategoryId the person's own category, with [category] its fallback Other; null for a built-in one.
     */
    suspend fun add(
        id: Long,
        category: Category,
        scope: ExpenseScope = ExpenseScope.ME,
        note: String? = null,
        alwaysThisCategory: Boolean = false,
        customCategoryId: Long? = null,
    ) {
        val asked = CategoryChoice(category, customCategoryId)
        transactions.run {
            val choice = live(asked)
            expenses.add(id, choice.category, choice.customId, scope, note?.takeIf { it.isNotBlank() })
            if (alwaysThisCategory) {
                expenses.get(id)?.payee?.let { rememberCategory(it, asked, scope) }
            }
            changed(listOf(id))
        }
    }

    /**
     * Marks a payment as not an expense. The row is kept, so the same SMS is not offered again, but its SMS text is
     * dropped: only expenses keep their original message.
     */
    suspend fun ignore(id: Long) = transactions.run {
        expenses.ignore(id)
        changed(listOf(id))
    }

    /** Takes back Add (the Undo on Expense added): the payment is DETECTED again and waits for a decision. */
    suspend fun undoAdd(id: Long) = transactions.run {
        expenses.setStatus(id, ExpenseStatus.DETECTED)
        changed(listOf(id))
    }

    /**
     * Edit details on Review payments: changes a payment that still waits without deciding it. It stays DETECTED, and
     * its amount, date and account stay as the SMS gave them. With [alwaysThisCategory] and a payee, later payments to
     * that merchant get [category] and wait with [scope], as "Do this every time" on Add to expenses does. The rule is
     * kept for the payee the payment shows after the edit: its name, else its UPI ID.
     *
     * @param payee the payee typed, or null to keep the one the payment has. A blank one clears the name, so the
     * payment shows its UPI ID again, as on Add to expenses. An untouched payee known only by its UPI ID stays so: it
     * is not turned into a name.
     * @param note the note, or null or blank for none.
     * @param customCategoryId the person's own category, with [category] its fallback Other; null for a built-in one.
     * @return true when the payment was edited; false when it no longer waits (added, ignored or deleted elsewhere).
     */
    suspend fun editWaiting(
        id: Long,
        payee: String?,
        category: Category,
        scope: ExpenseScope,
        note: String?,
        alwaysThisCategory: Boolean,
        customCategoryId: Long? = null,
    ): Boolean = transactions.run {
        val asked = CategoryChoice(category, customCategoryId)
        val choice = live(asked)
        val row = expenses.get(id)
        val counterparty = if (payee == null) row?.counterparty else payee.trim().ifEmpty { null }
        val edited = row != null &&
            expenses.editWaiting(id, counterparty, choice.category, choice.customId, scope, note?.trim()?.ifEmpty { null }) > 0
        if (edited) {
            val shownPayee = counterparty ?: row?.counterpartyVpa
            if (alwaysThisCategory && shownPayee != null) rememberCategory(shownPayee, asked, scope)
            changed(listOf(id))
        }
        edited
    }

    /**
     * Changes the category of one expense: a built-in [category], or the person's own [customCategoryId] with the
     * fallback Other in [category].
     */
    suspend fun setCategory(id: Long, category: Category, customCategoryId: Long? = null) {
        val asked = CategoryChoice(category, customCategoryId)
        transactions.run {
            val choice = live(asked)
            expenses.setCategory(id, choice.category, choice.customId)
            changed(listOf(id))
        }
    }

    /**
     * Puts each expense of [changes] in its category, in one transaction: "Move all" on Expense detail and its Undo
     * (v0.3.3 77). One of the person's own categories deleted meanwhile is written as its fallback, Other. The group
     * expense of a split is not changed here: `CategoryWriter.storeAll` changes it first.
     */
    suspend fun setCategories(changes: Map<Long, CategoryChoice>) {
        if (changes.isEmpty()) return
        transactions.run {
            changes.forEach { (id, asked) ->
                val choice = live(asked)
                expenses.setCategory(id, choice.category, choice.customId)
            }
            changed(changes.keys)
        }
    }

    /**
     * The person's own added payments to the payee of [expense] made before it, oldest first, for "Change the others
     * too?" on Expense detail (v0.3.3 76 to 78): debits whose payee, as the app shows it (the name, else the UPI ID),
     * is the same after [CategoryGuesser.merchantKey], whatever category they are in now. A friend's expense mirrored
     * here, payments that wait or were ignored, and money in are left out. Empty when [expense] names no payee.
     */
    suspend fun olderToSamePayee(expense: Expense): List<OwnPayment> {
        val key = expense.payee?.let(CategoryGuesser::merchantKey)?.takeIf { it.isNotEmpty() } ?: return emptyList()
        return expenses.ownPaymentsBefore(expense.id, expense.occurredAt)
            .filter { other -> other.payee?.let(CategoryGuesser::merchantKey) == key }
    }

    /** Replaces an expense with an edited copy (same id). */
    suspend fun update(expense: Expense) = transactions.run {
        expenses.update(live(expense))
        changed(listOf(expense.id))
    }

    /**
     * Deletes an expense. A Family payment shared in the family month leaves it (docs/family.md 7.3). A loan made from
     * it stays without its payment, and so does a repayment made from it (spec b11).
     */
    suspend fun delete(id: Long) = transactions.run {
        expenses.get(id)?.let { personalChanges().onDeleting(listOf(it)) }
        expenses.delete(id)
        afterDeleting()
    }

    /**
     * Stores an expense the person typed in: a rupee debit, ADDED straight away, with source MANUAL. Returns its id.
     *
     * @param amountMinor the amount in paise, more than 0.
     * @param counterparty what it was for or who was paid, or null.
     * @param category its category.
     * @param occurredAt when it happened; now when not given.
     * @param paidWith how it was paid.
     * @param note the person's note, or null.
     * @param scope who it counts for.
     * @param customCategoryId the person's own category, with [category] its fallback Other; null for a built-in one.
     */
    suspend fun addManual(
        amountMinor: Long,
        counterparty: String?,
        category: Category,
        occurredAt: Instant = clock.instant(),
        paidWith: PaidWith = PaidWith.CASH,
        note: String? = null,
        scope: ExpenseScope = ExpenseScope.ME,
        customCategoryId: Long? = null,
    ): Long {
        val asked = CategoryChoice(category, customCategoryId)
        require(amountMinor > 0) { "amountMinor must be more than 0" }
        return transactions.run {
            val choice = live(asked)
            val id = expenses.insert(
                Expense(
                    amountMinor = amountMinor,
                    direction = Direction.DEBIT,
                    counterparty = counterparty?.trim()?.takeIf { it.isNotEmpty() },
                    category = choice.category,
                    customCategoryId = choice.customId,
                    occurredAt = occurredAt,
                    source = ExpenseSource.MANUAL,
                    status = ExpenseStatus.ADDED,
                    paidWith = paidWith,
                    note = note?.takeIf { it.isNotBlank() },
                    scope = scope,
                ),
            )
            changed(listOf(id))
            id
        }
    }

    /**
     * Stored payments that may be the same payment as a newly read SMS: same direction, amount and currency, and
     * either the same [referenceId] or an SMS received within [window] of [receivedAt]. The SMS reader decides with
     * the same rules as [Duplicates.keepBankCopies] which one to keep.
     */
    suspend fun findPossibleCopies(
        direction: Direction,
        amountMinor: Long,
        currency: String,
        receivedAt: Instant,
        referenceId: String?,
        window: Duration = Duration.ofMillis(Duplicates.DEFAULT_WINDOW_MILLIS),
    ): List<Expense> = expenses.findPossibleCopies(
        direction = direction,
        amountMinor = amountMinor,
        currency = currency,
        referenceId = referenceId,
        from = receivedAt.minus(window),
        to = receivedAt.plus(window),
    )

    /**
     * Deletes the payments read from SMS that arrived before [before], whatever the person decided about them. Those
     * shared in the family month leave it (docs/family.md 7.3). Loans and repayments made from them stay, without
     * their payment (spec b11).
     */
    suspend fun deleteSmsBefore(before: Instant) = transactions.run {
        val shared = expenses.familyIdsOfSmsBefore(before).mapNotNull { expenses.get(it) }
        if (shared.isNotEmpty()) personalChanges().onDeleting(shared)
        expenses.deleteSmsBefore(before)
        afterDeleting()
    }

    /**
     * Marks payment [id] as lent (spec b3), inside the caller's transaction or its own: when [LendMath.canLend] allows
     * it, its status becomes LENT and nothing else of it changes (category, scope, note, payee and SMS text stay). A
     * Family payment shared in the family month leaves it.
     *
     * @return the status it had before, for "Not lent"; null when it cannot be lent (gone, split, a card bill
     * payment, money in, already lent, another currency), and then nothing is written.
     */
    suspend fun markLent(id: Long): ExpenseStatus? = transactions.run {
        val row = expenses.get(id)
        if (row == null || !LendMath.canLend(row)) {
            null
        } else {
            expenses.setStatus(id, ExpenseStatus.LENT)
            changed(listOf(id))
            row.status
        }
    }

    /**
     * "Not lent" (spec b4): payment [id] goes back to [prior] (DETECTED, ADDED or IGNORED), only while it is still
     * LENT. An added Family payment is shared in the family month again.
     *
     * @return true when it was put back.
     */
    suspend fun unmarkLent(id: Long, prior: ExpenseStatus): Boolean = transactions.run {
        val back = if (prior == ExpenseStatus.LENT) ExpenseStatus.DETECTED else prior
        if (expenses.get(id)?.status != ExpenseStatus.LENT) {
            false
        } else {
            expenses.setStatus(id, back)
            changed(listOf(id))
            true
        }
    }

    /**
     * The payments of [month] marked as lent, newest first, with their accounts: Month view's day lists and its
     * "Lent" line (A 18). Never counted in any total.
     */
    fun observeLentMonth(month: YearMonth): Flow<List<ExpenseWithAccount>> {
        val (from, to) = bounds(month)
        return expenses.observeLent(from, to)
    }

    /** The newest [limit] payments marked as lent, with their accounts: Home's Latest and Activity (A 16, A 17). */
    fun observeLatestLent(limit: Int): Flow<List<ExpenseWithAccount>> = expenses.observeLatestLent(limit)

    /**
     * The built-in category for a payment to [counterparty] (UPI address [vpa]): the person's "always this category"
     * choice for that merchant when there is one ([ruleFor]; Other for one of their own), otherwise
     * [CategoryGuesser]'s guess. [guessChoice] gives their own category too.
     */
    suspend fun guessCategory(counterparty: String?, vpa: String? = null): Category = guessChoice(counterparty, vpa).category

    /**
     * The category for a payment to [counterparty] (UPI address [vpa]): the person's "always this category" choice
     * for that merchant when there is one ([ruleFor]), one of their own included, otherwise [CategoryGuesser]'s guess.
     */
    suspend fun guessChoice(counterparty: String?, vpa: String? = null): CategoryChoice =
        ruleFor(counterparty, vpa)?.let { CategoryChoice(it.category, it.customCategoryId) }
            ?: CategoryChoice(CategoryGuesser.guess(counterparty, vpa))

    /**
     * Remembers that payments to [counterparty] always get [category] and, when [scope] is given, wait with that scope
     * pre-selected ("Do this every time", docs/family.md 8.5). With no [scope], a scope the rule already had stays.
     * [counterparty] is the payee as the app shows it: a name, or a UPI ID when the SMS gave no name.
     */
    suspend fun rememberCategory(counterparty: String, category: Category, scope: ExpenseScope? = null) =
        rememberCategory(counterparty, CategoryChoice(category), scope)

    /**
     * Like the other [rememberCategory], for a [choice] that may be one of the person's own categories. One deleted
     * meanwhile ends the payee's rule instead, as if it had been kept just before and ended with the category: the
     * payee is guessed again.
     */
    suspend fun rememberCategory(counterparty: String, choice: CategoryChoice, scope: ExpenseScope? = null) {
        val key = CategoryGuesser.merchantKey(counterparty)
        if (key.isEmpty()) return
        transactions.run {
            if (live(choice) != choice) {
                rules.delete(key)
            } else {
                rules.upsert(CategoryRule(key, choice.category, scope ?: rules.get(key)?.scope, choice.customId))
            }
        }
    }

    /**
     * Who a new payment to [counterparty] (UPI address [vpa]) counts for while it waits: the scope of the person's "Do
     * this every time" rule for that merchant ([ruleFor]), else [ExpenseScope.ME] (docs/family.md 8.5). It is only
     * pre-selected: a payment is never added without a tap.
     */
    suspend fun guessScope(counterparty: String?, vpa: String? = null): ExpenseScope =
        ruleFor(counterparty, vpa)?.scope ?: ExpenseScope.ME

    /**
     * The person's "Do this every time" rule for a payment to [counterparty] at UPI address [vpa]: the rule kept for
     * the name, else the one kept for the UPI ID (made on a payment the SMS named only by its UPI ID), else null. A
     * rule naming one of the person's own categories that is gone has ended, as deleting the category ends its rules.
     */
    private suspend fun ruleFor(counterparty: String?, vpa: String?): CategoryRule? =
        listOf(counterparty, vpa).firstNotNullOfOrNull { payee ->
            payee?.let(CategoryGuesser::merchantKey)?.takeIf { it.isNotEmpty() }?.let { rules.get(it) }
                ?.takeIf { rule -> rule.customCategoryId?.let { expenses.customCategoryExists(it) } != false }
        }

    /**
     * [choice] as it may be written now: one of the person's own categories deleted meanwhile is its fallback, Other.
     * Called inside the write's transaction, so a delete cannot come between the check and the write.
     */
    private suspend fun live(choice: CategoryChoice): CategoryChoice {
        val id = choice.customId ?: return choice
        return if (expenses.customCategoryExists(id)) choice else CategoryChoice(Category.OTHER)
    }

    /** [expense] as it may be written now: an own category deleted meanwhile is taken off, leaving its fallback. */
    private suspend fun live(expense: Expense): Expense {
        val id = expense.customCategoryId ?: return expense
        return if (expenses.customCategoryExists(id)) expense else expense.copy(customCategoryId = null)
    }

    /** Tells the listener that rows [ids] changed (inside the caller's transaction). */
    private suspend fun changed(ids: Collection<Long>) {
        if (ids.isNotEmpty()) personalChanges().onChanged(ids)
    }

    private fun spentShare(expense: Expense): Long =
        if (expense.status == ExpenseStatus.ADDED && expense.direction == Direction.DEBIT && expense.currency == Expense.INR &&
            expense.category.countsAsSpending
        ) {
            expense.myShareMinor
        } else {
            0
        }

    private fun bounds(month: YearMonth): Pair<Instant, Instant> = bounds(month.atDay(1), month.atEndOfMonth())

    /** From the start of [from] to the start of the day after [to], in the time zone of the clock: one rule for months and ranges. */
    private fun bounds(from: LocalDate, to: LocalDate): Pair<Instant, Instant> {
        val zone = clock.zone
        return from.atStartOfDay(zone).toInstant() to to.plusDays(1).atStartOfDay(zone).toInstant()
    }

    private companion object {
        /** SQLite allows 999 bound values per statement; ids are passed in chunks below that. */
        const val MAX_IDS_PER_QUERY = 900
    }
}
