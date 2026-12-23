package com.expenses.app.cardbill

import com.expenses.app.data.model.Account
import com.expenses.app.data.model.CardBill
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseWithAccount
import com.expenses.app.data.repository.AccountRepository
import com.expenses.app.data.repository.CardBillRepository
import com.expenses.app.data.repository.ExpenseRepository
import com.expenses.app.data.settings.AppSettings
import com.expenses.app.data.settings.TrackingMode
import com.expenses.app.groups.data.OwedPart
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * One card bill with everything the Card bill view, Home and the reminder show of it (docs/card-bills.md 2.3).
 *
 * @param bill the bill.
 * @param account its card.
 * @param statementDate the end of the bill's cycle ([CardBillMath.statementDate]).
 * @param paidOn the day the bill was paid ([CardBillMath.paid]), or null.
 * @param signedIn whether someone is signed in: signed out, nothing of groups is on the phone.
 * @param friends who owes what of it, the largest first; empty signed out.
 * @param current true while it is the card's latest bill ([CardBillMath.isCurrent]).
 * @param paidHow how it was paid, when [paidOn] is set: marked by the person, by Card bill payments or by the card's
 * own credits.
 * @param payments the Card bill payments matched to it (D27), oldest first, whether or not they reach it.
 */
data class CardBillDetail(
    val bill: CardBill,
    val account: Account,
    val statementDate: LocalDate,
    val paidOn: LocalDate?,
    val signedIn: Boolean,
    val friends: List<FriendOwes>,
    val current: Boolean,
    val paidHow: PaidHow = PaidHow.ByCard,
    val payments: List<ExpenseWithAccount> = emptyList(),
) {
    /** The card's name, or null when neither the person nor the SMS named it. */
    val cardName: String? get() = CardBillMath.cardName(account, bill)

    /** The card's last digits, or null when unknown. */
    val last4: String? get() = account.last4 ?: bill.cardLast4

    /** What friends owe of it altogether, in paise. */
    val friendsMinor: Long get() = CardBillMath.friendsTotal(friends)

    /** The person's own part of it, in paise. */
    val ownMinor: Long get() = CardBillMath.ownMinor(bill.totalDueMinor, friendsMinor)

    /** Where it stands on [today]. */
    fun state(today: LocalDate): BillState = CardBillMath.state(bill, paidOn, today)

    /** The facts the Home list and the reminder rules read. */
    val facts: BillFacts get() = BillFacts(bill, account, paidOn, friendsMinor)
}

/**
 * One row of Home's CARD BILLS list (docs/card-bills.md 2.4).
 *
 * @param billId the bill; a tap opens its view.
 * @param cardName the card's name, or null for neither.
 * @param totalMinor the bill, in paise.
 * @param state where it stands today.
 * @param friendsMinor what friends owe of it, in paise.
 * @param cycleDays days from the statement to the due date; 0 when the bill has no due date.
 * @param cycleDaysGone how many of [cycleDays] have gone by today.
 */
data class CardBillSummary(
    val billId: Long,
    val cardName: String?,
    val totalMinor: Long,
    val state: BillState,
    val friendsMinor: Long,
    val cycleDays: Int = 0,
    val cycleDaysGone: Int = 0,
)

/**
 * Home's message after Card bill payments closed a bill: "Bill marked as paid" / "HDFC Millennia" with Undo (v0.3.3 17,
 * D30).
 *
 * @param billId the bill.
 * @param cardName the card's name, or null for neither.
 * @param paymentIds the payments that closed it: Undo says they paid no bill (D29).
 */
data class BillPaidNotice(val billId: Long, val cardName: String?, val paymentIds: List<Long>)

/**
 * Reads card bills together with their card, the card's payments and credits, what friends owe for the split ones,
 * the session and the settings (docs/card-bills.md 2.10). Everything stays on the phone.
 *
 * @param bills the stored bills.
 * @param accounts the cards.
 * @param expenses the payments and credits on each card.
 * @param owedOn what friends owe for a set of group expenses (`GroupsRepository.observeOwedOn`).
 * @param signedIn whether someone is signed in.
 * @param settings the person's settings (tracking mode).
 * @param zone the app's time zone, India.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CardBillReader(
    private val bills: CardBillRepository,
    private val accounts: AccountRepository,
    private val expenses: ExpenseRepository,
    private val owedOn: (Set<String>) -> Flow<List<OwedPart>>,
    private val signedIn: Flow<Boolean>,
    private val settings: Flow<AppSettings>,
    private val zone: ZoneId,
) {
    /**
     * Bill [id] as the Card bill view shows it; null while it is gone: deleted, naming no card, or its card deleted or
     * switched off (D23). In manual mode it still shows what is stored.
     */
    fun observeBill(id: Long): Flow<CardBillDetail?> = bills.observe(id)
        .map { it?.let { bill -> bill.id to bill.accountId } }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            val accountId = key?.second ?: return@flatMapLatest flowOf(null)
            combine(bills.observe(id), accounts.observe(accountId), bills.observeForAccount(accountId)) { bill, account, siblings ->
                if (bill == null || account == null || !account.tracked) null else Triple(bill, account, siblings)
            }.distinctUntilChanged().flatMapLatest { found ->
                found?.let { (bill, account, siblings) -> detailOf(bill, account, CardBillMath.isCurrent(bill, siblings, zone)) }
                    ?: flowOf(null)
            }
        }
        .distinctUntilChanged()

    /** Bill [id] now; null when it is gone. */
    suspend fun detail(id: Long): CardBillDetail? = observeBill(id).first()

    /**
     * Home's CARD BILLS rows on each of [today] (D14 to D18): the current bill of every tracked card, in SMS mode,
     * until paid; empty in manual mode.
     */
    fun observeHomeBills(today: Flow<LocalDate>): Flow<List<CardBillSummary>> =
        combine(observeLive(), today.distinctUntilChanged()) { live, day ->
            val (all, shown, sms) = live
            val byBill = shown.associateBy { it.bill.id }
            CardBillMath.homeList(shown.map { it.facts }, all, sms, day, zone).map { facts ->
                val detail = byBill.getValue(facts.bill.id)
                CardBillSummary(
                    billId = facts.bill.id,
                    cardName = detail.cardName,
                    totalMinor = facts.bill.totalDueMinor,
                    state = detail.state(day),
                    friendsMinor = detail.friendsMinor,
                    cycleDays = cycleDays(detail.statementDate, facts.bill.dueDate),
                    cycleDaysGone = cycleDays(detail.statementDate, facts.bill.dueDate, day),
                )
            }
        }.distinctUntilChanged()

    /** Days from [statement] to [due], or to [today] within them; 0 without a due date. */
    private fun cycleDays(statement: LocalDate, due: LocalDate?, today: LocalDate? = null): Int {
        if (due == null || !due.isAfter(statement)) return 0
        val total = java.time.temporal.ChronoUnit.DAYS.between(statement, due)
        val until = today ?: return total.toInt()
        return java.time.temporal.ChronoUnit.DAYS.between(statement, until).coerceIn(0, total).toInt()
    }

    /**
     * Home's "Bill marked as paid" messages on each of [today] (D30): the current bills of tracked cards, in SMS mode,
     * that Card bill payments closed on [today] or the two days before; soonest closed first. Empty in manual mode.
     */
    fun observePaidNotices(today: Flow<LocalDate>): Flow<List<BillPaidNotice>> =
        combine(observeLive(), today.distinctUntilChanged()) { live, day ->
            live.details.mapNotNull { detail ->
                val paidOn = detail.paidOn ?: return@mapNotNull null
                val how = detail.paidHow as? PaidHow.ByPayments ?: return@mapNotNull null
                if (!CardBillMath.showsPaidNotice(paidOn, day)) return@mapNotNull null
                paidOn to BillPaidNotice(detail.bill.id, detail.cardName, how.payments.map { it.expense.id })
            }.sortedWith(compareBy({ it.first }, { it.second.billId })).map { it.second }
        }.distinctUntilChanged()

    /**
     * The bill the Card bill payment [expenseId] pays (D27), as the Card bill view reads it; null when it pays none, or
     * that bill is gone.
     */
    fun observeBillPaidBy(expenseId: Long): Flow<CardBillDetail?> = matches
        .map { it.billOf[expenseId] }
        .distinctUntilChanged()
        .flatMapLatest { billId -> billId?.let(::observeBill) ?: flowOf(null) }

    /** Every bill, and the live ones in detail ([CardBillMath.isLive]): what Home shows of card bills. */
    private data class Live(val all: List<CardBill>, val details: List<CardBillDetail>, val sms: Boolean)

    /** [Live], read again when a bill, a card or the tracking mode changes. */
    private fun observeLive(): Flow<Live> = combine(
        bills.observeAll(),
        accounts.observeAll(),
        settings.map { it.trackingMode == TrackingMode.SMS }.distinctUntilChanged(),
    ) { all, cards, sms -> Triple(all, cards.associateBy { it.id }, sms) }
        .flatMapLatest { (all, cards, sms) ->
            val live = all.filter { bill ->
                CardBillMath.isLive(BillFacts(bill, bill.accountId?.let(cards::get), null), all, sms, zone)
            }
            if (live.isEmpty()) {
                flowOf(Live(all, emptyList(), sms))
            } else {
                combine(live.map { bill -> detailOf(bill, cards.getValue(bill.accountId!!), current = true) }) {
                    Live(all, it.toList(), sms)
                }
            }
        }

    /**
     * Which bill each Card bill payment pays ([CardBillMath.matchPayments]), over every stored bill that names a card
     * (a switched-off card's bill only makes the rules unclear, it never takes a payment; an undated reminder of a
     * dated bill is no bill there): read again when a bill, a card or a Card bill payment changes.
     */
    private val matches: Flow<Matches> = combine(bills.observeAll(), accounts.observeAll()) { all, cards ->
        val byId = cards.associateBy { it.id }
        all.mapNotNull { bill ->
            val accountId = bill.accountId ?: return@mapNotNull null
            val card = byId[accountId]
            MatchableBill(bill, card?.last4 ?: bill.cardLast4, shown = card?.tracked == true)
        }
    }
        .distinctUntilChanged()
        .flatMapLatest { candidates ->
            if (candidates.isEmpty()) {
                flowOf(Matches())
            } else {
                val statements = candidates.map { CardBillMath.statementDate(it.bill, zone) }
                val from = statements.min().plusDays(1).atStartOfDay(zone).toInstant()
                val to = candidates.zip(statements).maxOf { (it, statement) -> CardBillMath.paidWindowEnd(it.bill, statement) }
                    .plusDays(1).atStartOfDay(zone).toInstant()
                expenses.observeCardBillPayments(from, to).map { rows -> Matches.of(candidates, rows, zone) }
            }
        }
        .distinctUntilChanged()

    /**
     * [bill] on [account] with its cycle's split card payments, its credits, the Card bill payments matched to it and
     * what friends owe now.
     */
    private fun detailOf(bill: CardBill, account: Account, current: Boolean): Flow<CardBillDetail> {
        val statement = CardBillMath.statementDate(bill, zone)
        val from = CardBillMath.cycleStart(statement).atStartOfDay(zone).toInstant()
        val to = CardBillMath.paidWindowEnd(bill, statement).plusDays(1).atStartOfDay(zone).toInstant()
        val matched = matches.map { it.byBill[bill.id].orEmpty() }.distinctUntilChanged()
        return combine(expenses.observeOnAccount(account.id, from, to), matched) { rows, payments -> Window.of(bill, rows, payments, zone) }
            .distinctUntilChanged()
            .flatMapLatest { window ->
                combine(signedIn.distinctUntilChanged(), owedOn(window.groupExpenseIds)) { signed, parts ->
                    CardBillDetail(
                        bill = bill,
                        account = account,
                        statementDate = statement,
                        paidOn = window.paid?.first,
                        signedIn = signed,
                        friends = if (signed) CardBillMath.friends(parts) else emptyList(),
                        current = current,
                        paidHow = window.paid?.second ?: PaidHow.ByCard,
                        payments = window.payments,
                    )
                }
            }
    }

    /**
     * What one window gives: the split card payments of the cycle, the Card bill payments matched to the bill and when
     * and how it was paid.
     */
    private data class Window(
        val groupExpenseIds: Set<String>,
        val payments: List<ExpenseWithAccount>,
        val paid: Pair<LocalDate, PaidHow>?,
    ) {
        companion object {
            fun of(bill: CardBill, rows: List<Expense>, payments: List<ExpenseWithAccount>, zone: ZoneId) = Window(
                groupExpenseIds = CardBillMath.cardPayments(bill, rows, zone).mapNotNullTo(LinkedHashSet()) { it.groupExpenseId },
                payments = payments,
                paid = CardBillMath.paid(bill, rows, payments, zone),
            )
        }
    }

    /**
     * The Card bill payments of each bill, oldest first, and the bill each payment pays.
     *
     * @param byBill bill id to its payments.
     * @param billOf payment id to its bill id.
     */
    private data class Matches(
        val byBill: Map<Long, List<ExpenseWithAccount>> = emptyMap(),
        val billOf: Map<Long, Long> = emptyMap(),
    ) {
        companion object {
            fun of(bills: List<MatchableBill>, rows: List<ExpenseWithAccount>, zone: ZoneId): Matches {
                val billOf = CardBillMath.matchPayments(bills, rows, zone)
                val byBill = rows.filter { it.expense.id in billOf }
                    .groupBy { billOf.getValue(it.expense.id) }
                return Matches(byBill, billOf)
            }
        }
    }
}
