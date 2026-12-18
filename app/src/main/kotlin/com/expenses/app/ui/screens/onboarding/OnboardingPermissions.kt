package com.expenses.app.ui.screens.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** How the person answered the system's notification-access step. */
internal enum class SmsAccessResult {
    /** Notification access is on. */
    Granted,

    /** Notification access is still off. */
    Denied,

    /** Kept for compatibility with the blocked route. */
    Blocked,
}

/** True when Notification access is enabled for this app so it can read incoming bank/UPI alerts. */
internal fun Context.hasSmsAccess(): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

/**
 * True when Allow notifications should be shown: on Android 13 and later, while notifications are not allowed.
 * Older versions allow notifications without asking.
 */
internal fun Context.needsNotificationPrompt(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

/** Opens this app's page in the phone's Settings, where its permissions can be changed. */
internal fun Context.openAppSettings() {
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
}

/**
 * Opens Android's Notification access settings so the person can switch on payment notification reading, and
 * calls [onResult] once they come back.
 */
@Composable
internal fun rememberSmsAccessRequest(
    askedBefore: Boolean,
    onAnswered: () -> Unit,
    onResult: (SmsAccessResult) -> Unit,
): () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val currentOnAnswered by rememberUpdatedState(onAnswered)
    val currentOnResult by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        currentOnAnswered()
        currentOnResult(if (context.hasSmsAccess()) SmsAccessResult.Granted else SmsAccessResult.Denied)
    }
    return {
        if (context.hasSmsAccess()) {
            currentOnResult(SmsAccessResult.Granted)
        } else {
            launcher.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }
}

/**
 * Prepares the system dialog that asks to show notifications (Android 13 and later), and returns the function
 * that shows it. [onAnswered] is called once the person answered, whatever the answer: the app works either way.
 * On older versions the function calls [onAnswered] straight away.
 */
@Composable
internal fun rememberNotificationRequest(onAnswered: () -> Unit): () -> Unit {
    val currentOnAnswered by rememberUpdatedState(onAnswered)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        currentOnAnswered()
    }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            currentOnAnswered()
        }
    }
}
