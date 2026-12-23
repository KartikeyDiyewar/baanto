package com.expenses.app.ui.screens.you

import androidx.compose.runtime.Immutable
import com.expenses.app.data.settings.ThemeChoice
import com.expenses.app.ui.components.AvatarColor
import java.time.LocalDate

/**
 * Everything the You tab shows: who the person is and whether they are signed in, how tracking is set up, what has
 * been read on this phone, and the family. PRIVACY holds What we've read and See the code; MORE always holds Import
 * from Splitwise; Plus is left out (docs/product.md).
 *
 * @param profile the person's name and avatar at the top.
 * @param signedIn true when this phone is signed in: the line under the name reads "Signed in with Google" and opens
 * Account (04-you/00). False: it reads "Not signed in" and the "Sign in with Google" card follows (04-you/06).
 * @param smsTrackingOn whether payments are read from bank SMS. Shown by the switch on the "SMS auto-tracking" row.
 * @param trackedAccountCount how many accounts and cards are being tracked, for example 4.
 * @param remindersOn whether the app reminds the person before a card bill is due (docs/card-bills.md 2.7).
 * @param reminderDaysBefore how many days before the due date the reminders go out, for example 3.
 * @param trackingStartDate the first day whose SMS are read, or null when SMS were never read.
 * @param messagesRead how many bank messages have been used on this phone, for example 214.
 * @param messagesSent how many of them were sent off this phone. Always 0; shown so the person can see it.
 * @param family the family on this phone, for the row under FAMILY (docs/family.md 1.1).
 * @param customCategoryCount how many categories of their own the person made, for the Categories row under MORE
 * ("9 built in · 2 of your own", v0.3.3 26).
 * @param update the App version row under MORE and the update banner at the top (v0.3.3 57 to 59), or null in a build
 * that does not check for updates (no row, no banner).
 * @param theme the theme the person chose in the Theme sheet (v0.3.3 85, 86, 157): Light, Dark or Match the phone
 * ([ThemeChoice.SYSTEM], the choice after the update and on a new install). The sheet ticks it and the round button
 * names it to screen readers.
 * @param themeSheetOpen true while the Theme sheet the round button opens is over You.
 * @param lent what the first row under MORE, "Lent to friends", says (design/spec/screens/04-you 24).
 */
@Immutable
data class YouUiState(
    val profile: YouProfile,
    val signedIn: Boolean,
    val smsTrackingOn: Boolean,
    val trackedAccountCount: Int,
    val remindersOn: Boolean,
    val reminderDaysBefore: Int,
    val trackingStartDate: LocalDate?,
    val messagesRead: Int,
    val messagesSent: Int,
    val family: YouFamily = YouFamily.None,
    val customCategoryCount: Int = 0,
    val update: YouUpdate? = null,
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val themeSheetOpen: Boolean = false,
    val lent: YouLent = YouLent.NoneYet,
)

/** What "Lent to friends" under MORE says under its title (design/spec/screens/04-you 24). The row is always there. */
@Immutable
sealed interface YouLent {
    /** Nothing was ever lent: "Money you lent, and who paid it back". */
    data object NoneYet : YouLent

    /** Loans exist and everyone has paid back: "Nothing still to come back". */
    data object NothingOut : YouLent

    /** "₹7,000 still to come back". */
    data class StillOut(val amountMinor: Long) : YouLent
}

/**
 * The app's version and its update, as You shows them (v0.3.3 57 to 59).
 *
 * @param installedName the installed version, "0.3.3".
 * @param newVersion the newer version found, "0.3.4", or null when up to date: with one, the banner "Update available"
 * shows at the top of You and the row reads "0.3.3 · 0.3.4 is ready".
 * @param checksOn "Check for updates": off (and nothing found), the row reads "0.3.3 · Not checking for updates".
 * @param checked false while no check has had an answer: the row reads "0.3.3 · Not checked yet", not "Up to date".
 */
@Immutable
data class YouUpdate(val installedName: String, val newVersion: String?, val checksOn: Boolean, val checked: Boolean = true)

/** The family as the FAMILY row on You says it. */
@Immutable
sealed interface YouFamily {
    /** No family on this phone: "Share a monthly total with your partner"; the row opens Set up Family. */
    data object None : YouFamily

    /** An invite is out: "Home · waiting for your partner"; the row opens Family settings. */
    data class Waiting(val name: String) : YouFamily

    /** Nobody else and no invite: "Home · just you". */
    data class Alone(val name: String) : YouFamily

    /** The person and the partner: "Home · Arjun and Meera". */
    data class Together(val name: String, val me: String, val partner: String) : YouFamily
}

/**
 * The person shown at the top of the You tab.
 *
 * @param name the name as the person entered it, for example "Arjun", or null when they gave none.
 * @param avatarColor the colour of the avatar circle.
 */
@Immutable
data class YouProfile(
    val name: String?,
    val avatarColor: AvatarColor,
)

/** Everything the person can tap on the You tab. */
sealed interface YouEvent {
    /** The name at the top was tapped while signed in: open Account. */
    data object OpenAccount : YouEvent

    /** The "Sign in with Google" card was tapped (signed out): open Sign in. */
    data object SignIn : YouEvent

    /** The "SMS auto-tracking" row was tapped (not its switch): open Accounts and cards. */
    data object OpenAccountsAndCards : YouEvent

    /**
     * The switch on the "SMS auto-tracking" row was flipped.
     *
     * @param on the new state: true to read bank SMS (which may first ask for SMS access), false to stop.
     */
    data class SetSmsTracking(val on: Boolean) : YouEvent

    /**
     * The "Automatic reminders" row was tapped, which flips its switch.
     *
     * @param on the new state: true to send reminders before card bills are due.
     */
    data class SetReminders(val on: Boolean) : YouEvent

    /** The "Tracking start date" row was tapped: open Tracking start date. */
    data object OpenTrackingStartDate : YouEvent

    /** The "What we've read" row was tapped: open What we've read. */
    data object OpenWhatWeRead : YouEvent

    /** The "See the code" row under PRIVACY was tapped: open the public repository in the browser. */
    data object OpenSourceCode : YouEvent

    /** The "Privacy policy" row under PRIVACY was tapped: open the policy in the browser. */
    data object OpenPrivacyPolicy : YouEvent

    /**
     * The "Lent to friends" row under MORE was tapped: open the Lent screen (design/spec/screens/04-you 24;
     * 03-getting-paid-back 33).
     */
    data object OpenLent : YouEvent

    /** The "Categories" row under MORE was tapped: open Categories (v0.3.3 27). */
    data object OpenCategories : YouEvent

    /** The update banner, its Update button or the "App version" row under MORE: open App update (v0.3.3 60). */
    data object OpenAppUpdate : YouEvent

    /** The "Import from Splitwise" row under MORE was tapped: open Import from Splitwise (Sign in first if needed). */
    data object OpenImport : YouEvent

    /** The "Family" row: Set up Family without a family, Family settings with one (Sign in first if needed). */
    data object OpenFamily : YouEvent

    /** The round theme button at the end of the profile row was tapped: open the Theme sheet (v0.3.3 85). */
    data object OpenTheme : YouEvent

    /**
     * A choice in the Theme sheet was tapped (v0.3.3 85, 86, 157): it applies at once, is kept, and the sheet closes.
     *
     * @param choice Light, Dark, or [ThemeChoice.SYSTEM] for Match the phone.
     */
    data class ChooseTheme(val choice: ThemeChoice) : YouEvent

    /** The Theme sheet was closed without a new choice: a tap on the scrim or the chosen line, a drag down, or Back. */
    data object CloseTheme : YouEvent
}
