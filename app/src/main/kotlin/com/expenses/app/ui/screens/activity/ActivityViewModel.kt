package com.expenses.app.ui.screens.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expenses.app.data.category.Category
import com.expenses.app.data.category.CustomCategory
import com.expenses.app.data.model.Account
import com.expenses.app.data.model.ActivityListQuery
import com.expenses.app.data.model.ActivityListSort
import com.expenses.app.data.model.ActivityListTotals
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseScope
import com.expenses.app.data.model.ExpenseStatus
import com.expenses.app.data.model.ExpenseWithAccount
import com.expenses.app.data.model.payee
import com.expenses.app.data.model.ReviewItem
import com.expenses.app.data.repository.ExpenseRepository
import com.expenses.app.data.repository.ReviewRepository
import com.expenses.app.data.settings.TrackingMode
import com.expenses.app.groups.data.SplitLabel
import com.expenses.app.lend.LendLabel
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.time.minuteTicks
import com.expenses.parser.Direction
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * Holds the Activity tab: spending for the chosen range, every matching payment grouped by day, and filters for
 * date, category, account, direction, amount and sort. The list pages through the whole stored history.
 *
 * Search matches payee, note, category, amount and account or instrument across the full Room database, never the
 * SMS text, and combines with the active filters.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModel(
    private val expenses: ExpenseRepository,
    reviews: ReviewRepository,
    private val clock: Clock,
    splitLabels: Flow<Map<String, SplitLabel>> = flowOf(emptyMap()),
    categoryName: (Category) -> String = { it.name },
    compute: CoroutineDispatcher = Dispatchers.Default,
    lendLabels: Flow<Map<Long, LendLabel>> = flowOf(emptyMap()),
    accounts: Flow<List<Account>> = flowOf(emptyList()),
    customCategories: Flow<List<CustomCategory>> = flowOf(emptyList()),
    trackingStartAt: Flow<Instant?> = flowOf(null),
    trackingMode: Flow<TrackingMode?> = flowOf(null),
) : ViewModel() {
    private val filter = MutableStateFlow(ActivityFilter.All)
    private val range = MutableStateFlow(ActivityDateRange.allTime())
    private val extra = MutableStateFlow(ActivityExtraFilters())
    private val search = MutableStateFlow<String?>(null)
    private val limit = MutableStateFlow(PAGE_SIZE)
    private val sheet = MutableStateFlow<ActivitySheet?>(null)

    private val categoryNames: Map<Category, String> = Category.entries.associateWith(categoryName)

    private val now = minuteTicks(clock).shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 1)

    private val todayFlow = now.map { it.atZone(clock.zone).toLocalDate() }.distinctUntilChanged()

    private val queryFlow = combine(filter, range, extra, search, limit) { selected, dates, filters, typed, page ->
        QueryChoice(selected, dates, filters, typed, page)
    }.combine(todayFlow) { choice, today -> choice to choice.toQuery(today, categoryNames, clock.zone) }

    private val lists = queryFlow.flatMapLatest { (queryChoice, query) ->
        val choice = Choice(queryChoice.selected, queryChoice.range, queryChoice.extra, queryChoice.typed, null, queryChoice.limit)
        val searching = queryChoice.typed?.let(ActivitySearchQuery::parse) != null
        val read = if (searching) query.copy(limit = ActivityListQuery.NO_LIMIT) else query
        val labels = combine(splitLabels, lendLabels) { split, lend -> split to lend }
        combine(
            expenses.observeActivity(read),
            expenses.observeActivityCount(read),
            expenses.observeActivityTotals(query.copy(limit = ActivityListQuery.NO_LIMIT)),
            reviews.observeOpen(),
            labels,
        ) { rows, count, totals, openReviews, (split, lend) ->
            Lists(rows, count, totals, openReviews, split, lend, choice)
        }
    }

    private val extras = combine(accounts, customCategories, expenses.observeWaiting(), expenses.observeFirstAddedDay()) {
            accountList, cats, waiting, firstDay ->
        ExtraReads(accountList, cats, waiting.size, firstDay)
    }.combine(combine(trackingStartAt, trackingMode) { start, mode -> start to mode }) { extraReads, (start, mode) ->
        extraReads.copy(canScanOlder = mode == TrackingMode.SMS && start != null)
    }

    private val shown: Flow<Shown> = combine(todayFlow, lists, extras, search) { today, read, extraReads, typed ->
        val choice = read.choice.copy(typed = typed)
        val query = typed?.let(ActivitySearchQuery::parse)
        val (content, found, hasMore) = content(read, choice, today, query)
        Shown(today, read.totals, content, found, hasMore, extraReads, choice)
    }.flowOn(compute)

    val state: StateFlow<ActivityUiState?> = combine(shown, search, sheet) { tab, typed, open ->
        ActivityUiState(
            month = YearMonth.from(tab.today),
            spentPaise = tab.totals.spentPaise,
            fromSplitsPaise = tab.totals.fromSplitsPaise,
            content = tab.content,
            search = typed?.let { ActivitySearch(query = it, found = tab.found.takeIf { _ -> it.isNotBlank() }) },
            range = tab.choice.range,
            filters = tab.choice.extra,
            sheet = open,
            hasMore = tab.hasMore,
            waitingCount = tab.extras.waitingCount,
            canScanOlder = tab.extras.canScanOlder,
            accounts = tab.extras.accounts,
            customCategories = tab.extras.customCategories,
            today = tab.today,
            earliest = tab.extras.firstDay,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun onEvent(event: ActivityEvent) {
        when (event) {
            is ActivityEvent.FilterSelected -> {
                filter.value = event.filter
                resetPage()
            }
            ActivityEvent.SearchClicked -> if (search.value == null) {
                search.value = ""
                resetPage()
            }
            is ActivityEvent.SearchChanged -> if (search.value != null) {
                search.value = event.query
                resetPage()
            }
            ActivityEvent.SearchCleared -> if (search.value != null) {
                search.value = ""
                resetPage()
            }
            ActivityEvent.SearchClosed -> {
                search.value = null
                resetPage()
            }
            is ActivityEvent.RangeSelected -> selectRange(event.preset)
            ActivityEvent.OpenFilters -> sheet.value = ActivitySheet.Filters(extra.value)
            ActivityEvent.CloseSheet -> sheet.value = null
            is ActivityEvent.ApplyFilters -> {
                extra.value = event.filters
                sheet.value = null
                resetPage()
            }
            ActivityEvent.ClearFilters -> {
                extra.value = ActivityExtraFilters()
                range.value = ActivityDateRange.allTime()
                sheet.value = null
                resetPage()
            }
            ActivityEvent.LoadMore -> limit.update { it + PAGE_SIZE }
            is ActivityEvent.FromPicked -> updateDates { it.copy(from = event.date, wrongOrder = false) }
            is ActivityEvent.ToPicked -> updateDates { it.copy(to = event.date, wrongOrder = false) }
            ActivityEvent.ShowDates -> showDates()
            ActivityEvent.AddClicked, ActivityEvent.AddByHandClicked, ActivityEvent.MonthClicked,
            is ActivityEvent.ItemClicked, ActivityEvent.ReviewWaitingClicked, ActivityEvent.ScanOlderClicked,
            -> Unit
        }
    }

    private fun selectRange(preset: ActivityDatePreset) {
        val today = LocalDate.now(clock)
        if (preset == ActivityDatePreset.CUSTOM) {
            val current = range.value
            val from = current.from ?: today.withDayOfMonth(1)
            val to = current.to ?: today
            sheet.value = ActivitySheet.Dates(from, to)
        } else {
            range.value = ActivityDateRange.of(preset, today)
            resetPage()
        }
    }

    private fun updateDates(block: (ActivitySheet.Dates) -> ActivitySheet.Dates) {
        val open = sheet.value as? ActivitySheet.Dates ?: return
        sheet.value = block(open)
    }

    private fun showDates() {
        val open = sheet.value as? ActivitySheet.Dates ?: return
        if (open.to < open.from) {
            sheet.value = open.copy(wrongOrder = true)
            return
        }
        range.value = ActivityDateRange(ActivityDatePreset.CUSTOM, open.from, open.to)
        sheet.value = null
        resetPage()
    }

    private fun resetPage() {
        limit.value = PAGE_SIZE
    }

    private fun content(
        lists: Lists,
        choice: Choice,
        today: LocalDate,
        query: ActivitySearchQuery?,
    ): Triple<ActivityContent, ActivityFound?, Boolean> {
        val selected = choice.selected
        if (lists.rows.isEmpty() && lists.openReviews.isEmpty() && lists.count == 0) {
            val emptyHistory = choice.range.preset == ActivityDatePreset.ALL_TIME &&
                choice.extra == ActivityExtraFilters() && selected == ActivityFilter.All && query == null
            if (emptyHistory) return Triple(ActivityContent.Empty, null, false)
        }
        val listed = lists.rows.filter { row -> matchesScope(row, selected, lists.splitLabels) }
        val expenseRows = listed
            .map { it to it.toActivityItem(lists.splitLabels, lists.lendLabels) }
            .filter { (row, item) -> query == null || found(row, item, query, lists.lendLabels) }
        val searching = query != null
        val page = if (searching) expenseRows.take(choice.limit) else expenseRows
        val reviewRows = reviewsFor(selected, choice, lists.openReviews, query)
        val grouped = choice.extra.sort == ActivityListSort.NEWEST || choice.extra.sort == ActivityListSort.OLDEST
        val days = if (grouped) {
            val rows = page.map { (row, item) -> item to row.expense.occurredAt } +
                reviewRows.map { it.toActivityItem() to it.receivedAt }
            groupByDay(rows, clock.zone, today, newestFirst = choice.extra.sort != ActivityListSort.OLDEST)
        } else {
            val items = page.map { it.second } + reviewRows.map { it.toActivityItem() }
            if (items.isEmpty()) emptyList() else listOf(ActivityDay(ActivityDate.Earlier(today, false), items))
        }
        val hasMore = if (searching) expenseRows.size > choice.limit else lists.count > lists.rows.size
        val content = ActivityContent.Days(selectedFilter = selected, days = days, groupedByDay = grouped)
        val found = query?.let {
            ActivityFound(count = expenseRows.size + reviewRows.size, countedPaise = expenseRows.sumOf { (row, _) -> row.expense.countedShare() })
        }
        return Triple(content, found, hasMore)
    }

    private fun reviewsFor(
        selected: ActivityFilter,
        choice: Choice,
        openReviews: List<ReviewItem>,
        query: ActivitySearchQuery?,
    ): List<ReviewItem> {
        if (selected != ActivityFilter.All) return emptyList()
        // Needs review rows have no category, account, direction or amount, so any of those filters hides them
        // whatever the sort is. Sort alone still lists them.
        if (choice.extra.hidesReviews) return emptyList()
        val from = choice.range.from
        val to = choice.range.to
        return openReviews.filter { item ->
            val day = item.receivedAt.atZone(clock.zone).toLocalDate()
            (from == null || day >= from) && (to == null || day <= to) &&
                (query == null || query.matches(texts = listOf(item.sender), amountsPaise = emptyList()))
        }
    }

    private fun found(row: ExpenseWithAccount, item: ActivityItem, query: ActivitySearchQuery, lend: Map<Long, LendLabel>): Boolean {
        val expense = row.expense
        val category = if (expense.direction == Direction.CREDIT) {
            null
        } else {
            row.customCategory?.name ?: categoryNames.getValue(expense.category)
        }
        val splitTotal = (item.detail as? ActivityItemDetail.Split)?.totalPaise
        val loan = lend[expense.id] as? LendLabel.Lent
        val paidBack = (lend[expense.id] as? LendLabel.PaidBack)?.takeIf { expense.direction == Direction.CREDIT }
        val account = row.account
        return query.matches(
            texts = listOf(
                expense.payee, expense.note, category, loan?.name, loan?.note, paidBack?.name,
                account?.displayName, account?.bank, account?.last4, expense.paidWith.name, expense.paidWith.searchLabel(),
            ),
            amountsPaise = listOf(expense.amountMinor, expense.myShareMinor, splitTotal),
        )
    }

    private fun Expense.countedShare(): Long =
        if (status == ExpenseStatus.ADDED && direction == Direction.DEBIT && category.countsAsSpending && currency == Expense.INR) {
            myShareMinor
        } else {
            0
        }

    private fun matchesScope(row: ExpenseWithAccount, filter: ActivityFilter, labels: Map<String, SplitLabel>): Boolean {
        val item = row.toActivityItem(labels)
        return when (filter) {
            ActivityFilter.All, ActivityFilter.Ignored -> true
            ActivityFilter.Me -> row.expense.scope == ExpenseScope.ME || item.detail is ActivityItemDetail.Lent
            ActivityFilter.Family -> row.expense.scope == ExpenseScope.FAMILY
            ActivityFilter.Splits -> item.detail is ActivityItemDetail.Split
        }
    }

    private fun ReviewItem.toActivityItem(): ActivityItem = ActivityItem(
        id = ActivityItemId.Review(id),
        title = sender,
        icon = AppIcon.Help,
        amountPaise = null,
        detail = ActivityItemDetail.NeedsReview,
    )

    private data class Shown(
        val today: LocalDate,
        val totals: ActivityListTotals,
        val content: ActivityContent,
        val found: ActivityFound?,
        val hasMore: Boolean,
        val extras: ExtraReads,
        val choice: Choice,
    )

    private data class Lists(
        val rows: List<ExpenseWithAccount>,
        val count: Int,
        val totals: ActivityListTotals,
        val openReviews: List<ReviewItem>,
        val splitLabels: Map<String, SplitLabel>,
        val lendLabels: Map<Long, LendLabel>,
        val choice: Choice,
    )

    private data class ExtraReads(
        val accounts: List<Account>,
        val customCategories: List<CustomCategory>,
        val waitingCount: Int,
        val firstDay: LocalDate?,
        val canScanOlder: Boolean = false,
    )

    private data class Choice(
        val selected: ActivityFilter,
        val range: ActivityDateRange,
        val extra: ActivityExtraFilters,
        val typed: String?,
        val sheet: ActivitySheet?,
        val limit: Int = PAGE_SIZE,
    )

    private data class QueryChoice(
        val selected: ActivityFilter,
        val range: ActivityDateRange,
        val extra: ActivityExtraFilters,
        val typed: String?,
        val limit: Int,
    ) {
        fun toQuery(today: LocalDate, categoryNames: Map<Category, String>, zone: java.time.ZoneId): ActivityListQuery {
            val dates = when (range.preset) {
                ActivityDatePreset.ALL_TIME, ActivityDatePreset.CUSTOM -> range
                else -> ActivityDateRange.of(range.preset, today)
            }
            val from = dates.from?.atStartOfDay(zone)?.toInstant()
            val to = dates.to?.plusDays(1)?.atStartOfDay(zone)?.toInstant()
            val parsed = typed?.let(ActivitySearchQuery::parse)
            val words = if (parsed == null) {
                emptyList()
            } else {
                typed.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            }
            return ActivityListQuery(
                statuses = when (selected) {
                    ActivityFilter.Ignored -> listOf(ExpenseStatus.IGNORED)
                    else -> listOf(ExpenseStatus.ADDED)
                },
                from = from,
                to = to,
                scope = when (selected) {
                    ActivityFilter.Me, ActivityFilter.Family -> if (selected == ActivityFilter.Me) ExpenseScope.ME else ExpenseScope.FAMILY
                    else -> null
                },
                includeLent = selected == ActivityFilter.All || selected == ActivityFilter.Me,
                lentIgnoresScope = selected == ActivityFilter.Me,
                splitsOnly = selected == ActivityFilter.Splits,
                categories = extra.categories.toList(),
                customCategoryIds = extra.customCategoryIds.toList(),
                accountId = extra.accountId,
                paidWith = extra.paidWith,
                direction = extra.directionOrNull,
                minAmountMinor = extra.minRupees?.times(100),
                maxAmountMinor = extra.maxRupees?.times(100)?.plus(99),
                searchWords = words,
                searchAmountRupees = if (parsed == null) {
                    null
                } else {
                    ActivitySearchQuery.parseRupees(typed.trim().lowercase())
                },
                matchingCategories = emptyList(),
                categoryLabels = categoryNames,
                sort = extra.sort,
                // Search reads every SQL match so split bills and lent names can still be refined in memory.
                limit = if (parsed != null) ActivityListQuery.NO_LIMIT else limit,
            )
        }
    }

    private companion object {
        const val PAGE_SIZE = 50
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

private fun com.expenses.app.data.model.PaidWith.searchLabel(): String = when (this) {
    com.expenses.app.data.model.PaidWith.CASH -> "cash"
    com.expenses.app.data.model.PaidWith.UPI -> "upi"
    com.expenses.app.data.model.PaidWith.CARD -> "card"
    com.expenses.app.data.model.PaidWith.BANK_TRANSFER -> "bank transfer"
    com.expenses.app.data.model.PaidWith.WALLET -> "wallet"
    com.expenses.app.data.model.PaidWith.ATM -> "atm"
    com.expenses.app.data.model.PaidWith.OTHER -> "bank"
}
