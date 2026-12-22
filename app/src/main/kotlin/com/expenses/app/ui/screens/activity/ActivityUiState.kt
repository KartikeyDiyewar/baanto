package com.expenses.app.ui.screens.activity

import androidx.compose.runtime.Immutable
import com.expenses.app.data.category.Category
import com.expenses.app.data.category.CustomCategory
import com.expenses.app.data.model.Account
import com.expenses.app.data.model.ActivityListSort
import com.expenses.app.data.model.PaidWith
import com.expenses.app.ui.icons.AppIcon
import com.expenses.parser.Direction
import java.time.LocalDate
import java.time.YearMonth

/**
 * Everything the Activity tab shows: the two numbers for the month at the top and, under them, either the list of
 * payments grouped by day or the empty state. While the person searches, the Search field takes the numbers' place.
 *
 * @param month the month the numbers are for; the tiles read "Spent in Nov".
 * @param spentPaise what the user spent this month, in paise. Only the user's own share of a split counts.
 * @param fromSplitsPaise the part of [spentPaise] that came from split payments, in paise: the person's share of the
 * month's payments linked to a group expense.
 * @param content the list of payments, or [ActivityContent.Empty] when there is nothing to list yet. While searching,
 * only the payments that match both the filter and the search.
 * @param search the Search field and what it found, or null while search is closed.
 * @param range the days the list and the tiles cover.
 * @param filters the extra filters (category, account, direction, amount, sort).
 * @param sheet the bottom sheet that is open, or null.
 * @param hasMore true when more matching payments can be loaded.
 * @param waitingCount how many imported debits still wait for a decision.
 * @param canScanOlder true when SMS tracking is on, so older messages can be read.
 * @param accounts accounts the filter sheet offers.
 * @param customCategories the person's own categories the filter sheet offers.
 * @param today the current day, for Choose dates.
 * @param earliest the first day Choose dates offers, or null.
 */
@Immutable
data class ActivityUiState(
    val month: YearMonth,
    val spentPaise: Long,
    val fromSplitsPaise: Long,
    val content: ActivityContent,
    val search: ActivitySearch? = null,
    val range: ActivityDateRange = ActivityDateRange.allTime(),
    val filters: ActivityExtraFilters = ActivityExtraFilters(),
    val sheet: ActivitySheet? = null,
    val hasMore: Boolean = false,
    val waitingCount: Int = 0,
    val canScanOlder: Boolean = false,
    val accounts: List<Account> = emptyList(),
    val customCategories: List<CustomCategory> = emptyList(),
    val today: LocalDate = LocalDate.now(),
    val earliest: LocalDate? = null,
) {
    /** How many extra filters and a non-default range or sort are on. */
    val activeFilterCount: Int
        get() = filters.activeCount + if (range.preset != ActivityDatePreset.ALL_TIME) 1 else 0
}

/**
 * Search in Activity (v0.3.3 suggestion 2, 72 to 75): the field in the tiles' place and the line under the chips.
 *
 * @param query what is typed in the field.
 * @param found how many payments match and what they count for the person, or null while the field is blank (every
 * payment of the filter is listed and no line is shown).
 */
@Immutable
data class ActivitySearch(
    val query: String,
    val found: ActivityFound? = null,
)

/**
 * What a search found: "3 expenses match · ₹750 in all" (72).
 *
 * @param count how many rows match.
 * @param countedPaise what they add up to for the person, in paise: their share of the added rupee payments that
 * count as spending, as the month counts them. Money in, card bill payments, ignored payments and messages that
 * could not be read add nothing. Zero leaves the total out of the line.
 */
@Immutable
data class ActivityFound(val count: Int, val countedPaise: Long)

/** What is shown under the month numbers. */
@Immutable
sealed interface ActivityContent {
    /** Nothing was added or split yet: no filters, only a note and a button to add a payment by hand. */
    data object Empty : ActivityContent

    /**
     * Payments grouped by day, newest day first, under a row of filters.
     *
     * @param selectedFilter the filter that is switched on; the list holds only payments that match it.
     * @param days the days to show, newest first, each with its payments newest first. Empty when nothing matches
     * the filter; a short note then says so.
     */
    @Immutable
    data class Days(
        val selectedFilter: ActivityFilter,
        val days: List<ActivityDay>,
        /** False when the list is sorted by amount: rows then have no day headings. */
        val groupedByDay: Boolean = true,
    ) : ActivityContent
}

/** The filters above the list, in the order they are shown. */
enum class ActivityFilter {
    /** Every payment. */
    All,

    /** Only the user's own payments. */
    Me,

    /** Only payments in the Family group. */
    Family,

    /** Only payments split with other people: the rows shown as [ActivityItemDetail.Split]. */
    Splits,

    /** Only payments the user chose to ignore. */
    Ignored,
}

/**
 * One day of payments.
 *
 * @param date which day it is; it gives the heading above the rows.
 * @param items the payments of that day, newest first.
 */
@Immutable
data class ActivityDay(
    val date: ActivityDate,
    val items: List<ActivityItem>,
)

/** The heading of a day in the list. */
@Immutable
sealed interface ActivityDate {
    /** The current day, shown as "Today". */
    data object Today : ActivityDate

    /** The day before, shown as "Yesterday". */
    data object Yesterday : ActivityDate

    /**
     * Any earlier day, shown as "12 Nov", or "12 Nov 2025" when [showYear] is true.
     *
     * @param date the day.
     * @param showYear true when the day is in another year than today.
     */
    data class Earlier(val date: LocalDate, val showYear: Boolean) : ActivityDate
}

/** What a row in the list stands for, sent back when it is tapped. */
@Immutable
sealed interface ActivityItemId {
    /**
     * A stored expense.
     *
     * @param expenseId the expense's id.
     */
    data class Expense(val expenseId: Long) : ActivityItemId

    /**
     * A message waiting in Needs review.
     *
     * @param reviewId the review item's id.
     */
    data class Review(val reviewId: Long) : ActivityItemId
}

/**
 * One payment in the list.
 *
 * @param id what the row stands for; it keeps the row in place while the list changes and is sent back on tap.
 * @param title the merchant or payee, for example "Swiggy", or what the SMS called it when it could not be read.
 * Null when the payment names nobody; the row then says "Payment" or "Money in".
 * @param icon the 3D icon of the payment's category.
 * @param amountPaise the amount that counts for the user, in paise: their own share for a split. Null when the
 * amount could not be read.
 * @param detail what sort of payment it is and the facts the row shows about it; see [ActivityItemDetail].
 * @param categoryName the name of the person's own category the payment is in ("Pets"), shown in place of the
 * detail's built-in category (Other); null for a built-in one.
 */
@Immutable
data class ActivityItem(
    val id: ActivityItemId,
    val title: String?,
    val icon: AppIcon,
    val amountPaise: Long?,
    val detail: ActivityItemDetail,
    val categoryName: String? = null,
)

/** How a payment was made, as the second line of a row names it. */
@Immutable
sealed interface PaidWithLabel {
    /**
     * A way of paying, for example "UPI" or "Cash".
     *
     * @param method the way of paying.
     */
    data class Method(val method: PaidWith) : PaidWithLabel

    /**
     * An account or card, for example "HDFC ••4521".
     *
     * @param name the account's name as the person sees it.
     * @param last4 its last digits, or null when unknown.
     */
    data class Account(val name: String, val last4: String?) : PaidWithLabel
}

/** What sort of payment an [ActivityItem] is. It decides the second line and the note under the amount. */
@Immutable
sealed interface ActivityItemDetail {
    /**
     * A payment that is only the user's own. The note reads "Just you".
     *
     * @param category the payment's category.
     * @param paidWith how it was paid.
     */
    data class Personal(val category: Category, val paidWith: PaidWithLabel) : ActivityItemDetail

    /**
     * A payment split with other people. The second line gives the whole bill; the note is the group name.
     *
     * @param category the payment's category.
     * @param totalPaise the whole bill before splitting, in paise.
     * @param groupName the group it was split in, for example "Flat 302".
     */
    data class Split(val category: Category, val totalPaise: Long, val groupName: String) : ActivityItemDetail

    /**
     * A payment in a pooled group such as Family, where nobody owes anybody. The note is the group name.
     *
     * @param category the payment's category.
     * @param paidWith how it was paid.
     * @param groupName the pooled group, for example "Family"; null for the person's own family, shown as "Family".
     */
    data class Pooled(val category: Category, val paidWith: PaidWithLabel, val groupName: String?) :
        ActivityItemDetail

    /**
     * Money that came in: a refund, cashback or money received. It is listed but never counts as spending; the
     * amount is shown with a plus sign and the note says so.
     *
     * @param paidWith the account or way it came in.
     */
    data class MoneyIn(val paidWith: PaidWithLabel) : ActivityItemDetail

    /**
     * A payment of a credit card bill (category Card bill): listed, but never counted as spending, since what the card
     * bought is already counted. The note reads "Not counted" (v0.3.3 17-home-card-bill-paid).
     *
     * @param category the payment's category, Card bill.
     * @param paidWith how it was paid.
     */
    data class CardBill(val category: Category, val paidWith: PaidWithLabel) : ActivityItemDetail

    /**
     * A payment read from SMS that the user ignored. It is listed only under the Ignored filter, never counts, and
     * the note says "Ignored".
     *
     * @param category the payment's category.
     * @param paidWith how it was paid.
     */
    data class Ignored(val category: Category, val paidWith: PaidWithLabel) : ActivityItemDetail

    /**
     * A payment the person marked as lent to a friend (design/spec/screens/02-everyday 274): listed with the cash icon,
     * "Lent to Priya · UPI" and "Not spending" under the amount, never counted. Listed under All and Me, never under
     * Family, Splits or Ignored.
     *
     * @param friend the friend's short name, or null while it is not read yet ("Lent to a friend").
     * @param paidWith how it was paid.
     */
    data class Lent(val friend: String?, val paidWith: PaidWithLabel) : ActivityItemDetail

    /**
     * Money in the person marked as a friend paying back a loan (design/spec/screens/02-everyday 270, 274): listed as
     * money in with the cash icon, "Rahul paid you back · UPI", "+₹2,000" and "Not spending" under it, never counted.
     *
     * @param friend the friend's short name.
     * @param paidWith how it came in.
     */
    data class PaidBack(val friend: String, val paidWith: PaidWithLabel) : ActivityItemDetail

    /** A payment the app could not read fully. The row is outlined and asks the user to check it. */
    data object NeedsReview : ActivityItemDetail
}

/** Everything the user can tap on the Activity tab. */
sealed interface ActivityEvent {
    /** The "+ Add" button next to the title. */
    data object AddClicked : ActivityEvent

    /** The "Add one by hand" button in the empty state. */
    data object AddByHandClicked : ActivityEvent

    /** One of the two month tiles: open Month view for this month. */
    data object MonthClicked : ActivityEvent

    /**
     * A filter chip.
     *
     * @param filter the filter that was tapped.
     */
    data class FilterSelected(val filter: ActivityFilter) : ActivityEvent

    /**
     * A payment row.
     *
     * @param id the [ActivityItem.id] of the row that was tapped.
     */
    data class ItemClicked(val id: ActivityItemId) : ActivityEvent

    /** The round search button beside "+ Add" (73): the Search field takes the tiles' place. */
    data object SearchClicked : ActivityEvent

    /**
     * The person typed in the Search field.
     *
     * @param query the field's new text.
     */
    data class SearchChanged(val query: String) : ActivityEvent

    /** "Clear search" under "No payments match" (74): the field is emptied and every payment shows again. */
    data object SearchCleared : ActivityEvent

    /** Back while searching: search closes and the tiles come back. */
    data object SearchClosed : ActivityEvent

    /** A date-range chip. Custom opens Choose dates. */
    data class RangeSelected(val preset: ActivityDatePreset) : ActivityEvent

    /** The Filters chip: open the filter sheet. */
    data object OpenFilters : ActivityEvent

    /** Close the open sheet without applying a draft. */
    data object CloseSheet : ActivityEvent

    /** Apply the filter sheet's choices. */
    data class ApplyFilters(val filters: ActivityExtraFilters) : ActivityEvent

    /** Clear every extra filter, the date range and the sort. */
    data object ClearFilters : ActivityEvent

    /** Load the next page of matching payments. */
    data object LoadMore : ActivityEvent

    /** The waiting-payments banner: open Review payments. */
    data object ReviewWaitingClicked : ActivityEvent

    /** Scan older SMS: open Tracking start. */
    data object ScanOlderClicked : ActivityEvent

    /** A day picked for From in Choose dates. */
    data class FromPicked(val date: LocalDate) : ActivityEvent

    /** A day picked for To in Choose dates. */
    data class ToPicked(val date: LocalDate) : ActivityEvent

    /** Show in Choose dates. */
    data object ShowDates : ActivityEvent
}

/** The days Activity lists and counts. */
enum class ActivityDatePreset {
    ALL_TIME,
    THIS_MONTH,
    LAST_MONTH,
    LAST_3_MONTHS,
    CUSTOM,
}

/**
 * The range Activity is showing.
 *
 * @param preset the chip that is chosen.
 * @param from the first day, or null for All time.
 * @param to the last day, or null for All time.
 */
@Immutable
data class ActivityDateRange(
    val preset: ActivityDatePreset,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
) {
    companion object {
        fun allTime() = ActivityDateRange(ActivityDatePreset.ALL_TIME)

        fun of(preset: ActivityDatePreset, today: LocalDate): ActivityDateRange {
            val month = YearMonth.from(today)
            return when (preset) {
                ActivityDatePreset.ALL_TIME -> allTime()
                ActivityDatePreset.THIS_MONTH, ActivityDatePreset.CUSTOM ->
                    ActivityDateRange(preset, month.atDay(1), month.atEndOfMonth())
                ActivityDatePreset.LAST_MONTH ->
                    month.minusMonths(1).let { ActivityDateRange(preset, it.atDay(1), it.atEndOfMonth()) }
                ActivityDatePreset.LAST_3_MONTHS ->
                    ActivityDateRange(preset, month.minusMonths(2).atDay(1), today)
            }
        }
    }
}

/** Debit, credit, or both. */
enum class ActivityDirectionFilter { ALL, DEBIT, CREDIT }

/**
 * Extra filters besides the scope chips.
 *
 * @param categories built-in categories; empty with [customCategoryIds] empty means every category.
 * @param customCategoryIds the person's own categories.
 * @param accountId one account, or null.
 * @param paidWith one way of paying, or null.
 * @param direction debit, credit, or all.
 * @param minRupees lowest amount in whole rupees, or null.
 * @param maxRupees highest amount in whole rupees, or null.
 * @param sort the order of the list.
 */
@Immutable
data class ActivityExtraFilters(
    val categories: Set<Category> = emptySet(),
    val customCategoryIds: Set<Long> = emptySet(),
    val accountId: Long? = null,
    val paidWith: PaidWith? = null,
    val direction: ActivityDirectionFilter = ActivityDirectionFilter.ALL,
    val minRupees: Long? = null,
    val maxRupees: Long? = null,
    val sort: ActivityListSort = ActivityListSort.NEWEST,
) {
    val activeCount: Int
        get() = listOf(
            categories.isNotEmpty() || customCategoryIds.isNotEmpty(),
            accountId != null || paidWith != null,
            direction != ActivityDirectionFilter.ALL,
            minRupees != null || maxRupees != null,
            sort != ActivityListSort.NEWEST,
        ).count { it }

    val directionOrNull: Direction?
        get() = when (direction) {
            ActivityDirectionFilter.ALL -> null
            ActivityDirectionFilter.DEBIT -> Direction.DEBIT
            ActivityDirectionFilter.CREDIT -> Direction.CREDIT
        }

    /** True when Needs review rows cannot match: they have no category, account, direction or amount. */
    val hidesReviews: Boolean
        get() = categories.isNotEmpty() || customCategoryIds.isNotEmpty() ||
            accountId != null || paidWith != null ||
            direction != ActivityDirectionFilter.ALL ||
            minRupees != null || maxRupees != null
}

/** The month Month view opens on from Activity's tiles. Multi-month ranges open the current month. */
internal fun ActivityUiState.monthOpenedFromTiles(): YearMonth = when (range.preset) {
    ActivityDatePreset.LAST_MONTH -> range.from?.let(YearMonth::from) ?: month.minusMonths(1)
    ActivityDatePreset.THIS_MONTH, ActivityDatePreset.ALL_TIME, ActivityDatePreset.LAST_3_MONTHS,
    ActivityDatePreset.CUSTOM,
    -> month
}

/** The bottom sheet over Activity. */
@Immutable
sealed interface ActivitySheet {
    /** Category, account, direction, amount and sort. */
    data class Filters(val draft: ActivityExtraFilters) : ActivitySheet

    /** Custom date range. */
    data class Dates(val from: LocalDate, val to: LocalDate, val wrongOrder: Boolean = false) : ActivitySheet
}
