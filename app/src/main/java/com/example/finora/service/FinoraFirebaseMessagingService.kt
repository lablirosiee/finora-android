package com.example.finora.service

import android.util.Log
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.utils.NotificationHelper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class FinoraFirebaseMessagingService : FirebaseMessagingService() {

    private lateinit var preferences: ReminderPreferencesManager
    private lateinit var notificationHelper: NotificationHelper

    override fun onCreate() {
        super.onCreate()

        preferences =
            ReminderPreferencesManager(applicationContext)

        notificationHelper =
            NotificationHelper(applicationContext)

        Log.d(
            TAG,
            "FinoraFirebaseMessagingService initialized."
        )
    }


    // ============================================================
    // FCM TOKEN
    // ============================================================

    override fun onNewToken(token: String) {
        super.onNewToken(token)

        if (token.isBlank()) {
            Log.w(
                TAG,
                "Received an empty FCM token."
            )
            return
        }

        Log.d(
            TAG,
            "New FCM token generated."
        )

        updateTokenInFirestore(token)
    }


    private fun updateTokenInFirestore(
        token: String
    ) {

        val userId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (userId.isNullOrBlank()) {

            Log.d(
                TAG,
                "FCM token not saved because no user is signed in."
            )

            return
        }


        val updates =
            mapOf(
                FIELD_FCM_TOKEN to token,
                FIELD_FCM_TOKEN_UPDATED_AT to
                        FieldValue.serverTimestamp()
            )


        FirebaseFirestore
            .getInstance()
            .collection(USERS_COLLECTION)
            .document(userId)
            .update(updates)
            .addOnSuccessListener {

                Log.d(
                    TAG,
                    "FCM token successfully updated for UID=$userId"
                )
            }
            .addOnFailureListener { exception ->

                Log.e(
                    TAG,
                    "Failed to update FCM token.",
                    exception
                )
            }
    }


    // ============================================================
    // RECEIVE FCM MESSAGE
    // ============================================================

    override fun onMessageReceived(
        remoteMessage: RemoteMessage
    ) {
        super.onMessageReceived(remoteMessage)


        Log.d(
            TAG,
            "FCM RECEIVED: " +
                    "from=${remoteMessage.from}, " +
                    "data=${remoteMessage.data}"
        )


        // --------------------------------------------------------
        // Master notification preference
        // --------------------------------------------------------

        if (!preferences.masterNotificationsEnabled) {

            Log.d(
                TAG,
                "Notification skipped because master notifications are disabled."
            )

            return
        }


        // --------------------------------------------------------
        // Extract and normalize notification type
        // --------------------------------------------------------

        val type =
            NotificationHelper.normalizeType(
                remoteMessage.data[KEY_TYPE]
            )


        Log.d(
            TAG,
            "Notification type received: '$type'"
        )


        if (type.isBlank()) {

            Log.w(
                TAG,
                "Notification skipped because type is empty."
            )

            return
        }


        // --------------------------------------------------------
        // Check type-specific preference
        // --------------------------------------------------------

        if (!isNotificationTypeEnabled(type)) {

            Log.d(
                TAG,
                "Notification skipped because type '$type' is disabled."
            )

            return
        }


        // --------------------------------------------------------
        // Notification content
        // --------------------------------------------------------

        val title =
            remoteMessage.data[KEY_TITLE]
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: DEFAULT_TITLE


        val message =
            remoteMessage.data[KEY_BODY]
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: remoteMessage.data[KEY_MESSAGE]
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                ?: ""


        if (message.isBlank()) {

            Log.w(
                TAG,
                "Notification skipped because message is empty."
            )

            return
        }


        // --------------------------------------------------------
        // Optional payload values
        // --------------------------------------------------------

        val remoteNotificationId =
            remoteMessage.data[KEY_NOTIFICATION_ID]
                ?.trim()
                ?.takeIf {
                    it.isNotBlank()
                }


        val studentId =
            remoteMessage.data[KEY_STUDENT_ID]
                ?.trim()
                ?.takeIf {
                    it.isNotBlank()
                }


        Log.d(
            TAG,
            "Payload details: " +
                    "notificationId=$remoteNotificationId, " +
                    "studentId=$studentId"
        )


        // --------------------------------------------------------
        // Android notification ID
        // --------------------------------------------------------

        val localNotificationId =
            notificationHelper
                .createLocalNotificationId(
                    remoteNotificationId
                )


        // --------------------------------------------------------
        // Display notification
        // --------------------------------------------------------

        notificationHelper.showNotification(
            id = localNotificationId,
            title = title,
            message = message,
            type = type,
            notificationId = remoteNotificationId,
            studentId = studentId
        )


        Log.d(
            TAG,
            "FCM notification processed: " +
                    "type=$type, " +
                    "localId=$localNotificationId, " +
                    "remoteId=$remoteNotificationId"
        )
    }


    // ============================================================
    // NOTIFICATION PREFERENCE FILTER
    // ============================================================

    private fun isNotificationTypeEnabled(
        type: String
    ): Boolean {

        return when (
            NotificationHelper.normalizeType(type)
        ) {

            // ----------------------------------------------------
            // Financial: low allowance
            // ----------------------------------------------------

            NotificationHelper.TYPE_ALLOWANCE_LOW,
            NotificationHelper.TYPE_ALLOWANCE_DEPLETED,
            NotificationHelper.TYPE_ALLOWANCE_EXCEEDED,
            NotificationHelper.TYPE_STUDENT_ALLOWANCE_LOW,
            NotificationHelper.TYPE_STUDENT_ALLOWANCE_DEPLETED,
            NotificationHelper.TYPE_STUDENT_ALLOWANCE_EXCEEDED,
            NotificationHelper.TYPE_ALLOWANCE_CYCLE_ENDED,
            NotificationHelper.TYPE_STUDENT_ALLOWANCE_CYCLE_ENDED -> {

                preferences.lowAllowanceAlertEnabled
            }


            // ----------------------------------------------------
            // Financial: risk / unusual spending / budget
            // ----------------------------------------------------

            NotificationHelper.TYPE_UNUSUAL_SPENDING,
            NotificationHelper.TYPE_FINANCIAL_RISK,
            NotificationHelper.TYPE_BUDGET_EXCEEDED,
            NotificationHelper.TYPE_STUDENT_UNUSUAL_SPENDING,
            NotificationHelper.TYPE_STUDENT_FINANCIAL_RISK,
            NotificationHelper.TYPE_STUDENT_BUDGET_EXCEEDED -> {

                preferences.financialRiskAlertEnabled
            }


            // ----------------------------------------------------
            // Forecast
            // ----------------------------------------------------

            NotificationHelper.TYPE_FORECAST_UPDATE,
            NotificationHelper.TYPE_STUDENT_FORECAST_UPDATE -> {

                preferences.forecastUpdateAlertEnabled
            }


            // ----------------------------------------------------
            // Provider allowance assignment / top-up
            // ----------------------------------------------------

            NotificationHelper.TYPE_PROVIDER_ALLOWANCE_SET,
            NotificationHelper.TYPE_PROVIDER_ALLOWANCE_ADDED -> {

                true
            }


            // ----------------------------------------------------
            // Smart Advice
            // ----------------------------------------------------

            NotificationHelper.TYPE_SMART_ADVICE -> {

                true
            }


            // ----------------------------------------------------
            // Link request
            // ----------------------------------------------------

            NotificationHelper.TYPE_LINK_REQUEST -> {

                preferences.linkRequestAlertEnabled
            }


            // ----------------------------------------------------
            // Approval / decline
            // ----------------------------------------------------

            NotificationHelper.TYPE_LINK_APPROVED,
            NotificationHelper.TYPE_LINK_DECLINED -> {

                preferences.approvalDeclineAlertEnabled
            }


            // ----------------------------------------------------
            // Unlink / expired link
            // ----------------------------------------------------

            NotificationHelper.TYPE_ACCOUNT_UNLINKED,
            NotificationHelper.TYPE_LINK_EXPIRED -> {

                preferences.unlinkAlertEnabled
            }


            // ----------------------------------------------------
            // Daily reminder
            // ----------------------------------------------------

            NotificationHelper.TYPE_DAILY_REMINDER -> {

                preferences.dailyReminderEnabled
            }


            // ----------------------------------------------------
            // Inactivity reminder
            // ----------------------------------------------------

            NotificationHelper.TYPE_INACTIVITY_REMINDER -> {

                preferences.inactivityReminderEnabled
            }


            // ----------------------------------------------------
            // Unknown/general notification
            // ----------------------------------------------------

            else -> {

                /*
                 * Unknown notification types are allowed as
                 * general notifications as long as master
                 * notifications are enabled.
                 */
                true
            }
        }
    }


    // ============================================================
    // CONSTANTS
    // ============================================================

    companion object {

        private const val TAG =
            "FinoraFCM"


        // Firestore

        private const val USERS_COLLECTION =
            "users"

        private const val FIELD_FCM_TOKEN =
            "fcmToken"

        private const val FIELD_FCM_TOKEN_UPDATED_AT =
            "fcmTokenUpdatedAt"


        // FCM payload

        private const val KEY_TITLE =
            "title"

        private const val KEY_BODY =
            "body"

        private const val KEY_MESSAGE =
            "message"

        private const val KEY_TYPE =
            "type"

        private const val KEY_NOTIFICATION_ID =
            "notificationId"

        private const val KEY_STUDENT_ID =
            "studentId"


        // Default

        private const val DEFAULT_TITLE =
            "Finora"
    }
}

