package com.expenses.app.data.db

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.expenses.app.data.model.ActivityListQuery
import com.expenses.app.data.model.ActivityListSort
import com.expenses.app.data.model.ExpenseStatus

/**
 * Builds the Room queries Activity uses to filter, search, sort and page payments. Bound arguments only: nothing the
 * person typed is written into the SQL text.
 */
internal object ActivityListSql {
    /** LIKE arguments bound by [textMatchSql] for one word. */
    private const val TEXT_LIKES = 11

    /** The matching expenses, newest or as [ActivityListQuery.sort] asks, with [ActivityListQuery.limit]. */
    fun list(query: ActivityListQuery): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = buildString {
            append("SELECT e.* FROM expenses e ")
            append(joins())
            append("WHERE ")
            append(where(query, args))
            append(" ORDER BY ")
            append(orderBy(query.sort))
            if (query.limit >= 0) {
                append(" LIMIT ?")
                args += query.limit
            }
        }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    /** How many expenses match [query], ignoring its limit. */
    fun count(query: ActivityListQuery): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = buildString {
            append("SELECT COUNT(*) FROM expenses e ")
            append(joins())
            append("WHERE ")
            append(where(query, args))
        }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    /**
     * Counted spending of the matching rows: added rupee debit shares that are not card bill payments, and the part
     * of that from splits. Search and the list filters apply; ignored, lent, money in and waiting payments add nothing.
     */
    fun totals(query: ActivityListQuery): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = buildString {
            append(
                "SELECT COALESCE(SUM(CASE WHEN e.status = 'ADDED' AND e.direction = 'DEBIT' AND e.currency = 'INR' " +
                    "AND e.category != 'CARD_BILL' THEN e.myShareMinor ELSE 0 END), 0) AS spentPaise, ",
            )
            append(
                "COALESCE(SUM(CASE WHEN e.status = 'ADDED' AND e.direction = 'DEBIT' AND e.currency = 'INR' " +
                    "AND e.category != 'CARD_BILL' AND e.groupExpenseId IS NOT NULL THEN e.myShareMinor ELSE 0 END), 0) " +
                    "AS fromSplitsPaise ",
            )
            append("FROM expenses e ")
            append(joins())
            append("WHERE ")
            append(where(query, args))
        }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    private fun where(query: ActivityListQuery, args: MutableList<Any>): String {
        val parts = mutableListOf<String>()
        parts += statusClause(query, args)
        if (query.hideUntrackedCredits) {
            parts += "(e.status != 'ADDED' OR e.direction = 'DEBIT' OR a.id IS NULL OR a.tracked = 1)"
        }
        query.from?.let {
            parts += "e.occurredAt >= ?"
            args += it.toEpochMilli()
        }
        query.to?.let {
            parts += "e.occurredAt < ?"
            args += it.toEpochMilli()
        }
        query.scope?.let {
            if (query.lentIgnoresScope) {
                parts += "(e.status = 'LENT' OR e.scope = ?)"
            } else {
                parts += "e.scope = ?"
            }
            args += it.name
        }
        if (query.splitsOnly) parts += "e.groupExpenseId IS NOT NULL"
        if (query.filteringCategories) parts += categoryClause(query, args)
        query.accountId?.let {
            parts += "e.accountId = ?"
            args += it
        }
        query.paidWith?.let {
            parts += "e.paidWith = ?"
            args += it.name
        }
        query.direction?.let {
            parts += "e.direction = ?"
            args += it.name
        }
        query.minAmountMinor?.let {
            parts += "e.amountMinor >= ?"
            args += it
        }
        query.maxAmountMinor?.let {
            parts += "e.amountMinor <= ?"
            args += it
        }
        if (query.searching) parts += searchClause(query, args)
        return parts.joinToString(" AND ")
    }

    private fun statusClause(query: ActivityListQuery, args: MutableList<Any>): String {
        val statuses = query.statuses.ifEmpty { listOf(ExpenseStatus.ADDED) }.map { it.name }
        val placeholders = statuses.joinToString(",") { "?" }
        args.addAll(statuses)
        return if (query.includeLent && ExpenseStatus.LENT.name !in statuses) {
            args += ExpenseStatus.LENT.name
            "(e.status IN ($placeholders) OR e.status = ?)"
        } else {
            "e.status IN ($placeholders)"
        }
    }

    private fun categoryClause(query: ActivityListQuery, args: MutableList<Any>): String {
        val bits = mutableListOf<String>()
        if (query.categories.isNotEmpty()) {
            val placeholders = query.categories.joinToString(",") { "?" }
            query.categories.forEach { args += it.name }
            bits += "(e.customCategoryId IS NULL AND e.category IN ($placeholders))"
        }
        if (query.customCategoryIds.isNotEmpty()) {
            val placeholders = query.customCategoryIds.joinToString(",") { "?" }
            args.addAll(query.customCategoryIds)
            bits += "e.customCategoryId IN ($placeholders)"
        }
        return bits.joinToString(" OR ", prefix = "(", postfix = ")")
    }

    private fun joins(): String =
        "LEFT JOIN accounts a ON a.id = e.accountId " +
            "LEFT JOIN custom_categories c ON c.id = e.customCategoryId " +
            "LEFT JOIN grp_expenses ge ON ge.id = e.groupExpenseId "

    private fun searchClause(query: ActivityListQuery, args: MutableList<Any>): String {
        if (query.searchAmountRupees != null && query.searchWords.size <= 1) {
            val amount = query.searchAmountRupees
            val text = query.searchWords.firstOrNull().orEmpty()
            args += amount
            args += amount
            args += amount
            bindTextMatch(args, text)
            categoryNameArgs(query, args, text)
            return "(" +
                "e.amountMinor / 100 = ? OR e.myShareMinor / 100 = ? OR IFNULL(ge.amountMinor, 0) / 100 = ? OR " +
                textMatchSql() +
                categoryNameMatchSql(query, text) +
                ")"
        }
        return query.searchWords.joinToString(" AND ") { word ->
            bindTextMatch(args, word)
            val amount = parseWordAmount(word)
            val amountSql = if (amount != null) {
                args += amount
                args += amount
                args += amount
                " OR e.amountMinor / 100 = ? OR e.myShareMinor / 100 = ? OR IFNULL(ge.amountMinor, 0) / 100 = ?"
            } else {
                ""
            }
            categoryNameArgs(query, args, word)
            "(" + textMatchSql() + amountSql + categoryNameMatchSql(query, word) + ")"
        }
    }

    private fun bindTextMatch(args: MutableList<Any>, text: String) {
        val like = likeArg(text)
        repeat(TEXT_LIKES) { args += like }
    }

    /**
     * Payee, note, category, account, lent friend and loan note, and a friend who paid a loan back. EXISTS keeps one
     * row per payment when a credit paid several loans. The SMS text is never read.
     */
    private fun textMatchSql(): String =
        "LOWER(IFNULL(e.counterparty, '')) LIKE ? ESCAPE '\\' OR " +
            "LOWER(IFNULL(e.counterpartyVpa, '')) LIKE ? ESCAPE '\\' OR " +
            "LOWER(IFNULL(e.note, '')) LIKE ? ESCAPE '\\' OR " +
            "LOWER(IFNULL(c.name, '')) LIKE ? ESCAPE '\\' OR " +
            "LOWER(IFNULL(a.displayName, '')) LIKE ? ESCAPE '\\' OR " +
            "LOWER(IFNULL(a.bank, '')) LIKE ? ESCAPE '\\' OR " +
            "IFNULL(a.last4, '') LIKE ? ESCAPE '\\' OR " +
            "LOWER(e.paidWith) LIKE ? ESCAPE '\\' OR " +
            "EXISTS (SELECT 1 FROM lend_loans ll JOIN lend_people lp ON lp.id = ll.personId " +
            "WHERE ll.expenseId = e.id AND (LOWER(lp.name) LIKE ? ESCAPE '\\' OR LOWER(IFNULL(ll.note, '')) LIKE ? ESCAPE '\\')) OR " +
            "EXISTS (SELECT 1 FROM lend_repayments lr JOIN lend_loans l2 ON l2.id = lr.loanId " +
            "JOIN lend_people p2 ON p2.id = l2.personId " +
            "WHERE lr.creditExpenseId = e.id AND LOWER(p2.name) LIKE ? ESCAPE '\\')"

    private fun categoryNameMatchSql(query: ActivityListQuery, word: String): String {
        val cats = matchingCategories(query, word)
        if (cats.isEmpty()) return ""
        val placeholders = cats.joinToString(",") { "?" }
        return " OR (e.customCategoryId IS NULL AND e.direction = 'DEBIT' AND e.category IN ($placeholders))"
    }

    private fun categoryNameArgs(query: ActivityListQuery, args: MutableList<Any>, word: String) {
        matchingCategories(query, word).forEach { args += it.name }
    }

    private fun matchingCategories(query: ActivityListQuery, word: String) =
        query.categoryLabels.filter { (_, label) -> word in label.lowercase() }.keys.toList()
            .ifEmpty { query.matchingCategories.filter { word in it.name.lowercase() } }

    private fun parseWordAmount(word: String): Long? {
        val bare = word.replace(",", "").replace("₹", "").replace("rs.", "").replace("rs", "")
        return bare.substringBefore('.').toLongOrNull()?.takeIf { bare.matches(Regex("^\\d{1,13}(\\.\\d{0,2})?$")) }
    }

    private fun likeArg(text: String): String {
        val escaped = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return "%$escaped%"
    }

    private fun orderBy(sort: ActivityListSort): String = when (sort) {
        ActivityListSort.NEWEST -> "e.occurredAt DESC, e.id DESC"
        ActivityListSort.OLDEST -> "e.occurredAt ASC, e.id ASC"
        ActivityListSort.HIGHEST_AMOUNT -> "e.amountMinor DESC, e.occurredAt DESC, e.id DESC"
        ActivityListSort.LOWEST_AMOUNT -> "e.amountMinor ASC, e.occurredAt DESC, e.id DESC"
    }
}
