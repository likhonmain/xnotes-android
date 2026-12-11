package com.xnotes.custom.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters

/**
 * WorkManager worker running periodic, expedited one-off, and delayed single-file cloud sync jobs.
 * Kept via ProGuard rules (`app/proguard-rules.pro`).
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!SyncManager.isConfigured(applicationContext)) return Result.success()
        val trigger = inputData.getString(TRIGGER)
        val singlePath = inputData.getString(SINGLE_PATH)?.takeIf { it.isNotBlank() }
        if (singlePath != null) {
            return SyncManager.syncSingleFile(applicationContext, singlePath, trigger ?: "file auto").fold(
                { Result.success() },
                { Result.success() },
            )
        }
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
        const val SINGLE_PATH = "single_path"
    }
}
