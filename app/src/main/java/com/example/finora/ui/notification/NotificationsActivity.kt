package com.example.finora.ui.notification

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.finora.data.model.Notification
import com.example.finora.data.repository.AuthRepository
import com.example.finora.databinding.ActivityNotificationsBinding
import com.example.finora.ui.analytics.AnalyticsActivity
import com.example.finora.ui.home.ProviderHomeActivity
import com.example.finora.ui.home.StudentHomeActivity
import com.example.finora.ui.monitoring.MyProvidersActivity
import com.example.finora.ui.monitoring.ProviderMonitoringActivity
import com.example.finora.ui.monitoring.ProviderMonitoringSummaryActivity
import com.example.finora.utils.NotificationHelper
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch

class NotificationsActivity : AppCompatActivity() {

    private lateinit var binding:
            ActivityNotificationsBinding

    private val viewModel:
            NotificationViewModel by viewModels()

    private val authRepository by lazy {
        AuthRepository()
    }

    private val adapter by lazy {
        NotificationsAdapter { notification ->
            onNotificationClicked(notification)
        }
    }

    private val processedNotificationIds =
        mutableSetOf<String>()

    private var currentUserId: String? =
        null

    private var userRole: String? =
        null

    private var isRoleLoading =
        true

    // ============================================================
    // ACTIVITY
    // ============================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        binding =
            ActivityNotificationsBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        setupToolbar()

        setupRecyclerView()

        setupObservers()

        setupListeners()

        initializeUser()
    }

    // ============================================================
    // USER
    // ============================================================

    private fun initializeUser() {

        val userId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (userId.isNullOrBlank()) {

            Toast.makeText(
                this,
                "Your session has expired. Please log in again.",
                Toast.LENGTH_SHORT
            ).show()

            finish()
            return
        }

        currentUserId =
            userId

        viewModel.loadNotifications(
            userId
        )

        viewModel.startUnreadCountListener(
            userId
        )

        fetchUserRole(
            userId
        )
    }

    // ============================================================
    // USER ROLE
    // ============================================================

    private fun fetchUserRole(
        userId: String
    ) {

        isRoleLoading =
            true

        lifecycleScope.launch {

            authRepository
                .getUserData(
                    userId
                )
                .onSuccess { user ->

                    userRole =
                        user.role
                            .trim()
                            .takeIf {
                                it.isNotBlank()
                            }

                    isRoleLoading =
                        false
                }
                .onFailure {

                    userRole =
                        null

                    isRoleLoading =
                        false

                    Toast.makeText(
                        this@NotificationsActivity,
                        "Unable to determine your account role.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }
    }

    // ============================================================
    // TOOLBAR
    // ============================================================

    private fun setupToolbar() {

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }
    }

    // ============================================================
    // RECYCLER VIEW
    // ============================================================

    private fun setupRecyclerView() {

        binding.rvNotifications.apply {

            layoutManager =
                LinearLayoutManager(
                    this@NotificationsActivity
                )

            adapter =
                this@NotificationsActivity.adapter

            setHasFixedSize(true)
        }
    }

    // ============================================================
    // OBSERVERS
    // ============================================================

    private fun setupObservers() {

        // --------------------------------------------------------
        // Notification list
        // --------------------------------------------------------

        viewModel.notifications.observe(
            this
        ) { notifications ->

            adapter.submitList(
                notifications
            )

            updateEmptyState(
                notifications
            )
        }

        // --------------------------------------------------------
        // Loading
        // --------------------------------------------------------

        viewModel.isLoading.observe(
            this
        ) { loading ->

            binding.progressBar.isVisible =
                loading

            binding.swipeRefresh.isRefreshing =
                loading
        }

        // --------------------------------------------------------
        // Errors
        // --------------------------------------------------------

        viewModel.error.observe(
            this
        ) { message ->

            if (!message.isNullOrBlank()) {

                Toast.makeText(
                    this,
                    message,
                    Toast.LENGTH_SHORT
                ).show()

                viewModel.clearError()
            }
        }

        // --------------------------------------------------------
        // Actions
        // --------------------------------------------------------

        viewModel.actionResult.observe(
            this
        ) { result ->

            when (result) {

                NotificationViewModel
                    .NotificationActionResult
                    .AllMarkedAsRead -> {

                    Toast.makeText(
                        this,
                        "All notifications marked as read.",
                        Toast.LENGTH_SHORT
                    ).show()

                    viewModel.clearActionResult()
                }

                NotificationViewModel
                    .NotificationActionResult
                    .AllCleared -> {

                    Toast.makeText(
                        this,
                        "All notifications cleared.",
                        Toast.LENGTH_SHORT
                    ).show()

                    viewModel.clearActionResult()
                }

                is NotificationViewModel
                .NotificationActionResult
                .Error -> {

                    Toast.makeText(
                        this,
                        result.message,
                        Toast.LENGTH_SHORT
                    ).show()

                    viewModel.clearActionResult()
                }

                null -> Unit
            }
        }
    }

    // ============================================================
    // EMPTY STATE
    // ============================================================

    private fun updateEmptyState(
        notifications: List<Notification>
    ) {

        val isEmpty =
            notifications.isEmpty()

        binding.llEmptyState.isVisible =
            isEmpty

        binding.rvNotifications.isVisible =
            !isEmpty

        binding.btnClearAll.isVisible =
            !isEmpty

        binding.btnMarkAllRead.isVisible =
            notifications.any {
                !it.isRead
            }
    }

    // ============================================================
    // LISTENERS
    // ============================================================

    private fun setupListeners() {

        // --------------------------------------------------------
        // Swipe refresh
        // --------------------------------------------------------

        binding.swipeRefresh
            .setOnRefreshListener {

                viewModel.refreshNotifications()
            }

        // --------------------------------------------------------
        // Mark all as read
        // --------------------------------------------------------

        binding.btnMarkAllRead
            .setOnClickListener {

                val userId =
                    currentUserId

                if (userId.isNullOrBlank()) {

                    Toast.makeText(
                        this,
                        "Unable to identify the current user.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@setOnClickListener
                }

                viewModel.markAllAsRead(
                    userId
                )
            }

        // --------------------------------------------------------
        // Clear all
        // --------------------------------------------------------

        binding.btnClearAll
            .setOnClickListener {

                showClearAllConfirmation()
            }
    }

    // ============================================================
    // CLEAR ALL
    // ============================================================

    private fun showClearAllConfirmation() {

        val userId =
            currentUserId

        if (userId.isNullOrBlank()) {

            Toast.makeText(
                this,
                "Unable to identify the current user.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        if (adapter.currentList.isEmpty()) {
            return
        }

        AlertDialog.Builder(this)
            .setTitle(
                "Clear Notifications"
            )
            .setMessage(
                "Are you sure you want to clear all notifications?"
            )
            .setNegativeButton(
                "Cancel",
                null
            )
            .setPositiveButton(
                "Clear"
            ) { _, _ ->

                viewModel.clearAll(
                    userId
                )
            }
            .show()
    }

    // ============================================================
    // NOTIFICATION CLICK
    // ============================================================

    private fun onNotificationClicked(
        notification: Notification
    ) {

        if (
            notification.id.isNotBlank() &&
            processedNotificationIds.contains(
                notification.id
            )
        ) {

            return
        }

        if (notification.id.isNotBlank()) {

            processedNotificationIds.add(
                notification.id
            )
        }

        if (!notification.isRead) {

            updateNotificationLocallyAsRead(
                notification
            )

            if (notification.id.isNotBlank()) {

                viewModel.markAsRead(
                    notification.id
                )
            }
        }

        handleNotificationClick(
            notification
        )

        if (notification.id.isNotBlank()) {

            binding.root.postDelayed(
                {

                    processedNotificationIds.remove(
                        notification.id
                    )
                },
                CLICK_DEBOUNCE_MS
            )
        }
    }

    // ============================================================
    // OPTIMISTIC READ UPDATE
    // ============================================================

    private fun updateNotificationLocallyAsRead(
        notification: Notification
    ) {

        val updatedList =
            adapter.currentList.map { item ->

                if (
                    item.id ==
                    notification.id
                ) {

                    item.copy(
                        isRead = true
                    )

                } else {

                    item
                }
            }

        adapter.submitList(
            updatedList
        )

        binding.btnMarkAllRead.isVisible =
            updatedList.any {
                !it.isRead
            }
    }

    // ============================================================
    // NOTIFICATION NAVIGATION
    // ============================================================

    private fun handleNotificationClick(
        notification: Notification
    ) {

        if (isRoleLoading) {

            Toast.makeText(
                this,
                "Loading your account information. Please try again.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val role =
            userRole

        if (role.isNullOrBlank()) {

            Toast.makeText(
                this,
                "Unable to open this notification because your account role could not be determined.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val type =
            NotificationHelper.normalizeType(
                notification.type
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

        when (type) {

            // ====================================================
            // LINK-RELATED
            // ====================================================

            NotificationHelper.TYPE_LINK_REQUEST,
            NotificationHelper.TYPE_LINK_APPROVED,
            NotificationHelper.TYPE_LINK_DECLINED,
            NotificationHelper.TYPE_LINK_EXPIRED,
            NotificationHelper.TYPE_ACCOUNT_UNLINKED -> {

                when {

                    isStudent -> {

                        startActivity(
                            Intent(
                                this,
                                MyProvidersActivity::class.java
                            )
                        )
                    }

                    isProvider -> {

                        startActivity(
                            Intent(
                                this,
                                ProviderMonitoringActivity::class.java
                            )
                        )
                    }

                    else -> {

                        showUnsupportedRoleMessage()
                    }
                }
            }

            // ====================================================
            // OWN FINANCIAL ALERTS
            //
            // Both Student and Provider manage their own finances.
            // ====================================================

            NotificationHelper.TYPE_ALLOWANCE_LOW,
            NotificationHelper.TYPE_UNUSUAL_SPENDING,
            NotificationHelper.TYPE_FINANCIAL_RISK -> {

                when {

                    isStudent -> {

                        openStudentHome()
                    }

                    isProvider -> {

                        openProviderHome()
                    }

                    else -> {

                        showUnsupportedRoleMessage()
                    }
                }
            }

            // ====================================================
            // PROVIDER MONITORING ALERTS ABOUT A LINKED STUDENT
            // ====================================================

            NotificationHelper.TYPE_STUDENT_ALLOWANCE_LOW,
            NotificationHelper.TYPE_STUDENT_UNUSUAL_SPENDING,
            NotificationHelper.TYPE_STUDENT_FINANCIAL_RISK -> {

                if (!isProvider) {

                    showNotificationUnavailableMessage()
                    return
                }

                val studentId =
                    notification.studentId
                        ?.trim()
                        ?.takeIf {
                            it.isNotBlank()
                        }

                if (studentId == null) {

                    Toast.makeText(
                        this,
                        "This notification does not contain the student information needed to open the monitoring summary.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return
                }

                startActivity(
                    Intent(
                        this,
                        ProviderMonitoringSummaryActivity::class.java
                    ).apply {

                        putExtra(
                            EXTRA_STUDENT_ID,
                            studentId
                        )
                    }
                )
            }

            // ====================================================
            // OWN ANALYTICS / FORECAST
            //
            // Both Student and Provider can use their own
            // analytics and forecasting features.
            // ====================================================

            NotificationHelper.TYPE_FORECAST_UPDATE,
            NotificationHelper.TYPE_BUDGET_EXCEEDED -> {

                if (
                    isStudent ||
                    isProvider
                ) {

                    startActivity(
                        Intent(
                            this,
                            AnalyticsActivity::class.java
                        )
                    )

                } else {

                    showUnsupportedRoleMessage()
                }
            }

            // ====================================================
            // OWN EXPENSE REMINDERS
            // ====================================================

            NotificationHelper.TYPE_DAILY_REMINDER,
            NotificationHelper.TYPE_INACTIVITY_REMINDER -> {

                when {

                    isStudent -> {

                        openStudentHome()
                    }

                    isProvider -> {

                        openProviderHome()
                    }

                    else -> {

                        showUnsupportedRoleMessage()
                    }
                }
            }

            // ====================================================
            // GENERAL / UNKNOWN
            // ====================================================

            else -> {

                Toast.makeText(
                    this,
                    "No additional page is available for this notification.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // ============================================================
    // HOME NAVIGATION
    // ============================================================

    private fun openStudentHome() {

        startActivity(
            Intent(
                this,
                StudentHomeActivity::class.java
            ).apply {

                addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
        )
    }

    private fun openProviderHome() {

        startActivity(
            Intent(
                this,
                ProviderHomeActivity::class.java
            ).apply {

                addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
        )
    }

    // ============================================================
    // MESSAGES
    // ============================================================

    private fun showUnsupportedRoleMessage() {

        Toast.makeText(
            this,
            "This notification is not available for your account role.",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showNotificationUnavailableMessage() {

        Toast.makeText(
            this,
            "This notification does not have a destination for your account.",
            Toast.LENGTH_SHORT
        ).show()
    }

    // ============================================================
    // CONSTANTS
    // ============================================================

    companion object {

        private const val ROLE_STUDENT =
            "Student"

        private const val ROLE_PROVIDER =
            "Provider"

        private const val EXTRA_STUDENT_ID =
            "STUDENT_ID"

        private const val CLICK_DEBOUNCE_MS =
            1_000L
    }
}