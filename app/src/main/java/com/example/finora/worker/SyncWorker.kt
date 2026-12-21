package com.example.finora.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.remote.FirebaseAllowanceService
import com.example.finora.data.remote.FirebaseExpenseService
import com.example.finora.data.repository.AllowanceRepository
import com.example.finora.data.repository.ExpenseRepository
import com.example.finora.data.repository.NotificationRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(
    appContext,
    workerParams
) {

    override suspend fun doWork(): Result {

        val userId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        /*
         * A sync worker must never upload data when no Firebase account
         * is currently authenticated.
         */
        if (userId.isNullOrBlank()) {
            return Result.success()
        }

        val database =
            AppDatabase.getDatabase(
                applicationContext
            )

        val expenseRepository =
            ExpenseRepository(
                dao =
                    database.expenseDao(),
                firebaseService =
                    FirebaseExpenseService(),
                notificationRepository =
                    NotificationRepository()
            )

        val allowanceRepository =
            AllowanceRepository(
                allowanceDao =
                    database.allowanceDao(),
                firebaseService =
                    FirebaseAllowanceService()
            )

        return try {

            /*
             * ExpenseRepository throws when one or more pending expense
             * mutations fail. WorkManager can therefore retry instead of
             * falsely treating an incomplete synchronization as success.
             */
            expenseRepository.syncExpenses(
                userId
            )

            allowanceRepository
                .syncUnsyncedAllowances()

            Result.success()

        } catch (cancellation: CancellationException) {

            /*
             * Coroutine cancellation is not an ordinary network failure.
             */
            throw cancellation

        } catch (exception: Exception) {

            Result.retry()
        }
    }
}

