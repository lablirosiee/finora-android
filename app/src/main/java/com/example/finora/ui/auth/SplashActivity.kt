package com.example.finora.ui.auth

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.data.repository.AuthRepository
import com.example.finora.data.repository.NotificationRepository
import com.example.finora.databinding.ActivitySplashBinding
import com.example.finora.ui.analytics.AnalyticsActivity
import com.example.finora.ui.home.ProviderHomeActivity
import com.example.finora.ui.home.StudentHomeActivity
import com.example.finora.ui.monitoring.MyProvidersActivity
import com.example.finora.ui.monitoring.ProviderMonitoringActivity
import com.example.finora.ui.monitoring.ProviderMonitoringSummaryActivity
import com.example.finora.ui.notification.NotificationsActivity
import com.example.finora.utils.NotificationHelper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.launch

@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {

    private lateinit var binding:
            ActivitySplashBinding

    private lateinit var reminderPreferences:
            ReminderPreferencesManager

    private val viewModel:
            AuthViewModel by viewModels()

    private val authRepository by lazy {
        AuthRepository()
    }

    private val notificationRepository by lazy {
        NotificationRepository()
    }

    private var navigationHandled =
        false

    /**
     * Used only while Android 13+ notification permission is being
     * requested.
     *
     * Navigation continues after the user responds to the system
     * permission dialog.
     */
    private var pendingNavigationRole: String? =
        null

    // ============================================================
    // ANDROID 13+ NOTIFICATION PERMISSION
    // ============================================================

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            Log.d(
                TAG_NOTIFICATION_PERMISSION,
                if (granted) {
                    "POST_NOTIFICATIONS permission granted."
                } else {
                    "POST_NOTIFICATIONS permission denied."
                }
            )

            val role =
                pendingNavigationRole

            pendingNavigationRole =
                null

            if (
                !role.isNullOrBlank() &&
                !isFinishing
            ) {

                handleNavigation(
                    role
                )
            }
        }

    // ============================================================
    // ACTIVITY
    // ============================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(
            savedInstanceState
        )

        binding =
            ActivitySplashBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        reminderPreferences =
            ReminderPreferencesManager(
                applicationContext
            )

        checkSession()
    }

    // ============================================================
    // SESSION
    // ============================================================

    private fun checkSession() {

        val currentUser =
            FirebaseAuth
                .getInstance()
                .currentUser

        if (currentUser == null) {

            Log.d(
                TAG_SESSION,
                "No authenticated session found."
            )

            navigateToLogin()

            return
        }

        Log.d(
            TAG_SESSION,
            "Authenticated user found: ${currentUser.email}"
        )

        // --------------------------------------------------------
        // Refresh this device's FCM token for the signed-in user.
        // --------------------------------------------------------

        updateFcmToken(
            currentUser.uid
        )

        // --------------------------------------------------------
        // Resolve Student / Provider role.
        // --------------------------------------------------------

        observeUserRole()

        viewModel.fetchUserRole(
            currentUser.uid
        )
    }

    // ============================================================
    // USER ROLE
    // ============================================================

    private fun observeUserRole() {

        viewModel.userRole.observe(
            this
        ) { role ->

            if (
                !role.isNullOrBlank() &&
                !navigationHandled
            ) {

                navigationHandled =
                    true

                handleAuthenticatedRole(
                    role
                )
            }
        }

        viewModel.authState.observe(
            this
        ) { state ->

            if (
                state is AuthViewModel.AuthState.Error &&
                !navigationHandled
            ) {

                navigationHandled =
                    true

                Log.e(
                    TAG_SESSION,
                    "Failed to fetch user role: ${state.message}"
                )

                navigateToLogin()
            }
        }
    }

    // ============================================================
    // AUTHENTICATED ROLE READY
    // ============================================================

    private fun handleAuthenticatedRole(
        role: String
    ) {

        /*
         * Android 12 and below do not require the
         * POST_NOTIFICATIONS runtime permission.
         */
        if (
            Build.VERSION.SDK_INT <
            Build.VERSION_CODES.TIRAMISU
        ) {

            handleNavigation(
                role
            )

            return
        }

        val permissionGranted =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        /*
         * Permission already granted.
         */
        if (permissionGranted) {

            handleNavigation(
                role
            )

            return
        }

        /*
         * We automatically show the Android permission dialog only
         * once from SplashActivity.
         *
         * If the user has already answered it, continue normally.
         * They can still enable notifications later through Finora's
         * Notification Settings screen / Android settings.
         */
        if (
            reminderPreferences
                .notificationPermissionPrompted
        ) {

            handleNavigation(
                role
            )

            return
        }

        pendingNavigationRole =
            role

        reminderPreferences
            .notificationPermissionPrompted =
            true

        Log.d(
            TAG_NOTIFICATION_PERMISSION,
            "Requesting POST_NOTIFICATIONS permission."
        )

        notificationPermissionLauncher.launch(
            Manifest.permission.POST_NOTIFICATIONS
        )
    }

    // ============================================================
    // FCM TOKEN
    // ============================================================

    private fun updateFcmToken(
        uid: String
    ) {

        FirebaseMessaging
            .getInstance()
            .token
            .addOnCompleteListener { task ->

                if (!task.isSuccessful) {

                    Log.e(
                        TAG_FCM,
                        "Failed to retrieve FCM token.",
                        task.exception
                    )

                    return@addOnCompleteListener
                }

                val token =
                    task.result

                if (token.isNullOrBlank()) {

                    Log.w(
                        TAG_FCM,
                        "Retrieved FCM token is empty."
                    )

                    return@addOnCompleteListener
                }

                lifecycleScope.launch {

                    authRepository
                        .updateFcmToken(
                            uid,
                            token
                        )
                        .onSuccess {

                            Log.d(
                                TAG_FCM,
                                "FCM token successfully refreshed for UID=$uid"
                            )
                        }
                        .onFailure { exception ->

                            Log.e(
                                TAG_FCM,
                                "Failed to update FCM token for user $uid.",
                                exception
                            )
                        }
                }
            }
    }

    // ============================================================
    // NAVIGATION
    // ============================================================

    private fun handleNavigation(
        role: String
    ) {

        val notificationType =
            NotificationHelper.normalizeType(
                intent.getStringExtra(
                    NotificationHelper.EXTRA_NOTIFICATION_TYPE
                )
            )

        val studentId =
            intent
                .getStringExtra(
                    NotificationHelper.EXTRA_STUDENT_ID
                )
                ?.trim()
                ?.takeIf {
                    it.isNotBlank()
                }

        val notificationId =
            intent
                .getStringExtra(
                    NotificationHelper.EXTRA_NOTIFICATION_ID
                )
                ?.trim()
                ?.takeIf {
                    it.isNotBlank()
                }

        Log.d(
            TAG_SESSION,
            "Handling navigation: " +
                    "role=$role, " +
                    "type=$notificationType, " +
                    "studentId=$studentId, " +
                    "notificationId=$notificationId"
        )

        /*
         * When an FCM/system notification contains a Firestore
         * notification ID, mark it as read after the user taps it.
         *
         * Local WorkManager reminders do not necessarily have a
         * Firestore notification ID, which is okay.
         */
        if (notificationId != null) {

            markNotificationAsRead(
                notificationId
            )
        }

        val targetIntent =
            if (notificationType.isNotBlank()) {

                resolveNotificationIntent(
                    role = role,
                    type = notificationType,
                    studentId = studentId
                )

            } else {

                resolveDefaultIntent(
                    role
                )
            }

        startActivityWithFlags(
            targetIntent
        )
    }

    // ============================================================
    // MARK PUSH NOTIFICATION AS READ
    // ============================================================

    private fun markNotificationAsRead(
        notificationId: String
    ) {

        lifecycleScope.launch {

            notificationRepository
                .markAsRead(
                    notificationId
                )
                .onSuccess {

                    Log.d(
                        TAG_NOTIFICATION,
                        "Notification marked as read from system notification: " +
                                notificationId
                    )
                }
                .onFailure { exception ->

                    /*
                     * Navigation must still succeed if Firestore's
                     * read-state update fails.
                     */
                    Log.e(
                        TAG_NOTIFICATION,
                        "Unable to mark system notification as read: " +
                                notificationId,
                        exception
                    )
                }
        }
    }

    // ============================================================
    // DEFAULT ROLE NAVIGATION
    // ============================================================

    private fun resolveDefaultIntent(
        role: String
    ): Intent {

        return when {

            role.equals(
                ROLE_STUDENT,
                ignoreCase = true
            ) -> {

                Intent(
                    this,
                    StudentHomeActivity::class.java
                )
            }

            role.equals(
                ROLE_PROVIDER,
                ignoreCase = true
            ) -> {

                Intent(
                    this,
                    ProviderHomeActivity::class.java
                )
            }

            else -> {

                Log.e(
                    TAG_SESSION,
                    "Unknown user role: $role"
                )

                Intent(
                    this,
                    LoginActivity::class.java
                )
            }
        }
    }

    // ============================================================
    // NOTIFICATION DEEP LINKS
    // ============================================================

    private fun resolveNotificationIntent(
        role: String,
        type: String,
        studentId: String?
    ): Intent {

        val normalizedType =
            NotificationHelper.normalizeType(
                type
            )

        val isStudent =
            role.equals(
                ROLE_STUDENT,
                ignoreCase = true
            )

        val isProvider =
            role.equals(
                ROLE_PROVIDER,
                ignoreCase = true
            )

        return when (normalizedType) {

            // ====================================================
            // LINK REQUEST
            // ====================================================

            NotificationHelper.TYPE_LINK_REQUEST -> {

                when {

                    isProvider -> {

                        Intent(
                            this,
                            ProviderMonitoringActivity::class.java
                        )
                    }

                    isStudent -> {

                        Intent(
                            this,
                            MyProvidersActivity::class.java
                        )
                    }

                    else -> {

                        createNotificationsFallbackIntent()
                    }
                }
            }

            // ====================================================
            // LINK APPROVED / DECLINED / EXPIRED / UNLINKED
            // ====================================================

            NotificationHelper.TYPE_LINK_APPROVED,
            NotificationHelper.TYPE_LINK_DECLINED,
            NotificationHelper.TYPE_LINK_EXPIRED,
            NotificationHelper.TYPE_ACCOUNT_UNLINKED -> {

                when {

                    isStudent -> {

                        Intent(
                            this,
                            MyProvidersActivity::class.java
                        )
                    }

                    isProvider -> {

                        Intent(
                            this,
                            ProviderMonitoringActivity::class.java
                        )
                    }

                    else -> {

                        createNotificationsFallbackIntent()
                    }
                }
            }

            // ====================================================
            // OWN FINANCIAL ALERTS
            //
            // ALLOWANCE_LOW / UNUSUAL_SPENDING /
            // FINANCIAL_RISK refer to the authenticated user's own
            // finances, whether Student or Provider.
            // ====================================================

            NotificationHelper.TYPE_ALLOWANCE_LOW,
            NotificationHelper.TYPE_UNUSUAL_SPENDING,
            NotificationHelper.TYPE_FINANCIAL_RISK -> {

                when {

                    isStudent -> {

                        Intent(
                            this,
                            StudentHomeActivity::class.java
                        )
                    }

                    isProvider -> {

                        Intent(
                            this,
                            ProviderHomeActivity::class.java
                        )
                    }

                    else -> {

                        createNotificationsFallbackIntent()
                    }
                }
            }

            // ====================================================
            // ALLOWANCE CYCLE ENDED
            // ====================================================

            NotificationHelper.TYPE_ALLOWANCE_CYCLE_ENDED -> {

                when {

                    isStudent -> {

                        Intent(
                            this,
                            StudentHomeActivity::class.java
                        )
                    }

                    isProvider -> {

                        Intent(
                            this,
                            ProviderHomeActivity::class.java
                        )
                    }

                    else -> {

                        createNotificationsFallbackIntent()
                    }
                }
            }

            // ====================================================
            // PROVIDER ASSIGNED / ADDED STUDENT ALLOWANCE
            // ====================================================

            NotificationHelper.TYPE_PROVIDER_ALLOWANCE_SET,
            NotificationHelper.TYPE_PROVIDER_ALLOWANCE_ADDED -> {

                if (isStudent) {

                    Intent(
                        this,
                        StudentHomeActivity::class.java
                    )

                } else {

                    createNotificationsFallbackIntent()
                }
            }

            // ====================================================
            // PROVIDER MONITORING ALERTS ABOUT A STUDENT
            // ====================================================

            NotificationHelper.TYPE_STUDENT_ALLOWANCE_LOW,
            NotificationHelper.TYPE_STUDENT_UNUSUAL_SPENDING,
            NotificationHelper.TYPE_STUDENT_FINANCIAL_RISK,
            NotificationHelper.TYPE_STUDENT_BUDGET_EXCEEDED,
            NotificationHelper.TYPE_STUDENT_FORECAST_UPDATE,
            NotificationHelper.TYPE_STUDENT_ALLOWANCE_CYCLE_ENDED -> {

                if (
                    isProvider &&
                    !studentId.isNullOrBlank()
                ) {

                    Intent(
                        this,
                        ProviderMonitoringSummaryActivity::class.java
                    ).apply {

                        putExtra(
                            EXTRA_STUDENT_ID_FOR_MONITORING,
                            studentId
                        )
                    }

                } else if (isProvider) {

                    /*
                     * Do not open the summary without a student ID.
                     */
                    Intent(
                        this,
                        ProviderMonitoringActivity::class.java
                    )

                } else {

                    createNotificationsFallbackIntent()
                }
            }

            // ====================================================
            // OWN BUDGET / FORECAST
            //
            // Both Student and Provider may use their own Analytics.
            // Linked-student monitoring alerts use STUDENT_* types
            // instead and therefore never reach this branch.
            // ====================================================

            NotificationHelper.TYPE_BUDGET_EXCEEDED,
            NotificationHelper.TYPE_FORECAST_UPDATE -> {

                if (
                    isStudent ||
                    isProvider
                ) {

                    Intent(
                        this,
                        AnalyticsActivity::class.java
                    )

                } else {

                    createNotificationsFallbackIntent()
                }
            }

            // ====================================================
            // OWN EXPENSE REMINDERS
            // ====================================================

            NotificationHelper.TYPE_DAILY_REMINDER,
            NotificationHelper.TYPE_INACTIVITY_REMINDER -> {

                when {

                    isStudent -> {

                        Intent(
                            this,
                            StudentHomeActivity::class.java
                        )
                    }

                    isProvider -> {

                        Intent(
                            this,
                            ProviderHomeActivity::class.java
                        )
                    }

                    else -> {

                        createNotificationsFallbackIntent()
                    }
                }
            }

            // ====================================================
            // UNKNOWN / GENERAL
            // ====================================================

            else -> {

                createNotificationsFallbackIntent()
            }
        }
    }

    // ============================================================
    // NOTIFICATIONS FALLBACK
    // ============================================================

    private fun createNotificationsFallbackIntent(): Intent {

        return Intent(
            this,
            NotificationsActivity::class.java
        )
    }

    // ============================================================
    // LOGIN
    // ============================================================

    private fun navigateToLogin() {

        if (isFinishing) {
            return
        }

        Log.d(
            TAG_SESSION,
            "Opening LoginActivity."
        )

        val loginIntent =
            Intent(
                this,
                LoginActivity::class.java
            )

        startActivityWithFlags(
            loginIntent
        )
    }

    // ============================================================
    // START DESTINATION
    // ============================================================

    private fun startActivityWithFlags(
        targetIntent: Intent
    ) {

        if (isFinishing) {
            return
        }

        targetIntent.flags =
            Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK

        startActivity(
            targetIntent
        )

        finish()
    }

    // ============================================================
    // CONSTANTS
    // ============================================================

    companion object {

        private const val TAG_SESSION =
            "SESSION_DEBUG"

        private const val TAG_FCM =
            "FCM_TOKEN_UPDATE"

        private const val TAG_NOTIFICATION =
            "NOTIFICATION_NAVIGATION"

        private const val TAG_NOTIFICATION_PERMISSION =
            "NOTIFICATION_PERMISSION"

        private const val ROLE_STUDENT =
            "Student"

        private const val ROLE_PROVIDER =
            "Provider"

        /*
         * ProviderMonitoringSummaryActivity currently expects
         * exactly "STUDENT_ID".
         */
        private const val EXTRA_STUDENT_ID_FOR_MONITORING =
            "STUDENT_ID"
    }
}
