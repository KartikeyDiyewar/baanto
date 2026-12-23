package com.expenses.app.ui.screens.home

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expenses.app.R
import com.expenses.app.cardbill.BillState
import com.expenses.app.cardbill.BillPaidNotice
import com.expenses.app.cardbill.CardBillSummary
import com.expenses.app.ui.motion.AnimatedItem
import com.expenses.app.ui.motion.AnimatedOverlay
import com.expenses.app.ui.components.AppButton
import com.expenses.app.ui.components.Avatar
import com.expenses.app.ui.components.BalanceCard
import com.expenses.app.ui.components.Banner
import com.expenses.app.ui.components.ButtonSize
import com.expenses.app.ui.components.ButtonStyle
import com.expenses.app.ui.components.EmptyState
import com.expenses.app.ui.components.InfoRow
import com.expenses.app.ui.components.LocalSelfPhoto
import com.expenses.app.ui.components.MonthRing
import com.expenses.app.ui.components.MonthRingData
import com.expenses.app.ui.components.OnRaisedSurface
import com.expenses.app.ui.components.PlaceholderCard
import com.expenses.app.ui.components.ProgressBar
import com.expenses.app.ui.components.SectionLabel
import com.expenses.app.ui.components.SegmentedToggle
import com.expenses.app.ui.components.SegmentedToggleSide
import com.expenses.app.ui.components.StatTile
import com.expenses.app.ui.components.StatTilePair
import com.expenses.app.ui.components.SurfaceCard
import com.expenses.app.ui.components.StatTileTone
import com.expenses.app.ui.components.Tag
import com.expenses.app.ui.components.TagTone
import com.expenses.app.ui.components.core.AppText
import com.expenses.app.ui.components.core.IconBubble
import com.expenses.app.ui.components.core.RaisedSurface
import com.expenses.app.ui.format.formatRupees
import com.expenses.app.ui.format.readAs
import com.expenses.app.ui.format.upiIdLineBreaks
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.icons.LineIcon
import com.expenses.app.ui.screens.activity.ActivityItemDetail
import com.expenses.app.ui.screens.activity.ActivityItemId
import com.expenses.app.ui.screens.activity.ActivityItem
import com.expenses.app.ui.screens.activity.ActivityItemRow
import com.expenses.app.ui.screens.cardbill.dayMonth
import com.expenses.app.ui.shell.TabOverlay
import com.expenses.app.ui.theme.AppTheme
import com.expenses.app.ui.theme.Glass
import com.expenses.app.ui.theme.Radius
import com.expenses.app.ui.theme.Space
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Width of the yellow outline of the payment and tip cards. Figma counts it as layout, inside the 16 padding. */
private val HighlightBorderWidth = 2.dp

/** The logo tile at the start of Home's header. */
private val LogoSize = 40.dp

/** The avatar inside the name chip at the end of Home's header. */
private val ChipAvatarSize = 32.dp

/** The name chip gives a long name at most this width; the rest is cut with an ellipsis. */
private val ChipNameMaxWidth = 140.dp

/** The rounded square behind a quick action's 3D icon, and the icon in it. */
private val QuickIconBubbleSize = 40.dp
private val QuickIconSize = 28.dp

/** A card bill card's share of the row's width when more than one bill is due, so the next one peeks in. */
private const val CardBillPeekFraction = 0.78f

/** The line between the payment's actions and "Review all" (Figma 1). */
private val DividerHeight = 1.dp

/**
 * The Home tab: greeting with the Me or Family toggle, the month's spending, and below it either the payment
 * waiting for a decision with split totals and the latest expenses, an empty state for a fresh start, or the
 * manual-mode list with a tip that offers automatic tracking. An offline banner sits above the spending when
 * the phone has no connection. On the Family side the Family card follows the spending (Set up Family without a
 * family, 02-everyday/51; the invite's state with one, 06-family/03 and 04), and with a family the family month's By
 * person, Top categories and Latest replace the rest (06-family/02 to 07). After an update, "Updated to 0.3.3" with See
 * sits right above the spent card (v0.3.3 81), and its sheet covers the whole scaffold, the bottom navigation included
 * (82); Back closes the sheet. With something spent, the month ring at the spent card's top right shows the month by
 * category and opens Statistics (91, 93; none with nothing spent, 92).
 *
 * The screen draws only what lies between the status bar and the bottom navigation; the body scrolls and runs
 * under the bottom navigation.
 *
 * @param state what to show; see [HomeUiState].
 * @param modifier outer modifier. The screen fills the space it is given.
 * @param contentPadding the space to keep clear of the status bar (top) and the bottom navigation (bottom), as
 * given by `MainScaffold`.
 * @param onEvent called with what the person tapped; see [HomeEvent].
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    onEvent: (HomeEvent) -> Unit = {},
) {
    val layoutDirection = LocalLayoutDirection.current
    // The design gives the body 8 top padding on the tracking and family month screens and 12 on start fresh and
    // manual mode.
    val bodyTop = if (state.content is HomeContent.Tracking || state.content is HomeContent.FamilyMonth) Space.s8 else Space.s12
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection) + Space.s16,
            top = contentPadding.calculateTopPadding() + bodyTop,
            end = contentPadding.calculateEndPadding(layoutDirection) + Space.s16,
            bottom = contentPadding.calculateBottomPadding() + Space.s8,
        ),
        verticalArrangement = Arrangement.spacedBy(Space.s12),
    ) {
        item(key = "greeting") {
            AnimatedItem {
                Greeting(
                    user = state.user,
                    today = state.today,
                    view = state.view,
                    onViewChange = { onEvent(HomeEvent.ViewChanged(it)) },
                )
            }
        }
        if (state.offline) {
            item(key = "offline") { AnimatedItem { OfflineBanner(familyMonth = state.content is HomeContent.FamilyMonth) } }
        }
        state.billPaidNotices.forEach { notice ->
            item(key = "bill-paid-${notice.billId}") {
                AnimatedItem { BillPaidBanner(notice, onUndo = { onEvent(HomeEvent.UndoBillPaid(notice.paymentIds)) }) }
            }
        }
        state.whatsNew?.let { bar ->
            // Right above the spent card (v0.3.3 81).
            item(key = "whats-new") { AnimatedItem { WhatsNewBanner(bar.whatsNew, onSee = { onEvent(HomeEvent.SeeWhatsNew) }) } }
        }
        if ((state.content as? HomeContent.FamilyMonth)?.loading == true) {
            // The first pull of the family month: the card's placeholder (06-family/06).
            item(key = "spent-loading") {
                AnimatedItem { PlaceholderCard(description = stringResource(R.string.home_family_loading)) }
            }
        } else {
            item(key = "spent") {
                AnimatedItem {
                    val month = monthName(state.month)
                    val caption = state.familyCaption
                    // The month ring opens Statistics (v0.3.3 91, 93); none with nothing spent (92).
                    val ringDescription = stringResource(
                        if (state.content is HomeContent.FamilyMonth) R.string.home_ring_family else R.string.home_ring_me,
                    )
                    if (caption != null || state.content is HomeContent.FamilyMonth) {
                        BalanceCard(
                            label = if (caption != null) familySpentLabel(caption, month) else stringResource(R.string.home_spent_label, month),
                            amount = formatRupees(state.spentMinor),
                            caption = when {
                                caption != null -> familyCaptionText(caption)
                                // Personal and Splits in words when part of the month is the person's share of splits.
                                state.splitShareMinor > 0 && state.view == HomeView.Me -> stringResource(
                                    R.string.home_spent_breakdown,
                                    formatRupees((state.spentMinor - state.splitShareMinor).coerceAtLeast(0)),
                                    formatRupees(state.splitShareMinor),
                                )
                                else -> stringResource(state.content.spentCaption)
                            },
                            onClick = { onEvent(HomeEvent.SpentClicked) },
                            fadeKey = state.view,
                            ring = state.ringAmounts.takeIf { it.isNotEmpty() }?.let { MonthRingData(it, ringDescription) },
                            onRingClick = { onEvent(HomeEvent.StatisticsClicked) },
                        )
                    } else {
                        SpentCard(
                            label = stringResource(R.string.home_spent_label, month),
                            amount = formatRupees(state.spentMinor),
                            splitsMinor = if (state.view == HomeView.Me) state.splitShareMinor else 0,
                            personalMinor = (state.spentMinor - state.splitShareMinor).coerceAtLeast(0),
                            caption = stringResource(state.content.spentCaption),
                            ring = state.ringAmounts.takeIf { it.isNotEmpty() }?.let { MonthRingData(it, ringDescription) },
                            onClick = { onEvent(HomeEvent.SpentClicked) },
                            onRingClick = { onEvent(HomeEvent.StatisticsClicked) },
                        )
                    }
                }
            }
        }
        if (state.content is HomeContent.Tracking && state.view == HomeView.Me) {
            item(key = "quick-actions-label") { AnimatedItem { SectionLabel(text = stringResource(R.string.home_quick_title)) } }
            item(key = "quick-actions") { AnimatedItem { QuickActions(onEvent = onEvent) } }
        }
        state.familyCard?.let { card ->
            item(key = "family-card") { AnimatedItem { FamilyCardView(card = card, onEvent = onEvent) } }
        }
        state.ignored?.let { ignored ->
            // In the payment card's place, above the next payment when more wait (v0.3.3 70, 71). Keyed by the payment,
            // so a bar that names the next one ignored comes in as new and is read out again.
            item(key = "ignored-${ignored.paymentId}") {
                AnimatedItem { IgnoredBanner(ignored, onUndo = { onEvent(HomeEvent.UndoIgnore(ignored.paymentId)) }) }
            }
        }
        when (val content = state.content) {
            is HomeContent.FamilyMonth -> familyMonthItems(content, onEvent)
            is HomeContent.Tracking -> trackingItems(content, state.cardBills, state.lent, state.splitStatus, onEvent)
            HomeContent.StartFresh -> {
                lentItems(state.lent, onEvent)
                item(key = "start-fresh") {
                    AnimatedItem {
                        StartFreshState(onAdd = { onEvent(HomeEvent.AddExpense) })
                    }
                }
            }
            is HomeContent.Manual -> manualItems(content, state.lent, onEvent)
        }
    }
    val whatsNewSheet = state.whatsNew?.takeIf { it.sheetOpen }?.whatsNew
    BackHandler(enabled = whatsNewSheet != null) { onEvent(HomeEvent.CloseWhatsNew) }
    TabOverlay(modal = whatsNewSheet != null) {
        AnimatedOverlay(whatsNewSheet) { whatsNew ->
            WhatsNewSheet(whatsNew, onClose = { onEvent(HomeEvent.CloseWhatsNew) }, overlay = this)
        }
    }
}

/** The caption under the month's amount for each kind of content. */
private val HomeContent.spentCaption: Int
    @StringRes get() = when (this) {
        is HomeContent.Tracking -> R.string.home_spent_caption_tracking
        HomeContent.StartFresh -> R.string.home_spent_caption_start_fresh
        is HomeContent.Manual -> R.string.home_spent_caption_manual
        // The family month's caption is [HomeUiState.familyCaption]; this is never read for it.
        is HomeContent.FamilyMonth -> R.string.home_spent_caption_family
    }

/**
 * The tracking body: payment waiting for a decision, split totals, CARD BILLS (design 02-everyday/145), LENT
 * (design/spec/screens/02-everyday 248, 250), the Latest header and the latest expenses.
 */
private fun LazyListScope.trackingItems(
    content: HomeContent.Tracking,
    cardBills: List<CardBillSummary>,
    lent: LentEntry?,
    splitStatus: Map<Long, SplitStatus>,
    onEvent: (HomeEvent) -> Unit,
) {
    content.detected?.let { payment ->
        // Keyed by the payment, so a new one fades in where the decided one was.
        item(key = "detected-${payment.id}") { AnimatedItem { DetectedPaymentCard(payment = payment, onEvent = onEvent) } }
    }
    content.splitTotals?.let { totals ->
        item(key = "split-totals") { AnimatedItem { SplitTotalTiles(totals = totals, onClick = { onEvent(HomeEvent.SplitTotalsClicked) }) } }
    }
    if (cardBills.isNotEmpty()) {
        item(key = "card-bills-label") { AnimatedItem { SectionLabel(text = stringResource(R.string.cardbill_home_label)) } }
        item(key = "card-bills") { AnimatedItem { CardBillsRow(bills = cardBills, onOpen = { onEvent(HomeEvent.OpenCardBill(it)) }) } }
    }
    lentItems(lent, onEvent)
    if (content.latest.isNotEmpty()) {
        item(key = "latest-label") { AnimatedItem { SectionLabel(text = stringResource(R.string.home_latest_title)) } }
    }
    expenseItems(content.latest, onEvent, splitStatus)
}

/** The manual-mode body: the tracking tip, LENT, the Latest label, the latest expenses and the Add expense button. */
private fun LazyListScope.manualItems(content: HomeContent.Manual, lent: LentEntry?, onEvent: (HomeEvent) -> Unit) {
    if (content.showTrackingTip) {
        item(key = "tracking-tip") {
            AnimatedItem {
                TrackingTipCard(
                    onTurnOn = { onEvent(HomeEvent.TurnOnTracking) },
                    onNotNow = { onEvent(HomeEvent.DismissTrackingTip) },
                )
            }
        }
    }
    lentItems(lent, onEvent)
    if (content.latest.isNotEmpty()) {
        item(key = "latest-label") { AnimatedItem { SectionLabel(text = stringResource(R.string.home_latest_title)) } }
        expenseItems(content.latest, onEvent)
    }
    item(key = "add-expense") {
        AnimatedItem {
            AppButton(
                label = stringResource(R.string.home_add_expense),
                onClick = { onEvent(HomeEvent.AddExpense) },
                modifier = Modifier.fillMaxWidth(),
                style = ButtonStyle.Primary,
                size = ButtonSize.Large,
            )
        }
    }
}

/**
 * LENT and its card (design/spec/screens/02-everyday 248, 250): one Info Row, the 3D cash icon, "₹7,000 still to come
 * back" / "From 2 people" ("From Rahul" for one person) and a chevron; it opens the Lent screen. Nothing while nothing
 * is out.
 */
private fun LazyListScope.lentItems(lent: LentEntry?, onEvent: (HomeEvent) -> Unit) {
    if (lent == null) return
    item(key = "lent-label") { AnimatedItem { SectionLabel(text = stringResource(R.string.lend_home_label)) } }
    item(key = "lent") {
        AnimatedItem {
            SurfaceCard {
                InfoRow(
                    title = stringResource(R.string.lend_home_still_out, formatRupees(lent.stillOutMinor)),
                    subtitle = if (lent.onlyName != null) {
                        stringResource(R.string.lend_home_from_one, lent.onlyName)
                    } else {
                        pluralStringResource(R.plurals.lend_home_from_people, lent.people, lent.people)
                    },
                    icon = AppIcon.Cash,
                    onClick = { onEvent(HomeEvent.OpenLent) },
                    opens = true,
                )
            }
        }
    }
}

/** One row per expense, drawn as Activity draws it; the amount is the person's share. */
private fun LazyListScope.expenseItems(
    expenses: List<ActivityItem>,
    onEvent: (HomeEvent) -> Unit,
    splitStatus: Map<Long, SplitStatus> = emptyMap(),
) {
    items(expenses, key = { "expense-${it.id}" }) { expense ->
        AnimatedItem {
            ActivityItemRow(
                item = expense,
                onClick = { onEvent(HomeEvent.ExpenseTapped(expense.id)) },
                metaOverride = splitMeta(expense, splitStatus),
            )
        }
    }
}

/** A split row's note with where it leaves the person: "Goa trip · you lent ₹372"; null for any other row. */
@Composable
private fun splitMeta(expense: ActivityItem, splitStatus: Map<Long, SplitStatus>): String? {
    val id = (expense.id as? ActivityItemId.Expense)?.expenseId ?: return null
    val group = (expense.detail as? ActivityItemDetail.Split)?.groupName ?: return null
    return when (val status = splitStatus[id]) {
        is SplitStatus.Lent -> stringResource(R.string.home_row_lent, group, formatRupees(status.amountMinor))
        is SplitStatus.Borrowed -> stringResource(R.string.home_row_borrowed, group, formatRupees(status.amountMinor))
        null -> null
    }
}

/** The month's name as the spent card writes it, for example "November", in the phone's language. */
@Composable
private fun monthName(month: YearMonth): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofPattern("LLLL", locale) }
    return month.format(formatter)
}

/** Today's date as the greeting writes it, for example "Sunday, 16 Nov", in the phone's language. */
@Composable
private fun todayLabel(today: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofPattern("EEEE, d MMM", locale) }
    return today.format(formatter)
}

/** When a payment was seen, as the payment card writes it: "now", "5 min ago", "3 h ago" or "14 Nov". */
@Composable
private fun SeenAt.label(): String = when (this) {
    SeenAt.Now -> stringResource(R.string.home_seen_now)
    is SeenAt.MinutesAgo -> pluralStringResource(R.plurals.home_seen_minutes, minutes, minutes)
    is SeenAt.HoursAgo -> pluralStringResource(R.plurals.home_seen_hours, hours, hours)
    is SeenAt.OnDate -> {
        val locale = LocalConfiguration.current.locales[0]
        val formatter = remember(locale) { DateTimeFormatter.ofPattern("d MMM", locale) }
        date.format(formatter)
    }
}

/**
 * The top of Home: the logo tile with the app name and tagline, the name chip ("Hey <name>" with the avatar) at the
 * end, and under them today's date with the Me or Family toggle. Without a name the chip reads "Hey there" without an
 * avatar.
 *
 * @param user who the greeting is for.
 * @param today today's date.
 * @param view the chosen side of the toggle.
 * @param onViewChange called with the side the person switched to.
 */
@Composable
private fun Greeting(user: HomeUser, today: LocalDate, view: HomeView, onViewChange: (HomeView) -> Unit) {
    val colors = AppTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Space.s12)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(LogoSize)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(Brush.linearGradient(listOf(colors.brandPrimary, colors.brandEdge))),
                contentAlignment = Alignment.Center,
            ) {
                AppText(text = "B", style = AppTheme.type.headingM, color = Glass.logoInk)
            }
            Column(modifier = Modifier.weight(1f)) {
                AppText(
                    text = stringResource(R.string.app_name),
                    style = AppTheme.type.headingM,
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                AppText(
                    text = stringResource(R.string.home_tagline),
                    style = AppTheme.type.caption,
                    color = colors.textSecondary,
                    maxLines = 1,
                )
            }
            val name = user.firstName
            val chipShape = RoundedCornerShape(Radius.full)
            Row(
                modifier = Modifier
                    .clip(chipShape)
                    .background(colors.bgSurface)
                    .border(1.dp, colors.borderSubtle, chipShape)
                    .padding(start = if (name != null) Space.s4 else Space.s12, end = Space.s12, top = Space.s4, bottom = Space.s4),
                horizontalArrangement = Arrangement.spacedBy(Space.s8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (name != null) {
                    Avatar(
                        initial = name.take(1).uppercase(),
                        color = user.avatarColor,
                        size = ChipAvatarSize,
                        photo = LocalSelfPhoto.current,
                    )
                }
                AppText(
                    text = if (name != null) {
                        stringResource(R.string.home_greeting, name)
                    } else {
                        stringResource(R.string.home_greeting_no_name)
                    },
                    style = AppTheme.type.bodyMStrong,
                    modifier = Modifier.widthIn(max = ChipNameMaxWidth).semantics { heading() },
                    color = colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppText(
                text = todayLabel(today),
                style = AppTheme.type.caption,
                modifier = Modifier.weight(1f),
                color = colors.textSecondary,
            )
            SegmentedToggle(
                left = stringResource(R.string.home_view_me),
                right = stringResource(R.string.home_view_family),
                selected = if (view == HomeView.Me) SegmentedToggleSide.Left else SegmentedToggleSide.Right,
                onSelectedChange = { side ->
                    onViewChange(if (side == SegmentedToggleSide.Left) HomeView.Me else HomeView.Family)
                },
            )
        }
    }
}

/**
 * QUICK ACTIONS under the spent card on the Me side while tracking: four tiles that reach what Home already offers in
 * one tap. Add bill adds an expense by hand, Split a bill opens Groups, Insights opens Statistics on this month and This
 * month opens Month view. Each tile names its action in words under a 3D icon and is at least 48dp tall.
 */
@Composable
private fun QuickActions(onEvent: (HomeEvent) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        val tile = Modifier.weight(1f)
        QuickAction(AppIcon.Plus, stringResource(R.string.home_quick_add), tile) { onEvent(HomeEvent.AddExpense) }
        QuickAction(AppIcon.Split, stringResource(R.string.home_quick_split), tile) { onEvent(HomeEvent.SplitTotalsClicked) }
        QuickAction(AppIcon.Chart, stringResource(R.string.home_quick_insights), tile) { onEvent(HomeEvent.StatisticsClicked) }
        QuickAction(AppIcon.Calendar, stringResource(R.string.home_quick_month), tile) { onEvent(HomeEvent.SpentClicked) }
    }
}

/** One tile of [QuickActions]: the 3D [icon] on `color/brand/soft` over its [label], on the surface card look. */
@Composable
private fun QuickAction(icon: AppIcon, label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(Radius.lg)
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = Space.s48)
            .clip(shape)
            .background(colors.bgSurface)
            .border(1.dp, colors.borderSubtle, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s4, vertical = Space.s12),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        IconBubble(icon = icon, size = QuickIconBubbleSize, iconSize = QuickIconSize, background = colors.brandSoft)
        AppText(
            text = label,
            style = AppTheme.type.caption,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The soft yellow banner that says the phone is offline. Screen readers announce it when it appears.
 *
 * @param familyMonth true on the Family side with a family: the family month syncs when the phone is back online
 * (06-family/07); otherwise splits do.
 */
@Composable
private fun OfflineBanner(familyMonth: Boolean) {
    Banner(
        title = stringResource(R.string.home_offline_title),
        subtitle = stringResource(if (familyMonth) R.string.home_offline_body_family else R.string.home_offline_body),
        icon = AppIcon.WifiOff,
    )
}

/**
 * "Bill marked as paid" / "HDFC Millennia" with a Secondary Medium "Undo" (v0.3.3 17): a Card bill payment closed the
 * bill (docs/card-bills.md D30). Undo says the payment paid no bill, and the bill is back on Home.
 */
@Composable
private fun BillPaidBanner(notice: BillPaidNotice, onUndo: () -> Unit) {
    Banner(
        title = stringResource(R.string.cardbill_paid_notice_title),
        subtitle = notice.cardName ?: stringResource(R.string.onboarding_account_credit_card),
        icon = AppIcon.CheckCircle,
    ) {
        AppButton(
            label = stringResource(R.string.cardbill_paid_notice_undo),
            onClick = onUndo,
            style = ButtonStyle.Secondary,
            size = ButtonSize.Medium,
        )
    }
}

/**
 * "Payment ignored" / "₹450 at Swiggy" with a Secondary Medium "Undo" (v0.3.3 70, 71): the Banner with the 3D eye-off
 * icon on `color/accent/yellow-soft`. Screen readers read it out when it appears.
 */
@Composable
private fun IgnoredBanner(payment: IgnoredPayment, onUndo: () -> Unit) {
    val merchant = payment.merchant ?: stringResource(R.string.home_detected_no_merchant)
    Banner(
        title = stringResource(R.string.home_ignored_title),
        subtitle = stringResource(payment.payeeWording.amountAndPayee, formatRupees(payment.amountMinor), merchant),
        icon = AppIcon.EyeOff,
    ) {
        AppButton(
            label = stringResource(R.string.home_ignored_undo),
            onClick = onUndo,
            style = ButtonStyle.Secondary,
            size = ButtonSize.Medium,
        )
    }
}

/**
 * The raised card with a yellow outline and a yellow band under it, used for the detected payment and the tip.
 * Radius 24, `color/bg/surface-raised`, 16 padding inside the 2dp outline, 12 between the parts.
 *
 * @param content the parts of the card, top to bottom.
 */
@Composable
internal fun HighlightCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = AppTheme.colors
    val cardBrush = Brush.linearGradient(
        if (colors.isDark) listOf(Glass.highlightDarkStart, Glass.highlightDarkMid, Glass.highlightDarkEnd)
        else listOf(Glass.highlightLightStart, colors.bgSurface),
    )
    val rimBrush = Brush.verticalGradient(
        if (colors.isDark) listOf(colors.accentYellow.copy(alpha = 0.85f), colors.borderSubtle)
        else listOf(colors.accentYellow, colors.accentYellowEdge.copy(alpha = 0.5f)),
    )
    RaisedSurface(
        faceColor = colors.bgSurfaceRaised,
        edgeColor = if (colors.isDark) Glass.highlightDarkEdge else colors.accentYellowEdge,
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = Radius.xl,
        border = BorderStroke(1.5.dp, rimBrush),
        faceBrush = cardBrush,
        contentAlignment = Alignment.TopStart,
    ) {
        // Split and Not now take the lighter Secondary face, so they do not look disabled on the grey card.
        OnRaisedSurface {
            Column(
                modifier = Modifier.fillMaxWidth().padding(Space.s16 + HighlightBorderWidth),
                verticalArrangement = Arrangement.spacedBy(Space.s12),
                content = content,
            )
        }
    }
}

/**
 * The payment found in SMS with its Add, Split and Ignore buttons (no Split for a card bill payment), and "Lent to a
 * friend" under them for a payment that can be lent (design/spec/screens/02-everyday 00).
 *
 * @param payment the payment to decide on.
 * @param onEvent receives the choice.
 */
@Composable
private fun DetectedPaymentCard(payment: DetectedPayment, onEvent: (HomeEvent) -> Unit) {
    TrackedCard {
        // The tag, the source, the title and the note describe one payment: screen readers read them as one item,
        // with the same 12dp gap between the two parts as the card has. The buttons stay separate.
        Column(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(Space.s12),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LineIcon(icon = AppIcon.Bell, size = Space.s20, tint = AppTheme.colors.textBrand)
                AppText(
                    text = stringResource(R.string.home_detected_tag).uppercase(),
                    style = AppTheme.type.label,
                    modifier = Modifier.padding(start = Space.s8),
                    color = AppTheme.colors.textBrand,
                )
                // Pushed to the end; the start padding keeps it clear of the tag when a large font makes both wide.
                val seenAt = payment.seenAt.label()
                AppText(
                    text = payment.accountLast4?.let { stringResource(R.string.home_detected_source, it, seenAt) }
                        ?: seenAt,
                    style = AppTheme.type.caption,
                    modifier = Modifier.weight(1f).padding(start = Space.s8),
                    color = AppTheme.colors.textSecondary,
                    textAlign = TextAlign.End,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(Space.s4)) {
                val merchant = payment.merchant ?: stringResource(R.string.home_detected_no_merchant)
                // A payee known only by its UPI ID is shown whole and breaks only after its "@" ("₹312 to" /
                // "uberindia.rides@" / "hdfcbank"), never in the middle; screen readers read the plain sentence.
                val shownMerchant = upiIdLineBreaks(merchant)
                val isUpiId = shownMerchant != merchant
                val amount = formatRupees(payment.amountMinor)
                val headline = stringResource(payment.payeeWording.amountAndPayee, amount, merchant)
                AppText(
                    text = stringResource(payment.payeeWording.amountAndPayee, amount, shownMerchant),
                    style = AppTheme.type.headingL,
                    modifier = Modifier.fillMaxWidth().then(if (isUpiId) Modifier.readAs(headline) else Modifier),
                    color = AppTheme.colors.textPrimary,
                )
                payment.lastSplitWith?.let { group ->
                    val lastSplit = stringResource(R.string.home_detected_last_split, merchant, group)
                    AppText(
                        text = stringResource(R.string.home_detected_last_split, shownMerchant, group),
                        style = AppTheme.type.bodyM,
                        modifier = Modifier.fillMaxWidth().then(if (isUpiId) Modifier.readAs(lastSplit) else Modifier),
                        color = AppTheme.colors.textSecondary,
                    )
                }
            }
        }
        EqualActions(spacing = Space.s8) {
            // Splitting is what Baanto is for, so Split leads; a card bill payment is not spending and is not split:
            // Add (then the main action) and Ignore only.
            if (payment.splittable) {
                AppButton(
                    label = stringResource(R.string.home_detected_split),
                    onClick = { onEvent(HomeEvent.SplitDetectedPayment(payment.id)) },
                    style = ButtonStyle.Primary,
                    size = ButtonSize.Medium,
                )
            }
            AppButton(
                label = stringResource(R.string.home_detected_add),
                onClick = { onEvent(HomeEvent.AddDetectedPayment(payment.id)) },
                style = if (payment.splittable) ButtonStyle.Secondary else ButtonStyle.Primary,
                size = ButtonSize.Medium,
            )
            AppButton(
                label = stringResource(R.string.home_detected_ignore),
                onClick = { onEvent(HomeEvent.IgnoreDetectedPayment(payment.id)) },
                style = ButtonStyle.Ghost,
                size = ButtonSize.Medium,
            )
        }
        // Lent to a friend (design/spec/screens/02-everyday 00, 33): full width under the three, above "Review all".
        if (payment.lendable) {
            AppButton(
                label = stringResource(R.string.lend_action),
                onClick = { onEvent(HomeEvent.LendDetectedPayment(payment.id)) },
                modifier = Modifier.fillMaxWidth(),
                style = ButtonStyle.Ghost,
                size = ButtonSize.Medium,
            )
        }
        if (payment.othersWaiting > 0) {
            // Several wait: a line under the actions, then "Review all N" opens them as a stack (design 33).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DividerHeight)
                    .background(AppTheme.colors.borderSubtle),
            )
            val waiting = payment.othersWaiting + 1
            AppButton(
                label = pluralStringResource(R.plurals.home_detected_review_all, waiting, waiting),
                onClick = { onEvent(HomeEvent.ReviewAll) },
                modifier = Modifier.fillMaxWidth(),
                style = ButtonStyle.Ghost,
                size = ButtonSize.Medium,
            )
        }
    }
}

/**
 * The tip in manual mode that offers automatic tracking.
 *
 * @param onTurnOn called by "Turn on".
 * @param onNotNow called by "Not now".
 */
@Composable
private fun TrackingTipCard(onTurnOn: () -> Unit, onNotNow: () -> Unit) {
    HighlightCard {
        Tag(label = stringResource(R.string.home_tip_tag), tone = TagTone.Yellow)
        Column(verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            AppText(
                text = stringResource(R.string.home_tip_title, stringResource(R.string.app_name)),
                style = AppTheme.type.headingM,
                modifier = Modifier.fillMaxWidth(),
                color = AppTheme.colors.textPrimary,
            )
            AppText(
                text = stringResource(R.string.home_tip_body),
                style = AppTheme.type.bodyM,
                modifier = Modifier.fillMaxWidth(),
                color = AppTheme.colors.textSecondary,
            )
        }
        EqualActions(spacing = Space.s12) {
            AppButton(
                label = stringResource(R.string.home_tip_turn_on),
                onClick = onTurnOn,
                style = ButtonStyle.Primary,
                size = ButtonSize.Medium,
            )
            AppButton(
                label = stringResource(R.string.home_tip_not_now),
                onClick = onNotNow,
                style = ButtonStyle.Secondary,
                size = ButtonSize.Medium,
            )
        }
    }
}

/** The two passes of [EqualActions]: the unplaced copy that gives the widest label, then the buttons shown. */
private enum class EqualActionsSlot { Probe, Buttons }

/**
 * Buttons side by side in equal widths, top aligned, as the design draws the card actions. When one label does
 * not fit its share on one line (a large font size), the buttons are stacked at full width instead, so no word is
 * broken. Review payments' footer uses it too (Ignore, Lent, Add; design/spec/screens/02-everyday 34).
 *
 * @param spacing the space between two buttons, across or down.
 * @param content the buttons, in order.
 */
@Composable
internal fun EqualActions(spacing: Dp, content: @Composable () -> Unit) {
    SubcomposeLayout(modifier = Modifier.fillMaxWidth()) { constraints ->
        val gap = spacing.roundToPx()
        val width = constraints.maxWidth
        // A copy of the buttons in one column, measured at their natural width only to choose the arrangement: the
        // column is as wide as the widest label. It is never placed, and screen readers and tests never see it.
        // Intrinsic measurements are not used because they keep the fallback font after the app font loads.
        val widest = subcompose(EqualActionsSlot.Probe) { Column(Modifier.clearAndSetSemantics {}) { content() } }
            .maxOfOrNull { it.measure(Constraints()).width } ?: 0
        val measurables = subcompose(EqualActionsSlot.Buttons, content)
        val count = measurables.size
        if (count == 0) return@SubcomposeLayout layout(width, 0) {}
        val share = (width - gap * (count - 1)) / count
        val fits = widest <= share
        if (fits) {
            // The last button takes the pixels left over by the division, so the row ends exactly at the edge.
            val last = width - (share + gap) * (count - 1)
            val placeables = measurables.mapIndexed { index, button ->
                button.measure(Constraints.fixedWidth(if (index == count - 1) last else share))
            }
            layout(width, placeables.maxOf { it.height }) {
                placeables.forEachIndexed { index, button -> button.placeRelative((share + gap) * index, 0) }
            }
        } else {
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(width)) }
            layout(width, placeables.sumOf { it.height } + gap * (count - 1)) {
                var y = 0
                placeables.forEach { button ->
                    button.placeRelative(0, y)
                    y += button.height + gap
                }
            }
        }
    }
}

/**
 * The two tiles with what others owe the person and what the person owes. Both tiles keep the same height
 * when one of them wraps at a large font size. Each opens the Groups tab, as Activity's month tiles open Month view.
 * The design draws only amounts above ₹0, in green and red; ₹0 is in the neutral text colour, as the Groups card
 * and the Group page show a settled ₹0, so the colour never says money is owed when none is.
 *
 * @param totals the two amounts.
 * @param onClick called when either tile is tapped.
 */
@Composable
private fun SplitTotalTiles(totals: SplitTotals, onClick: () -> Unit) {
    val owedToYouLabel = stringResource(R.string.home_owed_to_you)
    val youOweLabel = stringResource(R.string.home_you_owe)
    val openLabel = stringResource(R.string.home_open_groups)
    val tileModifier = Modifier
        .clip(RoundedCornerShape(Radius.lg))
        .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onClick)
    StatTilePair(
        first = {
            StatTile(
                label = owedToYouLabel,
                value = formatRupees(totals.owedToYouMinor),
                modifier = tileModifier,
                tone = if (totals.owedToYouMinor > 0) StatTileTone.Positive else StatTileTone.Neutral,
            )
        },
        second = {
            StatTile(
                label = youOweLabel,
                value = formatRupees(totals.youOweMinor),
                modifier = tileModifier,
                tone = if (totals.youOweMinor > 0) StatTileTone.Negative else StatTileTone.Neutral,
            )
        },
    )
}

/**
 * The empty state for a fresh start, with the button that adds the first expense by hand.
 *
 * @param onAdd called by "Add one by hand".
 */
@Composable
private fun StartFreshState(onAdd: () -> Unit) {
    EmptyState(
        icon = AppIcon.Sprout,
        title = stringResource(R.string.home_start_fresh_title),
        body = stringResource(R.string.home_start_fresh_body),
        action = {
            AppButton(
                label = stringResource(R.string.home_start_fresh_action),
                onClick = onAdd,
                style = ButtonStyle.Secondary,
                size = ButtonSize.Medium,
            )
        },
    )
}

/**
 * CARD BILLS (docs/card-bills.md 2.4) as a row of cards that scrolls sideways: the 3D card icon with "HDFC Millennia
 * bill", the amount, when it is due in words ("Bill due in 5 days", "Bill was due 14 Nov"), and, when friends owe part
 * of it, a bar of what they owe of the bill with "Friends owe you ₹8,200 of this". One bill fills the width; with more,
 * the next card peeks in. A card opens the Card bill view.
 */
@Composable
private fun CardBillsRow(bills: List<CardBillSummary>, onOpen: (Long) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s12)) {
        items(bills, key = { it.billId }) { bill ->
            SurfaceCard(
                modifier = Modifier.fillParentMaxWidth(if (bills.size == 1) 1f else CardBillPeekFraction),
                onClick = { onOpen(bill.billId) },
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Space.s12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBubble(icon = AppIcon.Card)
                    AppText(
                        text = stringResource(
                            R.string.cardbill_home_title,
                            bill.cardName ?: stringResource(R.string.onboarding_account_credit_card),
                        ),
                        style = AppTheme.type.title,
                        modifier = Modifier.weight(1f),
                        color = AppTheme.colors.textPrimary,
                        maxLines = 2,
                    )
                }
                AppText(text = formatRupees(bill.totalMinor), style = AppTheme.type.headingL, color = AppTheme.colors.textPrimary)
                val overdue = bill.state is BillState.Overdue
                cardBillDue(bill)?.let { due ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s12), verticalAlignment = Alignment.CenterVertically) {
                        AppText(
                            text = due,
                            style = AppTheme.type.caption,
                            color = if (overdue) AppTheme.colors.statusNegative else AppTheme.colors.textSecondary,
                        )
                        // How much of the time from the statement to the due date has gone.
                        if (bill.cycleDays > 0) {
                            ProgressBar(
                                done = (if (overdue) bill.cycleDays else bill.cycleDaysGone).toLong(),
                                total = bill.cycleDays.toLong(),
                                modifier = Modifier.weight(1f),
                                fillColor = if (overdue) AppTheme.colors.statusNegative else AppTheme.colors.brandPrimary,
                                height = CardBillBarHeight,
                            )
                        }
                    }
                }
                if (bill.friendsMinor > 0) {
                    AppText(
                        text = stringResource(R.string.cardbill_friends_owe, formatRupees(bill.friendsMinor)),
                        style = AppTheme.type.caption,
                        color = AppTheme.colors.textBrand,
                    )
                }
            }
        }
    }
}

/** The due bar on a card bill card: thinner than the default progress bar. */
private val CardBillBarHeight = 6.dp

/** The ring on the spent card when part of the month was splits, and its band. */
private val SplitRingSize = 96.dp
private val SplitRingBand = 10.dp

/** A full turn and a quarter of one, for drawing the ring from 12 o'clock. */
private const val FullTurn = 360f
private const val QuarterTurn = 90f
private const val Percent = 100

/** How strongly the SMS card's outline shows the brand green. */
private const val TrackedOutlineAlpha = 0.6f
private val TrackedDash = 8.dp
private val TrackedOutline = 1.5.dp

/**
 * The spent card of the person's own month: "Spent in November" in a chip, the amount, and Personal and Splits in
 * words when part of it was splits, with a ring of the two on the right; else the caption, with the month ring of
 * categories when there is one. The card opens the month; the ring opens Statistics.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpentCard(
    label: String,
    amount: String,
    personalMinor: Long,
    splitsMinor: Long,
    caption: String,
    ring: MonthRingData?,
    onClick: () -> Unit,
    onRingClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(Radius.xl)
    val chipShape = RoundedCornerShape(Radius.full)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    if (colors.isDark) listOf(colors.brandSoft, colors.bgSurface) else listOf(colors.accentYellowSoft, colors.brandSoft),
                ),
            )
            .border(1.dp, if (colors.isDark) colors.brandPrimary.copy(alpha = TrackedOutlineAlpha / 2) else colors.borderSubtle, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Space.s20),
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
            AppText(
                text = label,
                style = AppTheme.type.caption,
                modifier = Modifier
                    .clip(chipShape)
                    .background(colors.bgSurface)
                    .padding(horizontal = Space.s12, vertical = Space.s4),
                color = colors.textSecondary,
                maxLines = 1,
            )
            AppText(text = amount, style = AppTheme.type.amountL, color = colors.textPrimary, maxLines = 1)
            if (splitsMinor > 0) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s8), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
                    listOf(
                        stringResource(R.string.home_spent_personal, formatRupees(personalMinor)),
                        stringResource(R.string.home_spent_splits, formatRupees(splitsMinor)),
                    ).forEach { text ->
                        AppText(
                            text = text,
                            style = AppTheme.type.caption,
                            modifier = Modifier
                                .clip(chipShape)
                                .background(colors.bgSurface)
                                .border(1.dp, colors.borderSubtle, chipShape)
                                .padding(horizontal = Space.s8, vertical = Space.s2),
                            color = colors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                AppText(text = caption, style = AppTheme.type.bodyM, color = colors.textSecondary)
            }
        }
        when {
            splitsMinor > 0 -> SplitRing(personalMinor, splitsMinor, onRingClick)
            ring != null -> MonthRing(ring.amounts, ring.description, color = colors.brandPrimary, onClick = onRingClick)
        }
    }
}

/** Personal against splits as a ring with the personal share written inside; one button that opens Statistics. */
@Composable
private fun SplitRing(personalMinor: Long, splitsMinor: Long, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val total = (personalMinor + splitsMinor).coerceAtLeast(1)
    val personal = (personalMinor * Percent / total).toInt()
    val description = stringResource(R.string.home_split_ring_description, personal, Percent - personal)
    Box(
        modifier = Modifier
            .size(SplitRingSize)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(SplitRingSize)) {
            val band = SplitRingBand.toPx()
            val box = Size(size.width - band, size.height - band)
            val topLeft = Offset(band / 2, band / 2)
            drawArc(colors.bgSurfaceRaised, 0f, FullTurn, useCenter = false, topLeft = topLeft, size = box, style = Stroke(band))
            drawArc(
                colors.brandPrimary,
                -QuarterTurn,
                FullTurn * personalMinor / total,
                useCenter = false,
                topLeft = topLeft,
                size = box,
                style = Stroke(band, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AppText(text = stringResource(R.string.home_split_ring_percent, personal), style = AppTheme.type.headingM, color = colors.textPrimary)
            AppText(text = stringResource(R.string.home_split_ring_personal), style = AppTheme.type.caption, color = colors.textSecondary)
        }
    }
}

/**
 * The card of a payment read from a bank SMS: brand-green, with a dashed outline in the light theme and a solid one
 * in the dark theme.
 */
@Composable
private fun TrackedCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = AppTheme.colors
    val outline = colors.brandPrimary.copy(alpha = TrackedOutlineAlpha)
    val shape = RoundedCornerShape(Radius.xl)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(colors.brandSoft, if (colors.isDark) colors.bgSurface else colors.brandSoft)))
            .drawBehind {
                val width = TrackedOutline.toPx()
                val radius = Radius.xl.toPx()
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(width / 2, width / 2),
                    size = Size(size.width - width, size.height - width),
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(
                        width = width,
                        pathEffect = if (colors.isDark) null else PathEffect.dashPathEffect(floatArrayOf(TrackedDash.toPx(), TrackedDash.toPx() / 2)),
                    ),
                )
            }
            .padding(Space.s16),
        verticalArrangement = Arrangement.spacedBy(Space.s12),
        content = content,
    )
}

/** "Bill due in 5 days", "Bill due today", "Bill due tomorrow" or "Bill was due 14 Nov"; null when the SMS gave no date. */
@Composable
private fun cardBillDue(bill: CardBillSummary): String? = when (val state = bill.state) {
    is BillState.DueIn -> pluralStringResource(R.plurals.cardbill_due_in, state.days, state.days)
    BillState.DueToday -> stringResource(R.string.cardbill_due_today)
    BillState.DueTomorrow -> stringResource(R.string.cardbill_due_tomorrow)
    is BillState.Overdue -> stringResource(R.string.cardbill_was_due, dayMonth(state.dueDate))
    // Paid bills are not on Home.
    BillState.NoDate, is BillState.Paid -> null
}
