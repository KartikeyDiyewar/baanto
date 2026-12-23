package com.expenses.app.ui.screens.stats

import com.expenses.app.data.category.Category
import com.expenses.app.data.category.CustomCategory
import com.expenses.app.data.model.Account
import com.expenses.app.data.model.AccountType
import com.expenses.app.data.model.Expense
import com.expenses.app.data.model.ExpenseScope
import com.expenses.app.data.model.ExpenseSource
import com.expenses.app.data.model.ExpenseStatus
import com.expenses.app.data.model.ExpenseWithAccount
import com.expenses.app.groups.data.ExpenseShareEntity
import com.expenses.app.groups.data.FamilyInfo
import com.expenses.app.groups.data.FamilyMember
import com.expenses.app.groups.data.FamilyRange
import com.expenses.app.groups.data.FamilyRangeRow
import com.expenses.app.groups.data.FamilyRow
import com.expenses.app.groups.data.GroupDetail
import com.expenses.app.groups.data.GroupEntity
import com.expenses.app.groups.data.GroupExpenseEntity
import com.expenses.app.groups.data.GroupExpenseWithShares
import com.expenses.app.groups.data.GroupKind
import com.expenses.app.groups.data.LoadState
import com.expenses.app.groups.data.MemberBalance
import com.expenses.app.groups.data.MemberEntity
import com.expenses.app.groups.data.SplitLabel
import com.expenses.app.groups.data.StatsGroup
import com.expenses.app.groups.data.SyncState
import com.expenses.app.ui.components.AvatarColor
import com.expenses.app.ui.screens.onboarding.AccountItem
import com.expenses.parser.Direction
import com.expenses.splits.SplitMethod
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Export as CSV (suggestion 8): what the file holds for each scope, how it is written and what it is called. */
class StatsExportTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 11, 27)
    private val november = StatsRange.of(StatsPreset.THIS_MONTH, today)
    private val hdfc = Account(id = 1, bank = "HDFC Bank", type = AccountType.BANK_ACCOUNT, last4 = "4521", firstSeenAt = Instant.EPOCH)
    private val pets = CustomCategory(id = 7, name = "Pets", icon = "pet")

    /** The words of the file in English, as `strings_stats.xml` has them. */
    private val words = object : StatsCsvWords {
        override val header = listOf("Date", "Payee", "Category", "Amount", "Your share", "Account", "Whose", "Note")

        override fun category(category: Category): String = category.name.lowercase().replaceFirstChar { it.uppercase() }

        override fun account(account: AccountItem): String = "${account.bank} ••${account.last4}"

        override fun whose(whose: BiggestMeta): String = when (whose) {
            BiggestMeta.JustYou -> "Just you"
            BiggestMeta.Family -> "Family"
            is BiggestMeta.Group -> whose.name
            BiggestMeta.YouPaid -> "You paid"
            is BiggestMeta.Paid -> "${whose.name} paid"
        }
    }

    private fun row(
        id: Long,
        amount: Long,
        day: Int,
        hour: Int = 12,
        category: Category = Category.FOOD,
        share: Long = amount,
        payee: String? = "Swiggy",
        custom: CustomCategory? = null,
        scope: ExpenseScope = ExpenseScope.ME,
        groupExpenseId: String? = null,
        note: String? = null,
        status: ExpenseStatus = ExpenseStatus.ADDED,
    ) = ExpenseWithAccount(
        expense = Expense(
            id = id, amountMinor = amount, direction = Direction.DEBIT, counterparty = payee,
            category = if (custom != null) Category.OTHER else category,
            occurredAt = LocalDateTime.of(2026, 11, day, hour, 0).atZone(zone).toInstant(), source = ExpenseSource.SMS, status = status,
            accountId = hdfc.id, smsSender = "AX-HDFCBK", originalMessage = "Rs.450.00 debited from a/c XX4521 to SWIGGY SECRET-SMS",
            note = note, myShareMinor = share, scope = scope, groupExpenseId = groupExpenseId, customCategoryId = custom?.id,
        ),
        account = hdfc,
        customCategory = custom,
    )

    private fun personal(rows: List<ExpenseWithAccount>) = StatsBuilder.personal(
        rows = rows,
        accounts = listOf(hdfc),
        labels = mapOf(
            "g1" to SplitLabel("g1", "flat", GroupKind.GROUP, "Old name", SplitMethod.EQUAL, 0, 0, paidByMe = true, paidByName = "You", notSent = false),
        ),
        groups = listOf(StatsGroup("flat", "Flat 302", false, AvatarColor.Green)),
        hasFamily = true,
        range = november,
        today = today,
        trackingStart = null,
        zone = zone,
    )

    @Test fun meWritesEachCountedExpenseOldestFirstWithItsOwnCategoryAndNeverTheSms() {
        val content = personal(
            listOf(
                row(1, 45_000, 20, share = 15_000, groupExpenseId = "g1", note = "Dinner, \"Friday\""),
                row(2, 120_050, 3, category = Category.GROCERIES, payee = "BigBasket", scope = ExpenseScope.FAMILY),
                row(3, 60_000, 3, hour = 9, custom = pets, payee = null),
                // Not counted, so not in the file: a card bill payment and a waiting payment.
                row(4, 2_430_000, 5, category = Category.CARD_BILL),
                row(5, 9_900, 6, status = ExpenseStatus.DETECTED),
            ),
        )
        assertEquals(content.count, content.rows.size)
        assertEquals(listOf(3, 3, 20), content.rows.map { it.date.dayOfMonth })
        val text = StatsCsv.text(content.rows, words)
        assertEquals(
            "﻿Date,Payee,Category,Amount,Your share,Account,Whose,Note\r\n" +
                "2026-11-03,,Pets,600.00,600.00,HDFC Bank ••4521,Just you,\r\n" +
                "2026-11-03,BigBasket,Groceries,1200.50,1200.50,HDFC Bank ••4521,Family,\r\n" +
                "2026-11-20,Swiggy,Food,450.00,150.00,HDFC Bank ••4521,Flat 302,\"Dinner, \"\"Friday\"\"\"\r\n",
            text,
        )
        // Bank messages are never in the file: neither their text nor their sender.
        assertFalse(text.contains("SECRET-SMS"))
        assertFalse(text.contains("debited"))
        assertFalse(text.contains("AX-HDFCBK"))
    }

    @Test fun familyHasNoSharesAccountsOrNotesAndSaysWhoPaid() {
        val me = FamilyMember("fme", "Arjun Mehta", "Arjun", AvatarColor.Purple)
        val meera = FamilyMember("meera", "Meera Iyer", "Meera", AvatarColor.Green)
        val info = FamilyInfo("fam", "Home", "fme", true, me, meera, null, LoadState.READY)
        fun ranged(id: String, amount: Long, day: Int, paidBy: FamilyMember) = FamilyRangeRow(
            FamilyRow(id, "Row $id", Category.GROCERIES, amount, paidBy == me, paidBy.shortName, LocalDate.of(2026, 11, day), null),
            paidBy.memberId,
        )
        val content = StatsBuilder.family(
            FamilyRange(info, listOf(me, meera), listOf(ranged("b", 100_000, 20, me), ranged("a", 650_000, 2, meera))),
            november,
            today,
        )
        assertEquals(
            "﻿Date,Payee,Category,Amount,Your share,Account,Whose,Note\r\n" +
                "2026-11-02,Row a,Groceries,6500.00,,,Meera paid,\r\n" +
                "2026-11-20,Row b,Groceries,1000.00,,,You paid,\r\n",
            StatsCsv.text(content.rows, words),
        )
    }

    @Test fun aGroupGivesTheWholeAmountTheSharesOfThePersonAndWhoPaid() {
        val members = listOf("me" to "Arjun Mehta", "rahul" to "Rahul").map { (id, name) ->
            MemberEntity(id, "flat", null, name, null, null, onApp = false, removed = false, version = 1)
        }
        fun expense(id: String, amount: Long, day: Int, paidBy: String, shares: Map<String, Long>) = GroupExpenseWithShares(
            GroupExpenseEntity(
                id, "flat", "Dinner $id", Category.FOOD, amount, LocalDate.of(2026, 11, day), paidBy, SplitMethod.AMOUNTS, auto = false,
                createdByMemberId = paidBy, updatedByMemberId = paidBy, updatedAt = Instant.EPOCH, deleted = false, version = 1,
                syncState = SyncState.SYNCED,
            ),
            shares.map { (member, share) -> ExpenseShareEntity(id, member, share, null) },
        )
        val detail = GroupDetail(
            group = GroupEntity("flat", GroupKind.GROUP, "Flat 302", null, "me", 1, 1, syncState = SyncState.SYNCED, createdAt = Instant.EPOCH),
            name = "Flat 302",
            members = members.map { MemberBalance(it, it.id == "me", 0, 0, AvatarColor.Green) },
            expenses = listOf(
                expense("e2", 45_000, 27, "rahul", mapOf("me" to 15_000, "rahul" to 30_000)),
                expense("e1", 30_000, 1, "me", mapOf("rahul" to 30_000)),
            ),
            settlements = emptyList(),
            myNetMinor = 0,
            isOwner = true,
            load = LoadState.READY,
        )
        val content = StatsBuilder.group(detail, november, today)
        assertEquals(
            "﻿Date,Payee,Category,Amount,Your share,Account,Whose,Note\r\n" +
                "2026-11-01,Dinner e1,Food,300.00,0.00,,You paid,\r\n" +
                "2026-11-27,Dinner e2,Food,450.00,150.00,,Rahul paid,\r\n",
            StatsCsv.text(content.rows, words),
        )
    }

    @Test fun aCellASpreadsheetWouldTakeForAFormulaIsWrittenAsText() {
        assertEquals("\"'=HYPERLINK(\"\"x\"\")\"", StatsCsv.cell("=HYPERLINK(\"x\")"))
        assertEquals("'+91 98765", StatsCsv.cell("+91 98765"))
        assertEquals("'-5", StatsCsv.cell("-5"))
        assertEquals("'@SUM(A1)", StatsCsv.cell("@SUM(A1)"))
        assertEquals("'\tTab", StatsCsv.cell("\tTab"))
        assertEquals("\"Line one\nLine two\"", StatsCsv.cell("Line one\nLine two"))
        assertEquals("Café ₹ नमस्ते", StatsCsv.cell("Café ₹ नमस्ते"))
        assertEquals("", StatsCsv.cell(null))
        assertEquals("", StatsCsv.cell(""))
    }

    @Test fun amountsArePlainRupeesWithTwoDecimals() {
        assertEquals("0.00", StatsCsv.amount(0))
        assertEquals("0.05", StatsCsv.amount(5))
        assertEquals("1240.50", StatsCsv.amount(124_050))
        assertEquals("1824000.00", StatsCsv.amount(182_400_000))
        assertEquals("-1.50", StatsCsv.amount(-150))
    }

    @Test fun theFileIsUtf8WithAMarkSoSpreadsheetsReadRupeesAndNames() {
        val bytes = StatsCsv.bytes(emptyList(), words)
        assertEquals(listOf(0xEF, 0xBB, 0xBF), bytes.take(3).map { it.toInt() and 0xFF })
        assertTrue(String(bytes, Charsets.UTF_8).endsWith("Note\r\n"))
    }

    @Test fun theFileIsNamedForTheMonthOrTheDays() {
        // A whole calendar month: This month (to its end), Last month, an older month from Month view.
        assertEquals("baanto-2026-11.csv", StatsCsv.fileName("baanto", november, today))
        assertEquals("baanto-2026-10.csv", StatsCsv.fileName("baanto", StatsRange.of(StatsPreset.LAST_MONTH, today), today))
        assertEquals(
            "baanto-2026-08.csv",
            StatsCsv.fileName("baanto", StatsRange.forMonth(java.time.YearMonth.of(2026, 8), today), today),
        )
        // Other days end at today for a range that goes on after it.
        assertEquals(
            "baanto-2026-09-01-to-2026-11-27.csv",
            StatsCsv.fileName("baanto", StatsRange.of(StatsPreset.LAST_3_MONTHS, today), today),
        )
        assertEquals("baanto-2026-01-01-to-2026-11-27.csv", StatsCsv.fileName("baanto", StatsRange.of(StatsPreset.THIS_YEAR, today), today))
        assertEquals(
            "baanto-2026-11-10-to-2026-11-24.csv",
            StatsCsv.fileName("baanto", StatsRange(StatsPreset.CUSTOM, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 24)), today),
        )
        assertEquals(
            "baanto-2026-11-24.csv",
            StatsCsv.fileName("baanto", StatsRange(StatsPreset.CUSTOM, LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 24)), today),
        )
        // The name starts with the app's name, in small letters and digits only.
        assertEquals("baanto", StatsCsv.prefixOf("Baanto"))
        assertEquals("export", StatsCsv.prefixOf("…"))
    }
}
