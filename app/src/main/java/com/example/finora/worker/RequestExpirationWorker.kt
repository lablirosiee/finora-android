package com.example.finora.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.finora.data.repository.ProviderMonitoringRepository

class RequestExpirationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repository = ProviderMonitoringRepository()
        return repository.expireRequests().fold(
            onSuccess = { Result.success() },
            onFailure = { Result.retry() }
        )
    }
}
