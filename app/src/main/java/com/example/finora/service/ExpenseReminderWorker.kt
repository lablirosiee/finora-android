package com.example.finora.service

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.local.ExpenseDao
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.utils.NotificationHelper
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await
import java.util.Calendar
import java.util.concurrent.TimeUnit

class ExpenseReminderWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(
    context,
    workerParams
) {

    private val firestore =
        FirebaseFirestore.getInstance()

    // ============================================================
    // WORK
    // ============================================================

    override suspend fun doWork(): Result {

        return try {

            val prefs =
                ReminderPreferencesManager(
                    applicationContext
                )

            // ====================================================
            // MASTER / REMINDER SETTINGS
            // ====================================================

            if (
                !prefs.masterNotificationsEnabled
            ) {

                Log.d(
                    TAG,
                    "Skipped: master notifications disabled."
                )

                return Result.success()
            }

            if (
                !prefs.dailyReminderEnabled &&
                !prefs.inactivityReminderEnabled
            ) {

                Log.d(
                    TAG,
                    "Skipped: reminder notifications disabled."
                )

                return Result.success()
            }

            // ====================================================
            // AUTHENTICATED USER
            //
            // Both Student and Provider use their own expenses.
            // ====================================================

            val userId =
                FirebaseAuth
                    .getInstance()
                    .currentUser
                    ?.uid
                    ?.trim()
                    ?.takeIf {
                        it.isNotBlank()
                    }
                    ?: run {

                        Log.d(
                            TAG,
                            "Skipped: no authenticated user."
                        )

                        return Result.success()
                    }

            // ====================================================
            // DATABASE / NOTIFICATION HELPER
            // ====================================================

            val database =
                AppDatabase.getDatabase(
                    applicationContext
                )

            val expenseDao =
                database.expenseDao()

            val notificationHelper =
                NotificationHelper(
                    applicationContext
                )

            val currentTime =
                System.currentTimeMillis()

            // ====================================================
            // GET CURRENT EXPENSE STATE
            // ====================================================

            val expenseState =
                try {

                    getExpenseStateFromFirestore(
                        userId = userId,
                        currentTime = currentTime
                    )

                } catch (exception: Exception) {

                    Log.w(
                        TAG,
                        "Firestore expense lookup failed. Falling back to Room.",
                        exception
                    )

                    getExpenseStateFromRoom(
                        userId = userId,
                        currentTime = currentTime,
                        expenseDao = expenseDao
                    )
                }

            // ====================================================
            // RESET OLD INACTIVITY EPISODE
            //
            // If the user recorded a new expense AFTER the previous
            // inactivity notification, the old cooldown belongs to
            // the old inactivity episode and should be cleared.
            // ====================================================

            resetInactivityCooldownIfUserBecameActive(
                prefs = prefs,
                lastExpenseTime = expenseState.lastExpenseTime
            )

            // ====================================================
            // INACTIVITY REMINDER
            //
            // Inactivity has higher priority than the normal daily
            // reminder.
            //
            // Example:
            //
            // Day 1-2 no expenses -> Daily reminder
            // Day 3+ no expenses  -> Inactivity reminder only
            // ====================================================

            val inactivityReminderDue =
                handleInactivityReminder(
                    prefs = prefs,
                    notificationHelper = notificationHelper,
                    lastExpenseTime =
                        expenseState.lastExpenseTime,
                    hasEverRecordedExpense =
                        expenseState.hasEverRecordedExpense,
                    currentTime =
                        currentTime
                )

            // ====================================================
            // DAILY REMINDER
            //
            // Do not show it when the 3-day inactivity condition
            // already applies.
            // ====================================================

            if (!inactivityReminderDue) {

                handleDailyReminder(
                    prefs = prefs,
                    notificationHelper = notificationHelper,
                    hasExpenseToday =
                        expenseState.hasExpenseToday
                )

            } else {

                Log.d(
                    TAG,
                    "Daily reminder skipped because inactivity reminder has priority."
                )
            }

            Log.d(
                TAG,
                "Worker completed. " +
                        "userId=$userId, " +
                        "hasExpenseToday=${expenseState.hasExpenseToday}, " +
                        "hasEverRecordedExpense=${expenseState.hasEverRecordedExpense}, " +
                        "lastExpenseTime=${expenseState.lastExpenseTime}, " +
                        "inactivityReminderDue=$inactivityReminderDue"
            )

            Result.success()

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Expense reminder worker failed.",
                exception
            )

            Result.retry()
        }
    }

    // ============================================================
    // FIRESTORE EXPENSE STATE
    // ============================================================

    private suspend fun getExpenseStateFromFirestore(
        userId: String,
        currentTime: Long
    ): ExpenseState {

        val startOfDayMillis =
            getStartOfDayMillis(
                currentTime
            )

        // --------------------------------------------------------
        // Has the current user recorded an expense today?
        // --------------------------------------------------------

        val todaySnapshot =
            firestore
                .collection(
                    EXPENSES_COLLECTION
                )
                .whereEqualTo(
                    FIELD_USER_ID,
                    userId
                )
                .whereGreaterThanOrEqualTo(
                    FIELD_EXPENSE_DATE,
                    Timestamp(
                        java.util.Date(
                            startOfDayMillis
                        )
                    )
                )
                .limit(1)
                .get()
                .await()

        val hasExpenseToday =
            !todaySnapshot.isEmpty

        // --------------------------------------------------------
        // Latest expense for this authenticated user
        // --------------------------------------------------------

        val latestExpenseSnapshot =
            firestore
                .collection(
                    EXPENSES_COLLECTION
                )
                .whereEqualTo(
                    FIELD_USER_ID,
                    userId
                )
                .orderBy(
                    FIELD_EXPENSE_DATE,
                    Query.Direction.DESCENDING
                )
                .limit(1)
                .get()
                .await()

        val latestExpenseDocument =
            latestExpenseSnapshot
                .documents
                .firstOrNull()

        val lastExpenseTimestamp =
            latestExpenseDocument
                ?.getTimestamp(
                    FIELD_EXPENSE_DATE
                )

        val lastExpenseTime =
            lastExpenseTimestamp
                ?.toDate()
                ?.time

        return ExpenseState(
            hasExpenseToday =
                hasExpenseToday,
            hasEverRecordedExpense =
                latestExpenseDocument != null,
            lastExpenseTime =
                lastExpenseTime
        )
    }

    // ============================================================
    // ROOM EXPENSE STATE
    // ============================================================

    private suspend fun getExpenseStateFromRoom(
        userId: String,
        currentTime: Long,
        expenseDao: ExpenseDao
    ): ExpenseState {

        val startOfDay =
            getStartOfDayMillis(
                currentTime
            )

        val endOfDay =
            getEndOfDayMillis(
                currentTime
            )

        val todayExpenseCount =
            expenseDao
                .getTodayExpenseCount(
                    userId = userId,
                    startOfDay = startOfDay,
                    endOfDay = endOfDay
                )

        val lastExpenseTime =
            expenseDao
                .getLastExpenseDate(
                    userId
                )

        return ExpenseState(
            hasExpenseToday =
                todayExpenseCount > 0,
            hasEverRecordedExpense =
                lastExpenseTime != null &&
                        lastExpenseTime > 0L,
            lastExpenseTime =
                lastExpenseTime
                    ?.takeIf {
                        it > 0L
                    }
        )
    }

    // ============================================================
    // DAILY REMINDER
    // ============================================================

    private fun handleDailyReminder(
        prefs: ReminderPreferencesManager,
        notificationHelper: NotificationHelper,
        hasExpenseToday: Boolean
    ) {

        if (
            !prefs.dailyReminderEnabled
        ) {

            Log.d(
                TAG,
                "Daily reminder disabled."
            )

            return
        }

        if (hasExpenseToday) {

            Log.d(
                TAG,
                "Daily reminder skipped: expense already recorded today."
            )

            return
        }

        Log.d(
            TAG,
            "Attempting daily expense reminder."
        )

        val wasShown =
            notificationHelper
                .showDailyReminder()

        if (wasShown) {

            Log.d(
                TAG,
                "Daily expense reminder displayed."
            )

        } else {

            Log.d(
                TAG,
                "Daily expense reminder was not displayed."
            )
        }
    }

    // ============================================================
    // INACTIVITY REMINDER
    // ============================================================

    /**
     * Returns TRUE when the user currently satisfies the 3-day
     * inactivity rule.
     *
     * This is intentionally separate from whether Android actually
     * succeeds in displaying the notification.
     *
     * When TRUE, the ordinary daily reminder should not also fire.
     */
    private fun handleInactivityReminder(
        prefs: ReminderPreferencesManager,
        notificationHelper: NotificationHelper,
        lastExpenseTime: Long?,
        hasEverRecordedExpense: Boolean,
        currentTime: Long
    ): Boolean {

        if (
            !prefs.inactivityReminderEnabled
        ) {

            return false
        }

        // --------------------------------------------------------
        // USER HAS NEVER RECORDED AN EXPENSE
        //
        // Daily reminder handles first-time users.
        // --------------------------------------------------------

        if (!hasEverRecordedExpense) {

            Log.d(
                TAG,
                "No previous expenses found. Daily reminder handles this case."
            )

            return false
        }

        // --------------------------------------------------------
        // VALIDATE LATEST EXPENSE DATE
        // --------------------------------------------------------

        val validLastExpenseTime =
            lastExpenseTime
                ?: run {

                    Log.w(
                        TAG,
                        "Inactivity reminder skipped because last expense time is unavailable."
                    )

                    return false
                }

        if (
            validLastExpenseTime >
            currentTime
        ) {

            Log.w(
                TAG,
                "Last expense date is in the future. Skipping inactivity reminder."
            )

            return false
        }

        // --------------------------------------------------------
        // CALENDAR-DAY DIFFERENCE
        //
        // Example:
        //
        // Last expense: Sept 10
        // Sept 11 = 1 day
        // Sept 12 = 2 days
        // Sept 13 = 3 days -> inactivity condition reached
        //
        // This avoids waiting for a strict 72-hour boundary when
        // the worker itself only runs around the reminder time.
        // --------------------------------------------------------

        val daysSinceLastExpense =
            getCalendarDayDifference(
                earlierTime = validLastExpenseTime,
                laterTime = currentTime
            )

        if (
            daysSinceLastExpense <
            INACTIVITY_THRESHOLD_DAYS
        ) {

            Log.d(
                TAG,
                "Inactivity reminder skipped. " +
                        "daysSinceLastExpense=$daysSinceLastExpense"
            )

            return false
        }

        // --------------------------------------------------------
        // At this point inactivity IS due.
        //
        // Returning true prevents the daily reminder from also
        // displaying.
        // --------------------------------------------------------

        val lastNotificationTime =
            prefs.lastInactivityNotificationTime

        // --------------------------------------------------------
        // VALIDATE COOLDOWN TIMESTAMP
        // --------------------------------------------------------

        if (
            lastNotificationTime >
            currentTime
        ) {

            Log.w(
                TAG,
                "Last inactivity notification time is in the future. " +
                        "Clearing invalid cooldown."
            )

            prefs.clearInactivityNotificationCooldown()
        }

        val effectiveLastNotificationTime =
            prefs.lastInactivityNotificationTime

        if (
            effectiveLastNotificationTime > 0L
        ) {

            val daysSinceLastNotification =
                getCalendarDayDifference(
                    earlierTime =
                        effectiveLastNotificationTime,
                    laterTime =
                        currentTime
                )

            if (
                daysSinceLastNotification <
                INACTIVITY_NOTIFICATION_COOLDOWN_DAYS
            ) {

                Log.d(
                    TAG,
                    "Inactivity condition is active, but notification cooldown remains. " +
                            "daysSinceLastNotification=$daysSinceLastNotification"
                )

                /*
                 * Still return true because the user is already in
                 * an inactivity episode. We don't want the ordinary
                 * daily reminder appearing during the cooldown.
                 */
                return true
            }
        }

        // --------------------------------------------------------
        // DISPLAY INACTIVITY REMINDER
        // --------------------------------------------------------

        Log.d(
            TAG,
            "Attempting inactivity reminder. " +
                    "daysSinceLastExpense=$daysSinceLastExpense"
        )

        val wasShown =
            notificationHelper
                .showInactivityReminder()

        if (wasShown) {

            prefs.lastInactivityNotificationTime =
                currentTime

            Log.d(
                TAG,
                "Inactivity reminder displayed and cooldown started."
            )

        } else {

            /*
             * Do not start a cooldown if Android did not actually
             * accept/display the notification.
             */
            Log.d(
                TAG,
                "Inactivity reminder was not displayed. " +
                        "Cooldown was not started."
            )
        }

        return true
    }

    // ============================================================
    // RESET INACTIVITY EPISODE
    // ============================================================

    private fun resetInactivityCooldownIfUserBecameActive(
        prefs: ReminderPreferencesManager,
        lastExpenseTime: Long?
    ) {

        val previousNotificationTime =
            prefs.lastInactivityNotificationTime

        if (
            previousNotificationTime <= 0L ||
            lastExpenseTime == null ||
            lastExpenseTime <= 0L
        ) {

            return
        }

        /*
         * If a new expense was recorded after the previous
         * inactivity notification, that inactivity episode has
         * ended.
         */
        if (
            lastExpenseTime >
            previousNotificationTime
        ) {

            prefs.clearInactivityNotificationCooldown()

            Log.d(
                TAG,
                "New expense detected after previous inactivity alert. " +
                        "Inactivity cooldown cleared."
            )
        }
    }

    // ============================================================
    // CALENDAR-DAY DIFFERENCE
    // ============================================================

    private fun getCalendarDayDifference(
        earlierTime: Long,
        laterTime: Long
    ): Long {

        val earlierStart =
            getStartOfDayMillis(
                earlierTime
            )

        val laterStart =
            getStartOfDayMillis(
                laterTime
            )

        if (
            laterStart <= earlierStart
        ) {

            return 0L
        }

        return TimeUnit.MILLISECONDS
            .toDays(
                laterStart -
                        earlierStart
            )
    }

    // ============================================================
    // DATE HELPERS
    // ============================================================

    private fun getStartOfDayMillis(
        timeMillis: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                this.timeInMillis =
                    timeMillis

                set(
                    Calendar.HOUR_OF_DAY,
                    0
                )

                set(
                    Calendar.MINUTE,
                    0
                )

                set(
                    Calendar.SECOND,
                    0
                )

                set(
                    Calendar.MILLISECOND,
                    0
                )
            }
            .timeInMillis
    }

    private fun getEndOfDayMillis(
        timeMillis: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                this.timeInMillis =
                    timeMillis

                set(
                    Calendar.HOUR_OF_DAY,
                    23
                )

                set(
                    Calendar.MINUTE,
                    59
                )

                set(
                    Calendar.SECOND,
                    59
                )

                set(
                    Calendar.MILLISECOND,
                    999
                )
            }
            .timeInMillis
    }

    // ============================================================
    // INTERNAL STATE
    // ============================================================

    private data class ExpenseState(
        val hasExpenseToday: Boolean,
        val hasEverRecordedExpense: Boolean,
        val lastExpenseTime: Long?
    )

    // ============================================================
    // CONSTANTS
    // ============================================================

    companion object {

        private const val TAG =
            "ExpenseReminderWorker"

        private const val EXPENSES_COLLECTION =
            "expenses"

        private const val FIELD_USER_ID =
            "userId"

        private const val FIELD_EXPENSE_DATE =
            "expenseDate"

        /**
         * Three complete calendar-date transitions without
         * recording an expense.
         */
        private const val INACTIVITY_THRESHOLD_DAYS =
            3L

        /**
         * If the user remains inactive, do not repeat the
         * inactivity alert more frequently than every 3 days.
         */
        private const val INACTIVITY_NOTIFICATION_COOLDOWN_DAYS =
            3L
    }
}