package com.expenses.app.ui.screens.activity

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import com.expenses.app.R
import com.expenses.app.ui.motion.AnimatedItem
import com.expenses.app.ui.motion.FadeThroughContent
import com.expenses.app.ui.components.AppButton
import com.expenses.app.ui.components.AppChip
import com.expenses.app.ui.components.AppInput
import com.expenses.app.ui.components.AppInputState
import com.expenses.app.ui.components.ButtonSize
import com.expenses.app.ui.components.ButtonStyle
import com.expenses.app.ui.components.EmptyState
import com.expenses.app.ui.components.RoundIconButton
import com.expenses.app.ui.components.StatTile
import com.expenses.app.ui.components.StatTilePair
import com.expenses.app.ui.components.TabHeader
import com.expenses.app.ui.components.core.AppText
import com.expenses.app.ui.format.formatRupees
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.theme.AppTheme
import com.expenses.app.ui.theme.Radius
import com.expenses.app.ui.motion.AnimatedOverlay
import com.expenses.app.ui.theme.Space
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/**
 * The Activity tab: the title with an add button, what was spent this month, and either the payments grouped by
 * day under a row of filters or, before anything is added, an empty state. Matches
 * design/spec/screens/02-everyday/16-activity.json and 17-activity-empty.json. It draws only what lies between
 * the status bar and the bottom navigation, and the whole body scrolls.
 *
 * Search (v0.3.3 suggestion 2): once something is listed, a round search button sits beside "+ Add" (73). It swaps the
 * two tiles for the Search field with the keyboard up (72); the chips stay and narrow the results, and a line under
 * them says how many match and what they count for the person. Nothing found shows "No payments match" with "Clear
 * search" (74). Back closes search and brings the tiles back.
 *
 * @param state what to show; see [ActivityUiState].
 * @param modifier outer modifier. The screen fills the space it is given.
 * @param contentPadding space to keep clear, from the shell: the top is kept above the title, the bottom is added
 * at the end of the list so the last row can scroll out from under the bottom navigation.
 * @param onEvent called with what the user tapped; see [ActivityEvent].
 */
@Composable
fun ActivityScreen(
    state: ActivityUiState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    onEvent: (ActivityEvent) -> Unit = {},
) {
    val filterScroll = rememberScrollState()
    val searching = state.search != null && state.content is ActivityContent.Days
    val sheetOpen = state.sheet != null
    BackHandler(enabled = sheetOpen) { onEvent(ActivityEvent.CloseSheet) }
    BackHandler(enabled = searching && !sheetOpen) { onEvent(ActivityEvent.SearchClosed) }
    var focusSearch by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    if (state.hasMore) {
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        val total = listState.layoutInfo.totalItemsCount
        LaunchedEffect(lastVisible, total, state.hasMore) {
            if (total > 0 && lastVisible >= total - 3) onEvent(ActivityEvent.LoadMore)
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                start = Space.s16,
                top = contentPadding.calculateTopPadding() + Space.s8,
                end = Space.s16,
                bottom = contentPadding.calculateBottomPadding() + Space.s8,
            ),
            verticalArrangement = Arrangement.spacedBy(Space.s8),
        ) {
            item(key = "top") {
                AnimatedItem {
                    ActivityTop(
                        state = state,
                        filterScroll = filterScroll,
                        focusSearch = focusSearch,
                        onSearchFocused = { focusSearch = false },
                        onEvent = { event ->
                            if (event == ActivityEvent.SearchClicked) focusSearch = true
                            onEvent(event)
                        },
                    )
                }
            }
            if (state.waitingCount > 0 || state.canScanOlder) {
                item(key = "discover") {
                    AnimatedItem { ActivityDiscoverability(state = state, onEvent = onEvent) }
                }
            }
            when (val content = state.content) {
                ActivityContent.Empty -> item(key = "empty") {
                    AnimatedItem {
                        EmptyState(
                            icon = AppIcon.Receipt,
                            title = stringResource(R.string.activity_empty_title),
                            body = stringResource(R.string.activity_empty_body),
                            modifier = Modifier.padding(top = SectionExtraGap),
                            action = {
                                AppButton(
                                    label = stringResource(R.string.activity_empty_action),
                                    onClick = { onEvent(ActivityEvent.AddByHandClicked) },
                                    style = ButtonStyle.Secondary,
                                    size = ButtonSize.Medium,
                                )
                            },
                        )
                    }
                }

                is ActivityContent.Days -> if (content.days.isEmpty() && state.search?.found != null) {
                    item(key = "search-empty") {
                        AnimatedItem {
                            SearchEmpty(
                                filter = content.selectedFilter,
                                query = state.search.query,
                                onClear = { onEvent(ActivityEvent.SearchCleared) },
                            )
                        }
                    }
                } else if (content.days.isEmpty()) {
                    item(key = "filter-empty") {
                        AnimatedItem {
                            EmptyState(
                                icon = AppIcon.Search,
                                title = stringResource(R.string.activity_filter_empty_title),
                                body = stringResource(R.string.activity_filter_empty_body),
                                modifier = Modifier.padding(top = SectionExtraGap),
                                action = if (state.activeFilterCount > 0) {
                                    {
                                        AppButton(
                                            label = stringResource(R.string.activity_filters_clear),
                                            onClick = { onEvent(ActivityEvent.ClearFilters) },
                                            style = ButtonStyle.Secondary,
                                            size = ButtonSize.Medium,
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                } else {
                    activityDays(
                        days = content.days,
                        groupedByDay = content.groupedByDay,
                        onItemClick = { onEvent(ActivityEvent.ItemClicked(it)) },
                    )
                    if (state.hasMore) {
                        item(key = "load-more") {
                            AppButton(
                                label = stringResource(R.string.activity_load_more),
                                onClick = { onEvent(ActivityEvent.LoadMore) },
                                style = ButtonStyle.Secondary,
                                size = ButtonSize.Medium,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
        val sheet = state.sheet
        AnimatedOverlay(sheet as? ActivitySheet.Filters) { filters ->
            ActivityFiltersSheet(draft = filters.draft, state = state, onEvent = onEvent, overlay = this)
        }
        AnimatedOverlay(sheet as? ActivitySheet.Dates) { dates ->
            ActivityDatesSheet(dates = dates, state = state, onEvent = onEvent, overlay = this)
        }
    }
}

/**
 * The part above the list, 12dp apart: the header (with the search button once there is a list), the month numbers or,
 * while searching, the Search field in their place, then, when there is a list, the filters, and while a search has
 * found something, the line that says how much.
 *
 * @param focusSearch true to put the cursor in the Search field when it shows.
 * @param onSearchFocused called once the cursor was put there.
 */
@Composable
private fun ActivityTop(
    state: ActivityUiState,
    filterScroll: ScrollState,
    focusSearch: Boolean,
    onSearchFocused: () -> Unit,
    onEvent: (ActivityEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = state.content
    val search = state.search?.takeIf { content is ActivityContent.Days }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s12)) {
        val searchLabel = stringResource(R.string.activity_search_open)
        TabHeader(
            title = stringResource(R.string.activity_title),
            actionLabel = stringResource(R.string.activity_add),
            onAction = { onEvent(ActivityEvent.AddClicked) },
            extraAction = if (content is ActivityContent.Days && search == null) {
                {
                    RoundIconButton(
                        icon = AppIcon.Search,
                        description = searchLabel,
                        onClick = { onEvent(ActivityEvent.SearchClicked) },
                    )
                }
            } else {
                null
            },
        )
        // Keyed by open or closed, so the field leaving shows its own last text while it fades.
        FadeThroughContent(targetState = search, contentKey = { it != null }) { shown ->
            if (shown != null) {
                ActivitySearchField(
                    query = shown.query,
                    focus = focusSearch,
                    onFocused = onSearchFocused,
                    onQueryChange = { onEvent(ActivityEvent.SearchChanged(it)) },
                )
            } else {
                ActivityStats(state = state, onClick = { onEvent(ActivityEvent.MonthClicked) })
            }
        }
        if (content is ActivityContent.Days) {
            ActivityFilters(
                selected = content.selectedFilter,
                scrollState = filterScroll,
                onSelect = { onEvent(ActivityEvent.FilterSelected(it)) },
            )
            ActivityRangeAndFilters(state = state, onEvent = onEvent)
        }
        val found = search?.found
        if (found != null && found.count > 0) {
            AppText(
                text = found.text(),
                style = AppTheme.type.bodyM,
                color = AppTheme.colors.textSecondary,
                // Said again as the person types, wherever the screen reader is.
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/**
 * The Search field in the tiles' place (72): label "Search", the search icon at its end, and the focused look for as
 * long as search is open (the green outline says the list is narrowed), with the keyboard's Search key closing the
 * keyboard.
 *
 * @param query what is typed.
 * @param focus true to put the cursor in the field (and bring the keyboard up) as it shows.
 * @param onFocused called once that was done.
 * @param onQueryChange called with the new text as the person types.
 */
@Composable
private fun ActivitySearchField(
    query: String,
    focus: Boolean,
    onFocused: () -> Unit,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    if (focus) {
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
            onFocused()
        }
    }
    AppInput(
        value = query,
        onValueChange = onQueryChange,
        label = stringResource(R.string.activity_search_label),
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        placeholder = stringResource(R.string.activity_search_hint),
        state = AppInputState.Focused,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        trailingIcon = AppIcon.Search,
    )
}

/** "3 expenses match · ₹750 in all" (72), or only "2 expenses match" when they count for nothing. */
@Composable
private fun ActivityFound.text(): String {
    val matches = pluralStringResource(R.plurals.activity_search_count, count, count)
    return if (countedPaise > 0) {
        stringResource(R.string.activity_search_count_total, matches, formatRupees(countedPaise))
    } else {
        matches
    }
}

/**
 * Nothing matches the search (74): "No payments match", a line that names the chip so the person sees why, and "Clear
 * search", which empties the field and shows every payment again.
 */
@Composable
private fun SearchEmpty(filter: ActivityFilter, query: String, onClear: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(
        icon = AppIcon.Search,
        title = stringResource(R.string.activity_search_empty_title),
        body = stringResource(R.string.activity_search_empty_body, filter.label(), query.trim()),
        modifier = modifier.padding(top = SectionExtraGap),
        action = {
            AppButton(
                label = stringResource(R.string.activity_search_clear),
                onClick = onClear,
                style = ButtonStyle.Secondary,
                size = ButtonSize.Medium,
            )
        },
    )
}

/**
 * The two month tiles side by side, 12dp apart, kept the same height when one of them wraps. Each opens Month view.
 */
@Composable
private fun ActivityStats(state: ActivityUiState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofPattern("MMM", locale) }
    val spentLabel = state.range.spentLabel(state.month, formatter)
    val splitsLabel = stringResource(R.string.activity_stat_from_splits)
    val openLabel = stringResource(R.string.activity_open_month)
    val tileModifier = Modifier
        .clip(RoundedCornerShape(Radius.lg))
        .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onClick)
    StatTilePair(
        modifier = modifier,
        first = { StatTile(label = spentLabel, value = formatRupees(state.spentPaise), modifier = tileModifier) },
        second = {
            StatTile(label = splitsLabel, value = formatRupees(state.fromSplitsPaise), modifier = tileModifier)
        },
    )
}

@Composable
private fun ActivityDateRange.spentLabel(month: YearMonth, formatter: DateTimeFormatter): String = when (preset) {
    ActivityDatePreset.ALL_TIME -> stringResource(R.string.activity_stat_spent_all)
    ActivityDatePreset.THIS_MONTH -> stringResource(R.string.activity_stat_spent, month.format(formatter))
    ActivityDatePreset.LAST_MONTH -> stringResource(R.string.activity_stat_spent, month.minusMonths(1).format(formatter))
    ActivityDatePreset.LAST_3_MONTHS -> stringResource(R.string.activity_stat_spent_3)
    ActivityDatePreset.CUSTOM -> {
        val from = from
        val to = to
        if (from != null && to != null) {
            stringResource(R.string.activity_stat_spent_range, from.format(formatter), to.format(DateTimeFormatter.ofPattern("d MMM")))
        } else {
            stringResource(R.string.activity_stat_spent_all)
        }
    }
}

/**
 * The filter chips, 4dp apart. The design clips the last chip at the edge of the content; here the row scrolls
 * sideways so every filter can be reached.
 */
@Composable
private fun ActivityFilters(
    selected: ActivityFilter,
    scrollState: ScrollState,
    onSelect: (ActivityFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        ActivityFilter.entries.forEach { filter ->
            AppChip(
                label = filter.label(),
                selected = filter == selected,
                onClick = { onSelect(filter) },
                role = Role.Tab,
            )
        }
    }
}

@Composable
private fun ActivityFilter.label(): String = stringResource(
    when (this) {
        ActivityFilter.All -> R.string.activity_filter_all
        ActivityFilter.Me -> R.string.activity_filter_me
        ActivityFilter.Family -> R.string.activity_filter_family
        ActivityFilter.Splits -> R.string.activity_filter_splits
        ActivityFilter.Ignored -> R.string.activity_filter_ignored
    },
)
