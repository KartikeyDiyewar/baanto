package com.expenses.app.ui.screens.stats

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.expenses.app.data.category.Category
import com.expenses.app.data.repository.TestClock
import com.expenses.app.data.repository.TestDatabase
import com.expenses.app.data.repository.TestZone
import com.expenses.app.data.repository.nov
import com.expenses.app.groups.data.ExpenseShareEntity
import com.expenses.app.groups.data.GroupDetail
import com.expenses.app.groups.data.GroupEntity
import com.expenses.app.groups.data.GroupExpenseEntity
import com.expenses.app.groups.data.GroupExpenseWithShares
import com.expenses.app.groups.data.GroupKind
import com.expenses.app.groups.data.LoadState
import com.expenses.app.groups.data.MemberBalance
import com.expenses.app.groups.data.MemberEntity
import com.expenses.app.groups.data.StatsGroup
import com.expenses.app.groups.data.SyncState
import com.expenses.app.ui.components.AvatarColor
import com.expenses.splits.SplitMethod
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Statistics' ViewModel (v0.3.3 item 9): it opens on the scope and month it came from, the chips and Choose dates change
 * the days, the toggle the view, and all of it survives the process being recreated; This month says what Month view
 * says.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class StatsViewModelTest {
    private val db = TestDatabase()
    private val today = LocalDate.of(2026, 11, 16)
    private val november = YearMonth.of(2026, 11)
    private val groups = MutableStateFlow<List<StatsGroup>>(emptyList())
    private val groupDetail = MutableStateFlow<GroupDetail?>(null)
    private val files = FakeExportFiles()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    private fun sources(findRow: suspend (String) -> Long? = { null }) = StatsSources(
        personal = db.expenses::observeAddedBetween,
        firstPersonalDay = db.expenses.observeFirstAddedDay(),
        accounts = db.accounts.observeAll(),
        splitLabels = flowOf(emptyMap()),
        groups = groups,
        family = flowOf(null),
        familyRange = { _, _ -> flowOf(null) },
        firstFamilyDay = flowOf(null),
        group = { id -> if (id == "flat") groupDetail else flowOf(null) },
        trackingStart = flowOf(null),
        findGroupExpenseRow = findRow,
    )

    private fun TestScope.viewModel(
        saved: SavedStateHandle = SavedStateHandle(),
        scope: StatsScope = StatsScope.Me,
        month: YearMonth? = november,
        findRow: suspend (String) -> Long? = { null },
        days: Flow<LocalDate> = flowOf(today),
    ): StatsViewModel {
        val vm = StatsViewModel(saved, scope, month, sources(findRow), TestClock, days, files, compute = Dispatchers.Main)
        backgroundScope.launch { vm.state.collect {} }
        return vm
    }

    /** Flat 302, a group of the person and Rahul, with one expense: Rahul's ₹20,000 rent on 1 November, shared equally. */
    private fun showFlat() {
        val me = MemberEntity("me", "flat", null, "Arjun", null, null, onApp = true, removed = false, version = 1)
        val rahul = MemberEntity("rahul", "flat", null, "Rahul", null, null, onApp = false, removed = false, version = 1)
        groups.value = listOf(StatsGroup("flat", "Flat 302", false, AvatarColor.Green))
        groupDetail.value = GroupDetail(
            group = GroupEntity("flat", GroupKind.GROUP, "Flat 302", null, "me", 1, 1, syncState = SyncState.SYNCED, createdAt = Instant.EPOCH),
            name = "Flat 302",
            members = listOf(MemberBalance(me, true, 0, 0, AvatarColor.Purple), MemberBalance(rahul, false, 0, 0, AvatarColor.Green)),
            expenses = listOf(
                GroupExpenseWithShares(
                    GroupExpenseEntity(
                        "e1", "flat", "Rent", Category.RENT_AND_BILLS, 2_000_000, LocalDate.of(2026, 11, 1), "rahul", SplitMethod.EQUAL,
                        auto = false, createdByMemberId = "rahul", updatedByMemberId = "rahul", updatedAt = Instant.EPOCH, deleted = false,
                        version = 1, syncState = SyncState.PENDING,
                    ),
                    listOf(ExpenseShareEntity("e1", "me", 1_000_000, null), ExpenseShareEntity("e1", "rahul", 1_000_000, null)),
                ),
            ),
            settlements = emptyList(),
            myNetMinor = 0,
            isOwner = false,
            load = LoadState.READY,
        )
    }

    /** November: food ₹1,000, groceries ₹500 at 00:05 on the 1st, a card bill payment. October: travel ₹3,000 on its last evening. */
    private suspend fun seed() {
        db.expenses.addManual(100_000, "Swiggy", Category.FOOD, occurredAt = nov(12))
        db.expenses.addManual(50_000, "BigBasket", Category.GROCERIES, occurredAt = nov(1, hour = 0, minute = 5))
        db.expenses.addManual(2_430_000, "CRED", Category.CARD_BILL, occurredAt = nov(3))
        db.expenses.addManual(300_000, "Uber", Category.TRAVEL, occurredAt = LocalDateTime.of(2026, 10, 31, 23, 55).atZone(TestZone).toInstant())
    }

    @Test fun thisMonthSaysWhatMonthViewSays() = runTest {
        seed()
        val vm = viewModel()
        val state = vm.state.first { it?.content?.count == 2 }!!
        assertEquals(StatsPreset.THIS_MONTH, state.range.preset)
        assertEquals(db.expenses.observeMonthTotal(november).first(), state.content!!.totalMinor)
        assertEquals(150_000L, state.content!!.totalMinor)
        assertEquals(listOf(Category.FOOD, Category.GROCERIES), state.content!!.categories.map { it.category })
        assertEquals(listOf(67, 33), state.content!!.categories.map { it.percent })
        // 1 to 16 November: ₹1,500 over 16 days is ₹93.75, so ₹94.
        assertEquals(16L, state.content!!.countedDays)
        assertEquals(9_400L, state.content!!.perDayMinor)
        assertEquals(30, state.content!!.time.buckets.size)
        assertEquals(StatsView.CATEGORY, state.view)
        // Me is the only choice: no picker.
        assertFalse(state.showsPicker)
    }

    @Test fun aChipChangesTheDaysAndTheToggleTheView() = runTest {
        seed()
        val vm = viewModel()
        vm.state.first { it?.content?.count == 2 }
        vm.onEvent(StatsEvent.PresetChosen(StatsPreset.LAST_MONTH))
        val october = vm.state.first { it?.range?.preset == StatsPreset.LAST_MONTH && it.content?.totalMinor == 300_000L }!!
        assertEquals(LocalDate.of(2026, 10, 1), october.range.from)
        assertEquals(LocalDate.of(2026, 10, 31), october.range.to)
        assertEquals(31L, october.content!!.countedDays)
        vm.onEvent(StatsEvent.PresetChosen(StatsPreset.LAST_3_MONTHS))
        val three = vm.state.first { it?.range?.preset == StatsPreset.LAST_3_MONTHS && it.content?.totalMinor == 450_000L }!!
        assertEquals(BucketSize.WEEK, three.content!!.time.size)
        vm.onEvent(StatsEvent.ViewChosen(StatsView.TIME))
        assertEquals(StatsView.TIME, vm.state.first { it?.view == StatsView.TIME }!!.view)
    }

    @Test fun chooseDatesRefusesTheLastDayBeforeTheFirstAndThenShowsThoseDays() = runTest {
        seed()
        val vm = viewModel()
        vm.state.first { it?.content != null }
        vm.onEvent(StatsEvent.PresetChosen(StatsPreset.CUSTOM))
        // It opens on the days shown, up to today.
        assertEquals(StatsSheet.Dates(LocalDate.of(2026, 11, 1), today), vm.state.first { it?.sheet != null }!!.sheet)
        vm.onEvent(StatsEvent.ToPicked(LocalDate.of(2026, 10, 20)))
        vm.onEvent(StatsEvent.ShowDates)
        val wrong = vm.state.first { (it?.sheet as? StatsSheet.Dates)?.wrongOrder == true }!!
        assertEquals(StatsPreset.THIS_MONTH, wrong.range.preset)
        vm.onEvent(StatsEvent.FromPicked(LocalDate.of(2026, 10, 31)))
        vm.onEvent(StatsEvent.ToPicked(LocalDate.of(2026, 11, 1)))
        assertFalse((vm.state.first { it?.sheet != null }!!.sheet as StatsSheet.Dates).wrongOrder)
        vm.onEvent(StatsEvent.ShowDates)
        val shown = vm.state.first { it?.range?.preset == StatsPreset.CUSTOM && it.content?.totalMinor == 350_000L }!!
        assertNull(shown.sheet)
        assertEquals(StatsRange(StatsPreset.CUSTOM, LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 1)), shown.range)
        assertEquals(2L, shown.content!!.countedDays)
        // Cancel closes the sheet and keeps the days.
        vm.onEvent(StatsEvent.PresetChosen(StatsPreset.CUSTOM))
        vm.onEvent(StatsEvent.CloseSheet)
        assertEquals(shown.range, vm.state.first { it?.sheet == null }!!.range)
    }

    @Test fun anOlderMonthOpensAsItsOwnDatesAndNullOpensThisMonth() = runTest {
        val vm = viewModel(month = YearMonth.of(2026, 9))
        assertEquals(StatsRange(StatsPreset.CUSTOM, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30)), vm.state.first { it != null }!!.range)
        val other = viewModel(month = null)
        assertEquals(StatsPreset.THIS_MONTH, other.state.first { it != null }!!.range.preset)
    }

    @Test fun whoseTheDaysAndTheViewSurviveTheProcessBeingRecreated() = runTest {
        seed()
        val saved = SavedStateHandle()
        val first = viewModel(saved)
        first.state.first { it?.content != null }
        first.onEvent(StatsEvent.PresetChosen(StatsPreset.LAST_MONTH))
        first.onEvent(StatsEvent.ViewChosen(StatsView.PEOPLE))
        first.state.first { it?.view == StatsView.PEOPLE }
        val again = viewModel(saved, month = november)
        val state = again.state.first { it?.content != null }!!
        assertEquals(StatsPreset.LAST_MONTH, state.range.preset)
        assertEquals(StatsView.PEOPLE, state.view)
    }

    @Test fun aGroupScopeShowsItsMembersAndFallsBackToMeWhenTheGroupGoes() = runTest {
        showFlat()
        val vm = viewModel(scope = StatsScope.Group("flat"), month = null, findRow = { if (it == "e1") 77L else null })
        val state = vm.state.first { it?.content?.totalMinor == 2_000_000L }!!
        assertEquals(StatsScope.Group("flat"), state.scope)
        assertEquals("Flat 302", state.scopeName)
        assertTrue(state.showsPicker)
        assertEquals(listOf(StatsScope.Me, StatsScope.Group("flat")), state.choices.map { it.scope })
        val people = (state.content!!.people as StatsPeople.Group).people
        assertEquals(listOf(1_000_000L, 1_000_000L), people.map { it.amountMinor })
        assertEquals(listOf(0L, 2_000_000L), people.map { it.paidMinor })
        // A Biggest row of a friend's expense the person has a share of opens their own row.
        vm.onEvent(StatsEvent.RowTapped(StatsTarget.GroupExpense("e1")))
        assertEquals(StatsEffect.OpenExpense(77), vm.effect.first())
        // The group leaves the phone: back to Me.
        groups.value = emptyList()
        groupDetail.value = null
        assertEquals(StatsScope.Me, vm.state.first { it?.scope == StatsScope.Me }!!.scope)
    }

    @Test fun theScopeSheetOpensAndAChoiceKeepsTheDaysAndTheView() = runTest {
        groups.value = listOf(StatsGroup("flat", "Flat 302", false, AvatarColor.Green))
        val vm = viewModel()
        vm.state.first { it?.choices?.size == 2 }
        vm.onEvent(StatsEvent.PresetChosen(StatsPreset.LAST_MONTH))
        vm.onEvent(StatsEvent.ViewChosen(StatsView.TIME))
        vm.onEvent(StatsEvent.OpenScopes)
        assertEquals(StatsSheet.Scope, vm.state.first { it?.sheet != null }!!.sheet)
        vm.onEvent(StatsEvent.ScopeChosen(StatsScope.Group("flat")))
        val state = vm.state.first { it?.scope == StatsScope.Group("flat") }!!
        assertNull(state.sheet)
        assertEquals(StatsPreset.LAST_MONTH, state.range.preset)
        assertEquals(StatsView.TIME, state.view)
    }

    @Test fun exportSavesWhatIsShownToDownloadsAndSaysWhereUntilTheViewChanges() = runTest {
        seed()
        val vm = viewModel()
        vm.state.first { it?.content?.count == 2 }
        vm.onEvent(StatsEvent.OpenExport)
        assertEquals(StatsSheet.Export, vm.state.first { it?.sheet != null }!!.sheet)
        vm.onEvent(StatsEvent.SaveExport)
        val saved = vm.state.first { it?.exportMessage != null }!!
        assertNull(saved.sheet)
        assertEquals(
            StatsExportMessage.Saved("baanto-2026-11.csv", "content://downloads/baanto-2026-11.csv", inDownloads = true, canOpen = true),
            saved.exportMessage,
        )
        // The file holds what Statistics counts: November's two expenses, not the card bill payment or October.
        val (place, name, text) = files.written.single()
        assertEquals("downloads", place)
        assertEquals("baanto-2026-11.csv", name)
        val lines = text.removePrefix("\uFEFF").split("\r\n").filter { it.isNotEmpty() }
        assertEquals(3, lines.size)
        assertEquals("Date,Payee,Category,Amount,Your share,Account,Whose,Note", lines[0])
        assertTrue(lines[1], lines[1].startsWith("2026-11-01,BigBasket,GROCERIES,500.00,500.00,"))
        assertTrue(lines[2], lines[2].startsWith("2026-11-12,Swiggy,FOOD,1000.00,1000.00,"))
        vm.onEvent(StatsEvent.OpenSaved)
        assertEquals(StatsEffect.Open("content://downloads/baanto-2026-11.csv"), vm.effect.first())
        // Another view takes the bar away; so does the person's own scroll.
        vm.onEvent(StatsEvent.ViewChosen(StatsView.TIME))
        assertNull(vm.state.first { it?.view == StatsView.TIME }!!.exportMessage)
    }

    @Test fun couldNotSaveOffersTryAgainWhichSavesAgainWithoutTheSheet() = runTest {
        seed()
        val vm = viewModel()
        vm.state.first { it?.content?.count == 2 }
        files.next = StatsExportResult.Failed(storageFull = true)
        vm.onEvent(StatsEvent.OpenExport)
        vm.onEvent(StatsEvent.SaveExport)
        val failed = vm.state.first { it?.exportMessage != null }!!
        assertEquals(StatsExportMessage.Failed(StatsExportAction.SAVE, storageFull = true), failed.exportMessage)
        files.next = null
        vm.onEvent(StatsEvent.RetryExport)
        val saved = vm.state.first { it?.exportMessage is StatsExportMessage.Saved }!!
        assertNull(saved.sheet)
        // The failed write kept nothing; Try again wrote the file once.
        assertEquals("downloads", files.written.single().first)
        vm.onEvent(StatsEvent.ExportMessageGone)
        assertNull(vm.state.first { it?.exportMessage == null }!!.exportMessage)
    }

    @Test fun shareHandsTheFileToTheShareSheetAndShowsNoBar() = runTest {
        seed()
        val vm = viewModel()
        vm.state.first { it?.content?.count == 2 }
        vm.onEvent(StatsEvent.OpenExport)
        vm.onEvent(StatsEvent.ShareExport)
        assertEquals(StatsEffect.Share("content://cache/baanto-2026-11.csv"), vm.effect.first())
        val state = vm.state.first { it?.sheet == null }!!
        assertNull(state.exportMessage)
        assertEquals("cache", files.written.single().first)
        // A failed share says so and Try again shares again.
        files.next = StatsExportResult.Failed(storageFull = false)
        vm.onEvent(StatsEvent.ShareExport)
        assertEquals(StatsExportMessage.Failed(StatsExportAction.SHARE, storageFull = false), vm.state.first { it?.exportMessage != null }!!.exportMessage)
        files.next = null
        vm.onEvent(StatsEvent.RetryExport)
        assertEquals(StatsEffect.Share("content://cache/baanto-2026-11.csv"), vm.effect.first())
    }

    @Test fun onAndroid8And9ThePersonPicksThePlaceFirst() = runTest {
        seed()
        files.straight = false
        val vm = viewModel()
        vm.state.first { it?.content?.count == 2 }
        vm.onEvent(StatsEvent.OpenExport)
        vm.onEvent(StatsEvent.SaveExport)
        assertEquals(StatsEffect.PickPlace("baanto-2026-11.csv"), vm.effect.first())
        // Backing out of Android's "Save to" screen saves nothing.
        vm.onEvent(StatsEvent.PlacePicked(null))
        assertTrue(files.written.isEmpty())
        vm.onEvent(StatsEvent.PlacePicked("content://documents/7"))
        val saved = vm.state.first { it?.exportMessage != null }!!.exportMessage as StatsExportMessage.Saved
        assertEquals("content://documents/7", files.written.single().first)
        assertFalse(saved.inDownloads)
    }

    /**
     * On Android 8 and 9 the app may be closed while "Save to" is open. Opened again, the place comes back before
     * Statistics is read again (nothing is collecting it yet): the file is still written once it is, never left empty.
     */
    @Test fun aPlacePickedBeforeStatisticsIsReadAgainIsStillWritten() = runTest {
        showFlat()
        files.straight = false
        val vm = StatsViewModel(SavedStateHandle(), StatsScope.Group("flat"), null, sources(), TestClock, flowOf(today), files, compute = Dispatchers.Main)
        assertNull(vm.state.value)
        vm.onEvent(StatsEvent.PlacePicked("content://documents/7"))
        val saved = vm.state.first { it?.exportMessage != null }!!.exportMessage as StatsExportMessage.Saved
        assertFalse(saved.inDownloads)
        val (place, _, text) = files.written.single()
        assertEquals("content://documents/7", place)
        assertTrue(text, text.contains("2026-11-01,Rent,RENT_AND_BILLS,20000.00,10000.00,"))
        assertTrue(files.discarded.isEmpty())
    }

    /** A place picked when the dates hold nothing to write: the empty document is removed and the bar says so. */
    @Test fun aPlacePickedWithNothingToWriteIsRemovedAndCouldNotSaveShows() = runTest {
        showFlat()
        files.straight = false
        val vm = StatsViewModel(SavedStateHandle(), StatsScope.Group("flat"), YearMonth.of(2026, 10), sources(), TestClock, flowOf(today), files, compute = Dispatchers.Main)
        vm.onEvent(StatsEvent.PlacePicked("content://documents/8"))
        val failed = vm.state.first { it?.exportMessage != null }!!
        assertTrue(failed.content!!.isEmpty)
        assertEquals(StatsExportMessage.Failed(StatsExportAction.SAVE, storageFull = false), failed.exportMessage)
        assertEquals(listOf("content://documents/8"), files.discarded)
        assertTrue(files.written.isEmpty())
    }

    /** The group's expenses never come (it is not on this phone yet): after a while the document is removed. */
    @Test fun aPlacePickedWhileTheFiguresNeverComeIsRemovedAfterAWhile() = runTest {
        groups.value = listOf(StatsGroup("flat", "Flat 302", false, AvatarColor.Green))
        files.straight = false
        val vm = StatsViewModel(SavedStateHandle(), StatsScope.Group("flat"), null, sources(), TestClock, flowOf(today), files, compute = Dispatchers.Main)
        vm.onEvent(StatsEvent.PlacePicked("content://documents/9"))
        assertEquals(
            StatsExportMessage.Failed(StatsExportAction.SAVE, storageFull = false),
            vm.state.first { it?.exportMessage != null }!!.exportMessage,
        )
        assertEquals(listOf("content://documents/9"), files.discarded)
    }

    /** Statistics is left before its figures are read again: the document picked is not left behind empty. */
    @Test fun aPlacePickedIsRemovedWhenTheScreenIsLeftFirst() = runTest {
        groups.value = listOf(StatsGroup("flat", "Flat 302", false, AvatarColor.Green))
        files.straight = false
        val vm = StatsViewModel(SavedStateHandle(), StatsScope.Group("flat"), null, sources(), TestClock, flowOf(today), files, compute = Dispatchers.Main)
        vm.onEvent(StatsEvent.PlacePicked("content://documents/10"))
        assertTrue(files.discarded.isEmpty())
        vm.viewModelScope.cancel()
        assertEquals(listOf("content://documents/10"), files.discarded)
        assertTrue(files.written.isEmpty())
    }

    /** A place picked while a shared file is still being written: the file is saved right after, not dropped. */
    @Test fun aPlacePickedDuringAShareIsSavedAfterIt() = runTest {
        seed()
        files.straight = false
        val vm = viewModel()
        vm.state.first { it?.content?.count == 2 }
        val gate = CompletableDeferred<Unit>()
        files.gate = gate
        vm.onEvent(StatsEvent.ShareExport)
        vm.onEvent(StatsEvent.PlacePicked("content://documents/11"))
        assertTrue(files.written.isEmpty())
        gate.complete(Unit)
        assertEquals(StatsEffect.Share("content://cache/baanto-2026-11.csv"), vm.effect.first())
        assertTrue(vm.state.first { it?.exportMessage != null }!!.exportMessage is StatsExportMessage.Saved)
        assertEquals(listOf("cache", "content://documents/11"), files.written.map { it.first })
        assertTrue(files.discarded.isEmpty())
    }

    @Test fun nothingInTheDatesHasNothingToExport() = runTest {
        val vm = viewModel()
        vm.state.first { it?.content?.isEmpty == true }
        vm.onEvent(StatsEvent.OpenExport)
        vm.onEvent(StatsEvent.SaveExport)
        val state = vm.state.first { it != null }!!
        assertNull(state.sheet)
        assertNull(state.exportMessage)
        assertTrue(files.written.isEmpty())
    }

    /** Files that are written in memory: where, the name and the text, and the documents removed. [next] fails a write when set. */
    private class FakeExportFiles : StatsExportFiles {
        val written = mutableListOf<Triple<String, String, String>>()
        val discarded = mutableListOf<String>()
        var next: StatsExportResult? = null
        var straight = true

        /** When set, a file for sharing is written only once it completes. */
        var gate: CompletableDeferred<Unit>? = null

        override val filePrefix: String = "baanto"
        override val savesStraightToDownloads: Boolean get() = straight

        override fun words(): StatsCsvWords = object : StatsCsvWords {
            override val header = listOf("Date", "Payee", "Category", "Amount", "Your share", "Account", "Whose", "Note")
            override fun category(category: Category): String = category.name
            override fun account(account: com.expenses.app.ui.screens.onboarding.AccountItem): String = account.bank.orEmpty()
            override fun whose(whose: BiggestMeta): String = whose.toString()
        }

        override suspend fun saveToDownloads(name: String, bytes: ByteArray) = record("downloads", name, bytes)

        override suspend fun saveTo(uri: String, bytes: ByteArray) = record(uri, uri.substringAfterLast('/'), bytes)

        override suspend fun discard(uri: String) {
            discarded += uri
        }

        override suspend fun forSharing(name: String, bytes: ByteArray): StatsExportResult {
            gate?.await()
            return record("cache", name, bytes)
        }

        private fun record(place: String, name: String, bytes: ByteArray): StatsExportResult {
            next?.let { return it }
            written += Triple(place, name, bytes.toString(Charsets.UTF_8))
            return StatsExportResult.Written("content://$place/$name", name, canOpen = true)
        }
    }
}
