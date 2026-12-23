package com.expenses.app.ui.screens.signin

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expenses.app.BuildConfig
import com.expenses.app.groups.auth.AuthRepository
import com.expenses.app.groups.auth.SignInResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** What Sign in asks its route to do. */
sealed interface SignInEffect {
    /** Signed in; [isNew] opens "Your name (after sign-in)". */
    data class SignedIn(val isNew: Boolean) : SignInEffect

    /** Not now, or Back: nothing changed. */
    data object Left : SignInEffect
}

/**
 * Sign in and Create account. Email and password are the main path; Google stays available when a web client id
 * is set. The account sheet is offered once by itself when the screen first opens (its errors are silent).
 */
class SignInViewModel(
    private val auth: AuthRepository,
    private val savedState: SavedStateHandle,
    forJoin: Boolean = false,
    forFamily: Boolean = false,
) : ViewModel() {
    private val mutableState =
        MutableStateFlow(SignInUiState(devSignIn = auth.devSignInAvailable, forJoin = forJoin, forFamily = forFamily && !forJoin))
    private val effects = Channel<SignInEffect>(Channel.BUFFERED)

    val state: StateFlow<SignInUiState> = mutableState.asStateFlow()
    val effect: Flow<SignInEffect> = effects.receiveAsFlow()

    fun offerAutomatically(activity: Activity) {
        if (savedState.get<Boolean>(AUTO_OFFERED) == true || !auth.googleConfigured) return
        savedState[AUTO_OFFERED] = true
        run { auth.signInWithGoogle(activity, auto = true) }
    }

    fun continueWithGoogle(activity: Activity) = run { auth.signInWithGoogle(activity, auto = false) }

    fun emailChanged(email: String) = mutableState.update { it.copy(email = email, emailInvalid = false, problem = null) }

    fun passwordChanged(password: String) = mutableState.update { it.copy(password = password, passwordInvalid = false, problem = null) }

    fun togglePasswordVisible() = mutableState.update { it.copy(passwordVisible = !it.passwordVisible) }

    fun toggleMode() = mutableState.update {
        it.copy(creatingAccount = !it.creatingAccount, problem = null, confirmEmail = false)
    }

    fun submitEmail() {
        val current = mutableState.value
        val email = current.email.trim()
        val password = current.password
        val emailInvalid = !EMAIL.matches(email)
        val passwordInvalid = password.length < MIN_PASSWORD
        if (emailInvalid || passwordInvalid) {
            mutableState.update { it.copy(emailInvalid = emailInvalid, passwordInvalid = passwordInvalid) }
            return
        }
        run {
            if (current.creatingAccount) auth.signUpWithEmail(email, password) else auth.signInWithEmail(email, password)
        }
    }

    fun devSignIn(name: String, withPicture: Boolean = false) {
        val devUser = name.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(MAX_DEV_USER).ifEmpty { "dev" }
        run { auth.signInDev(devUser, name, withPicture) }
    }

    fun notNow() {
        effects.trySend(SignInEffect.Left)
    }

    private fun run(signIn: suspend () -> SignInResult) {
        if (mutableState.value.busy) return
        mutableState.update { it.copy(busy = true, confirmEmail = false) }
        viewModelScope.launch {
            val result = signIn()
            mutableState.update { state ->
                when (result) {
                    is SignInResult.Success -> state.copy(busy = false, problem = null, debugDetail = null)
                    SignInResult.Cancelled -> state.copy(busy = false)
                    is SignInResult.Failed -> state.copy(
                        busy = false,
                        problem = SignInProblem.FAILED,
                        debugDetail = result.detail.takeIf { BuildConfig.DEBUG },
                        errorCode = result.code,
                    )
                    SignInResult.NotConfigured -> state.copy(busy = false, problem = SignInProblem.NOT_CONFIGURED)
                    SignInResult.ConfirmEmail -> state.copy(busy = false, confirmEmail = true, problem = null)
                }
            }
            if (result is SignInResult.Success) effects.send(SignInEffect.SignedIn(result.isNew))
        }
    }

    private companion object {
        const val AUTO_OFFERED = "auto_offered"
        const val MAX_DEV_USER = 20
        const val MIN_PASSWORD = 6
        val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
