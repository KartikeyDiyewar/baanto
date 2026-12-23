package com.expenses.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expenses.app.cardbill.BillPaidNotice
import com.expenses.app.cardbill.CardBillSummary
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseScope
import com.expenses.app.data.model.ExpenseWithAccount
import com.expenses.app.data.model.payee
import com.expenses.app.data.repository.ExpenseRepository
import com.expenses.app.data.settings.AppSettings
import com.expenses.app.data.settings.SettingsRepository
import com.expenses.app.data.settings.TrackingMode
import com.expenses.app.groups.auth.AuthState
import com.expenses.app.groups.data.FamilyInfo
import com.expenses.app.groups.data.FamilyMonth
import com.expenses.app.groups.data.FamilyRepository
import com.expenses.app.groups.data.FamilyState
import com.expenses.app.groups.data.GroupKind
import com.expenses.app.groups.data.GroupsRepository
import com.expenses.app.groups.data.SplitLabel
import com.expenses.app.lend.LendLabel
import com.expenses.app.lend.LendMath
import com.expenses.app.lend.LentSummary
import com.expenses.app.ui.components.SelfAvatarColor
import com.expenses.app.ui.format.payeeWording
import com.expenses.app.ui.screens.activity.toActivityItem
import com.expenses.app.ui.screens.stats.StatsBuilder
import com.expenses.app.ui.screens.you.turnSmsTrackingOn
import com.expenses.app.ui.time.UNDO_BAR_MILLIS
import com.expenses.app.ui.time.minuteTicks
import com.expenses.app.ui.time.months
import com.expenses.parser.Direction
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Holds the Home tab: the greeting with the person's name and today's date, this month's spending, the oldest
 * payment that waits for Add, Split or Ignore, and the latest expenses. On the Family side without a family it is the
 * person's own Family expenses on this phone, at their full amount, with the Set up Family card; with a family it is
 * the family month (docs/family.md 1.5): its total, By person, Top categories and Latest, and the card while an invite
 * is out or the person is alone.
 *
 * Splitting shows only while someone is signed in: "Owed to you" and "You owe" over the person's groups and direct
 * splits (left out when they split with nobody, and in manual mode, as 02 draws), "Last time you split Swiggy with Flat 302." under a payment whose
 * merchant has a remembered split, and the offline banner while the phone has no connection (splits wait for it; the
 * person's own expenses do not). Latest rows of split payments read "Travel · your share of ₹558" with the group.
 *
 * The content follows how the person tracks: manual mode (SMS access was not given) shows the tip that offers
 * automatic tracking until "Not now" hides it for the rest of the session; with SMS tracking and nothing found or
 * added yet, the fresh start empty state is shown.
 *
 * @param expenses the expenses.
 * @param settings the person's settings: name and tracking mode.
 * @param clock gives today, the month and the time zone.
 * @param groups the group data: totals, remembered splits and what each split payment is part of.
 * @param authState who is signed in (`AuthRepository.state`).
 * @param online true while the phone can reach the internet (`NetworkStatus.online`).
 * @param family the family on this phone: with one, the Family side shows the family month (docs/family.md 1.5);
 * without, the person's own Family expenses with the Set up Family card.
 * @param homeView the side of the Me or Family toggle, app-scoped (`AppContainer.homeView`) so Join Family, Set up
 * Family and the joined notification can open Home on the Family side.
 * @param cardBills the CARD BILLS rows on each day (`CardBillReader.observeHomeBills`), shown on the Me side between
 * the split totals and Latest (docs/card-bills.md 2.4); empty in manual mode.
 * @param paidNotices the "Bill marked as paid" messages on each day (`CardBillReader.observePaidNotices`, D30), shown on
 * the Me side under the greeting; empty in manual mode.
 * @param undoTimeout how long "Payment ignored" offers Undo, in milliseconds, read at each Ignore; null for no time
 * limit (TalkBack on: `undoBarMillis`).
 * @param sleep waits that long; tests replace it.
 * @param whatsNew the notes to announce on this open, claimed so they are announced once ([whatsNewToAnnounce]), or
 * null for none. Asked once, when the ViewModel is made.
 * @param lendLabels what lending says about each payment (`LendRepository.observePaymentLabels`): a lent payment in
 * LATEST reads "Lent to Priya · UPI" (design/spec/screens/02-everyday 246).
 * @param lentSummary what friends still owe (`LendRepository.observeSummary`): the LENT card on the Me side while
 * something is still to come back (design/spec/screens/02-everyday 248, 250), signed in or not, never on the Family
 * side.
 *
 * Ignore on the payment card puts "Payment ignored" / "₹450 at Swiggy" with Undo in the card's place (v0.3.3 70; flow
 * lane 10). With more payments waiting the next one takes the card's place under the bar (71). The bar goes when its
 * time is up, when another payment is ignored (it then names that one: Undo brings back only the last one ignored, as
 * on Review payments) and when Home is left ([onHomeLeft]). Undo puts the payment back to waiting, so it is the card
 * again; as on Review payments its SMS text is not kept for an Undo (docs/architecture.md). The card leaves at the tap
 * and comes back at Undo's tap without waiting for the database, so Home never shows the bar and the card together,
 * nor neither of them, in between.
 *
 * The spent card carries the month ring (v0.3.3 91, 93; flow lane 08, "Suggestion 9"): the month's categories as
 * Statistics counts This month, on the Me side and on the Family side with a family; none with nothing spent (92) and
 * none on the Family side without a family.
 *
 * On the first open after an update, "Updated to 0.3.3" with See shows above the spent card (v0.3.3 81; flow lane 09,
 * "Suggestion 5"), on either side of the toggle. See opens the sheet of notes over Home (82), with the bar under it;
 * closing the sheet ends both. The bar is shown once: it goes when Home is left without See, and it never comes back
 * for that version, as the notes are claimed when it first shows.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val expenses: ExpenseRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    groups: GroupsRepository,
    authState: Flow<AuthState>,
    online: Flow<Boolean>,
    family: FamilyRepository,
    private val homeView: MutableStateFlow<HomeView> = MutableStateFlow(HomeView.Me),
    cardBills: (today: Flow<LocalDate>) -> Flow<List<CardBillSummary>> = { flowOf(emptyList()) },
    paidNotices: (today: Flow<LocalDate>) -> Flow<List<BillPaidNotice>> = { flowOf(emptyList()) },
    private val undoTimeout: () -> Long? = { UNDO_BAR_MILLIS },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    whatsNew: suspend () -> WhatsNew? = { null },
    lendLabels: Flow<Map<Long, LendLabel>> = flowOf(emptyMap()),
    lentSummary: Flow<LentSummary> = flowOf(LentSummary.Empty),
) : ViewModel() {
    private val local = MutableStateFlow(LocalState())

    /** Ignore and Undo write one after the other, so a quick Undo always follows the Ignore it takes back. */
    private val writes = Mutex()

    /** Ends "Payment ignored" when its time is up; null while no bar is timed. */
    private var undoTimer: Job? = null

    /** "Now", every minute, so the month, today's date and "5 min ago" stay right while Home stays open. */
    private val now = minuteTicks(clock).shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 1)

    /** The current month with its spending, read again when the month changes. */
    private val monthData: Flow<MonthData> = now.months(clock).flatMapLatest { month ->
        combine(expenses.observeMonthTotal(month), expenses.observeMonth(month)) { spent, added ->
            MonthData(month, spent, added)
        }
    }

    private val timed = combine(now, monthData) { instant, data -> instant to data }

    /** The payments that wait, oldest first. */
    private val waiting = expenses.observeWaiting()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 1)

    /** What each split payment is part of, by group expense id. */
    private val splitLabels = groups.observeSplitLabels()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 1)

    /** Home's CARD BILLS rows, read again as the day turns. */
    private val bills: Flow<List<CardBillSummary>> = cardBills(now.map { it.atZone(clock.zone).toLocalDate() }.distinctUntilChanged())

    /** Home's "Bill marked as paid" messages, read again as the day turns. */
    private val notices: Flow<List<BillPaidNotice>> = paidNotices(now.map { it.atZone(clock.zone).toLocalDate() }.distinctUntilChanged())

    /**
     * Home's LATEST: the newest added expenses and the newest payments marked as lent (design/spec/screens/02-everyday
     * 246), newest first, then the limit; with what lending says about each.
     */
    private val latest: Flow<Pair<List<ExpenseWithAccount>, Map<Long, LendLabel>>> = combine(
        expenses.observeLatest(LATEST_LIMIT),
        expenses.observeLatestLent(LATEST_LIMIT),
        lendLabels,
    ) { added, lent, labels ->
        (added + lent).sortedWith(compareByDescending<ExpenseWithAccount> { it.expense.occurredAt }.thenByDescending { it.expense.id })
            .take(LATEST_LIMIT) to labels
    }

    private val lists = combine(waiting, latest, splitLabels, bills, notices) { detected, (latest, lend), labels, cards, paid ->
        Lists(detected, latest, labels, cards, paid, lend)
    }

    /**
     * The name of the group the oldest waiting payment's merchant was split with last time ("Do this every time"), or
     * null when there is no such rule or its group is gone. A direct split reads as the friend's name.
     */
    private val lastSplitWith: Flow<String?> = waiting
        .map { it.firstOrNull()?.expense?.counterparty }
        .distinctUntilChanged()
        .flatMapLatest { counterparty -> groups.splitRuleFor(counterparty) }
        .map { it?.groupId }
        .distinctUntilChanged()
        .flatMapLatest { groupId -> groupId?.let { id -> groups.observeGroup(id).map { it?.name } } ?: flowOf(null) }

    /** What splitting adds to Home; nothing while signed out. */
    private val splits: Flow<SplitData> = authState
        .map { it is AuthState.SignedIn }
        .distinctUntilChanged()
        .flatMapLatest { signedIn ->
            if (!signedIn) {
                flowOf(SplitData())
            } else {
                combine(groups.observeTotals(), splitLabels, lastSplitWith, online) { totals, labels, lastGroup, isOnline ->
                    // In a named group, or a direct split: groupCount counts only named groups, and a direct split shows
                    // through its balance or its expenses.
                    val splitsWithSomeone = totals.groupCount > 0 || totals.owedToMeMinor != 0L || totals.iOweMinor != 0L ||
                        labels.values.any { it.groupKind == GroupKind.DIRECT }
                    SplitData(
                        totals = if (splitsWithSomeone) SplitTotals(totals.owedToMeMinor, totals.iOweMinor) else null,
                        lastSplitWith = lastGroup?.takeIf { it.isNotBlank() },
                        offline = !isOnline,
                    )
                }
            }
        }

    /** The family on this phone and its month, read again when the month changes; both null without a family. */
    private val familyData: Flow<FamilyData> = now.months(clock).flatMapLatest { month ->
        combine(family.observeFamily(), family.observeMonth(month)) { info, familyMonth -> FamilyData(info, familyMonth) }
    }

    /** The toggle side, what only this screen decides, the family, and what friends still owe. */
    private val side = combine(homeView, local, familyData, lentSummary.distinctUntilChanged()) { view, local, familyData, lent ->
        Side(view, local, familyData, lent)
    }

    /** What the tab shows; null until the first read from the database and the settings. */
    val state: StateFlow<HomeUiState?> = combine(
        settings.settings,
        timed,
        lists,
        side,
        splits,
    ) { appSettings, (instant, thisMonth), shown, side, split ->
        endUndoneBar(side.local.ignored, shown.detected)
        uiState(appSettings, instant, thisMonth, shown, side, split)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    init {
        viewModelScope.launch {
            val notes = whatsNew() ?: return@launch
            local.update { it.copy(whatsNew = WhatsNewBar(notes)) }
        }
    }

    /**
     * Handles the events that change data or what the tab shows: the Me or Family toggle, Ignore and its Undo, "Not
     * now" on the tip, Undo on "Bill marked as paid", and What's new's See and close. Navigation (Add, Split, rows, the
     * spent card, the split tiles) is handled by the caller.
     */
    fun onEvent(event: HomeEvent) {
        when (event) {
            is HomeEvent.ViewChanged -> homeView.value = event.view
            is HomeEvent.IgnoreDetectedPayment -> ignore(event.paymentId)
            is HomeEvent.UndoIgnore -> undoIgnore(event.paymentId)
            HomeEvent.DismissTrackingTip -> local.update { it.copy(tipDismissed = true) }
            is HomeEvent.UndoBillPaid -> viewModelScope.launch { expenses.undoBillMatch(event.paymentIds) }
            HomeEvent.SeeWhatsNew -> local.update { it.copy(whatsNew = it.whatsNew?.copy(sheetOpen = true)) }
            HomeEvent.CloseWhatsNew -> local.update { it.copy(whatsNew = null) }
            else -> Unit
        }
    }

    /**
     * Home left the screen (another tab or screen opened, or the phone was locked): "Payment ignored" goes, also when
     * it has no time limit. The payment stays ignored. "Updated to 0.3.3" goes too, unless its sheet is open (the scrim
     * keeps the tabs out of reach, so only the phone itself left): then both stay until the sheet is closed.
     */
    fun onHomeLeft() {
        undoTimer?.cancel()
        local.update { it.copy(ignored = null, whatsNew = it.whatsNew?.takeIf { bar -> bar.sheetOpen }) }
    }

    /**
     * Ignore on the payment card: the bar names the payment at once and the card leaves, then the payment is ignored. A
     * bar already shown for another payment is replaced, and that payment stays ignored.
     */
    private fun ignore(paymentId: Long) {
        val payment = (state.value?.content as? HomeContent.Tracking)?.detected?.takeIf { it.id == paymentId }
        local.update {
            it.copy(
                // Without the card's details there is nothing to name; the payment is still ignored.
                ignored = payment?.let { shown -> IgnoredBar(shown.toIgnored()) },
                ignoring = it.ignoring + paymentId,
            )
        }
        undoTimer?.cancel()
        undoTimer = if (payment == null) null else undoTimeout()?.let { millis -> endBarAfter(millis, paymentId) }
        viewModelScope.launch {
            val ignored = writes.withLock { expenses.ignoreWaiting(listOf(paymentId)) }
            local.update {
                val written = it.copy(ignoring = it.ignoring - paymentId)
                // Added or ignored elsewhere meanwhile: nothing was ignored here, so there is nothing to undo.
                if (ignored.isEmpty() && it.ignored?.payment?.paymentId == paymentId) written.copy(ignored = null) else written
            }
        }
    }

    /** Ends the bar of [paymentId] after [millis], unless Undo was tapped or another payment was ignored. */
    private fun endBarAfter(millis: Long, paymentId: Long): Job = viewModelScope.launch {
        sleep(millis)
        local.update { state ->
            val bar = state.ignored
            if (bar != null && bar.payment.paymentId == paymentId && !bar.undoing) state.copy(ignored = null) else state
        }
    }

    /**
     * Undo on "Payment ignored": the payment waits again, so it is the card again. The bar stays (Undo does nothing
     * more) until the waiting list has the payment back, so the two swap in one step.
     */
    private fun undoIgnore(paymentId: Long) {
        val bar = local.value.ignored
        if (bar == null || bar.payment.paymentId != paymentId || bar.undoing) return
        undoTimer?.cancel()
        local.update { it.copy(ignored = it.ignored?.takeIf { shown -> shown.payment.paymentId == paymentId }?.copy(undoing = true)) }
        viewModelScope.launch {
            val back = writes.withLock { expenses.backToWaiting(listOf(paymentId)) }
            local.update {
                val shown = it.ignored?.takeIf { now -> now.payment.paymentId == paymentId && now.undoing } ?: return@update it
                // Added or deleted elsewhere meanwhile: it does not come back, and the bar goes.
                it.copy(ignored = if (back.isEmpty()) null else shown.copy(undoWritten = true))
            }
        }
    }

    /**
     * Once Undo's write ended and the waiting list has the payment again, the bar is done: [uiState] already shows the
     * card instead, so this only forgets the bar before the payment can leave the list again.
     */
    private fun endUndoneBar(bar: IgnoredBar?, waiting: List<ExpenseWithAccount>) {
        if (bar == null || !bar.backOnList(waiting)) return
        local.update { if (it.ignored == bar) it.copy(ignored = null) else it }
    }

    /** Turns automatic tracking on from the tip when SMS access is already allowed. */
    fun onSmsAccessGranted() {
        viewModelScope.launch { settings.turnSmsTrackingOn(clock) }
    }

    private fun uiState(
        appSettings: AppSettings,
        now: Instant,
        thisMonth: MonthData,
        lists: Lists,
        side: Side,
        split: SplitData,
    ): HomeUiState {
        val user = HomeUser(
            firstName = appSettings.userName?.substringBefore(' ')?.takeIf { it.isNotBlank() },
            avatarColor = SelfAvatarColor,
        )
        val today = now.atZone(clock.zone).toLocalDate()
        val info = side.family.info
        if (side.view == HomeView.Family && info != null) {
            return familyMonthState(user, today, thisMonth.month, info, side.family.month, split.offline)
                .copy(whatsNew = side.local.whatsNew)
        }
        val local = side.local
        // The payment just ignored is off the card from the tap, before the database says so, and stays off until
        // Undo's write ended and the waiting list has it again: then the card replaces the bar in one step.
        val bar = local.ignored?.takeUnless { it.backOnList(lists.detected) }
        val hidden = if (bar != null && !bar.undoWritten) local.ignoring + bar.payment.paymentId else local.ignoring
        val detected = lists.detected.filterNot { it.expense.id in hidden }
        val latest = lists.latest
        val family = side.view == HomeView.Family
        val familyMonth = thisMonth.added.filter { it.expense.scope == ExpenseScope.FAMILY }
        val shownLatest = if (family) familyMonth.take(LATEST_LIMIT) else latest
        val latestItems = shownLatest.map { it.toActivityItem(lists.splitLabels, lists.lendLabels) }
        val content = when {
            // 02 draws no split tiles, also for someone who splits (its Latest has a Flat 302 share).
            appSettings.trackingMode == TrackingMode.MANUAL -> HomeContent.Manual(
                showTrackingTip = !local.tipDismissed,
                latest = latestItems,
            )
            !family && detected.isEmpty() && latest.isEmpty() && lists.cardBills.isEmpty() -> HomeContent.StartFresh
            else -> HomeContent.Tracking(
                // The waiting list is oldest first, as on Review payments; the oldest waits longest, so it is shown.
                detected = detected.firstOrNull()?.toDetectedPayment(now, detected.size - 1, split.lastSplitWith),
                splitTotals = split.totals,
                latest = latestItems,
            )
        }
        return HomeUiState(
            user = user,
            today = today,
            view = side.view,
            month = thisMonth.month,
            spentMinor = if (family) familyMonth.sumOf { it.expense.familySpend() } else thisMonth.spentMinor,
            offline = split.offline,
            content = content,
            // No family on this phone: the person's own Family expenses, and the card that sets one up (51).
            familyCard = if (family) FamilyCard.SetUp else null,
            familyCaption = if (family) FamilyCaption.Local else null,
            // Card bills are the person's own, on the Me side only (D16 hides them in manual mode, in the reader).
            cardBills = if (family) emptyList() else lists.cardBills,
            billPaidNotices = if (family) emptyList() else lists.paidNotices,
            // Manual mode has no payment card, so nothing to have ignored there.
            ignored = bar?.payment?.takeUnless { content is HomeContent.Manual },
            whatsNew = local.whatsNew,
            // Without a family the Family side has no Family statistics to open, so no ring.
            ringAmounts = if (family) emptyList() else ringAmountsOf(thisMonth.added),
            // Loans are the person's own: on the Me side only, while something is still to come back (C 50).
            lent = side.lent.takeIf { !family && it.stillOutMinor > 0 }?.let { LentEntry(it.stillOutMinor, it.openPeople, it.onlyOpenName) },
            splitShareMinor = if (family) 0 else splitShareOf(thisMonth.added),
            splitStatus = if (family) emptyMap() else splitStatusOf(shownLatest, lists.splitLabels),
        )
    }

    /**
     * The Family side with a family (06-family/02 to 07): the family month's total and count, the card while an invite
     * is out or the person is alone, and By person, Top categories and Latest. While the month loads for the first time
     * no card shows: who is in is not known yet.
     */
    private fun familyMonthState(
        user: HomeUser,
        today: LocalDate,
        month: YearMonth,
        info: FamilyInfo,
        familyMonth: FamilyMonth?,
        offline: Boolean,
    ): HomeUiState {
        val count = familyMonth?.count ?: 0
        val partner = info.partner
        val content = HomeContent.FamilyMonth(
            load = info.load,
            people = familyMonth?.people.orEmpty(),
            topCategories = familyMonth?.topCategories.orEmpty(),
            latest = familyMonth?.latest.orEmpty(),
        )
        return HomeUiState(
            user = user,
            today = today,
            view = HomeView.Family,
            month = month,
            spentMinor = familyMonth?.totalMinor ?: 0,
            offline = offline,
            content = content,
            familyCard = when {
                content.loading -> null
                info.state == FamilyState.WAITING -> FamilyCard.Waiting
                info.state == FamilyState.ALONE -> FamilyCard.Invite(info.name)
                else -> null
            },
            familyCaption = if (partner != null) {
                FamilyCaption.Together(info.me.shortName, partner.shortName, count)
            } else {
                FamilyCaption.Alone(count)
            },
            // As Statistics on Family counts it: full amounts, card bill payments left out.
            ringAmounts = familyMonth?.categories.orEmpty()
                .filter { it.category.countsAsSpending }
                .map { it.totalMinor }
                .filter { it > 0 }
                .sortedDescending(),
        )
    }

    /**
     * The month ring's amounts on the Me side from the month's ADDED expenses [added]: Statistics' This month for Me
     * (`StatsBuilder`), the person's share of each counted rupee debit, one amount a category or own category.
     */
    /** The person's share of this month's split payments, as Statistics counts spending (the Personal and Splits line). */
    private fun splitShareOf(added: List<ExpenseWithAccount>): Long =
        added.filter { StatsBuilder.counts(it.expense) && it.expense.groupExpenseId != null }.sumOf { it.expense.myShareMinor }

    private fun ringAmountsOf(added: List<ExpenseWithAccount>): List<Long> = StatsBuilder.categoriesOf(
        added.filter { StatsBuilder.counts(it.expense) }
            .map { Triple(it.expense.category, it.customCategory, it.expense.myShareMinor) },
    ).map { it.totalMinor }.filter { it > 0 }

    /**
     * What a Family expense adds to the family's month: the whole amount of an Indian rupee debit; nothing for a card
     * bill payment, which is not spending (its row still shows, with "Not counted").
     */
    private fun Expense.familySpend(): Long =
        if (direction == Direction.DEBIT && currency == Expense.INR && category.countsAsSpending) amountMinor else 0

    /** Lent or borrowed for each split row of [rows], by expense id, from the group expense it is linked to. */
    private fun splitStatusOf(rows: List<ExpenseWithAccount>, labels: Map<String, SplitLabel>): Map<Long, SplitStatus> =
        rows.mapNotNull { row ->
            val label = row.expense.groupExpenseId?.let(labels::get) ?: return@mapNotNull null
            val status = if (label.paidByMe) {
                (label.totalMinor - label.myShareMinor).takeIf { it > 0 }?.let { SplitStatus.Lent(it) }
            } else {
                label.myShareMinor.takeIf { it > 0 }?.let { SplitStatus.Borrowed(it) }
            }
            status?.let { row.expense.id to it }
        }.toMap()

    private fun ExpenseWithAccount.toDetectedPayment(
        now: Instant,
        othersWaiting: Int,
        lastSplitWith: String?,
    ): DetectedPayment {
        // A card bill payment is never split: no Split button, and no "split with … last time" line either.
        val splittable = expense.category.countsAsSpending
        return DetectedPayment(
            id = expense.id,
            merchant = expense.payee,
            payeeWording = expense.payeeWording(),
            amountMinor = expense.amountMinor,
            accountLast4 = account?.last4,
            seenAt = seenAt(expense, now),
            lastSplitWith = lastSplitWith.takeIf { splittable },
            othersWaiting = othersWaiting,
            splittable = splittable,
            lendable = LendMath.canLend(expense),
        )
    }

    private fun seenAt(expense: Expense, now: Instant): SeenAt {
        val seen = expense.smsReceivedAt ?: expense.occurredAt
        val ago = Duration.between(seen, now)
        val seenDay = seen.atZone(clock.zone).toLocalDate()
        return when {
            ago < Duration.ofMinutes(1) -> SeenAt.Now
            ago < Duration.ofHours(1) -> SeenAt.MinutesAgo(ago.toMinutes().toInt())
            seenDay == now.atZone(clock.zone).toLocalDate() -> SeenAt.HoursAgo(ago.toHours().toInt())
            else -> SeenAt.OnDate(seenDay)
        }
    }

    /** The current month, its counted spending and its added expenses, newest first. */
    private data class MonthData(val month: YearMonth, val spentMinor: Long, val added: List<ExpenseWithAccount>)

    /**
     * The waiting payments (oldest first), the latest expenses, what each split payment is part of, the card bills and
     * the bills Card bill payments just closed.
     */
    private data class Lists(
        val detected: List<ExpenseWithAccount>,
        val latest: List<ExpenseWithAccount>,
        val splitLabels: Map<String, SplitLabel>,
        val cardBills: List<CardBillSummary> = emptyList(),
        val paidNotices: List<BillPaidNotice> = emptyList(),
        val lendLabels: Map<Long, LendLabel> = emptyMap(),
    )

    /**
     * What splitting adds to Home.
     *
     * @param totals the split tiles, or null to leave them out.
     * @param lastSplitWith the group the waiting payment's merchant was split with last time, or null.
     * @param offline true while signed in with no connection: the offline banner shows.
     */
    private data class SplitData(val totals: SplitTotals? = null, val lastSplitWith: String? = null, val offline: Boolean = false)

    /**
     * What only this screen decides.
     *
     * @param tipDismissed whether the tip was put away this session.
     * @param ignored "Payment ignored" with Undo, or null for none.
     * @param ignoring the payments ignored here whose write has not ended yet, kept off the card meanwhile.
     * @param whatsNew "Updated to 0.3.3" and its sheet, or null for none.
     */
    private data class LocalState(
        val tipDismissed: Boolean = false,
        val ignored: IgnoredBar? = null,
        val ignoring: Set<Long> = emptySet(),
        val whatsNew: WhatsNewBar? = null,
    )

    /**
     * "Payment ignored" for [payment].
     *
     * @param undoing Undo was tapped: the bar stays, doing nothing more, until the payment is back on the card.
     * @param undoWritten Undo's write ended with the payment waiting again.
     */
    private data class IgnoredBar(val payment: IgnoredPayment, val undoing: Boolean = false, val undoWritten: Boolean = false) {
        /** Undo is done: the waiting list has the payment again, so the card shows instead of the bar. */
        fun backOnList(waiting: List<ExpenseWithAccount>): Boolean =
            undoWritten && waiting.any { it.expense.id == payment.paymentId }
    }

    private fun DetectedPayment.toIgnored() =
        IgnoredPayment(paymentId = id, merchant = merchant, payeeWording = payeeWording, amountMinor = amountMinor)

    /** The family on this phone ([info]) and its month this month; both null without a family. */
    private data class FamilyData(val info: FamilyInfo?, val month: FamilyMonth?)

    /** The toggle side, what only this screen decides, the family, and what friends still owe. */
    private data class Side(val view: HomeView, val local: LocalState, val family: FamilyData, val lent: LentSummary = LentSummary.Empty)

    private companion object {
        /** How many of the newest expenses Home lists. */
        const val LATEST_LIMIT = 5

        /** How long the reads stay active after the screen stops watching, so a rotation does not restart them. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
