package com.tetherlut.app.drive

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.tetherlut.app.TetherApp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/** Chạy đồng bộ Drive nền: việc một lần "drive-sync" khi còn việc chờ; định kỳ 24 h "drive-cleanup" dọn rồi đồng bộ. */
class DriveSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as TetherApp
        return try {
            app.repository.load()
            val sync = app.driveSync
            if (inputData.getBoolean(KEY_CLEANUP, false)) sync.cleanup()
            when (sync.runOnce()) {
                is SyncOutcome.Paused -> Result.success()
                else -> if (sync.hasPending()) Result.retry() else Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            app.log("Drive: worker lỗi: ${e.javaClass.simpleName}")
            Result.success()
        }
    }

    companion object {
        private const val KEY_CLEANUP = "cleanup"
        private const val SYNC_NAME = "drive-sync"
        private const val CLEANUP_NAME = "drive-cleanup"

        private fun connected() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun enqueueSync(context: Context) {
            try {
                val req = OneTimeWorkRequestBuilder<DriveSyncWorker>().setConstraints(connected()).build()
                WorkManager.getInstance(context).enqueueUniqueWork(SYNC_NAME, ExistingWorkPolicy.KEEP, req)
            } catch (e: Exception) {
                // WorkManager unavailable: the in-process engine still retries on the next trigger.
            }
        }

        fun schedulePeriodicCleanup(context: Context) {
            try {
                val req = PeriodicWorkRequestBuilder<DriveSyncWorker>(24, TimeUnit.HOURS)
                    .setConstraints(connected())
                    .setInputData(workDataOf(KEY_CLEANUP to true))
                    .build()
                WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(CLEANUP_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
            } catch (e: Exception) {
                // see above
            }
        }
    }
}
