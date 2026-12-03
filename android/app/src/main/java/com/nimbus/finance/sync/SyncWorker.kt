package com.nimbus.finance.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val manager = SyncManager.get(applicationContext)
        if (!manager.isSignedIn()) return Result.success()
        return if (manager.syncNow().isSuccess) Result.success() else Result.retry()
    }
}
