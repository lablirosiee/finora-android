package com.example.finora.service

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.finora.data.local.ReminderPreferencesManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

class ExpenseReminderScheduler(
    context: Context
) {

    private val appContext =
        context.applicationContext

    private val workManager =
        WorkManager.getInstance(
            appContext
        )

    // ============================================================
    // SCHEDULE REMINDERS
    // ============================================================

    /**
     * Schedules Finora's local expense-reminder worker.
     *
     * The same worker handles:
     *
     * 1. Daily expense logging reminders
     * 2. 3-day inactivity reminders
     *
     * forceReschedule = false
     *      Used during normal app startup.
     *      Existing valid work is preserved using KEEP.
     *
     * forceReschedule = true
     *      Used after the user changes notification settings,
     *      reminder time, or after explicit rescheduling.
     */
    fun scheduleDailyReminder(
        forceReschedule: Boolean = false
    ) {

        val prefs =
            ReminderPreferencesManager(
                appContext
            )

        // --------------------------------------------------------
        // SHOULD REMINDER WORK EXIST?
        // --------------------------------------------------------

        val remindersEnabled =
            prefs.masterNotificationsEnabled &&
                    (
                            prefs.dailyReminderEnabled ||
                                    prefs.inactivityReminderEnabled
                            )

        if (!remindersEnabled) {

            Log.d(
                TAG,
                "Reminder work cancelled because reminders are disabled."
            )

            cancelDailyReminder()

            return
        }

        // --------------------------------------------------------
        // DETERMINE NEXT REMINDER TIME
        // --------------------------------------------------------

        val now =
            Calendar.getInstance()

        val scheduledTime =
            Calendar
                .getInstance()
                .apply {

                    set(
                        Calendar.HOUR_OF_DAY,
                        prefs.getReminderHour()
                    )

                    set(
                        Calendar.MINUTE,
                        prefs.getReminderMinute()
                    )

                    set(
                        Calendar.SECOND,
                        0
                    )

                    set(
                        Calendar.MILLISECOND,
                        0
                    )

                    /*
                     * If today's configured reminder time has
                     * already passed, begin tomorrow.
                     */
                    if (
                        !after(now)
                    ) {

                        add(
                            Calendar.DAY_OF_YEAR,
                            1
                        )
                    }
                }

        val initialDelay =
            (
                    scheduledTime.timeInMillis -
                            System.currentTimeMillis()
                    )
                .coerceAtLeast(
                    0L
                )

        // --------------------------------------------------------
        // CONSTRAINTS
        //
        // Network is NOT required because ExpenseReminderWorker
        // can fall back to Room when Firestore isn't available.
        // --------------------------------------------------------

        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(
                    NetworkType.NOT_REQUIRED
                )
                .build()

        // --------------------------------------------------------
        // PERIODIC WORK
        // --------------------------------------------------------

        val reminderRequest =
            PeriodicWorkRequestBuilder<ExpenseReminderWorker>(
                REMINDER_INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setInitialDelay(
                    initialDelay,
                    TimeUnit.MILLISECONDS
                )
                .setConstraints(
                    constraints
                )
                .addTag(
                    WORK_TAG
                )
                .build()

        // --------------------------------------------------------
        // POLICY
        //
        // KEEP:
        // Do not reset the user's reminder time merely because the
        // app process started again.
        //
        // REPLACE:
        // Intentionally recreate it after the user changes the
        // reminder settings/time.
        // --------------------------------------------------------

        val workPolicy =
            if (forceReschedule) {

                ExistingPeriodicWorkPolicy.REPLACE

            } else {

                ExistingPeriodicWorkPolicy.KEEP
            }

        workManager
            .enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                workPolicy,
                reminderRequest
            )

        Log.d(
            TAG,
            "Expense reminder scheduled. " +
                    "forceReschedule=$forceReschedule, " +
                    "hour=${prefs.getReminderHour()}, " +
                    "minute=${prefs.getReminderMinute()}, " +
                    "initialDelayMs=$initialDelay"
        )
    }

    // ============================================================
    // CANCEL
    // ============================================================

    fun cancelDailyReminder() {

        workManager
            .cancelUniqueWork(
                UNIQUE_WORK_NAME
            )

        Log.d(
            TAG,
            "Expense reminder work cancelled."
        )
    }

    // ============================================================
    // RESCHEDULE
    // ============================================================

    /**
     * Use this when notification settings or the preferred
     * reminder time change.
     *
     * This intentionally REPLACES the existing schedule so the
     * new time/settings become effective immediately.
     */
    fun rescheduleAll() {

        scheduleDailyReminder(
            forceReschedule = true
        )
    }

    // ============================================================
    // CONSTANTS
    // ============================================================

    companion object {

        private const val TAG =
            "ExpenseReminderScheduler"

        private const val UNIQUE_WORK_NAME =
            "expense_daily_reminder"

        private const val WORK_TAG =
            "expense_daily_reminder"

        private const val REMINDER_INTERVAL_HOURS =
            24L
    }
}