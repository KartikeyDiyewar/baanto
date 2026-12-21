package com.expenses.app.data.model

import com.expenses.app.data.category.Category
import com.expenses.parser.Direction
import java.time.Instant

/** How Activity orders the payments it lists. */
enum class ActivityListSort {
    /** Newest payment first. */
    NEWEST,

    /** Oldest payment first. */
    OLDEST,

    /** Largest amount first. */
    HIGHEST_AMOUNT,

    /** Smallest amount first. */
    LOWEST_AMOUNT,
}

/**
 * What Activity asks Room for: the statuses and extra filters of the list, the search words, the sort and how many
 * rows to read. Search matches payee, note, category, amount and account or instrument; the SMS text is never read.
 *
 * @param statuses which statuses to list (ADDED and LENT under All, IGNORED under Ignored).
 * @param from start of the date range, included, or null for no start.
 * @param to end of the date range, excluded, or null for no end.
 * @param scope Me or Family, or null for every scope.
 * @param includeLent true to list LENT payments with the ADDED ones (All and Me).
 * @param lentIgnoresScope true when LENT payments are listed even if [scope] is Me (they stay the person's own).
 * @param splitsOnly true to list only payments linked to a group expense.
 * @param categories built-in categories to keep; empty with [customCategoryIds] empty means every category.
 * @param customCategoryIds the person's own categories to keep.
 * @param accountId one account, or null for every account.
 * @param paidWith one way of paying, or null for every way.
 * @param direction DEBIT, CREDIT, or null for both.
 * @param minAmountMinor lowest amount in paise, included, or null.
 * @param maxAmountMinor highest amount in paise, included, or null.
 * @param searchWords lower-case words that must all match; empty for no search.
 * @param searchAmountRupees the whole search read as whole rupees, or null.
 * @param matchingCategories built-in categories whose names match the search.
 * @param categoryLabels the name of each built-in category as the person reads it, for per-word search.
 * @param sort the order of the rows.
 * @param limit how many rows to read; [NO_LIMIT] reads every match.
 * @param hideUntrackedCredits true to leave out credits of accounts the person switched off, as the Activity list does.
 */
data class ActivityListQuery(
    val statuses: List<ExpenseStatus>,
    val from: Instant? = null,
    val to: Instant? = null,
    val scope: ExpenseScope? = null,
    val includeLent: Boolean = false,
    val lentIgnoresScope: Boolean = false,
    val splitsOnly: Boolean = false,
    val categories: List<Category> = emptyList(),
    val customCategoryIds: List<Long> = emptyList(),
    val accountId: Long? = null,
    val paidWith: PaidWith? = null,
    val direction: Direction? = null,
    val minAmountMinor: Long? = null,
    val maxAmountMinor: Long? = null,
    val searchWords: List<String> = emptyList(),
    val searchAmountRupees: Long? = null,
    val matchingCategories: List<Category> = emptyList(),
    val categoryLabels: Map<Category, String> = emptyMap(),
    val sort: ActivityListSort = ActivityListSort.NEWEST,
    val limit: Int = NO_LIMIT,
    val hideUntrackedCredits: Boolean = true,
) {
    /** True when the person typed a search. */
    val searching: Boolean get() = searchWords.isNotEmpty() || searchAmountRupees != null

    /** True when a category filter is on. */
    val filteringCategories: Boolean get() = categories.isNotEmpty() || customCategoryIds.isNotEmpty()

    companion object {
        /** Read every matching row. */
        const val NO_LIMIT: Int = -1
    }
}

/**
 * Counted spending of an Activity query: the person's share of added rupee debits that count as spending, and the
 * part of that from splits.
 *
 * @param spentPaise what counts as spent, in paise.
 * @param fromSplitsPaise the part of [spentPaise] from split payments, in paise.
 */
data class ActivityListTotals(
    val spentPaise: Long,
    val fromSplitsPaise: Long,
)
