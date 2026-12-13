package com.example.scannermemelc

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val Context.scannerCache get() = File(noBackupFilesDir, "tickets.zip")
internal val Context.scannerServer get() =
    getSharedPreferences("scanner", Context.MODE_PRIVATE).getString("server", null) ?: DEFAULT_SERVER

class ScanUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Open only the active server's queue. No identity data is passed through WorkManager.
        val api = FestivalApi(applicationContext.scannerServer, applicationContext.scannerCache)
        if (!validServer(api.server) || api.pendingCount == 0) return@withContext Result.success()
        api.flushPending { applicationContext.scannerServer == api.server }
        if (api.pendingCount == 0 && applicationContext.scannerServer == api.server) {
            Result.success()
        } else {
            Result.retry()
        }
    }

    companion object {
        fun schedule(context: Context) {
            // A private scanner LAN may have no validated internet connection.
            val work = OneTimeWorkRequestBuilder<ScanUploadWorker>()
                .setInitialDelay(15, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("gate-scan-upload", ExistingWorkPolicy.KEEP, work)
        }
    }
}
