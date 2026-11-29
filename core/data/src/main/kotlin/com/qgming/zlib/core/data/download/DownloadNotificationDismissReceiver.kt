package com.qgming.zlib.core.data.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** A notification dismissal affects visibility only; it never stops or restarts the download. */
@AndroidEntryPoint
class DownloadNotificationDismissReceiver : BroadcastReceiver() {
    @Inject lateinit var notifications: DownloadNotifications

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadNotifications.ACTION_DISMISS) return
        notifications.dismiss(
            intent.getStringExtra(DownloadServiceActions.EXTRA_ID),
            intent.getStringExtra(DownloadNotifications.EXTRA_GENERATION),
        )
    }
}
