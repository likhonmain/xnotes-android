package com.xnotes.custom.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import com.xnotes.R

/** Ongoing progress notification and error notification for background cloud sync. */
object SyncNotifications {
    private const val PROGRESS_CHANNEL = "cloud_sync"
    private const val ERROR_CHANNEL = "cloud_sync_errors"
    const val PROGRESS_ID = 4711
    private const val ERROR_ID = 4712

    fun progress(context: Context, done: Int, total: Int): Notification {
        ensureChannels(context)
        val statusText = if (total > 0) {
            context.getString(R.string.sync_syncing_progress, done, total)
        } else {
            context.getString(R.string.sync_listing_files)
        }
        return NotificationCompat.Builder(context, PROGRESS_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(context.getString(R.string.sync_notification_title))
            .setContentText(statusText)
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openApp(context))
            .build()
    }

    /** Android 14+ (targetSdk 36) requires explicit `FOREGROUND_SERVICE_TYPE_DATA_SYNC`. */
    fun foregroundInfo(context: Context, done: Int = 0, total: Int = 0): ForegroundInfo {
        val notification = progress(context, done, total)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_ID, notification)
        }
    }

    fun showProgress(context: Context, done: Int, total: Int) =
        notify(context, PROGRESS_ID, progress(context, done, total))

    fun finish(context: Context, error: String?) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(PROGRESS_ID)
        if (error == null) {
            nm.cancel(ERROR_ID)
            return
        }
        ensureChannels(context)
        notify(
            context,
            ERROR_ID,
            NotificationCompat.Builder(context, ERROR_CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(context.getString(R.string.sync_error_notification_title))
                .setContentText(error)
                .setStyle(NotificationCompat.BigTextStyle().bigText(error))
                .setAutoCancel(true)
                .setContentIntent(openApp(context))
                .build(),
        )
    }

    private fun notify(context: Context, id: Int, notification: Notification) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.notify(id, notification) }
    }

    private fun openApp(context: Context): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(
                context,
                0,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

    private fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(PROGRESS_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    PROGRESS_CHANNEL,
                    context.getString(R.string.sync_notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { setShowBadge(false) },
            )
        }
        if (nm.getNotificationChannel(ERROR_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    ERROR_CHANNEL,
                    context.getString(R.string.sync_error_channel),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }
}
