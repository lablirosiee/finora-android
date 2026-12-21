package com.example.finora.data.local

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.auth.FirebaseAuth
import java.util.Locale

class ReminderPreferencesManager(
    context: Context
) {

    private val prefs: SharedPreferences =
        context.applicationContext
            .getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            )

    private val auth: FirebaseAuth =
        FirebaseAuth.getInstance()

    companion object {

        private const val PREFS_NAME =
            "expense_reminder_prefs"

        // ========================================================
        // GENERAL
        // ========================================================

        private const val KEY_MASTER_NOTIFICATIONS_ENABLED =
            "master_notifications_enabled"

        // ========================================================
        // ANDROID PERMISSION STATE
        //
        // This is intentionally NOT user-scoped because Android's
        // POST_NOTIFICATIONS permission belongs to the app install,
        // not to an individual Firebase account.
        // ========================================================

        private const val KEY_NOTIFICATION_PERMISSION_PROMPTED =
            "notification_permission_prompted"

        // ========================================================
        // EXPENSE REMINDERS
        // ========================================================

        private const val KEY_DAILY_REMINDER_ENABLED =
            "daily_reminder_enabled"

        private const val KEY_REMINDER_TIME =
            "reminder_time"

        private const val KEY_INACTIVITY_REMINDER_ENABLED =
            "inactivity_reminder_enabled"

        private const val KEY_LAST_INACTIVITY_NOTIFICATION_TIME =
            "last_inactivity_notification_time"

        // ========================================================
        // FINANCIAL ALERTS
        // ========================================================

        private const val KEY_LOW_ALLOWANCE_ALERT_ENABLED =
            "low_allowance_alert_enabled"

        private const val KEY_FINANCIAL_RISK_ALERT_ENABLED =
            "financial_risk_alert_enabled"

        private const val KEY_FORECAST_UPDATE_ALERT_ENABLED =
            "forecast_update_alert_enabled"

        // ========================================================
        // MONITORING ALERTS
        // ========================================================

        private const val KEY_LINK_REQUEST_ALERT_ENABLED =
            "link_request_alert_enabled"

        private const val KEY_APPROVAL_DECLINE_ALERT_ENABLED =
            "approval_decline_alert_enabled"

        private const val KEY_UNLINK_ALERT_ENABLED =
            "unlink_alert_enabled"

        // ========================================================
        // DEFAULTS
        // ========================================================

        private const val DEFAULT_REMINDER_TIME =
            "20:00"

        /*
         * Used only when no Firebase account is signed in.
         *
         * Real Student and Provider preferences always use their
         * Firebase UID.
         */
        private const val ANONYMOUS_SCOPE =
            "anonymous"
    }

    // ============================================================
    // ACCOUNT-SCOPED KEY
    // ============================================================

    /**
     * All Finora notification preferences, except Android's actual
     * runtime-permission prompt state, are isolated by Firebase UID.
     *
     * Example:
     *
     * Student A:
     * daily_reminder_enabled_UID_A
     *
     * Provider B:
     * daily_reminder_enabled_UID_B
     *
     * This prevents one account from inheriting another account's
     * preferences or inactivity cooldown on the same device.
     */
    private fun scopedKey(
        baseKey: String
    ): String {

        val userId =
            auth.currentUser
                ?.uid
                ?.trim()
                ?.takeIf {
                    it.isNotBlank()
                }
                ?: ANONYMOUS_SCOPE

        return "${baseKey}_$userId"
    }

    // ============================================================
    // GENERAL NOTIFICATIONS
    // ============================================================

    var masterNotificationsEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_MASTER_NOTIFICATIONS_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_MASTER_NOTIFICATIONS_ENABLED
                    ),
                    value
                )
                .apply()
        }

    // ============================================================
    // ANDROID NOTIFICATION PERMISSION PROMPT
    // ============================================================

    /**
     * This value belongs to the device/app installation rather than
     * the signed-in Finora account.
     *
     * SplashActivity uses it so Android 13+ users are automatically
     * asked once after authentication instead of being required to
     * discover Notification Settings first.
     */
    var notificationPermissionPrompted: Boolean

        get() =
            prefs.getBoolean(
                KEY_NOTIFICATION_PERMISSION_PROMPTED,
                false
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    KEY_NOTIFICATION_PERMISSION_PROMPTED,
                    value
                )
                .apply()
        }

    // ============================================================
    // DAILY EXPENSE REMINDER
    // ============================================================

    var dailyReminderEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_DAILY_REMINDER_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_DAILY_REMINDER_ENABLED
                    ),
                    value
                )
                .apply()
        }

    var reminderTime: String

        get() =
            prefs.getString(
                scopedKey(
                    KEY_REMINDER_TIME
                ),
                DEFAULT_REMINDER_TIME
            ) ?: DEFAULT_REMINDER_TIME

        set(value) {

            prefs.edit()
                .putString(
                    scopedKey(
                        KEY_REMINDER_TIME
                    ),
                    value
                )
                .apply()
        }

    val reminderTimeHour: Int
        get() =
            getReminderHour()

    val reminderTimeMinute: Int
        get() =
            getReminderMinute()

    // ============================================================
    // INACTIVITY REMINDER
    // ============================================================

    var inactivityReminderEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_INACTIVITY_REMINDER_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_INACTIVITY_REMINDER_ENABLED
                    ),
                    value
                )
                .apply()
        }

    var lastInactivityNotificationTime: Long

        get() =
            prefs.getLong(
                scopedKey(
                    KEY_LAST_INACTIVITY_NOTIFICATION_TIME
                ),
                0L
            )

        set(value) {

            prefs.edit()
                .putLong(
                    scopedKey(
                        KEY_LAST_INACTIVITY_NOTIFICATION_TIME
                    ),
                    value
                )
                .apply()
        }

    // ============================================================
    // FINANCIAL ALERTS
    // ============================================================

    var lowAllowanceAlertEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_LOW_ALLOWANCE_ALERT_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_LOW_ALLOWANCE_ALERT_ENABLED
                    ),
                    value
                )
                .apply()
        }

    var financialRiskAlertEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_FINANCIAL_RISK_ALERT_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_FINANCIAL_RISK_ALERT_ENABLED
                    ),
                    value
                )
                .apply()
        }

    var forecastUpdateAlertEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_FORECAST_UPDATE_ALERT_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_FORECAST_UPDATE_ALERT_ENABLED
                    ),
                    value
                )
                .apply()
        }

    // ============================================================
    // MONITORING ALERTS
    // ============================================================

    var linkRequestAlertEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_LINK_REQUEST_ALERT_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_LINK_REQUEST_ALERT_ENABLED
                    ),
                    value
                )
                .apply()
        }

    var approvalDeclineAlertEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_APPROVAL_DECLINE_ALERT_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_APPROVAL_DECLINE_ALERT_ENABLED
                    ),
                    value
                )
                .apply()
        }

    var unlinkAlertEnabled: Boolean

        get() =
            prefs.getBoolean(
                scopedKey(
                    KEY_UNLINK_ALERT_ENABLED
                ),
                true
            )

        set(value) {

            prefs.edit()
                .putBoolean(
                    scopedKey(
                        KEY_UNLINK_ALERT_ENABLED
                    ),
                    value
                )
                .apply()
        }

    // ============================================================
    // REMINDER TIME HELPERS
    // ============================================================

    fun getReminderHour(): Int {

        return reminderTime
            .split(":")
            .getOrNull(0)
            ?.toIntOrNull()
            ?.takeIf {
                it in 0..23
            }
            ?: 20
    }

    fun getReminderMinute(): Int {

        return reminderTime
            .split(":")
            .getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf {
                it in 0..59
            }
            ?: 0
    }

    fun setReminderTime(
        hour: Int,
        minute: Int
    ) {

        val safeHour =
            hour.coerceIn(
                0,
                23
            )

        val safeMinute =
            minute.coerceIn(
                0,
                59
            )

        reminderTime =
            String.format(
                Locale.ROOT,
                "%02d:%02d",
                safeHour,
                safeMinute
            )
    }

    // ============================================================
    // INACTIVITY COOLDOWN
    // ============================================================

    fun clearInactivityNotificationCooldown() {

        lastInactivityNotificationTime =
            0L
    }
}