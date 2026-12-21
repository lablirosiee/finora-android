package com.example.finora

import android.app.Application
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.finora.service.ExpenseReminderScheduler
import com.example.finora.worker.RequestExpirationWorker
import java.util.concurrent.TimeUnit

class FinoraApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        setupWorkManager()
        setupExpenseReminders()
    }

    private fun setupExpenseReminders() {
        val scheduler = ExpenseReminderScheduler(this)
        scheduler.scheduleDailyReminder()
    }

    private fun setupWorkManager() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val expirationWorkRequest = PeriodicWorkRequestBuilder<RequestExpirationWorker>(
            1, TimeUnit.DAYS
        )
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "RequestExpirationWork",
            androidx.work.ExistingPeriodicWorkPolicy.KEEP,
            expirationWorkRequest
        )
    }
}
