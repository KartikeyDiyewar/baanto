package com.expenses.app.ui.screens.groups

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.expenses.app.R
import com.expenses.app.ui.components.AppButton
import com.expenses.app.ui.components.Avatar
import com.expenses.app.ui.components.BalanceCard
import com.expenses.app.ui.components.BalanceCardTone
import com.expenses.app.ui.components.BalanceRow
import com.expenses.app.ui.components.BalanceRowDirection
import com.expenses.app.ui.components.ButtonSize
import com.expenses.app.ui.components.ButtonStyle
import com.expenses.app.ui.components.EmptyState
import com.expenses.app.ui.components.InfoRow
import com.expenses.app.ui.components.PlaceholderCard
import com.expenses.app.ui.components.PlaceholderRow
import com.expenses.app.ui.components.PlaceholderRowCount
import com.expenses.app.ui.components.SectionLabel
import com.expenses.app.ui.components.SegmentedToggleThree
import com.expenses.app.ui.components.SurfaceCard
import com.expenses.app.ui.components.TabHeader
import com.expenses.app.ui.components.core.AppText
import com.expenses.app.ui.components.core.IconBubble
import com.expenses.app.ui.format.formatRupees
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.icons.ArtIcon
import com.expenses.app.ui.icons.LineIcon
import com.expenses.app.ui.motion.AnimatedItem
import com.expenses.app.ui.screens.signin.GoogleButton
import com.expenses.app.ui.theme.AppTheme
import com.expenses.app.ui.theme.Radius
import com.expenses.app.ui.theme.Space
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.abs

/** Space between rows of one list (space/8). The body puts [Space.s12] between its other parts. */
private val RowGap = Space.s8

/** Extra space added on top of [RowGap] where a new part of the body starts, so parts are 12dp apart. */
private val PartGap = Space.s12 - RowGap

/** How strongly a group card's outline shows its green or red. */
private const val OutlineAlpha = 0.6f

/** How strongly the invite card's outline shows the brand green. */
private const val InviteOutlineAlpha = 0.45f

/** The header's height in the design (52): the height of the "+ New" button, kept on 39 where there is none. */
private val HeaderHeight = 52.dp

/** One face of a group card's avatar stack, how far each next face starts from the one before, and its ring. */
private val FaceSize = 32.dp
private val FaceStep = 22.dp
private val FaceRing = 2.dp

/** Faces shown before the stack ends in "+N". */
private const val MaxFaces = 3

/** Pending SMS payments listed before "Review all". */
private const val MaxPendingShown = 2

/** The invite card's picture and the search icon. */
private val InviteArtSize = 64.dp
private val SearchIconSize = 20.dp

/**
 * The Groups tab: the title with "+ Create group", a search over the loaded groups and friends, the Your groups / To
 * settle / Friends toggle, the overall balance, the invite card, the group cards with their members' faces, Split a
 * bill and the bank SMS payments that wait to be split. Signed out, loading, Could not load and empty keep their
 * own content.
 *
 * @param state what to show; see [GroupsUiState].
 * @param modifier layout changes from the caller, applied to the whole screen.
 * @param contentPadding space to keep clear of the status bar (top) and the bottom navigation (bottom), as given
 * by the shell. The top is kept above the first element; the bottom is added after the last one.
 * @param pendingSms bank SMS payments that wait and can be split; listed under the groups when there are any.
 * @param onEvent called with what the person tapped; see [GroupsEvent].
 */
@Composable
fun GroupsScreen(
    state: GroupsUiState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    pendingSms: List<PendingSmsPayment> = emptyList(),
    onEvent: (GroupsEvent) -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(GroupsTab.Groups) }
    var query by rememberSaveable { mutableStateOf("") }
    GroupsBody(contentPadding, modifier) {
        when (state) {
            is GroupsUiState.Loaded -> {
                header(onEvent)
                loadedContent(state, tab, { tab = it }, query, { query = it }, pendingSms, onEvent)
            }
            GroupsUiState.Empty -> {
                header(onEvent)
                emptyContent(onEvent)
            }
            GroupsUiState.Loading -> {
                header(onEvent)
                loadingContent()
            }
            GroupsUiState.CouldNotLoad -> {
                titleOnlyHeader()
                couldNotLoadContent(onEvent)
            }
            GroupsUiState.NotSignedIn -> {
                titleOnlyHeader()
                notSignedInContent(onEvent)
            }
        }
    }
}

/**
 * The scrolling body: 16dp at the sides, 8dp above the first element and below the last one, plus the space
 * the shell asks to keep clear.
 */
@Composable
private fun GroupsBody(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    val direction = LocalLayoutDirection.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(direction) + Space.s16,
            top = contentPadding.calculateTopPadding() + Space.s8,
            end = contentPadding.calculateEndPadding(direction) + Space.s16,
            bottom = contentPadding.calculateBottomPadding() + Space.s8,
        ),
        verticalArrangement = Arrangement.spacedBy(RowGap),
        content = content,
    )
}

/** The screen title and the "+ Create group" button. */
private fun LazyListScope.header(onEvent: (GroupsEvent) -> Unit) {
    item(key = "header") {
        AnimatedItem {
            TabHeader(
                title = stringResource(R.string.groups_title),
                actionLabel = stringResource(R.string.groups_new),
                onAction = { onEvent(GroupsEvent.NewGroupClicked) },
            )
        }
    }
}

/**
 * The screen title alone, as 39 draws the header: signed out nothing can be made yet, and on Could not load the
 * person may already have the group they would make (23's top bar has no action either).
 */
private fun LazyListScope.titleOnlyHeader() {
    item(key = "header") {
        AnimatedItem {
            // The design's Header frame keeps its 52dp height without the "+ New" button, so the card starts where it
            // does on the other states.
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = HeaderHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                AppText(
                    text = stringResource(R.string.groups_title),
                    style = AppTheme.type.displayL,
                    modifier = Modifier.semantics { heading() },
                    color = AppTheme.colors.textPrimary,
                )
            }
        }
    }
}

/** Signed out (39): sign in to split, and friends do not need the app. */
private fun LazyListScope.notSignedInContent(onEvent: (GroupsEvent) -> Unit) {
    item(key = "sign-in") {
        AnimatedItem {
            EmptyState(
                icon = AppIcon.Users,
                title = stringResource(R.string.groups_signin_title),
                body = stringResource(R.string.groups_signin_body),
                modifier = Modifier.padding(top = PartGap),
                action = { GoogleButton(onClick = { onEvent(GroupsEvent.ContinueWithGoogle) }) },
            )
        }
    }
    item(key = "no-app-needed") {
        AnimatedItem {
            InfoRow(
                title = stringResource(R.string.groups_signin_info_title),
                subtitle = stringResource(R.string.groups_signin_info_body),
                modifier = Modifier.padding(top = PartGap),
                icon = AppIcon.Link,
            )
        }
    }
}

/**
 * The list: search, the toggle, the overall card, the invite card, the groups and friends of the chosen choice
 * that match the search, Split a bill and the pending SMS payments. While searching only the matches are listed.
 */
private fun LazyListScope.loadedContent(
    state: GroupsUiState.Loaded,
    tab: GroupsTab,
    onTab: (GroupsTab) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    pendingSms: List<PendingSmsPayment>,
    onEvent: (GroupsEvent) -> Unit,
) {
    val searching = query.isNotBlank()
    item(key = "search") {
        AnimatedItem {
            SearchField(query = query, onQueryChange = onQuery, modifier = Modifier.padding(top = PartGap))
        }
    }
    item(key = "tabs") {
        AnimatedItem {
            SegmentedToggleThree(
                labels = listOf(
                    stringResource(R.string.groups_tab_groups),
                    stringResource(R.string.groups_tab_settle),
                    stringResource(R.string.groups_friends),
                ),
                selected = tab.ordinal,
                onSelect = { onTab(GroupsTab.entries[it]) },
                modifier = Modifier.fillMaxWidth().padding(top = PartGap),
            )
        }
    }
    item(key = "overall") {
        AnimatedItem {
            OverallCard(state, Modifier.padding(top = PartGap))
        }
    }
    if (!searching) {
        item(key = "invite") {
            AnimatedItem {
                InviteCard(onInvite = { onEvent(GroupsEvent.NewGroupClicked) }, modifier = Modifier.padding(top = PartGap))
            }
        }
    }
    val owing = tab == GroupsTab.ToSettle
    val groups = state.groups.filter { (!owing || it.balancePaise != 0L) && matches(query, it.name) }
    val friends = state.friends.filter { (!owing || it.balancePaise != 0L) && matches(query, it.name) }
    if (tab != GroupsTab.Friends) {
        itemsIndexed(groups, key = { _, group -> "group-" + group.id }) { index, group ->
            AnimatedItem {
                GroupCard(
                    group = group,
                    modifier = if (index == 0) Modifier.padding(top = PartGap) else Modifier,
                    onOpen = { onEvent(GroupsEvent.GroupClicked(group.id)) },
                )
            }
        }
    }
    if (tab != GroupsTab.Groups) {
        itemsIndexed(friends, key = { _, friend -> "friend-" + friend.id }) { index, friend ->
            AnimatedItem {
                BalanceRow(
                    name = friend.name,
                    detail = balanceWord(friend.balancePaise),
                    amount = signedAmount(friend.balancePaise),
                    initial = initialOf(friend.name),
                    modifier = if (index == 0) Modifier.padding(top = PartGap) else Modifier,
                    direction = directionOf(friend.balancePaise),
                    avatarColor = friend.avatarColor,
                    // Only a friend with a direct split on this phone has a page to open.
                    onClick = friend.groupId?.let { groupId -> { onEvent(GroupsEvent.FriendClicked(groupId)) } },
                )
            }
        }
    }
    val nothingShown = when (tab) {
        GroupsTab.Groups -> groups.isEmpty()
        GroupsTab.ToSettle -> groups.isEmpty() && friends.isEmpty()
        GroupsTab.Friends -> friends.isEmpty()
    }
    if (nothingShown) {
        item(key = "nothing-" + tab.name + "-" + searching) {
            AnimatedItem {
                if (searching) {
                    InfoRow(
                        title = stringResource(R.string.groups_search_none_title),
                        subtitle = stringResource(R.string.groups_search_none_body, query.trim()),
                        modifier = Modifier.padding(top = PartGap),
                        icon = AppIcon.Search,
                    )
                } else {
                    val (title, body) = when (tab) {
                        GroupsTab.Groups -> R.string.groups_none_groups_title to R.string.groups_none_groups_body
                        GroupsTab.ToSettle -> R.string.groups_none_settle_title to R.string.groups_none_settle_body
                        GroupsTab.Friends -> R.string.groups_none_friends_title to R.string.groups_none_friends_body
                    }
                    InfoRow(
                        title = stringResource(title),
                        subtitle = stringResource(body),
                        modifier = Modifier.padding(top = PartGap),
                        icon = if (tab == GroupsTab.ToSettle) AppIcon.CheckCircle else AppIcon.Users,
                    )
                }
            }
        }
    }
    if (searching) return
    item(key = "split-bill") {
        AnimatedItem {
            SplitBillTile(onClick = { onEvent(GroupsEvent.SplitBillClicked) }, modifier = Modifier.padding(top = PartGap))
        }
    }
    if (pendingSms.isNotEmpty()) {
        item(key = "pending-label") {
            AnimatedItem {
                SectionLabel(text = stringResource(R.string.groups_pending_title), modifier = Modifier.padding(top = PartGap))
            }
        }
        item(key = "pending") {
            AnimatedItem { PendingSmsCard(pendingSms, onEvent) }
        }
    }
}

/** The three choices of the toggle under the search. */
private enum class GroupsTab { Groups, ToSettle, Friends }

/** True when [name] holds every word of [query], whatever the case; an empty search matches all. */
private fun matches(query: String, name: String): Boolean {
    val words = query.trim().lowercase(Locale.ROOT).split(' ').filter { it.isNotEmpty() }
    val text = name.lowercase(Locale.ROOT)
    return words.all { it in text }
}

/**
 * The search over the groups and friends already on the tab: a 48dp pill with the line search icon. Screen readers
 * read its label.
 */
@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val label = stringResource(R.string.groups_search_label)
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(Radius.full)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = label },
        textStyle = AppTheme.type.bodyL.copy(color = colors.textPrimary),
        singleLine = true,
        cursorBrush = SolidColor(colors.brandPrimary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = Space.s48)
                    .clip(shape)
                    .background(colors.bgSurface)
                    .border(1.dp, colors.borderSubtle, shape)
                    .padding(horizontal = Space.s16),
                horizontalArrangement = Arrangement.spacedBy(Space.s12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineIcon(icon = AppIcon.Search, size = SearchIconSize, tint = colors.textSecondary)
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        AppText(text = label, style = AppTheme.type.bodyL, color = colors.textTertiary, maxLines = 1)
                    }
                    field()
                }
            }
        },
    )
}

/**
 * "Split with friends, seamlessly": friends do not need the app, they get a web link to see their share and pay by
 * UPI. "Invite friends" opens New group, where friends are added and each gets their link.
 */
@Composable
private fun InviteCard(onInvite: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(Radius.xl)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(colors.brandSoft, colors.bgSurface)))
            .border(1.dp, colors.brandPrimary.copy(alpha = InviteOutlineAlpha), shape)
            .padding(Space.s16),
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
            AppText(
                text = stringResource(R.string.groups_invite_title),
                style = AppTheme.type.headingM,
                modifier = Modifier.semantics { heading() },
                color = colors.textPrimary,
            )
            AppText(text = stringResource(R.string.groups_invite_body), style = AppTheme.type.bodyM, color = colors.textSecondary)
            AppButton(
                label = stringResource(R.string.groups_invite_action),
                onClick = onInvite,
                modifier = Modifier.padding(top = Space.s4),
                style = ButtonStyle.Secondary,
                size = ButtonSize.Medium,
            )
        }
        ArtIcon(icon = AppIcon.Users, size = InviteArtSize)
    }
}

/**
 * A group card: name, how many people, the other members' faces, where the person stands in words and colour, and
 * Settle up when money is owed either way. The whole card opens the group.
 */
@Composable
private fun GroupCard(group: GroupBalance, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val balance = group.balancePaise
    val status = when {
        balance > 0 -> stringResource(R.string.groups_card_get_back, formatRupees(balance))
        balance < 0 -> stringResource(R.string.groups_card_owe, formatRupees(abs(balance)))
        else -> stringResource(R.string.groups_card_settled)
    }
    val statusColor = when {
        balance > 0 -> colors.statusPositive
        balance < 0 -> colors.statusNegative
        else -> colors.textSecondary
    }
    val tint = when {
        balance > 0 -> colors.brandSoft
        balance < 0 -> colors.statusNegativeSoft
        else -> colors.bgSurface
    }
    val shape = RoundedCornerShape(Radius.lg)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(tint, colors.bgSurface)))
            .border(1.dp, if (balance == 0L) colors.borderSubtle else statusColor.copy(alpha = OutlineAlpha), shape)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(Space.s16),
        verticalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s12), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                AppText(text = group.name, style = AppTheme.type.title, color = colors.textPrimary, maxLines = 2)
                AppText(
                    text = pluralStringResource(R.plurals.groups_row_people, group.memberCount, group.memberCount),
                    style = AppTheme.type.caption,
                    color = colors.textSecondary,
                )
            }
            if (group.faces.isNotEmpty()) {
                FaceStack(group.faces)
            } else {
                Avatar(initial = initialOf(group.name), color = group.avatarColor, size = FaceSize)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s12), verticalAlignment = Alignment.CenterVertically) {
            AppText(text = status, style = AppTheme.type.bodyMStrong, modifier = Modifier.weight(1f), color = statusColor)
            if (balance != 0L) {
                AppButton(
                    label = stringResource(R.string.grouppage_settle_up),
                    onClick = onOpen,
                    style = if (balance < 0) ButtonStyle.Primary else ButtonStyle.Secondary,
                    size = ButtonSize.Medium,
                )
            }
        }
    }
}

/** Up to three of the other members' faces, overlapping, then "+N" for the rest. Read as their names. */
@Composable
private fun FaceStack(faces: List<MemberFace>) {
    val colors = AppTheme.colors
    val shown = faces.take(MaxFaces)
    val more = faces.size - shown.size
    val names = faces.joinToString(", ") { it.name }
    Box(modifier = Modifier.clearAndSetSemantics { contentDescription = names }) {
        shown.forEachIndexed { index, face ->
            Avatar(
                initial = initialOf(face.name),
                modifier = Modifier
                    .padding(start = FaceStep * index)
                    .border(FaceRing, colors.bgSurface, CircleShape),
                color = face.color,
                size = FaceSize,
            )
        }
        if (more > 0) {
            Box(
                modifier = Modifier
                    .padding(start = FaceStep * shown.size)
                    .defaultMinSize(minWidth = FaceSize, minHeight = FaceSize)
                    .clip(CircleShape)
                    .background(colors.bgSurfaceRaised)
                    .border(FaceRing, colors.bgSurface, CircleShape)
                    .padding(horizontal = Space.s4),
                contentAlignment = Alignment.Center,
            ) {
                AppText(text = stringResource(R.string.groups_faces_more, more), style = AppTheme.type.caption, color = colors.textPrimary)
            }
        }
    }
}

/** "Split a bill": opens Add expense, where a typed bill can be split with friends. */
@Composable
private fun SplitBillTile(onClick: () -> Unit, modifier: Modifier = Modifier) {
    SurfaceCard(modifier = modifier, onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s12), verticalAlignment = Alignment.CenterVertically) {
            IconBubble(icon = AppIcon.Split, background = AppTheme.colors.brandSoft)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                AppText(text = stringResource(R.string.groups_split_bill_title), style = AppTheme.type.title, color = AppTheme.colors.textPrimary)
                AppText(text = stringResource(R.string.groups_split_bill_body), style = AppTheme.type.caption, color = AppTheme.colors.textSecondary)
            }
        }
    }
}

/** The bank SMS payments that wait: the first two with Split each, then "Review all N" when there are more. */
@Composable
private fun PendingSmsCard(payments: List<PendingSmsPayment>, onEvent: (GroupsEvent) -> Unit) {
    val colors = AppTheme.colors
    SurfaceCard {
        payments.take(MaxPendingShown).forEach { payment ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s12), verticalAlignment = Alignment.CenterVertically) {
                IconBubble(icon = AppIcon.Message)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                    val merchant = payment.merchant ?: stringResource(R.string.home_detected_no_merchant)
                    AppText(
                        text = stringResource(payment.payeeWording.amountAndPayee, formatRupees(payment.amountMinor), merchant),
                        style = AppTheme.type.title,
                        color = colors.textPrimary,
                        maxLines = 2,
                    )
                    payment.accountLast4?.let { last4 ->
                        AppText(text = stringResource(R.string.groups_pending_from, last4), style = AppTheme.type.caption, color = colors.textSecondary)
                    }
                }
                AppButton(
                    label = stringResource(R.string.home_detected_split),
                    onClick = { onEvent(GroupsEvent.SplitSmsPayment(payment.id)) },
                    style = ButtonStyle.Secondary,
                    size = ButtonSize.Medium,
                )
            }
        }
        if (payments.size > MaxPendingShown) {
            AppButton(
                label = pluralStringResource(R.plurals.home_detected_review_all, payments.size, payments.size),
                onClick = { onEvent(GroupsEvent.ReviewSmsPayments) },
                modifier = Modifier.fillMaxWidth(),
                style = ButtonStyle.Ghost,
                size = ButtonSize.Medium,
            )
        }
    }
}

/**
 * The overall balance card (20, 44): owed in green, owe in pink, settled in neutral. The caption counts groups, or
 * friends when the person has only direct splits.
 */
@Composable
private fun OverallCard(state: GroupsUiState.Loaded, modifier: Modifier = Modifier) {
    val overall = state.overallPaise
    val (label, tone) = when {
        overall > 0 -> R.string.groups_overall_owed to BalanceCardTone.Positive
        overall < 0 -> R.string.groups_overall_owe to BalanceCardTone.Negative
        else -> R.string.groups_overall_settled to BalanceCardTone.Neutral
    }
    BalanceCard(
        label = stringResource(label),
        amount = formatRupees(abs(overall)),
        caption = if (state.groupCount == 0 && state.friends.isNotEmpty()) {
            pluralStringResource(R.plurals.groups_overall_caption_friends, state.friends.size, state.friends.size)
        } else {
            pluralStringResource(R.plurals.groups_overall_caption, state.groupCount, state.groupCount)
        },
        modifier = modifier,
        tone = tone,
    )
}

/** First run (21): no groups yet, New group. */
private fun LazyListScope.emptyContent(onEvent: (GroupsEvent) -> Unit) {
    item(key = "empty") {
        AnimatedItem {
            EmptyState(
                icon = AppIcon.Users,
                title = stringResource(R.string.groups_empty_title),
                body = stringResource(R.string.groups_empty_body),
                modifier = Modifier.padding(top = PartGap),
                action = {
                    AppButton(
                        label = stringResource(R.string.groups_empty_action),
                        onClick = { onEvent(GroupsEvent.NewGroupClicked) },
                        size = ButtonSize.Medium,
                    )
                },
            )
        }
    }
}

/** Could not load (23's card): the groups could not be fetched and none is on this phone. */
private fun LazyListScope.couldNotLoadContent(onEvent: (GroupsEvent) -> Unit) {
    item(key = "could-not-load") {
        AnimatedItem {
            EmptyState(
                icon = AppIcon.Alert,
                title = stringResource(R.string.groups_error_title),
                body = stringResource(R.string.groups_error_body),
                modifier = Modifier.padding(top = PartGap),
                action = {
                    AppButton(
                        label = stringResource(R.string.groups_try_again),
                        onClick = { onEvent(GroupsEvent.TryAgainClicked) },
                        size = ButtonSize.Medium,
                    )
                },
            )
        }
    }
}

/** Loading (22): a placeholder card and rows. */
private fun LazyListScope.loadingContent() {
    item(key = "placeholder-card") {
        AnimatedItem {
            PlaceholderCard(stringResource(R.string.groups_loading_description), Modifier.padding(top = PartGap))
        }
    }
    items(count = PlaceholderRowCount, key = { index -> "placeholder-row-$index" }) {
        AnimatedItem {
            PlaceholderRow(Modifier.padding(top = PartGap))
        }
    }
}

/** A friend row's word for where they stand: "owes you", "you owe" or "all settled". */
@Composable
private fun balanceWord(balancePaise: Long): String = stringResource(
    when {
        balancePaise > 0 -> R.string.groups_row_owes_you
        balancePaise < 0 -> R.string.groups_row_you_owe
        else -> R.string.groups_row_settled
    },
)

/** Which way money goes between the person and a friend. */
private fun directionOf(balancePaise: Long): BalanceRowDirection = when {
    balancePaise > 0 -> BalanceRowDirection.OwesYou
    balancePaise < 0 -> BalanceRowDirection.YouOwe
    else -> BalanceRowDirection.Settled
}

/** A friend's amount with its sign: "+₹1,200" when they owe the person, "-₹800" when the person owes them. */
private fun signedAmount(balancePaise: Long): String =
    if (balancePaise > 0) "+" + formatRupees(balancePaise) else formatRupees(balancePaise)

/**
 * The first character of [name] as a person reads it, in capitals: a whole emoji or accented letter, not half of
 * one.
 */
private fun initialOf(name: String): String {
    if (name.isEmpty()) return name
    val characters = BreakIterator.getCharacterInstance().apply { setText(name) }
    return name.substring(0, characters.following(0)).uppercase()
}
