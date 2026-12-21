package com.example.finora.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

object SyncScheduler {

    private const val WORK_NAME_PREFIX =
        "finora_financial_sync_"

    /**
     * Queue a single financial synchronization job for this user.
     *
     * If the device is offline, the job waits. Android runs SyncWorker
     * automatically when a network connection becomes available.
     */
    fun schedule(
        context: Context,
        userId: String
    ) {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {
            return
        }

        val constraints =
            Constraints.Builder()
                .setRequiredNetworkType(
                    NetworkType.CONNECTED
                )
                .build()

        val request =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(
                    constraints
                )
                .build()

        WorkManager
            .getInstance(
                context.applicationContext
            )
            .enqueueUniqueWork(
                WORK_NAME_PREFIX +
                        normalizedUserId,
                ExistingWorkPolicy.KEEP,
                request
            )
    }
}

