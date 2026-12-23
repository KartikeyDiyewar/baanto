package com.expenses.app.ui.screens.stats

import com.expenses.app.data.category.Category
import com.expenses.app.data.model.AccountType
import com.expenses.app.data.model.PaidWith
import com.expenses.app.groups.data.FamilyRow
import com.expenses.app.ui.components.AvatarColor
import com.expenses.app.ui.components.SelfAvatarColor
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.screens.activity.ActivityDate
import com.expenses.app.ui.screens.activity.ActivityDay
import com.expenses.app.ui.screens.activity.ActivityItem
import com.expenses.app.ui.screens.activity.ActivityItemDetail
import com.expenses.app.ui.screens.activity.ActivityItemId
import com.expenses.app.ui.screens.activity.PaidWithLabel
import com.expenses.app.ui.screens.month.MonthCategory
import com.expenses.app.ui.screens.onboarding.AccountItem
import java.time.LocalDate

/**
 * Sample Statistics states with the numbers of the v0.3.3 design (group 08): today is Friday 27 November 2026, Me has
 * spent ₹18,240 in November, Flat 302 has four people, the family is Arjun and Meera.
 */
object StatsSamples {
    private val today: LocalDate = LocalDate.of(2026, 11, 27)
    private val thisMonth = StatsRange.of(StatsPreset.THIS_MONTH, today)
    private val lastThreeMonths = StatsRange.of(StatsPreset.LAST_3_MONTHS, today)
    private val ownDates = StatsRange(StatsPreset.CUSTOM, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 24))

    private val choices: List<ScopeChoice> = listOf(
        ScopeChoice(StatsScope.Me),
        ScopeChoice(StatsScope.Family),
        ScopeChoice(StatsScope.Group("flat-302"), "Flat 302", AvatarColor.Green),
        ScopeChoice(StatsScope.Group("goa-trip"), "Goa trip", AvatarColor.Yellow),
        ScopeChoice(StatsScope.Group("office-lunch"), "Office lunch", AvatarColor.Blue),
        ScopeChoice(StatsScope.Group("rahul"), "Rahul", AvatarColor.Green, direct = true),
        ScopeChoice(StatsScope.Group("priya"), "Priya", AvatarColor.Pink, direct = true),
    )

    /** What was spent each day of November up to the 27th (the Bar Chart's Days variant): ₹18,240 in all. */
    private val novemberDays: List<Pair<LocalDate, Long>> = listOf(
        1 to 6_240, 2 to 320, 4 to 180, 5 to 2_150, 6 to 240, 7 to 460, 8 to 700, 9 to 150, 11 to 210, 12 to 330,
        13 to 190, 14 to 640, 15 to 520, 16 to 120, 18 to 260, 19 to 310, 20 to 180, 21 to 720, 22 to 552, 23 to 160,
        24 to 90, 25 to 230, 26 to 2_640, 27 to 648,
    ).map { (day, rupees) -> LocalDate.of(2026, 11, day) to rupees * PAISE }

    /** Each week of September to November (the Weeks variant): ₹56,620 in all, the week of 26 Oct the tallest. */
    private val weeks: List<Pair<LocalDate, Long>> = listOf(
        LocalDate.of(2026, 9, 1) to 7_040, LocalDate.of(2026, 9, 7) to 1_560, LocalDate.of(2026, 9, 14) to 2_080,
        LocalDate.of(2026, 9, 21) to 1_950, LocalDate.of(2026, 9, 28) to 8_960, LocalDate.of(2026, 10, 5) to 4_570,
        LocalDate.of(2026, 10, 12) to 2_050, LocalDate.of(2026, 10, 19) to 5_920, LocalDate.of(2026, 10, 26) to 9_660,
        LocalDate.of(2026, 11, 2) to 5_350, LocalDate.of(2026, 11, 9) to 1_410, LocalDate.of(2026, 11, 16) to 1_470,
        LocalDate.of(2026, 11, 23) to 4_600,
    ).map { (day, rupees) -> day to rupees * PAISE }

    private fun time(range: StatsRange, amounts: List<Pair<LocalDate, Long>>, total: Long, days: Long, biggest: List<BiggestRow>): StatsTime {
        val size = StatsMath.bucketSizeOf(range.from, range.to)
        val buckets = StatsMath.buckets(range.from, range.to, size, amounts)
        return StatsTime(size, buckets, StatsMath.tallest(buckets), StatsMath.perBucket(total, days, size), biggest)
    }

    private fun rent(month: Int) = BiggestRow(
        key = "rent-$month",
        title = "Rent",
        date = LocalDate.of(2026, month, 1),
        category = Category.RENT_AND_BILLS,
        custom = null,
        amountMinor = 600_000,
        meta = BiggestMeta.Group("Flat 302"),
        target = StatsTarget.Expense(month.toLong()),
    )

    private val biggestNovember = listOf(
        rent(11),
        BiggestRow("bigbasket", "BigBasket", LocalDate.of(2026, 11, 26), Category.GROCERIES, null, 234_000, BiggestMeta.Family, StatsTarget.Expense(20)),
        BiggestRow("electricity", "Electricity bill", LocalDate.of(2026, 11, 5), Category.RENT_AND_BILLS, null, 200_000, BiggestMeta.JustYou, StatsTarget.Expense(21)),
    )

    private val categories = listOf(
        MonthCategory(Category.RENT_AND_BILLS, count = 2, totalMinor = 800_000, percent = 44),
        MonthCategory(Category.FOOD, count = 14, totalMinor = 426_000, percent = 23),
        MonthCategory(Category.GROCERIES, count = 9, totalMinor = 312_000, percent = 17),
        MonthCategory(Category.TRAVEL, count = 11, totalMinor = 186_000, percent = 10),
        MonthCategory(Category.OTHER, count = 6, totalMinor = 100_000, percent = 6),
    )

    private val accounts = listOf(
        AccountShare(AccountItem(1, "HDFC Bank", null, AccountType.BANK_ACCOUNT, "4521", null, true), 22, 1_048_000, 58),
        AccountShare(AccountItem(2, "ICICI Amazon Pay", null, AccountType.CREDIT_CARD, "8890", null, true), 9, 464_000, 25),
        AccountShare(null, 11, 312_000, 17),
    )

    private val mePeople = StatsPeople.Me(
        groups = listOf(
            GroupShare(GroupShareKind.Group("flat-302", "Flat 302", AvatarColor.Green), 12, 940_000, 52),
            GroupShare(GroupShareKind.JustYou, 19, 572_000, 31),
            GroupShare(GroupShareKind.Family, 8, 256_000, 14),
            GroupShare(GroupShareKind.Group("goa-trip", "Goa trip", AvatarColor.Yellow), 3, 56_000, 3),
        ),
        accounts = accounts,
        friendsInNoAccount = true,
        nobodyToCompare = false,
    )

    private val meContent = StatsContent(
        totalMinor = 1_824_000,
        count = 42,
        perDayMinor = 67_600,
        countedDays = 27,
        categories = categories,
        people = mePeople,
        time = time(thisMonth, novemberDays, 1_824_000, 27, biggestNovember),
    )

    private fun state(
        content: StatsContent?,
        scope: StatsScope = StatsScope.Me,
        scopeName: String? = null,
        range: StatsRange = thisMonth,
        view: StatsView = StatsView.CATEGORY,
        sheet: StatsSheet? = null,
        choices: List<ScopeChoice> = StatsSamples.choices,
        exportMessage: StatsExportMessage? = null,
    ) = StatsUiState(scope, scopeName, choices, range, today, view, content, sheet, exportMessage = exportMessage)

    /** v0.3.3 40 "Statistics": Me, This month, By category. */
    val default: StatsUiState = state(meContent)

    /** v0.3.3 69 "Statistics (Show statistics for)". */
    val scopes: StatsUiState = state(meContent, sheet = StatsSheet.Scope)

    /** v0.3.3 42 "Statistics (Time)". */
    val time: StatsUiState = state(meContent, view = StatsView.TIME)

    /** v0.3.3 43 "Statistics (People, Me)". */
    val peopleMe: StatsUiState = state(meContent, view = StatsView.PEOPLE)

    /** v0.3.3 45 "Statistics (People, Family)". */
    val peopleFamily: StatsUiState = state(
        StatsContent(
            totalMinor = 4_230_000,
            count = 64,
            perDayMinor = 156_700,
            countedDays = 27,
            categories = categories,
            people = StatsPeople.Family(
                listOf(
                    PersonShare("arjun", "Arjun", isMe = true, avatar = SelfAvatarColor, count = 38, amountMinor = 2_410_000, paidMinor = 2_410_000, percent = 57),
                    PersonShare("meera", "Meera", isMe = false, avatar = AvatarColor.Green, count = 26, amountMinor = 1_820_000, paidMinor = 1_820_000, percent = 43),
                ),
            ),
            time = time(thisMonth, novemberDays, 1_824_000, 27, biggestNovember),
        ),
        scope = StatsScope.Family,
        view = StatsView.PEOPLE,
    )

    /** v0.3.3 46 "Statistics (People, group)": Flat 302. */
    val peopleGroup: StatsUiState = state(
        StatsContent(
            totalMinor = 3_260_000,
            count = 24,
            perDayMinor = 120_700,
            countedDays = 27,
            categories = categories,
            people = StatsPeople.Group(
                listOf(
                    PersonShare("arjun", "Arjun", true, SelfAvatarColor, 24, 940_000, 2_645_000, 29),
                    PersonShare("rahul", "Rahul", false, AvatarColor.Green, 20, 830_000, 320_000, 25),
                    PersonShare("priya", "Priya", false, AvatarColor.Pink, 19, 790_000, 295_000, 24),
                    PersonShare("kiran", "Kiran", false, AvatarColor.Blue, 15, 700_000, 0, 22),
                ),
            ),
            time = time(thisMonth, novemberDays, 1_824_000, 27, biggestNovember),
        ),
        scope = StatsScope.Group("flat-302"),
        scopeName = "Flat 302",
        view = StatsView.PEOPLE,
    )

    /** v0.3.3 47 "Statistics (Last 3 months)": weeks, Time. */
    val lastThree: StatsUiState = state(
        meContent.copy(
            totalMinor = 5_662_000,
            perDayMinor = 64_300,
            countedDays = 88,
            time = time(lastThreeMonths, weeks, 5_662_000, 88, listOf(rent(11), rent(10), rent(9))),
        ),
        range = lastThreeMonths,
        view = StatsView.TIME,
    )

    /** v0.3.3 48 "Statistics (Choose dates)". */
    val chooseDates: StatsUiState = state(
        meContent,
        sheet = StatsSheet.Dates(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 24)),
    )

    /** v0.3.3 49 "Statistics (Choose dates, wrong order)". */
    val chooseDatesWrongOrder: StatsUiState = state(
        meContent,
        sheet = StatsSheet.Dates(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 10), wrongOrder = true),
    )

    /** v0.3.3 50 "Statistics (your own dates)": 10 to 24 Nov. */
    val ownDatesState: StatsUiState = state(
        meContent.copy(
            totalMinor = 428_200,
            count = 20,
            perDayMinor = 28_500,
            countedDays = 15,
            categories = listOf(
                MonthCategory(Category.FOOD, count = 8, totalMinor = 187_000, percent = 44),
                MonthCategory(Category.GROCERIES, count = 4, totalMinor = 112_000, percent = 26),
                MonthCategory(Category.TRAVEL, count = 6, totalMinor = 89_000, percent = 21),
                MonthCategory(Category.OTHER, count = 2, totalMinor = 40_200, percent = 9),
            ),
        ),
        range = ownDates,
    )

    /** v0.3.3 51 "Statistics (nothing in these dates)": Office lunch, This month. */
    val nothing: StatsUiState = state(
        StatsContent(0, 0, 0, 27, emptyList(), StatsPeople.Group(emptyList()), time(thisMonth, emptyList(), 0, 27, emptyList())),
        scope = StatsScope.Group("office-lunch"),
        scopeName = "Office lunch",
    )

    /** v0.3.3 52 "Statistics (nobody to compare)": Me only, People. */
    val nobody: StatsUiState = state(
        meContent.copy(people = StatsPeople.Me(emptyList(), accounts, friendsInNoAccount = false, nobodyToCompare = true)),
        view = StatsView.PEOPLE,
        choices = listOf(ScopeChoice(StatsScope.Me)),
    )

    /** v0.3.3 87 "Statistics (export)": 40 scrolled to its end, where "Export as CSV" is. */
    val export: StatsUiState = default

    /** v0.3.3 88 "Statistics (Export as CSV)": the sheet over 87. */
    val exportSheet: StatsUiState = state(meContent, sheet = StatsSheet.Export)

    /** v0.3.3 89 "Statistics (export saved)": "Saved to Downloads" / "baanto-2026-11.csv" with Open. */
    val exportSaved: StatsUiState = state(
        meContent,
        exportMessage = StatsExportMessage.Saved("baanto-2026-11.csv", "content://media/external/downloads/42", inDownloads = true, canOpen = true),
    )

    /** v0.3.3 90 "Statistics (export could not save)": "Could not save" / "The phone's storage is full." with Try again. */
    val exportCouldNotSave: StatsUiState = state(
        meContent,
        exportMessage = StatsExportMessage.Failed(StatsExportAction.SAVE, storageFull = true),
    )

    /** v0.3.3 41 "Statistics (one category)": Food, Me, 1 to 27 Nov. */
    val oneCategory: StatsCategoryUiState = StatsCategoryUiState(
        category = Category.FOOD,
        custom = null,
        scope = StatsScope.Me,
        scopeName = null,
        from = thisMonth.from,
        to = today,
        totalMinor = 426_000,
        count = 14,
        days = StatsCategoryDays.Personal(
            listOf(
                day(ActivityDate.Today, food(1, "Swiggy", 15_000, ActivityItemDetail.Split(Category.FOOD, 45_000, "Flat 302"))),
                day(ActivityDate.Yesterday, food(2, "Dinner at Truffles", 30_000, personal(PaidWithLabel.Method(PaidWith.UPI)))),
                day(earlier(25), food(3, "Swiggy", 23_000, personal(PaidWithLabel.Account("HDFC", "4521")))),
                day(earlier(22), food(4, "Swiggy", 55_200, ActivityItemDetail.Pooled(Category.FOOD, PaidWithLabel.Account("HDFC", "4521"), null))),
                day(earlier(21), food(5, "Swiggy", 42_000, personal(PaidWithLabel.Method(PaidWith.UPI)))),
                day(earlier(19), food(6, "Dinner at Truffles", 31_000, personal(PaidWithLabel.Method(PaidWith.CASH)))),
            ),
        ),
    )

    /** "Statistics (one category)" on Family: the family's Groceries. */
    val oneCategoryFamily: StatsCategoryUiState = oneCategory.copy(
        category = Category.GROCERIES,
        scope = StatsScope.Family,
        totalMinor = 312_000,
        count = 2,
        days = StatsCategoryDays.Shared(
            listOf(
                SharedDay(
                    ActivityDate.Yesterday,
                    listOf(SharedRow.FamilyItem(FamilyRow("f1", "BigBasket", Category.GROCERIES, 234_000, false, "Meera", LocalDate.of(2026, 11, 26), null))),
                ),
                SharedDay(
                    earlier(20),
                    listOf(SharedRow.FamilyItem(FamilyRow("f2", "Blinkit", Category.GROCERIES, 78_000, true, "Arjun", LocalDate.of(2026, 11, 20), 9))),
                ),
            ),
        ),
    )

    private fun earlier(day: Int) = ActivityDate.Earlier(LocalDate.of(2026, 11, day), showYear = false)

    private fun day(date: ActivityDate, item: ActivityItem) = ActivityDay(date, listOf(item))

    private fun personal(paidWith: PaidWithLabel) = ActivityItemDetail.Personal(Category.FOOD, paidWith)

    private fun food(id: Long, title: String, amount: Long, detail: ActivityItemDetail) =
        ActivityItem(ActivityItemId.Expense(id), title, AppIcon.Food, amount, detail)

    private const val PAISE = 100L
}
