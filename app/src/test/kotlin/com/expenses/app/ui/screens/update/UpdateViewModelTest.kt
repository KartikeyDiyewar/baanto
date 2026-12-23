package com.expenses.app.ui.screens.update

import com.expenses.app.update.DownloadProblem
import com.expenses.app.update.DownloadState
import com.expenses.app.update.ReleaseInfo
import com.expenses.app.update.UpdateActions
import com.expenses.app.update.UpdateOverview
import com.expenses.app.update.UpdateProblem
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

/** What App update asked for, and whether Android lets it install. */
private class FakeActions(var canInstall: Boolean = true) : UpdateActions {
    val asked = mutableListOf<String>()

    override fun setChecksOn(on: Boolean) {
        asked += "checks $on"
    }

    override fun checkNow() {
        asked += "check"
    }

    override fun download() {
        asked += "download"
    }

    override fun cancelDownload() {
        asked += "cancel"
    }

    override fun install() {
        asked += "install"
    }

    override fun canInstallPackages(): Boolean = canInstall

    override fun screenOpen(open: Boolean) = Unit
}

/** v0.3.3 App update (60 to 68): the screen's states and the one-time Android step. */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateViewModelTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = LocalDateTime.of(2026, 11, 16, 12, 0)
    private val release = ReleaseInfo("com.baanto.app", 7, "0.3.4", 4_200_000, listOf("Faster"))
    private val upToDate = UpdateOverview(
        enabled = true,
        installedName = "0.3.3",
        checksOn = true,
        otherStore = false,
        lastCheckAt = Instant.parse("2026-11-16T03:42:00Z"),
        release = null,
        ready = false,
        download = DownloadState.Idle,
        checking = false,
        problem = null,
    )

    private val clock: Clock = Clock.fixed(Instant.parse("2026-11-16T06:30:00Z"), zone)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun shown(overview: UpdateOverview, allow: Boolean = false) = updateUiState(overview, allow, now, zone)

    @Test fun eachDrawnStateComesFromTheOverview() {
        // 67: up to date, checked today at 9:12 (India time).
        var state = shown(upToDate)
        assertEquals(UpdateCard.UpToDate, state.card)
        assertEquals(UpdateFooter.CHECK_NOW, state.footer)
        assertEquals(CheckedLine.At(LocalDateTime.of(2026, 11, 16, 9, 12), now.toLocalDate()), state.checked)
        assertTrue(state.notes.isEmpty())

        // 68: off, after another store installed the app.
        state = shown(upToDate.copy(checksOn = false, otherStore = true))
        assertEquals(UpdateCard.NotChecking, state.card)
        assertEquals(CheckedLine.Off, state.checked)
        assertTrue(state.otherStoreOff)
        // Off by the person's own choice after a hand install: the usual second line.
        assertFalse(shown(upToDate.copy(checksOn = false)).otherStoreOff)

        // 60: available.
        state = shown(upToDate.copy(release = release))
        assertEquals(UpdateCard.Available("0.3.4", 4_200_000), state.card)
        assertEquals(UpdateFooter.DOWNLOAD, state.footer)
        assertEquals(listOf("Faster"), state.notes)

        // 61: downloading; a problem from before is not shown while it runs.
        state = shown(upToDate.copy(release = release, download = DownloadState.Running(2_604_000, 4_200_000), problem = UpdateProblem.OFFLINE))
        assertEquals(UpdateCard.Downloading("0.3.4", 2_604_000, 4_200_000), state.card)
        assertEquals(UpdateFooter.CANCEL, state.footer)
        assertNull(state.problem)
        // Before the size is known the release's size stands in.
        assertEquals(UpdateCard.Downloading("0.3.4", 0, 4_200_000), shown(upToDate.copy(release = release, download = DownloadState.Running(0, 0))).card)

        // 62: downloaded and checked.
        state = shown(upToDate.copy(release = release, ready = true))
        assertEquals(UpdateCard.Ready("0.3.4"), state.card)
        assertEquals(UpdateFooter.INSTALL, state.footer)

        // 64 to 66: a problem with a release offers Try again.
        for (problem in listOf(UpdateProblem.DOWNLOAD_FAILED, UpdateProblem.MISMATCH, UpdateProblem.OFFLINE)) {
            state = shown(upToDate.copy(release = release, problem = problem))
            assertEquals(problem, state.problem)
            assertEquals(UpdateFooter.TRY_AGAIN, state.footer)
            assertEquals(UpdateCard.Available("0.3.4", 4_200_000), state.card)
        }

        // Not drawn: "Check now" offline with nothing found keeps "Check now"; while it runs it reads "Checking…".
        state = shown(upToDate.copy(problem = UpdateProblem.OFFLINE))
        assertEquals(UpdateProblem.OFFLINE, state.problem)
        assertEquals(UpdateFooter.CHECK_NOW, state.footer)
        assertEquals(UpdateFooter.CHECKING, shown(upToDate.copy(checking = true)).footer)
        // Not drawn: on, but no check has had an answer yet: the card does not claim "Up to date".
        assertEquals(CheckedLine.On, shown(upToDate.copy(lastCheckAt = null)).checked)
        assertEquals(UpdateCard.NotCheckedYet, shown(upToDate.copy(lastCheckAt = null)).card)

        // 63 shows only with a release to install.
        assertTrue(shown(upToDate.copy(release = release), allow = true).allowStep)
        assertFalse(shown(upToDate, allow = true).allowStep)
    }

    @Test fun downloadWaitsForInstallUnknownAppsThenCarriesOn() = runTest {
        val overview = MutableStateFlow(upToDate.copy(release = release))
        val actions = FakeActions(canInstall = false)
        val vm = UpdateViewModel(overview, actions, clock)
        backgroundScope.launch { vm.state.collect {} }

        vm.onEvent(UpdateEvent.Footer(UpdateFooter.DOWNLOAD))
        assertTrue(vm.state.filterNotNull().first().allowStep)
        assertTrue(actions.asked.isEmpty())

        // Back from Android's settings without allowing it: still waiting.
        vm.onResumed()
        assertTrue(vm.state.filterNotNull().first().allowStep)

        // Allowed: the download starts by itself and the step goes.
        actions.canInstall = true
        vm.onResumed()
        assertEquals(listOf("download"), actions.asked)
        assertFalse(vm.state.filterNotNull().first().allowStep)

        // "Not now" on the step goes back to the update.
        actions.canInstall = false
        vm.onEvent(UpdateEvent.Footer(UpdateFooter.INSTALL))
        assertTrue(vm.state.filterNotNull().first().allowStep)
        vm.onEvent(UpdateEvent.CloseAllowStep)
        assertFalse(vm.state.filterNotNull().first().allowStep)
    }

    @Test fun aDownloadThatEndsHereGoesOnToAndroidsDialog() = runTest {
        val overview = MutableStateFlow(upToDate.copy(release = release, download = DownloadState.Running(0, 0)))
        val actions = FakeActions()
        val vm = UpdateViewModel(overview, actions, clock)
        backgroundScope.launch { vm.state.collect {} }

        overview.value = overview.value.copy(download = DownloadState.Running(4_200_000, 4_200_000), ready = true)
        assertTrue(actions.asked.isEmpty())
        overview.value = overview.value.copy(download = DownloadState.Idle)
        assertEquals(listOf("install"), actions.asked)

        // A download that failed asks nothing.
        overview.value = upToDate.copy(release = release, download = DownloadState.Running(0, 0))
        overview.value = overview.value.copy(download = DownloadState.Failed(DownloadProblem.MISMATCH))
        assertEquals(listOf("install"), actions.asked)
    }

    @Test fun readyToInstallFromTheNotificationAsksAndroidAtOnce() = runTest {
        val overview = MutableStateFlow(upToDate.copy(release = release, ready = true))
        val actions = FakeActions()
        UpdateViewModel(overview, actions, clock, installOnOpen = true)
        assertEquals(listOf("install"), actions.asked)
    }

    @Test fun theButtonsAskForWhatTheySay() = runTest {
        val overview = MutableStateFlow(upToDate)
        val actions = FakeActions()
        val vm = UpdateViewModel(overview, actions, clock)
        vm.onEvent(UpdateEvent.Footer(UpdateFooter.CHECK_NOW))
        vm.onEvent(UpdateEvent.Footer(UpdateFooter.CHECKING))
        vm.onEvent(UpdateEvent.SetChecks(false))
        vm.onEvent(UpdateEvent.Footer(UpdateFooter.CANCEL))
        overview.value = upToDate.copy(release = release, problem = UpdateProblem.OFFLINE)
        vm.onEvent(UpdateEvent.Footer(UpdateFooter.TRY_AGAIN))
        // Try again after Android refused the install: the checked file is still there, so it installs again.
        overview.value = upToDate.copy(release = release, ready = true, problem = UpdateProblem.INSTALL_FAILED)
        vm.onEvent(UpdateEvent.Footer(UpdateFooter.TRY_AGAIN))
        assertEquals(listOf("check", "checks false", "cancel", "download", "install"), actions.asked)
    }
}
