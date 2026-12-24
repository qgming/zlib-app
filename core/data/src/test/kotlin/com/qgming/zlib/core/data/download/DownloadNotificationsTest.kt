package com.qgming.zlib.core.data.download

import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import com.qgming.zlib.core.database.DownloadEntity
import com.qgming.zlib.core.database.DownloadStates
import com.qgming.zlib.core.model.DownloadPhase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadNotificationsTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val speeds = DownloadSpeeds()
    private val notifications by lazy { DownloadNotifications(context, speeds).apply { ensureChannel() } }
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val item = DownloadEntity(
        id = "7:abc", bookId = "7", hash = "abc", title = "Example book", authors = "Author",
        extension = "epub", coverUrl = "", fileName = "book.epub", state = DownloadStates.DOWNLOADING,
        bytesWritten = 35, totalBytes = 100, error = null, createdAt = 1, updatedAt = 2,
    )

    @Test
    fun `older devices keep standard foreground progress and pause cancel controls`() {
        val notification = notifications.progress(item)
        assertFalse(NotificationCompat.isRequestPromotedOngoing(notification))
        assertEquals("Example book", notification.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals(35, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(100, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(DownloadNotifications.CHANNEL_ID).importance)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(listOf(DownloadServiceActions.PAUSE, DownloadServiceActions.CANCEL), notification.actions.map {
            shadowOf(it.actionIntent).savedIntent.action
        })
        notification.actions.forEach {
            assertEquals(item.id, shadowOf(it.actionIntent).savedIntent.getStringExtra(DownloadServiceActions.EXTRA_ID))
            assertTrue(it.actionIntent.isImmutable)
        }
        val unknown = notifications.progress(item.copy(totalBytes = null))
        assertTrue(unknown.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
    }

    @Test
    @Config(sdk = [36])
    @Suppress("DEPRECATION") // Inspect that no custom RemoteViews were installed.
    fun `supported downloads request standard live progress with percentage chip`() {
        val notification = notifications.progress(item, liveUpdatesEnabled = true)
        assertTrue(NotificationCompat.isRequestPromotedOngoing(notification))
        // Robolectric's Android 16 image predates the current eligibility rules: its
        // hasPromotableCharacteristics requires colorized=true, which current docs forbid.
        // Verify the documented fields directly; actual promotion belongs to System UI.
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(0, notification.flags and Notification.FLAG_GROUP_SUMMARY)
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_COLORIZED))
        assertEquals(item.title, notification.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals("35%", notification.shortCriticalText)
        assertEquals("android.app.Notification\$ProgressStyle", notification.extras.getString(Notification.EXTRA_TEMPLATE))
        assertEquals(35, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertNull(notification.contentView)
        assertNull(notification.group)
        assertEquals(2, notification.actions.size)

        val fallback = notifications.progress(item, liveUpdatesEnabled = false)
        assertFalse(NotificationCompat.isRequestPromotedOngoing(fallback))
        assertNull(fallback.shortCriticalText)
        assertEquals(35, fallback.extras.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test
    @Config(sdk = [36])
    fun `unknown size and resolving have no invented percentage while retry waits are ordinary`() {
        listOf(item.copy(totalBytes = null), item.copy(state = DownloadStates.RESOLVING)).forEach { active ->
            val notification = notifications.progress(active, liveUpdatesEnabled = true)
            assertTrue(NotificationCompat.isRequestPromotedOngoing(notification))
            assertNull(notification.shortCriticalText)
            assertTrue(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        }
        val waiting = notifications.progress(item.copy(state = DownloadStates.QUEUED), liveUpdatesEnabled = true)
        assertFalse(NotificationCompat.isRequestPromotedOngoing(waiting))
        assertTrue(waiting.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("等待重试"))
        assertFalse(NotificationCompat.isRequestPromotedOngoing(notifications.progress(null, liveUpdatesEnabled = true)))
    }

    @Test
    fun `notification text shares live speed and clears stale speed for another task`() = runTest {
        val transfer = launch {
            speeds.measure(item.id, { testScheduler.currentTime * 1_000_000 }) { copied ->
                copied(1_536 * 1024)
                awaitCancellation()
            }
        }
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        val text = notifications.progress(item).extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text.contains("1.5\u00a0MB/s"), text)
        val otherText = notifications.progress(item.copy(id = "other")).extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(otherText.contains("0.0\u00a0KB/s"), otherText)
        transfer.cancelAndJoin()
        val stopped = notifications.progress(item).extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(stopped.contains("0.0\u00a0KB/s"), stopped)
    }

    @Test
    fun `user dismissal prevents reposts across retry and old delete intents cannot hide the next run`() {
        notifications.begin(item)
        val deletion = shadowOf(assertNotNull(shadowOf(manager).getNotification(DownloadNotifications.NOTIFICATION_ID).deleteIntent)).savedIntent
        manager.cancel(DownloadNotifications.NOTIFICATION_ID)
        notifications.dismiss(deletion.getStringExtra(DownloadServiceActions.EXTRA_ID), deletion.getStringExtra(DownloadNotifications.EXTRA_GENERATION))
        notifications.update(item.copy(state = DownloadStates.QUEUED))
        notifications.update(item.copy(state = DownloadStates.RESOLVING))
        notifications.refresh()
        notifications.finish(item.id)
        assertNull(shadowOf(manager).getNotification(DownloadNotifications.NOTIFICATION_ID))

        notifications.begin(item.copy(state = DownloadStates.RESOLVING))
        notifications.dismiss(deletion.getStringExtra(DownloadServiceActions.EXTRA_ID), deletion.getStringExtra(DownloadNotifications.EXTRA_GENERATION))
        notifications.update(item)
        assertEquals(35, shadowOf(manager).getNotification(DownloadNotifications.NOTIFICATION_ID).extras.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test
    fun `completion failure and service stop cannot leave an updating live activity`() {
        notifications.begin(item)
        notifications.completed(item, 100, 100)
        val completed = assertNotNull(shadowOf(manager).getNotification(DownloadNotifications.COMPLETED_ID))
        assertEquals(0, completed.flags and Notification.FLAG_ONGOING_EVENT)
        assertFalse(NotificationCompat.isRequestPromotedOngoing(completed))
        assertTrue(completed.flags and Notification.FLAG_AUTO_CANCEL != 0)
        notifications.refresh()
        assertFalse(NotificationCompat.isRequestPromotedOngoing(shadowOf(manager).getNotification(DownloadNotifications.NOTIFICATION_ID)))

        notifications.begin(item)
        notifications.failed(item, DownloadCodes.NETWORK)
        val failed = assertNotNull(shadowOf(manager).getNotification(DownloadNotifications.COMPLETED_ID))
        assertEquals(0, failed.flags and Notification.FLAG_ONGOING_EVENT)
        assertTrue(failed.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("下载失败"))
        notifications.begin(item)
        notifications.stop()
        manager.cancel(DownloadNotifications.NOTIFICATION_ID) // Service.stopForeground removes it.
        notifications.refresh()
        notifications.update(item.copy(state = DownloadStates.RESOLVING))
        assertNull(shadowOf(manager).getNotification(DownloadNotifications.NOTIFICATION_ID))
    }

    @Test
    fun `live phase updates notification text immediately across mirror switch and re-resolve`() {
        val phases = DownloadPhases()
        val tracked = DownloadNotifications(context, speeds, phases).apply { ensureChannel() }
        val resolving = item.copy(state = DownloadStates.RESOLVING)
        phases.set(item.id, DownloadPhase.SwitchingSlowMirror("zlib.bz"))
        tracked.begin(resolving)
        val switchingText = shadowOf(manager).getNotification(DownloadNotifications.NOTIFICATION_ID)
            .extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(switchingText.contains("切换"), switchingText)

        phases.set(item.id, DownloadPhase.ResolvingAfterSwitch("zlib.re", slowFallback = true))
        tracked.update(resolving)
        val reResolvingText = shadowOf(manager).getNotification(DownloadNotifications.NOTIFICATION_ID)
            .extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(reResolvingText.contains("zlib.re"), reResolvingText)

        phases.clear(item.id)
        val fallback = tracked.progress(resolving).extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(fallback.contains("解析"), fallback)
    }
}
