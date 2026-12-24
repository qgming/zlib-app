package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.common.appText
import com.qgming.zlib.core.common.R as TextR

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.qgming.zlib.core.common.R
import com.qgming.zlib.core.common.downloadSpeedText
import com.qgming.zlib.core.database.DownloadEntity
import com.qgming.zlib.core.database.DownloadStates
import com.qgming.zlib.core.model.DownloadPhase
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
    private val speeds: DownloadSpeeds,
    private val phases: DownloadPhases,
) {
    internal constructor(
        context: Context,
        speeds: DownloadSpeeds,
    ) : this(context, speeds, DownloadPhases())
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val lifecycle = DownloadNotificationLifecycle()
    private var current: DownloadEntity? = null

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            appText(TextR.string.text_downloads),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = appText(TextR.string.text_book_download_progress_and_results)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun progress(item: DownloadEntity?): Notification = progress(
        item,
        liveUpdatesEnabled = Build.VERSION.SDK_INT >= 36 && NotificationManagerCompat.from(context).canPostPromotedNotifications(),
    )

    @Synchronized
    internal fun progress(item: DownloadEntity?, liveUpdatesEnabled: Boolean): Notification {
        val active = item?.state == DownloadStates.RESOLVING || item?.state == DownloadStates.DOWNLOADING
        val percent = item?.takeIf { it.state == DownloadStates.DOWNLOADING }?.let { downloadPercent(it.bytesWritten, it.totalBytes) }
        val builder = builder(item, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setProgress(100, percent ?: 0, percent == null)
        if (active && liveUpdatesEnabled) {
            builder
                .setRequestPromotedOngoing(true)
                .setShortCriticalText(percent?.let { "$it%" })
                .setStyle(
                    NotificationCompat.ProgressStyle()
                        .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100))
                        .setProgress(percent ?: 0)
                        .setProgressIndeterminate(percent == null),
                )
        }
        if (item != null) builder.setDeleteIntent(dismissAction(item.id))
        return builder.build()
    }

    @Synchronized
    internal fun begin(item: DownloadEntity) {
        lifecycle.begin(item.id)
        current = null
        update(item)
    }

    @Synchronized
    fun update(item: DownloadEntity) {
        if (lifecycle.taskId != item.id) return
        current = item
        refresh()
    }

    /** Service-owned heartbeat also updates a stalled transfer, independently of Room's byte step. */
    @Synchronized
    internal fun refresh() {
        val item = current ?: return
        val phaseKey = phases.phase.value?.takeIf { it.taskId == item.id }?.phase?.toString().orEmpty()
        val stateKey = if (phaseKey.isEmpty()) item.state else "${item.state}:$phaseKey"
        if (lifecycle.shouldPost(item.id, stateKey, System.nanoTime())) {
            manager.notify(NOTIFICATION_ID, progress(item))
        }
    }

    @Synchronized
    internal fun dismiss(id: String?, generation: String?) = lifecycle.dismiss(id, generation)

    @Synchronized
    internal fun finish(id: String) {
        if (lifecycle.taskId == id) {
            // Demote immediately while the service hands off to the next task or stops. A foreground
            // notification cannot be cancelled via NotificationManager; stopForeground removes it.
            if (lifecycle.shouldPost(id, "FINISHED", System.nanoTime())) {
                manager.notify(NOTIFICATION_ID, progress(null))
            }
            current = null
            lifecycle.finish(id)
        }
    }

    @Synchronized
    internal fun stop() {
        current = null
        lifecycle.taskId?.let(lifecycle::finish)
    }

    @Synchronized
    fun completed(item: DownloadEntity, bytes: Long, total: Long?) {
        finish(item.id)
        manager.notify(
            COMPLETED_ID,
            builder(item.copy(state = "COMPLETED", bytesWritten = bytes, totalBytes = total), true)
                .setOngoing(false)
                .setAutoCancel(true)
                .setProgress(0, 0, false)
                .build(),
        )
    }

    @Synchronized
    fun failed(item: DownloadEntity, code: String) {
        finish(item.id)
        manager.notify(
            COMPLETED_ID,
            builder(item, true)
                .setOngoing(false)
                .setAutoCancel(true)
                .setContentText(appText(TextR.string.text_download_failed, label(code)))
                .build(),
        )
    }

    private fun builder(item: DownloadEntity?, completed: Boolean): NotificationCompat.Builder {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(item?.title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.zlib_download_title))
            .setContentText(
                item?.let {
                    if (completed) appText(TextR.string.text_download_complete) else progressText(it)
                } ?: appText(TextR.string.text_preparing_download),
            )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        launchIntent()?.let { builder.setContentIntent(it) }
        if (item != null && !completed) {
            builder.addAction(0, appText(TextR.string.text_pause), action(DownloadServiceActions.PAUSE, item.id, 1))
            builder.addAction(0, appText(TextR.string.text_cancel), action(DownloadServiceActions.CANCEL, item.id, 2))
        }
        return builder
    }

    private fun dismissAction(id: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, DownloadNotificationDismissReceiver::class.java)
            .setAction(ACTION_DISMISS)
            .setData(android.net.Uri.Builder().scheme("zlib-download").authority("notification").appendPath(lifecycle.generation.toString()).build())
            .putExtra(DownloadServiceActions.EXTRA_ID, id)
            .putExtra(EXTRA_GENERATION, lifecycle.generation),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(action: String, id: String, offset: Int): PendingIntent {
        val intent = Intent(context, DownloadService::class.java)
            .setAction(action)
            .putExtra(DownloadServiceActions.EXTRA_ID, id)
        return PendingIntent.getService(
            context,
            id.hashCode() + offset,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun launchIntent(): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        intent.putExtra(DownloadNavigation.EXTRA_DESTINATION, DownloadNavigation.DOWNLOADS)
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun progressText(item: DownloadEntity): String {
        val livePhase = phases.phase.value?.takeIf { it.taskId == item.id }?.phase
        if (item.state == DownloadStates.RESOLVING) {
            return livePhase?.notificationText() ?: appText(TextR.string.text_resolving_url)
        }
        if (item.state == DownloadStates.QUEUED) {
            return livePhase?.notificationText() ?: appText(TextR.string.text_waiting_to_retry_download)
        }
        val speed = speeds.speed.value?.takeIf { it.taskId == item.id }?.bytesPerSecond ?: 0L
        val status = appText(TextR.string.text_downloading_with_speed, downloadSpeedText(speed))
        val written = "%.1f MB".format(item.bytesWritten / 1024.0 / 1024.0)
        val total = item.totalBytes?.takeIf { it > 0 }
        val progress = if (total == null) written else "$written / %.1f MB".format(total / 1024.0 / 1024.0)
        return "$status · $progress"
    }

    private fun DownloadPhase.notificationText(): String = when (this) {
        is DownloadPhase.Resolving -> if (host.isNullOrBlank()) {
            appText(TextR.string.text_download_resolving_link)
        } else {
            appText(TextR.string.text_download_resolving_via_host, host)
        }
        is DownloadPhase.SwitchingSlowMirror -> appText(TextR.string.text_download_switching_slow_mirror)
        is DownloadPhase.SwitchingUnavailableMirror -> appText(TextR.string.text_download_switching_unavailable_mirror)
        is DownloadPhase.ResolvingAfterSwitch -> appText(TextR.string.text_download_resolving_after_switch, host)
        is DownloadPhase.Retrying -> appText(TextR.string.text_download_retrying_in, delaySeconds, attempt, maxAttempts)
        DownloadPhase.SwitchingAccount -> appText(TextR.string.text_download_switching_account)
        DownloadPhase.VerifyingSession -> appText(TextR.string.text_download_verifying_session)
    }

    private fun label(code: String): String = when (code) {
        "quota" -> appText(TextR.string.text_daily_download_quota_exhausted)
        "session" -> appText(TextR.string.text_session_expired)
        "domain" -> appText(TextR.string.text_domain_blocked)
        "network" -> appText(TextR.string.text_network_error)
        "storage" -> appText(TextR.string.text_write_failed)
        "storage_permission" -> appText(TextR.string.text_cannot_access_the_download_folder_grant_access_again)
        "range" -> appText(TextR.string.text_the_resume_position_is_invalid_retry_the_download)
        "invalid" -> appText(TextR.string.text_file_verification_failed_please_retry)
        "incomplete" -> appText(TextR.string.text_download_incomplete_progress_is_saved)
        "http_404" -> appText(TextR.string.text_file_not_found)
        else -> appText(TextR.string.text_please_retry)
    }

    companion object {
        const val CHANNEL_ID = "zlib_downloads"
        const val NOTIFICATION_ID = 1001
        const val COMPLETED_ID = 1002
        internal const val ACTION_DISMISS = "com.qgming.zlib.download.NOTIFICATION_DISMISSED"
        internal const val EXTRA_GENERATION = "notification_generation"
    }
}
