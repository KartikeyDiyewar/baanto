package com.expenses.app.update

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import com.expenses.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * v0.3.3 App update, review of batch 2: "ready to install" is a new notification of its own, never an update of the
 * download's bar (which Android may drop), and one update notification shows at a time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UpdateNotificationsTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val manager = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val release = ReleaseInfo("com.baanto.app", 7, "0.3.4", 4_200_000, listOf("Faster"))
    private val id = UpdateNotifications.NOTIFICATION_ID

    @Before fun allowNotifications() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun title(tag: String): String? =
        manager.getNotification(tag, id)?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()

    @Test fun readyToInstallTakesThePlaceOfTheBarUnderItsOwnTag() {
        UpdateNotifications.postDownloading(app, UpdateNotifications.downloading(app, release, release.size, release.size, null))
        assertNotNull(manager.getNotification(UpdateNotifications.TAG, id))

        UpdateNotifications.postReady(app, release)

        assertNull("the bar is cancelled", manager.getNotification(UpdateNotifications.TAG, id))
        assertEquals(app.getString(R.string.update_notify_ready_title, app.getString(R.string.app_name), "0.3.4"), title(UpdateNotifications.READY_TAG))
        assertEquals(1, manager.size())
    }

    @Test fun aNewerNoticeTakesThePlaceOfReadyToInstall() {
        UpdateNotifications.postReady(app, release)
        UpdateNotifications.postAvailable(app, release.copy(versionCode = 8, versionName = "0.3.5"))

        assertNull(manager.getNotification(UpdateNotifications.READY_TAG, id))
        assertEquals(app.getString(R.string.update_notify_available_title, app.getString(R.string.app_name), "0.3.5"), title(UpdateNotifications.TAG))
        assertEquals(1, manager.size())
    }

    @Test fun cancelRemovesBoth() {
        UpdateNotifications.postDownloading(app, UpdateNotifications.downloading(app, release, 0, release.size, null))
        UpdateNotifications.cancel(app)
        assertEquals(0, manager.size())

        UpdateNotifications.postReady(app, release)
        UpdateNotifications.cancel(app)
        assertEquals(0, manager.size())
    }
}
