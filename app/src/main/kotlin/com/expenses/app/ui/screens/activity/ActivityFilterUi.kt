package com.expenses.app.ui.screens.activity

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.expenses.app.R
import com.expenses.app.data.category.Category
import com.expenses.app.data.model.ActivityListSort
import com.expenses.app.data.model.PaidWith
import com.expenses.app.ui.components.AppButton
import com.expenses.app.ui.components.AppChip
import com.expenses.app.ui.components.AppInput
import com.expenses.app.ui.components.AppInputButton
import com.expenses.app.ui.components.AppInputState
import com.expenses.app.ui.components.Banner
import com.expenses.app.ui.components.BottomSheet
import com.expenses.app.ui.components.ButtonSize
import com.expenses.app.ui.components.ButtonStyle
import com.expenses.app.ui.components.core.AppText
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.motion.OverlayScope
import com.expenses.app.ui.screens.payment.SystemDatePicker
import com.expenses.app.ui.theme.AppTheme
import com.expenses.app.ui.theme.Space
import java.time.format.DateTimeFormatter

/** Date-range chips, the Filters chip and Clear filters. */
@Composable
internal fun ActivityRangeAndFilters(
    state: ActivityUiState,
    onEvent: (ActivityEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.s4),
        ) {
            ActivityDatePreset.entries.filter { it != ActivityDatePreset.CUSTOM }.forEach { preset ->
                AppChip(
                    label = preset.label(),
                    selected = state.range.preset == preset,
                    onClick = { onEvent(ActivityEvent.RangeSelected(preset)) },
                )
            }
            AppChip(
                label = stringResource(R.string.activity_range_custom),
                selected = state.range.preset == ActivityDatePreset.CUSTOM,
                onClick = { onEvent(ActivityEvent.RangeSelected(ActivityDatePreset.CUSTOM)) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            val count = state.activeFilterCount
            AppChip(
                label = if (count > 0) {
                    stringResource(R.string.activity_filters_count, count)
                } else {
                    stringResource(R.string.activity_filters)
                },
                selected = count > 0,
                onClick = { onEvent(ActivityEvent.OpenFilters) },
            )
            if (count > 0) {
                AppChip(
                    label = stringResource(R.string.activity_filters_clear),
                    selected = false,
                    onClick = { onEvent(ActivityEvent.ClearFilters) },
                )
            }
        }
        if (state.filters.activeCount > 0) {
            AppText(
                text = state.filters.summary(),
                style = AppTheme.type.bodyM,
                color = AppTheme.colors.textSecondary,
            )
        }
    }
}

@Composable
private fun ActivityDatePreset.label(): String = stringResource(
    when (this) {
        ActivityDatePreset.ALL_TIME -> R.string.activity_range_all
        ActivityDatePreset.THIS_MONTH -> R.string.activity_range_this_month
        ActivityDatePreset.LAST_MONTH -> R.string.activity_range_last_month
        ActivityDatePreset.LAST_3_MONTHS -> R.string.activity_range_last_3
        ActivityDatePreset.CUSTOM -> R.string.activity_range_custom
    },
)

@Composable
private fun ActivityExtraFilters.summary(): String {
    val parts = mutableListOf<String>()
    if (categories.isNotEmpty() || customCategoryIds.isNotEmpty()) {
        parts += stringResource(R.string.activity_filter_category)
    }
    if (accountId != null || paidWith != null) parts += stringResource(R.string.activity_filter_account)
    if (direction != ActivityDirectionFilter.ALL) {
        parts += stringResource(
            if (direction == ActivityDirectionFilter.DEBIT) R.string.activity_direction_debit else R.string.activity_direction_credit,
        )
    }
    if (minRupees != null || maxRupees != null) parts += stringResource(R.string.activity_filter_amount)
    if (sort != ActivityListSort.NEWEST) parts += sort.label()
    return parts.joinToString(" · ")
}

@Composable
private fun ActivityListSort.label(): String = stringResource(
    when (this) {
        ActivityListSort.NEWEST -> R.string.activity_sort_newest
        ActivityListSort.OLDEST -> R.string.activity_sort_oldest
        ActivityListSort.HIGHEST_AMOUNT -> R.string.activity_sort_highest
        ActivityListSort.LOWEST_AMOUNT -> R.string.activity_sort_lowest
    },
)

/** Waiting payments and older SMS, kept quiet at the top or end of the list. */
@Composable
internal fun ActivityDiscoverability(
    state: ActivityUiState,
    onEvent: (ActivityEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
        if (state.waitingCount > 0) {
            Banner(
                title = stringResource(R.string.activity_waiting_title, state.waitingCount),
                subtitle = stringResource(R.string.activity_waiting_body),
                icon = AppIcon.Help,
                action = {
                    AppButton(
                        label = stringResource(R.string.activity_waiting_action),
                        onClick = { onEvent(ActivityEvent.ReviewWaitingClicked) },
                        style = ButtonStyle.Secondary,
                        size = ButtonSize.Medium,
                    )
                },
            )
        }
        if (state.canScanOlder) {
            Banner(
                title = stringResource(R.string.activity_older_title),
                subtitle = stringResource(R.string.activity_older_body),
                icon = AppIcon.Calendar,
                tone = com.expenses.app.ui.components.BannerTone.Plain,
                action = {
                    AppButton(
                        label = stringResource(R.string.activity_older_action),
                        onClick = { onEvent(ActivityEvent.ScanOlderClicked) },
                        style = ButtonStyle.Secondary,
                        size = ButtonSize.Medium,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActivityFiltersSheet(
    draft: ActivityExtraFilters,
    state: ActivityUiState,
    onEvent: (ActivityEvent) -> Unit,
    overlay: OverlayScope,
) {
    var current by remember(draft) { mutableStateOf(draft) }
    var minText by remember(draft) { mutableStateOf(draft.minRupees?.toString().orEmpty()) }
    var maxText by remember(draft) { mutableStateOf(draft.maxRupees?.toString().orEmpty()) }
    BottomSheet(
        title = stringResource(R.string.activity_filters_title),
        onDismiss = { onEvent(ActivityEvent.CloseSheet) },
        overlay = overlay,
    ) {
        AppText(text = stringResource(R.string.activity_filter_category), style = AppTheme.type.bodyMStrong, color = AppTheme.colors.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            Category.entries.forEach { category ->
                AppChip(
                    label = stringResource(category.label),
                    selected = category in current.categories,
                    onClick = {
                        current = current.copy(
                            categories = current.categories.toggle(category),
                        )
                    },
                )
            }
            state.customCategories.forEach { custom ->
                AppChip(
                    label = custom.name,
                    selected = custom.id in current.customCategoryIds,
                    onClick = {
                        current = current.copy(customCategoryIds = current.customCategoryIds.toggle(custom.id))
                    },
                )
            }
        }
        AppText(
            text = stringResource(R.string.activity_filter_account),
            style = AppTheme.type.bodyMStrong,
            color = AppTheme.colors.textSecondary,
            modifier = Modifier.padding(top = Space.s8),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            AppChip(
                label = stringResource(R.string.activity_filter_any),
                selected = current.accountId == null && current.paidWith == null,
                onClick = { current = current.copy(accountId = null, paidWith = null) },
            )
            state.accounts.forEach { account ->
                val name = account.displayName ?: account.bank ?: stringResource(R.string.activity_paid_with_other)
                val label = account.last4?.let { stringResource(R.string.activity_paid_with_account, name, it) } ?: name
                AppChip(
                    label = label,
                    selected = current.accountId == account.id,
                    onClick = { current = current.copy(accountId = account.id, paidWith = null) },
                )
            }
            PaidWith.entries.forEach { method ->
                AppChip(
                    label = method.chipLabel(),
                    selected = current.paidWith == method && current.accountId == null,
                    onClick = { current = current.copy(paidWith = method, accountId = null) },
                )
            }
        }
        AppText(
            text = stringResource(R.string.activity_filter_direction),
            style = AppTheme.type.bodyMStrong,
            color = AppTheme.colors.textSecondary,
            modifier = Modifier.padding(top = Space.s8),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s4)) {
            ActivityDirectionFilter.entries.forEach { direction ->
                AppChip(
                    label = direction.label(),
                    selected = current.direction == direction,
                    onClick = { current = current.copy(direction = direction) },
                )
            }
        }
        AppText(
            text = stringResource(R.string.activity_filter_amount),
            style = AppTheme.type.bodyMStrong,
            color = AppTheme.colors.textSecondary,
            modifier = Modifier.padding(top = Space.s8),
        )
        AppInput(
            value = minText,
            onValueChange = { minText = it.filter { ch -> ch.isDigit() } },
            label = stringResource(R.string.activity_amount_min),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        AppInput(
            value = maxText,
            onValueChange = { maxText = it.filter { ch -> ch.isDigit() } },
            label = stringResource(R.string.activity_amount_max),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        AppText(
            text = stringResource(R.string.activity_filter_sort),
            style = AppTheme.type.bodyMStrong,
            color = AppTheme.colors.textSecondary,
            modifier = Modifier.padding(top = Space.s8),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            ActivityListSort.entries.forEach { sort ->
                AppChip(
                    label = sort.label(),
                    selected = current.sort == sort,
                    onClick = { current = current.copy(sort = sort) },
                )
            }
        }
        AppButton(
            label = stringResource(R.string.activity_filters_apply),
            onClick = overlay.guard {
                onEvent(
                    ActivityEvent.ApplyFilters(
                        current.copy(
                            minRupees = minText.toLongOrNull(),
                            maxRupees = maxText.toLongOrNull(),
                        ),
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        AppButton(
            label = stringResource(R.string.activity_filters_clear),
            onClick = overlay.guard { onEvent(ActivityEvent.ClearFilters) },
            modifier = Modifier.fillMaxWidth(),
            style = ButtonStyle.Ghost,
            size = ButtonSize.Medium,
        )
    }
}

private enum class DateField { From, To }

@Composable
internal fun ActivityDatesSheet(
    dates: ActivitySheet.Dates,
    state: ActivityUiState,
    onEvent: (ActivityEvent) -> Unit,
    overlay: OverlayScope,
) {
    val formatter = remember { DateTimeFormatter.ofPattern("d MMM yyyy") }
    var picking by remember { mutableStateOf<DateField?>(null) }
    BottomSheet(
        title = stringResource(R.string.activity_dates_title),
        onDismiss = { onEvent(ActivityEvent.CloseSheet) },
        overlay = overlay,
    ) {
        AppInputButton(
            value = dates.from.format(formatter),
            label = stringResource(R.string.activity_dates_from),
            icon = AppIcon.Calendar,
            onClick = overlay.guard { picking = DateField.From },
            modifier = Modifier.fillMaxWidth(),
        )
        AppInputButton(
            value = dates.to.format(formatter),
            label = stringResource(R.string.activity_dates_to),
            icon = AppIcon.Calendar,
            onClick = overlay.guard { picking = DateField.To },
            modifier = Modifier.fillMaxWidth(),
            helper = stringResource(R.string.activity_dates_wrong_order),
            state = if (dates.wrongOrder) AppInputState.Error else AppInputState.Default,
        )
        AppButton(
            label = stringResource(R.string.activity_dates_show),
            onClick = overlay.guard { onEvent(ActivityEvent.ShowDates) },
            modifier = Modifier.fillMaxWidth(),
        )
        AppButton(
            label = stringResource(R.string.activity_dates_cancel),
            onClick = overlay.guard { onEvent(ActivityEvent.CloseSheet) },
            modifier = Modifier.fillMaxWidth(),
            style = ButtonStyle.Ghost,
            size = ButtonSize.Medium,
        )
    }
    when (picking) {
        DateField.From -> SystemDatePicker(
            initial = dates.from,
            latest = state.today,
            earliest = state.earliest,
            onPicked = { onEvent(ActivityEvent.FromPicked(it)) },
            onDismiss = { picking = null },
        )
        DateField.To -> SystemDatePicker(
            initial = dates.to,
            latest = state.today,
            earliest = state.earliest,
            onPicked = { onEvent(ActivityEvent.ToPicked(it)) },
            onDismiss = { picking = null },
        )
        null -> Unit
    }
}

private fun <T> Set<T>.toggle(value: T): Set<T> = if (value in this) this - value else this + value

@Composable
private fun ActivityDirectionFilter.label(): String = stringResource(
    when (this) {
        ActivityDirectionFilter.ALL -> R.string.activity_direction_all
        ActivityDirectionFilter.DEBIT -> R.string.activity_direction_debit
        ActivityDirectionFilter.CREDIT -> R.string.activity_direction_credit
    },
)

@Composable
private fun PaidWith.chipLabel(): String = stringResource(
    when (this) {
        PaidWith.CASH -> R.string.activity_paid_with_cash
        PaidWith.UPI -> R.string.activity_paid_with_upi
        PaidWith.CARD -> R.string.activity_paid_with_card
        PaidWith.BANK_TRANSFER -> R.string.activity_paid_with_bank_transfer
        PaidWith.WALLET -> R.string.activity_paid_with_wallet
        PaidWith.ATM -> R.string.activity_paid_with_atm
        PaidWith.OTHER -> R.string.activity_paid_with_other
    },
)
