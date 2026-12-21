package com.example.finora.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.finora.R
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.ui.auth.SplashActivity
import java.util.Locale

class NotificationHelper(
    private val context: Context
) {

    private val preferences =
        ReminderPreferencesManager(
            context.applicationContext
        )

    companion object {

        // ============================================================
        // NOTIFICATION CHANNELS
        // ============================================================

        const val CHANNEL_REMINDERS =
            "finora_reminders"

        const val CHANNEL_FINANCIAL_ALERTS =
            "finora_financial_alerts"

        const val CHANNEL_MONITORING =
            "finora_monitoring"

        const val CHANNEL_GENERAL =
            "finora_general"

        // ============================================================
        // LOCAL NOTIFICATION IDS
        // ============================================================

        const val DAILY_REMINDER_ID =
            1001

        const val INACTIVITY_REMINDER_ID =
            1002

        // ============================================================
        // NOTIFICATION TYPES
        // ============================================================

        const val TYPE_LINK_REQUEST =
            "LINK_REQUEST"

        const val TYPE_LINK_APPROVED =
            "LINK_APPROVED"

        const val TYPE_LINK_DECLINED =
            "LINK_DECLINED"

        const val TYPE_LINK_EXPIRED =
            "LINK_EXPIRED"

        const val TYPE_ACCOUNT_UNLINKED =
            "ACCOUNT_UNLINKED"

        const val TYPE_ALLOWANCE_LOW =
            "ALLOWANCE_LOW"

        const val TYPE_ALLOWANCE_DEPLETED =
            "ALLOWANCE_DEPLETED"

        const val TYPE_ALLOWANCE_EXCEEDED =
            "ALLOWANCE_EXCEEDED"

        const val TYPE_UNUSUAL_SPENDING =
            "UNUSUAL_SPENDING"

        const val TYPE_FINANCIAL_RISK =
            "FINANCIAL_RISK"

        const val TYPE_BUDGET_EXCEEDED =
            "BUDGET_EXCEEDED"

        const val TYPE_FORECAST_UPDATE =
            "FORECAST_UPDATE"

        const val TYPE_ALLOWANCE_CYCLE_ENDED =
            "ALLOWANCE_CYCLE_ENDED"

        const val TYPE_PROVIDER_ALLOWANCE_SET =
            "PROVIDER_ALLOWANCE_SET"

        const val TYPE_PROVIDER_ALLOWANCE_ADDED =
            "PROVIDER_ALLOWANCE_ADDED"

        const val TYPE_SMART_ADVICE =
            "SMART_ADVICE"

        const val TYPE_STUDENT_ALLOWANCE_LOW =
            "STUDENT_ALLOWANCE_LOW"

        const val TYPE_STUDENT_ALLOWANCE_DEPLETED =
            "STUDENT_ALLOWANCE_DEPLETED"

        const val TYPE_STUDENT_ALLOWANCE_EXCEEDED =
            "STUDENT_ALLOWANCE_EXCEEDED"

        const val TYPE_STUDENT_UNUSUAL_SPENDING =
            "STUDENT_UNUSUAL_SPENDING"

        const val TYPE_STUDENT_FINANCIAL_RISK =
            "STUDENT_FINANCIAL_RISK"

        const val TYPE_STUDENT_BUDGET_EXCEEDED =
            "STUDENT_BUDGET_EXCEEDED"

        const val TYPE_STUDENT_FORECAST_UPDATE =
            "STUDENT_FORECAST_UPDATE"

        const val TYPE_STUDENT_ALLOWANCE_CYCLE_ENDED =
            "STUDENT_ALLOWANCE_CYCLE_ENDED"

        const val TYPE_DAILY_REMINDER =
            "DAILY_REMINDER"

        const val TYPE_INACTIVITY_REMINDER =
            "INACTIVITY_REMINDER"

        // ============================================================
        // INTENT EXTRAS
        // ============================================================

        const val EXTRA_NOTIFICATION_CHANNEL =
            "notification_channel"

        const val EXTRA_NOTIFICATION_TYPE =
            "type"

        const val EXTRA_STUDENT_ID =
            "studentId"

        const val EXTRA_NOTIFICATION_ID =
            "notificationId"

        // ============================================================
        // OTHER CONSTANTS
        // ============================================================

        private const val TAG =
            "NotificationHelper"

        // ============================================================
        // TYPE NORMALIZATION
        // ============================================================

        fun normalizeType(
            type: String?
        ): String {

            return type
                ?.trim()
                ?.uppercase(Locale.ROOT)
                .orEmpty()
        }

        // ============================================================
        // CHANNEL RESOLUTION
        // ============================================================

        fun resolveChannelId(
            type: String?
        ): String {

            return when (
                normalizeType(type)
            ) {

                // Financial notifications
                TYPE_ALLOWANCE_LOW,
                TYPE_ALLOWANCE_DEPLETED,
                TYPE_ALLOWANCE_EXCEEDED,
                TYPE_UNUSUAL_SPENDING,
                TYPE_FINANCIAL_RISK,
                TYPE_BUDGET_EXCEEDED,
                TYPE_FORECAST_UPDATE,
                TYPE_ALLOWANCE_CYCLE_ENDED,
                TYPE_PROVIDER_ALLOWANCE_SET,
                TYPE_PROVIDER_ALLOWANCE_ADDED,
                TYPE_STUDENT_ALLOWANCE_LOW,
                TYPE_STUDENT_ALLOWANCE_DEPLETED,
                TYPE_STUDENT_ALLOWANCE_EXCEEDED,
                TYPE_STUDENT_UNUSUAL_SPENDING,
                TYPE_STUDENT_FINANCIAL_RISK,
                TYPE_STUDENT_BUDGET_EXCEEDED,
                TYPE_STUDENT_FORECAST_UPDATE,
                TYPE_STUDENT_ALLOWANCE_CYCLE_ENDED -> {

                    CHANNEL_FINANCIAL_ALERTS
                }

                // Monitoring notifications
                TYPE_LINK_REQUEST,
                TYPE_LINK_APPROVED,
                TYPE_LINK_DECLINED,
                TYPE_LINK_EXPIRED,
                TYPE_ACCOUNT_UNLINKED -> {

                    CHANNEL_MONITORING
                }

                // Reminder notifications
                TYPE_DAILY_REMINDER,
                TYPE_INACTIVITY_REMINDER -> {

                    CHANNEL_REMINDERS
                }

                // Anything else
                else -> {

                    CHANNEL_GENERAL
                }
            }
        }
    }

    init {
        createNotificationChannels()
    }

    // ============================================================
    // NOTIFICATION CHANNELS
    // ============================================================

    private fun createNotificationChannels() {

        if (
            Build.VERSION.SDK_INT <
            Build.VERSION_CODES.O
        ) {
            return
        }

        val notificationManager =
            context.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager

        val reminderChannel =
            NotificationChannel(
                CHANNEL_REMINDERS,
                "Expense Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {

                description =
                    "Daily expense reminders and inactivity reminders."
            }

        val financialAlertChannel =
            NotificationChannel(
                CHANNEL_FINANCIAL_ALERTS,
                "Financial Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {

                description =
                    "Allowance warnings, financial risks, unusual spending, budget alerts, and forecast updates."
            }

        val monitoringChannel =
            NotificationChannel(
                CHANNEL_MONITORING,
                "Monitoring Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {

                description =
                    "Link requests, approvals, declines, expirations, and unlink notifications."
            }

        val generalChannel =
            NotificationChannel(
                CHANNEL_GENERAL,
                "General Notifications",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {

                description =
                    "General updates from Finora."
            }

        notificationManager
            .createNotificationChannels(
                listOf(
                    reminderChannel,
                    financialAlertChannel,
                    monitoringChannel,
                    generalChannel
                )
            )
    }

    // ============================================================
    // DAILY EXPENSE REMINDER
    // ============================================================

    fun showDailyReminder(): Boolean {

        if (
            !preferences.dailyReminderEnabled
        ) {

            Log.d(
                TAG,
                "Daily reminder skipped because it is disabled."
            )

            return false
        }

        return showNotification(
            id = DAILY_REMINDER_ID,
            title = "Don't forget your expenses!",
            message =
                "You haven't recorded any expenses today. " +
                        "Add today's expenses to keep your analytics " +
                        "and forecast accurate.",
            type = TYPE_DAILY_REMINDER
        )
    }

    // ============================================================
    // INACTIVITY REMINDER
    // ============================================================

    fun showInactivityReminder(): Boolean {

        if (
            !preferences.inactivityReminderEnabled
        ) {

            Log.d(
                TAG,
                "Inactivity reminder skipped because it is disabled."
            )

            return false
        }

        return showNotification(
            id = INACTIVITY_REMINDER_ID,
            title = "We've missed you!",
            message =
                "You haven't recorded any expenses for 3 days. " +
                        "Your spending analytics and forecast " +
                        "may become less accurate.",
            type = TYPE_INACTIVITY_REMINDER
        )
    }

    // ============================================================
    // GENERIC NOTIFICATION
    // ============================================================

    fun showNotification(
        id: Int,
        title: String,
        message: String,
        type: String,
        notificationId: String? = null,
        studentId: String? = null
    ): Boolean {

        // ------------------------------------------------------------
        // Finora master preference
        // ------------------------------------------------------------

        if (
            !preferences.masterNotificationsEnabled
        ) {

            Log.d(
                TAG,
                "Notification skipped because master notifications are disabled."
            )

            return false
        }

        // ------------------------------------------------------------
        // Validate content
        // ------------------------------------------------------------

        if (
            title.isBlank() ||
            message.isBlank()
        ) {

            Log.w(
                TAG,
                "Notification skipped because title or message is empty."
            )

            return false
        }

        val normalizedType =
            normalizeType(type)

        val channelId =
            resolveChannelId(
                normalizedType
            )

        // ------------------------------------------------------------
        // Destination
        // ------------------------------------------------------------

        val destinationIntent =
            Intent(
                context,
                SplashActivity::class.java
            ).apply {

                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK

                putExtra(
                    EXTRA_NOTIFICATION_CHANNEL,
                    channelId
                )

                putExtra(
                    EXTRA_NOTIFICATION_TYPE,
                    normalizedType
                )

                if (
                    !notificationId.isNullOrBlank()
                ) {

                    putExtra(
                        EXTRA_NOTIFICATION_ID,
                        notificationId
                    )
                }

                if (
                    !studentId.isNullOrBlank()
                ) {

                    putExtra(
                        EXTRA_STUDENT_ID,
                        studentId
                    )
                }
            }

        // ------------------------------------------------------------
        // PendingIntent
        // ------------------------------------------------------------

        val pendingIntent =
            PendingIntent.getActivity(
                context,
                id,
                destinationIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE
            )

        // ------------------------------------------------------------
        // Priority
        // ------------------------------------------------------------

        val priority =
            when (channelId) {

                CHANNEL_FINANCIAL_ALERTS ->
                    NotificationCompat.PRIORITY_HIGH

                CHANNEL_REMINDERS ->
                    NotificationCompat.PRIORITY_HIGH

                else ->
                    NotificationCompat.PRIORITY_DEFAULT
            }

        // ------------------------------------------------------------
        // Category
        // ------------------------------------------------------------

        val category =
            when (channelId) {

                CHANNEL_FINANCIAL_ALERTS ->
                    NotificationCompat.CATEGORY_STATUS

                CHANNEL_REMINDERS ->
                    NotificationCompat.CATEGORY_REMINDER

                CHANNEL_MONITORING ->
                    NotificationCompat.CATEGORY_STATUS

                else ->
                    NotificationCompat.CATEGORY_MESSAGE
            }

        // ------------------------------------------------------------
        // Build notification
        // ------------------------------------------------------------

        val notification =
            NotificationCompat.Builder(
                context,
                channelId
            )
                .setSmallIcon(
                    R.drawable.ic_finora_logo
                )
                .setContentTitle(
                    title.trim()
                )
                .setContentText(
                    message.trim()
                )
                .setStyle(
                    NotificationCompat
                        .BigTextStyle()
                        .bigText(
                            message.trim()
                        )
                )
                .setContentIntent(
                    pendingIntent
                )
                .setPriority(
                    priority
                )
                .setCategory(
                    category
                )
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()

        // ------------------------------------------------------------
        // Display notification
        // ------------------------------------------------------------

        return try {

            val manager =
                NotificationManagerCompat
                    .from(context)

            if (
                !manager.areNotificationsEnabled()
            ) {

                Log.w(
                    TAG,
                    "Android notifications are disabled for Finora."
                )

                false

            } else {

                manager.notify(
                    id,
                    notification
                )

                Log.d(
                    TAG,
                    "Notification displayed: " +
                            "id=$id, " +
                            "type=$normalizedType, " +
                            "channel=$channelId"
                )

                true
            }

        } catch (
            exception: SecurityException
        ) {

            Log.e(
                TAG,
                "Notification permission has not been granted.",
                exception
            )

            false

        } catch (
            exception: Exception
        ) {

            Log.e(
                TAG,
                "Unexpected error while displaying notification.",
                exception
            )

            false
        }
    }

    // ============================================================
    // REMOTE NOTIFICATION ID → ANDROID NOTIFICATION ID
    // ============================================================

    fun createLocalNotificationId(
        notificationId: String?
    ): Int {

        if (
            !notificationId.isNullOrBlank()
        ) {

            return notificationId
                .hashCode()
        }

        return (
                System.currentTimeMillis() %
                        Int.MAX_VALUE
                ).toInt()
    }
}
