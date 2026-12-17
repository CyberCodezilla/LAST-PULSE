package com.cybercodezilla.lastpulse.cloud

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.cybercodezilla.lastpulse.LastPulseApp

/**
 * Constrained deferred cloud backup worker (§7.2, §16.2).
 * Enqueued as unique work; never blocks local saves or peer transfers.
 */
class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val missionId = inputData.getString(KEY_MISSION_ID) ?: return Result.failure()
        val recoveryBlob = inputData.getString(KEY_RECOVERY_BLOB) ?: ""
        val app = applicationContext as? LastPulseApp ?: return Result.failure()
        val coordinator = app.container.cloudCoordinator

        if (!coordinator.cloudPort.isConfigured) {
            return Result.success()
        }

        return when (val res = coordinator.registerAndSyncMission(missionId, recoveryBlob)) {
            is CloudCallResult.Success -> Result.success()
            is CloudCallResult.HttpError -> {
                if (res.retryable) Result.retry() else Result.failure()
            }
            is CloudCallResult.NetworkError -> Result.retry()
            is CloudCallResult.Unconfigured -> Result.success()
        }
    }

    companion object {
        const val KEY_MISSION_ID = "mission_id"
        const val KEY_RECOVERY_BLOB = "recovery_blob"

        fun enqueue(context: Context, missionId: String, recoveryBlob: String) {
            val req = OneTimeWorkRequestBuilder<CloudSyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setInputData(
                    workDataOf(
                        KEY_MISSION_ID to missionId,
                        KEY_RECOVERY_BLOB to recoveryBlob
                    )
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "lp_cloud_sync_$missionId",
                ExistingWorkPolicy.KEEP,
                req
            )
        }
    }
}
