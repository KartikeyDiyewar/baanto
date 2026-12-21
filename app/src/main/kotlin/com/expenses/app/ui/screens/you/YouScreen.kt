package com.expenses.app.ui.screens.you

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.expenses.app.R
import com.expenses.app.data.category.Category
import com.expenses.app.data.settings.ThemeChoice
import com.expenses.app.ui.components.AppButton
import com.expenses.app.ui.components.AppSwitch
import com.expenses.app.ui.components.Avatar
import com.expenses.app.ui.components.Banner
import com.expenses.app.ui.components.ButtonSize
import com.expenses.app.ui.components.ButtonStyle
import com.expenses.app.ui.components.InfoRow
import com.expenses.app.ui.components.LocalSelfPhoto
import com.expenses.app.ui.components.SectionLabel
import com.expenses.app.ui.components.SettingRow
import com.expenses.app.ui.components.SurfaceCard
import com.expenses.app.ui.components.ThemeButton
import com.expenses.app.ui.components.core.AppText
import com.expenses.app.ui.format.formatCount
import com.expenses.app.ui.format.formatRupees
import com.expenses.app.ui.icons.AppIcon
import com.expenses.app.ui.motion.AnimatedOverlay
import com.expenses.app.ui.shell.TabOverlay
import com.expenses.app.ui.theme.AppTheme
import com.expenses.app.ui.theme.Radius
import com.expenses.app.ui.theme.Space
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Diameter of the avatar at the top of the You tab. */
private val ProfileAvatarSize = 56.dp

/**
 * The You tab (design 04-you/00-you; 06-you-not-signed-in; v0.3.3 32-you, 33, 34): the person's name and whether they
 * are signed in with the round theme button at the end of that row, then the tracking settings and what was read on
 * this phone. Signed in, the name opens Account; signed out, the "Sign in with Google" card under it opens Sign in.
 * Under PRIVACY, "See the code" opens the public repository in the browser; under MORE, "Import from Splitwise" opens
 * the import (04-you/00) and "App version" opens App update (v0.3.3 58, 59). While a newer version is known, a banner
 * above the profile row says so (57). You has no THEME section: the round button opens the Theme sheet (85, 86, 157).
 * Plus is left out (docs/product.md).
 * The page draws only what is between the status bar and the bottom navigation, and scrolls; the Theme sheet and its
 * scrim cover the whole tab, the dock included ([TabOverlay]), and Back closes the sheet.
 *
 * @param state what to show; see [YouUiState].
 * @param modifier layout changes from the caller, applied to the scrolling column.
 * @param contentPadding the space to keep clear of the status bar (top) and the bottom navigation (bottom), as
 * given by the main scaffold. The list scrolls under the bottom navigation and ends above it.
 * @param onEvent called with what the person tapped; see [YouEvent].
 */
@Composable
fun YouScreen(
    state: YouUiState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    onEvent: (YouEvent) -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = Space.s16,
                end = Space.s16,
                top = contentPadding.calculateTopPadding() + Space.s8,
                bottom = contentPadding.calculateBottomPadding() + Space.s8,
            ),
        verticalArrangement = Arrangement.spacedBy(Space.s12),
    ) {
        state.update?.newVersion?.let { version ->
            UpdateBanner(version = version, onOpen = { onEvent(YouEvent.OpenAppUpdate) })
        }
        Profile(
            profile = state.profile,
            signedIn = state.signedIn,
            theme = state.theme,
            onOpenAccount = { onEvent(YouEvent.OpenAccount) },
            onOpenTheme = { onEvent(YouEvent.OpenTheme) },
        )
        if (!state.signedIn) {
            SurfaceCard {
                InfoRow(
                    title = stringResource(R.string.you_sign_in_title),
                    subtitle = stringResource(R.string.you_sign_in_body),
                    icon = AppIcon.User,
                    onClick = { onEvent(YouEvent.SignIn) },
                )
            }
        }
        SectionLabel(text = stringResource(R.string.you_section_tracking))
        TrackingSection(state = state, onEvent = onEvent)
        SectionLabel(text = stringResource(R.string.you_section_privacy))
        SurfaceCard {
            InfoRow(
                title = stringResource(R.string.you_what_we_read_title),
                subtitle = stringResource(
                    R.string.you_what_we_read_subtitle,
                    pluralStringResource(
                        R.plurals.you_what_we_read_messages,
                        state.messagesRead,
                        formatCount(state.messagesRead),
                    ),
                    state.messagesSent,
                ),
                icon = AppIcon.Eye,
                onClick = { onEvent(YouEvent.OpenWhatWeRead) },
            )
            InfoRow(
                title = stringResource(R.string.you_see_code_title),
                subtitle = stringResource(R.string.you_see_code_body),
                icon = AppIcon.Receipt,
                onClick = { onEvent(YouEvent.OpenSourceCode) },
            )
            InfoRow(
                title = stringResource(R.string.you_privacy_policy_title),
                subtitle = stringResource(R.string.you_privacy_policy_body),
                icon = AppIcon.Lock,
                onClick = { onEvent(YouEvent.OpenPrivacyPolicy) },
            )
        }
        SectionLabel(text = stringResource(R.string.you_section_family))
        SurfaceCard {
            InfoRow(
                title = stringResource(R.string.you_family_title),
                subtitle = familySubtitle(state.family),
                icon = AppIcon.Users,
                onClick = { onEvent(YouEvent.OpenFamily) },
            )
        }
        SectionLabel(text = stringResource(R.string.you_section_more))
        SurfaceCard {
            // First in MORE, always there, signed in or not (design/spec/screens/04-you 24).
            InfoRow(
                title = stringResource(R.string.lend_you_title),
                subtitle = when (val lent = state.lent) {
                    YouLent.NoneYet -> stringResource(R.string.lend_you_none_yet)
                    YouLent.NothingOut -> stringResource(R.string.lend_you_nothing_out)
                    is YouLent.StillOut -> stringResource(R.string.lend_you_still_out, formatRupees(lent.amountMinor))
                },
                icon = AppIcon.Cash,
                onClick = { onEvent(YouEvent.OpenLent) },
            )
            InfoRow(
                title = stringResource(R.string.you_categories_title),
                subtitle = if (state.customCategoryCount == 0) {
                    stringResource(R.string.you_categories_body_none, Category.entries.size)
                } else {
                    stringResource(R.string.you_categories_body, Category.entries.size, state.customCategoryCount)
                },
                icon = AppIcon.Folder,
                onClick = { onEvent(YouEvent.OpenCategories) },
            )
            InfoRow(
                title = stringResource(R.string.you_import_title),
                subtitle = stringResource(R.string.you_import_body),
                icon = AppIcon.Repeat,
                onClick = { onEvent(YouEvent.OpenImport) },
            )
            state.update?.let { update ->
                InfoRow(
                    title = stringResource(R.string.update_you_version_title),
                    subtitle = when {
                        update.newVersion != null ->
                            stringResource(R.string.update_you_version_ready, update.installedName, update.newVersion)
                        !update.checksOn -> stringResource(R.string.update_you_version_not_checking, update.installedName)
                        !update.checked -> stringResource(R.string.update_you_version_not_checked, update.installedName)
                        else -> stringResource(R.string.update_you_version_up_to_date, update.installedName)
                    },
                    icon = AppIcon.Download,
                    onClick = { onEvent(YouEvent.OpenAppUpdate) },
                )
            }
        }
    }
    BackHandler(enabled = state.themeSheetOpen) { onEvent(YouEvent.CloseTheme) }
    TabOverlay(modal = state.themeSheetOpen) {
        // The tick reads the settings as they are now, so while the sheet leaves it moves to the choice just made.
        AnimatedOverlay(Unit.takeIf { state.themeSheetOpen }) {
            ThemeSheet(chosen = state.theme, onEvent = onEvent, overlay = this)
        }
    }
}

/**
 * The banner at the top of You while a newer version is known (v0.3.3 57): "Update available" / "SumBuddy 0.3.4" on
 * `color/accent/yellow-soft`, with a Secondary Medium "Update". The banner and its button both open App update; nothing
 * downloads from here. It has no close button: it goes when the update is installed or the check is turned off.
 */
@Composable
private fun UpdateBanner(version: String, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(Radius.lg)
    Banner(
        title = stringResource(R.string.update_banner_title),
        subtitle = stringResource(R.string.update_app_version, stringResource(R.string.app_name), version),
        icon = AppIcon.Download,
        modifier = Modifier.clip(shape).clickable(role = Role.Button, onClick = onOpen),
        action = {
            AppButton(
                label = stringResource(R.string.update_banner_action),
                onClick = onOpen,
                style = ButtonStyle.Secondary,
                size = ButtonSize.Medium,
            )
        },
    )
}

/**
 * The profile row (v0.3.3, 32-you): the avatar with the name next to it and, under the name, "Signed in with Google" or
 * "Not signed in", then the round theme button at the end, 12dp after the name. Signed in, the avatar and the name open
 * Account (56dp tall, above the 48dp touch target); the theme button is outside that part and has its own touch area.
 * Without a name the avatar is left out and the name reads "You". A long name wraps to two lines (34-you-long-name) and
 * the button keeps its size, centred on the row.
 *
 * The button shows the theme in effect ([AppTheme]'s colours): the sun while Dark is on, the moon while Light is on. It
 * opens the Theme sheet and is read as "Theme" with the [theme] chosen there.
 */
@Composable
private fun Profile(
    profile: YouProfile,
    signedIn: Boolean,
    theme: ThemeChoice,
    onOpenAccount: () -> Unit,
    onOpenTheme: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val open = if (signedIn) Modifier.clickable(role = Role.Button, onClick = onOpenAccount) else Modifier
        Row(
            modifier = Modifier.weight(1f).then(open).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Space.s16),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val name = profile.name
            if (name != null) {
                Avatar(
                    initial = name.take(1).uppercase(),
                    color = profile.avatarColor,
                    size = ProfileAvatarSize,
                    // The Google picture while signed in (35-you-picture); the initial otherwise (33, 38).
                    photo = if (signedIn) LocalSelfPhoto.current else null,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s0)) {
                AppText(
                    text = name ?: stringResource(R.string.you_profile_no_name),
                    style = AppTheme.type.headingL,
                    color = AppTheme.colors.textPrimary,
                    maxLines = PROFILE_NAME_LINES,
                )
                AppText(
                    text = stringResource(
                        if (signedIn) R.string.you_profile_signed_in else R.string.you_profile_signed_out,
                    ),
                    style = AppTheme.type.caption,
                    color = AppTheme.colors.textSecondary,
                )
            }
        }
        ThemeButton(darkOn = AppTheme.colors.isDark, chosen = stringResource(theme.label), onClick = onOpenTheme)
    }
}

/** At most this many lines of the name; a longer one ends in an ellipsis, so the button and the row keep their place. */
private const val PROFILE_NAME_LINES = 2

/**
 * The three rows under TRACKING, 8dp apart: SMS auto-tracking (the row opens Accounts and cards, its switch turns
 * tracking on or off), Automatic reminders (the whole row is the switch) and the tracking start date.
 */
@Composable
private fun TrackingSection(state: YouUiState, onEvent: (YouEvent) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
        val smsTitle = stringResource(R.string.you_sms_tracking_title)
        SettingRow(
            title = smsTitle,
            subtitle = pluralStringResource(
                R.plurals.you_sms_tracking_subtitle,
                state.trackedAccountCount,
                state.trackedAccountCount,
            ),
            icon = AppIcon.Mail,
            onClick = { onEvent(YouEvent.OpenAccountsAndCards) },
            trailing = {
                AppSwitch(
                    checked = state.smsTrackingOn,
                    onCheckedChange = { onEvent(YouEvent.SetSmsTracking(it)) },
                    contentDescription = smsTitle,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.you_reminders_title),
            subtitle = pluralStringResource(
                R.plurals.you_reminders_subtitle,
                state.reminderDaysBefore,
                state.reminderDaysBefore,
            ),
            icon = AppIcon.Clock,
            checked = state.remindersOn,
            onCheckedChange = { onEvent(YouEvent.SetReminders(it)) },
            trailing = { AppSwitch(checked = state.remindersOn, onCheckedChange = null) },
        )
        SurfaceCard {
            InfoRow(
                title = stringResource(R.string.you_start_date_title),
                subtitle = state.trackingStartDate?.let { formatDate(it) }
                    ?: stringResource(R.string.you_start_date_not_set),
                icon = AppIcon.Calendar,
                onClick = { onEvent(YouEvent.OpenTrackingStartDate) },
            )
        }
    }
}

/**
 * The FAMILY row's subtitle (04-you/00 and 06): "Share a monthly total with your partner", "Home · Arjun and Meera",
 * "Home · waiting for your partner" or "Home · just you".
 */
@Composable
private fun familySubtitle(family: YouFamily): String = when (family) {
    YouFamily.None -> stringResource(R.string.you_family_none)
    is YouFamily.Together -> stringResource(R.string.you_family_two, family.name, family.me, family.partner)
    is YouFamily.Waiting -> stringResource(R.string.you_family_waiting, family.name)
    is YouFamily.Alone -> stringResource(R.string.you_family_alone, family.name)
}

/** A date as the design writes it, for example "1 Nov 2026", with month names in the phone's language. */
@Composable
internal fun formatDate(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofPattern("d MMM yyyy", locale) }
    return date.format(formatter)
}
