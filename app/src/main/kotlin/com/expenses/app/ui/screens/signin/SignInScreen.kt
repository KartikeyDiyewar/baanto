package com.expenses.app.ui.screens.signin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.expenses.app.R
import com.expenses.app.ui.components.AppButton
import com.expenses.app.ui.components.AppInput
import com.expenses.app.ui.components.AppInputState
import com.expenses.app.ui.components.ButtonSize
import com.expenses.app.ui.components.ButtonStyle
import com.expenses.app.ui.components.InfoRow
import com.expenses.app.ui.components.TopBar
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.screens.onboarding.OnboardingBody
import com.expenses.app.ui.screens.onboarding.OnboardingFrame
import com.expenses.app.ui.screens.onboarding.OnboardingHeadline
import com.expenses.app.ui.theme.AppTheme
import com.expenses.app.ui.theme.Radius
import com.expenses.app.ui.theme.Space

/** Why the last sign-in did not work, shown in the note above the explanation. */
enum class SignInProblem {
    FAILED,
    NOT_CONFIGURED,
}

@Immutable
data class SignInUiState(
    val problem: SignInProblem? = null,
    val busy: Boolean = false,
    val devSignIn: Boolean = false,
    val forJoin: Boolean = false,
    val forFamily: Boolean = false,
    val email: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val creatingAccount: Boolean = false,
    val emailInvalid: Boolean = false,
    val passwordInvalid: Boolean = false,
    val confirmEmail: Boolean = false,
    val debugDetail: String? = null,
    val errorCode: String? = null,
)

sealed interface SignInEvent {
    data object ContinueWithGoogle : SignInEvent
    data object NotNow : SignInEvent
    data class DevSignIn(val name: String, val withPicture: Boolean = false) : SignInEvent
    data class EmailChanged(val email: String) : SignInEvent
    data class PasswordChanged(val password: String) : SignInEvent
    data object TogglePassword : SignInEvent
    data object ToggleMode : SignInEvent
    data object SubmitEmail : SignInEvent
}

private val ErrorNoteStroke = 1.5.dp

@Composable
fun SignInScreen(state: SignInUiState, onEvent: (SignInEvent) -> Unit, modifier: Modifier = Modifier) {
    OnboardingFrame(
        modifier = modifier,
        topBar = {
            TopBar(
                title = stringResource(if (state.creatingAccount) R.string.signin_create_title else R.string.signin_title),
                onBack = { onEvent(SignInEvent.NotNow) },
            )
        },
        footer = {
            AppButton(
                label = stringResource(if (state.creatingAccount) R.string.signin_create_account else R.string.signin_email_submit),
                onClick = { onEvent(SignInEvent.SubmitEmail) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.busy,
            )
            GoogleButton(onClick = { onEvent(SignInEvent.ContinueWithGoogle) })
            AppButton(
                label = stringResource(if (state.creatingAccount) R.string.signin_have_account else R.string.signin_need_account),
                onClick = { onEvent(SignInEvent.ToggleMode) },
                modifier = Modifier.fillMaxWidth(),
                style = ButtonStyle.Secondary,
                size = ButtonSize.Medium,
            )
            AppButton(
                label = stringResource(R.string.signin_not_now),
                onClick = { onEvent(SignInEvent.NotNow) },
                modifier = Modifier.fillMaxWidth(),
                style = ButtonStyle.Ghost,
                size = ButtonSize.Medium,
            )
            if (state.devSignIn) DevSignInEntry(onSignIn = { name, picture -> onEvent(SignInEvent.DevSignIn(name, picture)) })
        },
    ) {
        val copy = when {
            state.forJoin -> SignInCopy.Join
            state.forFamily -> SignInCopy.Family
            else -> SignInCopy.Groups
        }
        OnboardingHeadline(text = stringResource(copy.headline))
        OnboardingBody(text = stringResource(copy.reason))
        AppInput(
            value = state.email,
            onValueChange = { onEvent(SignInEvent.EmailChanged(it)) },
            label = stringResource(R.string.signin_email_label),
            modifier = Modifier.fillMaxWidth(),
            helper = stringResource(R.string.signin_email_invalid),
            state = if (state.emailInvalid) AppInputState.Error else AppInputState.Default,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        AppInput(
            value = state.password,
            onValueChange = { onEvent(SignInEvent.PasswordChanged(it)) },
            label = stringResource(R.string.signin_password_label),
            modifier = Modifier.fillMaxWidth(),
            helper = stringResource(R.string.signin_password_invalid),
            state = if (state.passwordInvalid) AppInputState.Error else AppInputState.Default,
            visualTransformation = if (state.passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onEvent(SignInEvent.SubmitEmail) }),
        )
        AppButton(
            label = stringResource(if (state.passwordVisible) R.string.signin_hide_password else R.string.signin_show_password),
            onClick = { onEvent(SignInEvent.TogglePassword) },
            modifier = Modifier.fillMaxWidth(),
            style = ButtonStyle.Ghost,
            size = ButtonSize.Medium,
        )
        if (state.confirmEmail) {
            InfoRow(
                title = stringResource(R.string.signin_confirm_title),
                subtitle = stringResource(R.string.signin_confirm_body),
                icon = AppIcon.Mail,
            )
        }
        state.problem?.let { SignInErrorNote(it, state.errorCode, state.debugDetail) }
        when (copy) {
            SignInCopy.Groups -> InfoRow(
                title = stringResource(R.string.signin_groups_title),
                subtitle = stringResource(R.string.signin_groups_body),
                icon = AppIcon.Users,
            )
            SignInCopy.Join -> InfoRow(
                title = stringResource(R.string.signin_invited_title),
                subtitle = stringResource(R.string.signin_invited_body),
                icon = AppIcon.UserPlus,
            )
            SignInCopy.Family -> InfoRow(
                title = stringResource(R.string.signin_family_kept_title),
                subtitle = stringResource(R.string.signin_family_kept_body),
                icon = AppIcon.Users,
            )
        }
        InfoRow(
            title = stringResource(if (copy == SignInCopy.Family) R.string.signin_family_private_title else R.string.signin_private_title),
            subtitle = stringResource(if (copy == SignInCopy.Family) R.string.signin_family_private_body else R.string.signin_private_body),
            icon = AppIcon.Lock,
        )
    }
}

private enum class SignInCopy(@StringRes val headline: Int, @StringRes val reason: Int) {
    Groups(R.string.signin_headline, R.string.signin_reason),
    Join(R.string.signin_join_headline, R.string.signin_join_reason),
    Family(R.string.signin_family_headline, R.string.signin_family_reason),
}

@Composable
private fun SignInErrorNote(problem: SignInProblem, errorCode: String?, debugDetail: String?) {
    val shape = RoundedCornerShape(Radius.lg)
    val (title, body) = when (problem) {
        SignInProblem.FAILED -> R.string.signin_failed_title to failedBody(errorCode)
        SignInProblem.NOT_CONFIGURED -> R.string.signin_not_configured_title to R.string.signin_not_configured_body
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppTheme.colors.bgSurface)
            .border(ErrorNoteStroke, AppTheme.colors.statusNegative, shape)
            .padding(Space.s12)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        InfoRow(title = stringResource(title), subtitle = stringResource(body), icon = AppIcon.Alert)
        if (!debugDetail.isNullOrBlank()) {
            InfoRow(
                title = stringResource(R.string.signin_debug_detail_title),
                subtitle = debugDetail,
                icon = AppIcon.Help,
            )
        }
    }
}

@StringRes
private fun failedBody(code: String?): Int = when (code) {
    "invalid_credentials", "invalid_grant" -> R.string.signin_failed_credentials
    "user_already_exists", "email_exists" -> R.string.signin_failed_exists
    "weak_password" -> R.string.signin_password_invalid
    "offline" -> R.string.signin_failed_offline
    else -> R.string.signin_failed_body
}
