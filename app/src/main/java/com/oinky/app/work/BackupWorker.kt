package com.oinky.app.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.oinky.app.OinkyApp
import java.util.concurrent.TimeUnit

/**
 * Checks once a day whether a weekly automatic backup is due (folder chosen in Settings, last
 * backup 7+ days ago) and writes one. Failures are recorded for Settings to show.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as OinkyApp).container
        return try {
            c.backups.autoBackupIfDue()
            c.settings.setBackupError(null)
            Result.success()
        } catch (e: Exception) {
            // Usually the folder was deleted or its permission revoked; tell the user, don't retry forever.
            c.settings.setBackupError(e.message ?: e.javaClass.simpleName)
            Result.success()
        }
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "auto-backup",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
                    .build(),
            )
        }
    }
}
