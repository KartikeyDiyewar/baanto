package com.expenses.app.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expenses.app.data.settings.SettingsRepository
import com.expenses.app.data.settings.TrackingMode
import com.expenses.app.ui.screens.you.turnSmsTrackingOn
import java.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The ViewModel of the screens that ask for notification access during onboarding.
 */
class SmsAccessViewModel(
    private val settings: SettingsRepository,
    private val clock: Clock,
) : ViewModel() {
    private val effects = Effects<Unit>()

    /** True once the person answered the system prompt before. */
    val askedBefore: StateFlow<Boolean> = settings.settings.map { it.smsAskedBefore }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** The person returned from the system prompt. */
    fun onAnswered() {
        viewModelScope.launch { settings.markSmsAsked() }
    }

    /** Emits once tracking/manual mode is stored and Home can open. */
    val manualModeStored: Flow<Unit> = effects.flow

    /** Notification access is granted: enable payment tracking from now and finish onboarding. */
    fun startNotificationTracking() {
        viewModelScope.launch {
            settings.turnSmsTrackingOn(clock)
            settings.completeOnboarding()
            effects.send(Unit)
        }
    }

    /** The person chose to add expenses by hand, or left notification access off. */
    fun useManualMode() {
        viewModelScope.launch {
            settings.setTrackingMode(TrackingMode.MANUAL)
            settings.completeOnboarding()
            effects.send(Unit)
        }
    }
}
