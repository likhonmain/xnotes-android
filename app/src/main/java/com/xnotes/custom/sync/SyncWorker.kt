package com.xnotes.custom.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters

/**
 * WorkManager worker running periodic and expedited one-off cloud sync jobs in the background.
 * Kept via ProGuard rules (`app/proguard-rules.pro`).
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!SyncManager.isConfigured(applicationContext)) return Result.success()
        val trigger = inputData.getString(TRIGGER)
        if (trigger == null && SyncManager.isRunning) return Result.success()
        return SyncManager.syncNow(applicationContext, trigger ?: "automatic").fold(
            { Result.success() },
            { if (trigger == null) Result.retry() else Result.success() },
        )
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        SyncManager.foregroundInfo(applicationContext)

    companion object {
        const val TRIGGER = "trigger"
    }
}
