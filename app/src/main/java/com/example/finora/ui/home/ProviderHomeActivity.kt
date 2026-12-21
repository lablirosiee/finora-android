package com.example.finora.ui.home

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.bumptech.glide.signature.ObjectKey
import com.example.finora.R
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.databinding.ActivityProviderHomeBinding
import com.example.finora.databinding.DialogSetAllowanceBinding
import com.example.finora.ui.analytics.AnalyticsActivity
import com.example.finora.ui.expense.ExpenseActivity
import com.example.finora.ui.notification.NotificationViewModel
import com.example.finora.ui.notification.NotificationsActivity
import com.example.finora.ui.simulation.SimulationActivity
import com.example.finora.ui.settings.PersonalInformationActivity
import com.example.finora.utils.NavigationHelper
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.data.repository.NotificationRepository
import com.example.finora.service.ExpenseReminderScheduler
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import com.google.android.material.button.MaterialButton
import java.text.NumberFormat


class ProviderHomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProviderHomeBinding

    private val viewModel: HomeViewModel by viewModels()

    private val allowanceViewModel: AllowanceViewModel by viewModels()

    private val notificationViewModel: NotificationViewModel by viewModels()

    private val notificationRepository by lazy {
        NotificationRepository()
    }

    private lateinit var expenseAdapter: ExpenseAdapter

    private lateinit var reminderPreferences:
            ReminderPreferencesManager

// =========================================================
// ANDROID 13+ NOTIFICATION PERMISSION
// =========================================================

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            if (
                ::reminderPreferences.isInitialized
            ) {

                reminderPreferences
                    .notificationPermissionPrompted =
                    true
            }

            if (!granted) {

                android.util.Log.d(
                    "NOTIFICATION_PERMISSION",
                    "POST_NOTIFICATIONS permission denied from ProviderHomeActivity."
                )

            } else {

                android.util.Log.d(
                    "NOTIFICATION_PERMISSION",
                    "POST_NOTIFICATIONS permission granted from ProviderHomeActivity."
                )
            }
        }

    // =========================================================
    // ACTIVITY
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(
            savedInstanceState
        )

        binding =
            ActivityProviderHomeBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        // =====================================================
        // ACCOUNT-SCOPED NOTIFICATION PREFERENCES
        // =====================================================

        reminderPreferences =
            ReminderPreferencesManager(
                applicationContext
            )

        /*
         * Provider is also an independent Finora financial user.
         *
         * Therefore Provider receives:
         *
         * - own daily expense reminder
         * - own inactivity reminder
         * - own financial alerts
         * - own forecast alerts
         *
         * in addition to linked-student monitoring alerts.
         */
        ensureNotificationPermission()

        /*
         * Apply this Provider account's own notification schedule.
         *
         * This is particularly important when different accounts
         * share the same physical testing device.
         */
        rescheduleReminderForCurrentUser()

        setupRecyclerView()

        setupListeners()

        observeViewModel()

        setupForecastObserver()

        setupBottomNavigation()

        setupNotificationBadge()

        loadInitialData()
    }

    override fun onResume() {
        super.onResume()

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (!uid.isNullOrBlank()) {

            /*
             * HomeViewModel.loadInitialData() already performs the
             * complete Provider financial hydration flow:
             *
             * user -> allowance -> Room expenses -> Firestore expenses
             *
             * Do not trigger a second allowance restore here because
             * parallel restore jobs can race and temporarily make
             * Remaining Allowance, Today / This Week, and category
             * utilization disagree.
             */
            viewModel.loadInitialData(
                uid
            )
        }
    }


    // =========================================================
// NOTIFICATION PERMISSION
// =========================================================

    private fun ensureNotificationPermission() {

        if (
            Build.VERSION.SDK_INT <
            Build.VERSION_CODES.TIRAMISU
        ) {

            return
        }

        val permissionGranted =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (permissionGranted) {

            return
        }

        /*
         * Do not automatically ask twice if SplashActivity or the
         * Student/Provider home fallback already showed the Android
         * permission dialog on this installation.
         */
        if (
            reminderPreferences
                .notificationPermissionPrompted
        ) {

            return
        }

        reminderPreferences
            .notificationPermissionPrompted =
            true

        notificationPermissionLauncher.launch(
            Manifest.permission.POST_NOTIFICATIONS
        )
    }

// =========================================================
// REMINDER SCHEDULE
// =========================================================

    private fun rescheduleReminderForCurrentUser() {

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?.trim()

        if (
            uid.isNullOrBlank()
        ) {

            return
        }

        ExpenseReminderScheduler(
            applicationContext
        ).rescheduleAll()
    }
    // =========================================================
    // INITIAL DATA
    // =========================================================

    private fun loadInitialData() {

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                .orEmpty()

        if (uid.isBlank()) {
            return
        }

        /*
         * HomeViewModel is the single owner of Provider Home
         * financial hydration.
         */
        viewModel.loadInitialData(
            uid
        )

        /*
         * This is different from remote restoration:
         * it only retries legitimate unsynced local allowance changes.
         */
        allowanceViewModel
            .syncUnsyncedAllowances()

        notificationViewModel
            .startUnreadCountListener(
                uid
            )
    }

    // =========================================================
    // NOTIFICATION BADGE
    // =========================================================

    private fun setupNotificationBadge() {

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        notificationViewModel
            .startUnreadCountListener(
                currentUid
            )

        notificationViewModel
            .unreadCount
            .observe(this) { count ->

                val unreadCount =
                    count ?: 0

                if (unreadCount > 0) {

                    binding.notificationBadge.visibility =
                        View.VISIBLE

                    binding.notificationBadge.text =
                        if (unreadCount > 9) {
                            "9+"
                        } else {
                            unreadCount.toString()
                        }

                } else {

                    binding.notificationBadge.visibility =
                        View.GONE
                }
            }
    }

    // =========================================================
    // RECYCLER VIEW
    // =========================================================

    private fun setupRecyclerView() {

        expenseAdapter =
            ExpenseAdapter(

                onDeleteClick = { expense ->

                    showDeleteConfirmationDialog(
                        expense
                    )
                },

                onEditClick = { expense ->

                    val intent =
                        Intent(
                            this,
                            ExpenseActivity::class.java
                        ).apply {

                            putExtra(
                                "EXTRA_EXPENSE_ID",
                                expense.expenseId
                            )

                            putExtra(
                                "EXTRA_EDIT_MODE",
                                true
                            )
                        }

                    startActivity(
                        intent
                    )
                },

                /*
                 * Provider managing their own finances
                 * is NOT read-only.
                 *
                 * HomeViewModel will update this later
                 * if a linked Student is selected.
                 */
                isReadOnly = false
            )

        binding.rvExpenses.apply {

            layoutManager =
                LinearLayoutManager(
                    this@ProviderHomeActivity
                )

            adapter =
                expenseAdapter
        }
    }

    // =========================================================
    // DELETE EXPENSE
    // =========================================================

    private fun showDeleteConfirmationDialog(
        expense: com.example.finora.data.local.ExpenseEntity
    ) {

        AlertDialog.Builder(this)
            .setTitle(
                "Delete Expense"
            )
            .setMessage(
                "Are you sure you want to delete this expense?"
            )
            .setPositiveButton(
                "Delete"
            ) { _, _ ->

                viewModel.deleteExpense(expense) { success ->
                    Toast.makeText(
                        this,
                        if (success) "Expense deleted" else "Could not delete expense. Please try again.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(
                "Cancel",
                null
            )
            .show()
    }

    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        /*
         * Home profile shortcut.
         *
         * Both the profile photo and greeting open the authenticated
         * user's Personal Information screen. This does not affect any
         * Home dashboard financial observers or navigation state.
         */
        val openProfile =
            View.OnClickListener {

                startActivity(
                    Intent(
                        this,
                        PersonalInformationActivity::class.java
                    )
                )
            }

        binding.ivProfilePic
            .setOnClickListener(
                openProfile
            )

        binding.tvGreeting
            .setOnClickListener(
                openProfile
            )


        binding.btnNotifications
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        NotificationsActivity::class.java
                    )
                )
            }

        binding.btnSetAllowance
            .setOnClickListener {

                showSetAllowanceDialog()
            }

        binding.btnEditAllowance
            .setOnClickListener {

                showEditAllowanceDialog()
            }

        binding.btnAddExpense
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        ExpenseActivity::class.java
                    )
                )
            }

        binding.btnScanReceipt
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        SimulationActivity::class.java
                    )
                )
            }

        binding.btnAnalytics
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        AnalyticsActivity::class.java
                    )
                )
            }

        binding.btnEmptyAdd
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        ExpenseActivity::class.java
                    )
                )
            }

        binding.swipeRefresh
            .setOnRefreshListener {

                val uid =
                    FirebaseAuth
                        .getInstance()
                        .currentUser
                        ?.uid

                if (!uid.isNullOrBlank()) {

                    /*
                     * Refresh through HomeViewModel only so allowance
                     * and expense hydration remain serialized through
                     * one owner and do not race each other.
                     */
                    viewModel
                        .loadInitialData(
                            uid
                        )
                }

                binding.swipeRefresh.isRefreshing =
                    false
            }
    }

    // =========================================================
    // VIEW MODEL OBSERVERS
    // =========================================================

    private fun observeViewModel() {

        // -----------------------------------------------------
        // USER
        // -----------------------------------------------------

        viewModel.user
            .observe(this) { user ->

                if (user == null) {
                    return@observe
                }

                /*
                 * Display first name only.
                 *
                 * Full name stays stored in Firestore.
                 */
                val firstName =
                    user.name
                        .trim()
                        .split("\\s+".toRegex())
                        .firstOrNull()
                        .orEmpty()

                binding.tvGreeting.text =
                    if (firstName.isNotBlank()) {

                        "Hello, $firstName!"

                    } else {

                        "Hello!"
                    }

                val profileImageUrl =
                    user.profileImageUrl

                if (!profileImageUrl.isNullOrBlank()) {

                    Glide.with(
                        this@ProviderHomeActivity
                    )
                        .load(
                            profileImageUrl
                        )
                        .signature(
                            ObjectKey(
                                profileImageUrl
                            )
                        )
                        .placeholder(
                            R.drawable.ic_person
                        )
                        .error(
                            R.drawable.ic_person
                        )
                        .circleCrop()
                        .into(
                            binding.ivProfilePic
                        )

                } else {

                    binding.ivProfilePic
                        .setImageResource(
                            R.drawable.ic_person
                        )
                }
            }

        // -----------------------------------------------------
        // EXPENSES
        // -----------------------------------------------------

        viewModel.expenses
            .observe(this) { expenses ->

                /*
                 * RECENT TRANSACTIONS
                 *
                 * Home intentionally shows only the 10 newest
                 * non-deleted transactions. The complete expense
                 * history remains stored and available to the
                 * Expenses / Analytics modules.
                 */
                val recentExpenses =
                    expenses
                        .filter { expense ->
                            !expense.isDeleted
                        }
                        .sortedByDescending { expense ->
                            expense.expenseDate
                        }
                        .take(10)

                expenseAdapter
                    .submitList(
                        recentExpenses
                    )

                val isEmpty =
                    recentExpenses.isEmpty()

                binding.llEmptyState.visibility =
                    if (isEmpty) {

                        View.VISIBLE

                    } else {

                        View.GONE
                    }

                binding.rvExpenses.visibility =
                    if (isEmpty) {

                        View.GONE

                    } else {

                        View.VISIBLE
                    }
            }

        // -----------------------------------------------------
        // DASHBOARD
        // -----------------------------------------------------

        viewModel.dashboardData
            .observe(this) { data ->

                updateUI(
                    data
                )

                expenseAdapter
                    .setReadOnly(
                        data.isReadOnly
                    )
            }

        // -----------------------------------------------------
        // ALLOWANCE
        // -----------------------------------------------------

        viewModel.allowance
            .observe(this) { allowance ->

                updateAllowanceCard(
                    allowance
                )

                refreshForecastForCurrentCycle()
            }

        // -----------------------------------------------------
        // EXPLICIT ALLOWANCE CYCLE STATE
        //
        // Provider is also an independent Finora financial user.
        // When the Provider's own cycle expires, request the same
        // backend ALLOWANCE_CYCLE_ENDED event used by Student Home.
        //
        // The backend:
        // - creates the Provider's own bell notification,
        // - sends the Provider's own FCM push,
        // - prevents duplicates per cycle,
        // - NEVER forwards Provider personal-finance expiry to
        //   linked Students.
        // -----------------------------------------------------

        viewModel.allowanceCycleState
            .observe(this) { state ->

                when (state) {

                    is com.example.finora.data.repository
                    .AllowanceRepository
                    .AllowanceCycleState.Active -> {

                        refreshForecastForCurrentCycle()
                    }

                    is com.example.finora.data.repository
                    .AllowanceRepository
                    .AllowanceCycleState.Expired -> {

                        /*
                         * Keep the old allowance row for history but
                         * make the current Provider Home state explicit.
                         */
                        binding.tvCurrentAllowance.text =
                            "₱0.00"

                        binding.tvAllowanceCycleDisplay.text =
                            "Allowance cycle ended"

                        binding.tvNextAllowanceDateDisplay.text =
                            "Cycle Ends: --"

                        binding.tvNextAllowance.text =
                            "Cycle Ends: --"

                        binding.btnSetAllowance.text =
                            "Set Allowance"

                        binding.btnEditAllowance.visibility =
                            View.GONE

                        binding.tvAllowanceUsed.text =
                            "₱0.00"

                        /*
                         * Do not leave an old GRU forecast/risk visible
                         * after the current allowance cycle has ended.
                         */
                        hideForecastForInactiveCycle()

                        lifecycleScope.launch {

                            notificationRepository
                                .notifyAllowanceCycleEnded()
                                .onFailure { exception ->

                                    android.util.Log.e(
                                        "ALLOWANCE_CYCLE_NOTIFICATION",
                                        "Unable to send Provider cycle-ended notification.",
                                        exception
                                    )
                                }
                        }
                    }

                    com.example.finora.data.repository
                        .AllowanceRepository
                        .AllowanceCycleState
                        .NoAllowance -> {

                        binding.tvCurrentAllowance.text =
                            "₱0.00"

                        binding.tvAllowanceCycleDisplay.text =
                            "No allowance set"

                        binding.tvNextAllowanceDateDisplay.text =
                            "Cycle Ends: --"

                        binding.tvNextAllowance.text =
                            "Cycle Ends: --"

                        binding.btnSetAllowance.text =
                            "Set Allowance"

                        binding.btnEditAllowance.visibility =
                            View.GONE

                        binding.tvAllowanceUsed.text =
                            "₱0.00"

                        hideForecastForInactiveCycle()
                    }
                }
            }
    }

    // =========================================================
    // FORECAST
    // =========================================================

    /**
     * Provider accounts can manage their own allowance and expenses.
     * Their personal forecast is valid only while their own allowance
     * cycle is active.
     */
    private fun hasActiveAllowanceCycle(): Boolean {

        val allowance =
            viewModel.allowance.value
                ?: return false

        val now =
            System.currentTimeMillis()

        return now >= allowance.cycleStartDate &&
                now <= allowance.cycleEndDate &&
                allowance.allowanceAmount > 0.0
    }


    /**
     * Hide the complete saved-forecast presentation when the current
     * Provider allowance cycle is expired or missing.
     */
    private fun hideForecastForInactiveCycle() {

        binding.cardForecastSummary.visibility =
            View.GONE

        binding.tvForecastUnavailable.visibility =
            View.GONE

        binding.tvForecastDate.visibility =
            View.GONE

        binding.tvRiskLevel.visibility =
            View.GONE

        binding.tvDaysRemaining.visibility =
            View.GONE
    }


    private fun refreshForecastForCurrentCycle() {

        if (!hasActiveAllowanceCycle()) {

            hideForecastForInactiveCycle()
            return
        }

        val forecast =
            viewModel.forecast.value

        if (forecast != null) {

            showForecast(
                forecast
            )

        } else {

            renderForecastState(
                viewModel.forecastState.value
                    ?: HomeViewModel.ForecastState.Idle
            )
        }
    }


    private fun setupForecastObserver() {

        lifecycleScope.launch {

            repeatOnLifecycle(
                Lifecycle.State.STARTED
            ) {

                viewModel.forecast
                    .collectLatest { forecast ->

                        if (!hasActiveAllowanceCycle()) {

                            hideForecastForInactiveCycle()
                            return@collectLatest
                        }

                        if (forecast != null) {

                            showForecast(
                                forecast
                            )

                        } else {

                            renderForecastState(
                                viewModel.forecastState.value
                                    ?: HomeViewModel.ForecastState.Idle
                            )
                        }
                    }
            }
        }

        viewModel.forecastState
            .observe(this) { state ->

                if (!hasActiveAllowanceCycle()) {

                    hideForecastForInactiveCycle()
                    return@observe
                }

                if (
                    viewModel.forecast.value == null ||
                    state !is HomeViewModel.ForecastState.Success
                ) {

                    renderForecastState(
                        state
                    )
                }
            }
    }

    private fun showForecast(
        forecast: com.example.finora.data.local.ForecastEntity
    ) {

        if (!hasActiveAllowanceCycle()) {

            hideForecastForInactiveCycle()
            return
        }

        binding.cardForecastSummary.visibility =
            View.VISIBLE

        binding.tvForecastUnavailable.visibility =
            View.GONE

        binding.tvForecastDate.visibility =
            View.VISIBLE

        binding.tvRiskLevel.visibility =
            View.VISIBLE

        binding.tvDaysRemaining.visibility =
            View.VISIBLE

        binding.tvAllowanceUsed.visibility =
            View.VISIBLE

        /*
         * Display the actual Stage 2 projection whenever Finora has
         * valid predicted days and a valid estimated date.
         *
         * Whether depletion happens BEFORE the next allowance is a
         * separate Stage 1 result and must not hide this projection.
         */
        val hasDepletionProjection =
            forecast.predictedDaysRemaining >= 0 &&
                    forecast.predictedDepletionDate > 0L

        android.util.Log.d(
            "FORECAST_HOME_UI",
            "Provider: days=${forecast.predictedDaysRemaining}, " +
                    "date=${forecast.predictedDepletionDate}, " +
                    "risk=${forecast.riskLevel}, " +
                    "hasProjection=$hasDepletionProjection"
        )

        if (hasDepletionProjection) {

            binding.tvForecastDate.text =
                SimpleDateFormat(
                    "MMM dd, yyyy",
                    Locale.getDefault()
                ).format(
                    Date(
                        forecast.predictedDepletionDate
                    )
                )

            binding.tvDaysRemaining.text =
                when (forecast.predictedDaysRemaining) {

                    0 ->
                        "Today"

                    1 ->
                        "1 Day"

                    else ->
                        "${forecast.predictedDaysRemaining} Days"
                }

        } else {

            binding.tvForecastDate.text =
                "Not expected before next allowance"

            binding.tvDaysRemaining.text =
                "Not expected"
        }

        binding.tvRiskLevel.text =
            forecast
                .riskLevel
                .uppercase(
                    Locale.getDefault()
                )

        updateForecastRiskColor(
            forecast.riskLevel
        )
    }

    private fun renderForecastState(
        state: HomeViewModel.ForecastState
    ) {

        if (!hasActiveAllowanceCycle()) {

            hideForecastForInactiveCycle()
            return
        }

        when (state) {

            HomeViewModel.ForecastState.Success -> {

                val forecast =
                    viewModel.forecast.value

                if (forecast != null) {
                    showForecast(
                        forecast
                    )
                }
            }

            HomeViewModel.ForecastState.Loading -> {

                if (viewModel.forecast.value == null) {

                    showForecastMessage(
                        "Updating your forecast..."
                    )
                }
            }

            is HomeViewModel.ForecastState.InsufficientHistory -> {

                showForecastMessage(
                    "Finora is learning your spending pattern.\n" +
                            "${state.availableTransactions} of " +
                            "${state.requiredTransactions} transactions recorded.\n" +
                            "${state.availableExpenseDays} of " +
                            "${state.requiredExpenseDays} expense days recorded."
                )
            }

            HomeViewModel.ForecastState.Offline -> {

                val savedForecast =
                    viewModel.forecast.value

                if (savedForecast != null) {

                    showForecast(
                        savedForecast
                    )

                } else {

                    showForecastMessage(
                        "Forecast temporarily offline. Connect to the internet to generate a new AI forecast."
                    )
                }
            }

            is HomeViewModel.ForecastState.Error -> {

                val message =
                    if (
                        state.message.contains(
                            "No allowance found",
                            ignoreCase = true
                        )
                    ) {

                        "Set up your allowance to start building your forecast."

                    } else {

                        state.message
                    }

                showForecastMessage(
                    message
                )
            }

            HomeViewModel.ForecastState.Idle -> {

                if (viewModel.forecast.value == null) {

                    showForecastMessage(
                        "Finora is preparing your forecast."
                    )
                }
            }
        }
    }

    private fun showForecastMessage(
        message: String
    ) {

        if (!hasActiveAllowanceCycle()) {

            hideForecastForInactiveCycle()
            return
        }

        binding.cardForecastSummary.visibility =
            View.VISIBLE

        binding.tvForecastUnavailable.visibility =
            View.VISIBLE

        binding.tvForecastUnavailable.text =
            message

        binding.tvForecastDate.visibility =
            View.INVISIBLE

        binding.tvRiskLevel.visibility =
            View.INVISIBLE

        binding.tvDaysRemaining.visibility =
            View.INVISIBLE

        binding.tvAllowanceUsed.visibility =
            View.VISIBLE
    }

    private fun updateForecastRiskColor(
        riskLevel: String
    ) {

        val riskColor =
            when (
                riskLevel.uppercase(
                    Locale.getDefault()
                )
            ) {

                "CRITICAL",
                "HIGH" ->
                    ContextCompat.getColor(
                        this,
                        R.color.error_red
                    )

                "MODERATE",
                "MEDIUM" ->
                    ContextCompat.getColor(
                        this,
                        R.color.warning_orange
                    )

                else ->
                    ContextCompat.getColor(
                        this,
                        R.color.success_green
                    )
            }

        binding.tvRiskLevel
            .setTextColor(
                riskColor
            )
    }

    // =========================================================
    // ALLOWANCE CARD
    // =========================================================

    private fun updateAllowanceCard(
        allowance: AllowanceEntity?
    ) {

        if (allowance != null) {

            val now =
                System.currentTimeMillis()

            val isActive =
                now >= allowance.cycleStartDate &&
                        now <= allowance.cycleEndDate

            if (isActive) {

                binding.tvCurrentAllowance.text =
                    String.format(
                        Locale.getDefault(),
                        "₱%,.2f",
                        allowance.allowanceAmount
                    )

                binding.tvAllowanceCycleDisplay.text =
                    "Cycle: ${allowance.allowanceCycle}"

                val sdf =
                    SimpleDateFormat(
                        "MMM dd, yyyy",
                        Locale.getDefault()
                    )

                val cycleEnd =
                    sdf.format(
                        Date(
                            allowance.cycleEndDate
                        )
                    )

                binding.tvNextAllowanceDateDisplay.text =
                    "Cycle Ends: $cycleEnd"

                binding.tvNextAllowance.text =
                    "Cycle Ends: $cycleEnd"

                binding.btnSetAllowance.text =
                    "Add Allowance"

                binding.btnEditAllowance.visibility =
                    View.VISIBLE

            } else {

                /*
                 * Keep the expired allowance record for history, but
                 * do not present it as the current allowance.
                 */
                binding.tvCurrentAllowance.text =
                    "₱0.00"

                binding.tvAllowanceCycleDisplay.text =
                    "Allowance cycle ended"

                binding.tvNextAllowanceDateDisplay.text =
                    "Cycle Ends: --"

                binding.tvNextAllowance.text =
                    "Cycle Ends: --"

                binding.btnSetAllowance.text =
                    "Set Allowance"

                binding.btnEditAllowance.visibility =
                    View.GONE

                binding.tvAllowanceUsed.text =
                    "₱0.00"
            }

        } else {

            binding.tvCurrentAllowance.text =
                "₱0.00"

            binding.tvAllowanceCycleDisplay.text =
                "No allowance set"

            binding.tvNextAllowanceDateDisplay.text =
                "Cycle Ends: --"

            binding.tvNextAllowance.text =
                "Cycle Ends: --"

            binding.btnSetAllowance.text =
                "Set Allowance"

            binding.btnEditAllowance.visibility =
                View.GONE

            binding.tvAllowanceUsed.text =
                "₱0.00"
        }
    }

    // =========================================================
    // SET / ADD ALLOWANCE
    // =========================================================

    private fun showSetAllowanceDialog() {

        showAllowanceDialog(
            editMode = false
        )
    }


    private fun showEditAllowanceDialog() {

        val allowance =
            viewModel.allowance.value

        val now =
            System.currentTimeMillis()

        val isActive =
            allowance != null &&
                    now >= allowance.cycleStartDate &&
                    now <= allowance.cycleEndDate

        if (
            allowance == null ||
            !isActive
        ) {

            Toast.makeText(
                this,
                "There is no active allowance to edit.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        showAllowanceDialog(
            editMode = true
        )
    }


    private fun showAllowanceDialog(
        editMode: Boolean
    ) {

        val dialogBinding =
            DialogSetAllowanceBinding.inflate(
                layoutInflater
            )

        val dialog =
            AlertDialog.Builder(
                this,
                com.google.android.material.R.style
                    .ThemeOverlay_MaterialComponents_MaterialAlertDialog
            )
                .setView(
                    dialogBinding.root
                )
                .create()

        val currentAllowance =
            viewModel.allowance.value

        val now =
            System.currentTimeMillis()

        val hasActiveCycle =
            currentAllowance != null &&
                    now >= currentAllowance.cycleStartDate &&
                    now <= currentAllowance.cycleEndDate

        val isEditing =
            editMode &&
                    hasActiveCycle &&
                    currentAllowance != null

        val isAdding =
            !isEditing &&
                    hasActiveCycle &&
                    currentAllowance != null

        val cycles =
            arrayOf(
                "Weekly",
                "Monthly"
            )

        val cycleAdapter =
            ArrayAdapter(
                this,
                android.R.layout.simple_dropdown_item_1line,
                cycles
            )

        dialogBinding.actvCycle
            .setAdapter(
                cycleAdapter
            )

        // =========================================================
        // MODE
        // =========================================================

        when {

            isEditing -> {

                val allowance =
                    currentAllowance!!

                val alreadySpent =
                    (
                            allowance.allowanceAmount -
                                    allowance.remainingAllowance
                            )
                        .coerceAtLeast(
                            0.0
                        )

                dialogBinding.tvDialogTitle.text =
                    "Edit Allowance"

                dialogBinding.tvDialogSubtitle.text =
                    "Correct your current allowance and category budgets without deleting existing expenses."

                dialogBinding.cardEditNotice.visibility =
                    View.VISIBLE

                dialogBinding.tvEditNotice.text =
                    String.format(
                        Locale.getDefault(),
                        "Already spent: ₱%,.2f. Your existing expenses stay unchanged, and the remaining balance will be recalculated automatically.",
                        alreadySpent
                    )

                dialogBinding.etAmount.setText(
                    String.format(
                        Locale.US,
                        "%.2f",
                        allowance.allowanceAmount
                    )
                )

                dialogBinding.actvCycle.setText(
                    allowance.allowanceCycle,
                    false
                )

                /*
                 * Active-cycle dates stay locked during correction.
                 * Changing the cycle could move recorded expenses
                 * into or out of the current cycle.
                 */
                dialogBinding.actvCycle.isEnabled =
                    false

                dialogBinding.tilCycle.isEnabled =
                    false

                dialogBinding.btnSave.text =
                    "Update Allowance"

                dialogBinding.tvAllocationInfo.text =
                    "Update the category budgets so their total still matches the allowance."

                dialogBinding.tvCycleInfo.text =
                    "The current allowance cycle and its dates will stay unchanged."
            }


            isAdding -> {

                val allowance =
                    currentAllowance!!

                dialogBinding.tvDialogTitle.text =
                    "Add Allowance"

                dialogBinding.tvDialogSubtitle.text =
                    "Add funds to your current allowance without restarting the active cycle."

                dialogBinding.cardEditNotice.visibility =
                    View.GONE

                dialogBinding.etAmount.setText(
                    ""
                )

                dialogBinding.actvCycle.setText(
                    allowance.allowanceCycle,
                    false
                )

                dialogBinding.actvCycle.isEnabled =
                    false

                dialogBinding.tilCycle.isEnabled =
                    false

                dialogBinding.btnSave.text =
                    "Add Allowance"

                dialogBinding.tvAllocationInfo.text =
                    "Allocate only the additional amount between Essential and Non-Essential expenses."

                dialogBinding.tvCycleInfo.text =
                    "Adding allowance will not restart or extend the current cycle."
            }


            else -> {

                dialogBinding.tvDialogTitle.text =
                    "Set Your Allowance"

                dialogBinding.tvDialogSubtitle.text =
                    "Set your allowance and divide it between Essential and Non-Essential expenses."

                dialogBinding.cardEditNotice.visibility =
                    View.GONE

                dialogBinding.etAmount.setText(
                    ""
                )

                dialogBinding.actvCycle.setText(
                    "",
                    false
                )

                dialogBinding.actvCycle.isEnabled =
                    true

                dialogBinding.tilCycle.isEnabled =
                    true

                dialogBinding.btnSave.text =
                    "Set Allowance"

                dialogBinding.tvAllocationInfo.text =
                    "Essential and Non-Essential allocations must equal your total allowance."

                dialogBinding.tvCycleInfo.text =
                    "The cycle end date is calculated automatically from the selected allowance cycle."
            }
        }

        // =========================================================
        // ALLOCATION METHOD
        // =========================================================

        var allocationMethod =
            if (
                isEditing &&
                currentAllowance
                    ?.allocationMethod
                    ?.equals(
                        "Percentage",
                        ignoreCase = true
                    ) == true
            ) {

                "Percentage"

            } else {

                "Amount"
            }


        fun updateAllocationInputDecorations() {

            val percentageMode =
                allocationMethod ==
                        "Percentage"

            dialogBinding.tilEssentialBudget.hint =
                if (percentageMode) {
                    "Essential Percentage"
                } else {
                    "Essential Budget"
                }

            dialogBinding.tilNonEssentialBudget.hint =
                if (percentageMode) {
                    "Non-Essential Percentage"
                } else {
                    "Non-Essential Budget"
                }

            dialogBinding.tilEssentialBudget.prefixText =
                if (percentageMode) {
                    null
                } else {
                    "₱"
                }

            dialogBinding.tilEssentialBudget.suffixText =
                if (percentageMode) {
                    "%"
                } else {
                    null
                }

            dialogBinding.tilNonEssentialBudget.prefixText =
                if (percentageMode) {
                    null
                } else {
                    "₱"
                }

            dialogBinding.tilNonEssentialBudget.suffixText =
                if (percentageMode) {
                    "%"
                } else {
                    null
                }
        }


        fun setAllocationValuesFromCurrentAllowance() {

            val allowance =
                currentAllowance
                    ?: return

            if (!isEditing) {
                return
            }

            if (
                allocationMethod ==
                "Percentage"
            ) {

                val total =
                    allowance.allowanceAmount

                val essentialPercent =
                    if (total > 0.0) {
                        allowance.essentialBudget /
                                total *
                                100.0
                    } else {
                        0.0
                    }

                val nonEssentialPercent =
                    if (total > 0.0) {
                        allowance.nonEssentialBudget /
                                total *
                                100.0
                    } else {
                        0.0
                    }

                dialogBinding.etEssentialBudget.setText(
                    String.format(
                        Locale.US,
                        "%.1f",
                        essentialPercent
                    )
                )

                dialogBinding.etNonEssentialBudget.setText(
                    String.format(
                        Locale.US,
                        "%.1f",
                        nonEssentialPercent
                    )
                )

            } else {

                dialogBinding.etEssentialBudget.setText(
                    String.format(
                        Locale.US,
                        "%.2f",
                        allowance.essentialBudget
                    )
                )

                dialogBinding.etNonEssentialBudget.setText(
                    String.format(
                        Locale.US,
                        "%.2f",
                        allowance.nonEssentialBudget
                    )
                )
            }
        }


        fun clearAllocationErrors() {

            dialogBinding.tilAmount.error =
                null

            dialogBinding.tilCycle.error =
                null

            dialogBinding.tilEssentialBudget.error =
                null

            dialogBinding.tilNonEssentialBudget.error =
                null
        }


        // =========================================================
        // FINORA BLUE TOGGLE
        // =========================================================

        val checkedStates =
            arrayOf(
                intArrayOf(
                    android.R.attr.state_checked
                ),
                intArrayOf()
            )

        val backgroundColors =
            intArrayOf(
                ContextCompat.getColor(
                    this,
                    R.color.finora_blue_600
                ),
                ContextCompat.getColor(
                    this,
                    R.color.white
                )
            )

        val textColors =
            intArrayOf(
                ContextCompat.getColor(
                    this,
                    R.color.white
                ),
                ContextCompat.getColor(
                    this,
                    R.color.finora_blue_600
                )
            )

        val backgroundTint =
            ColorStateList(
                checkedStates,
                backgroundColors
            )

        val textTint =
            ColorStateList(
                checkedStates,
                textColors
            )


        fun styleAllocationButton(
            button: MaterialButton
        ) {

            button.backgroundTintList =
                backgroundTint

            button.setTextColor(
                textTint
            )

            button.strokeColor =
                ColorStateList.valueOf(
                    ContextCompat.getColor(
                        this,
                        R.color.finora_blue_600
                    )
                )
        }


        styleAllocationButton(
            dialogBinding.btnAllocationAmount
        )

        styleAllocationButton(
            dialogBinding.btnAllocationPercentage
        )


        // =========================================================
        // LIVE SUMMARY
        // =========================================================

        fun updateAllocationSummary() {

            val totalAmount =
                dialogBinding.etAmount
                    .text
                    ?.toString()
                    ?.trim()
                    ?.toDoubleOrNull()
                    ?: 0.0

            val essentialInput =
                dialogBinding.etEssentialBudget
                    .text
                    ?.toString()
                    ?.trim()
                    ?.toDoubleOrNull()
                    ?: 0.0

            val nonEssentialInput =
                dialogBinding.etNonEssentialBudget
                    .text
                    ?.toString()
                    ?.trim()
                    ?.toDoubleOrNull()
                    ?: 0.0

            if (
                allocationMethod ==
                "Percentage"
            ) {

                val allocated =
                    essentialInput +
                            nonEssentialInput

                val remaining =
                    100.0 -
                            allocated

                dialogBinding.tvAllocationSummary.text =
                    String.format(
                        Locale.getDefault(),
                        "Allocated: %.1f%% of 100%%",
                        allocated
                    )

                dialogBinding.tvAllocationRemaining.text =
                    when {

                        kotlin.math.abs(
                            remaining
                        ) <= 0.01 -> {
                            "Fully allocated ✓"
                        }

                        remaining > 0.0 -> {
                            String.format(
                                Locale.getDefault(),
                                "Remaining to allocate: %.1f%%",
                                remaining
                            )
                        }

                        else -> {
                            String.format(
                                Locale.getDefault(),
                                "Over-allocated by: %.1f%%",
                                kotlin.math.abs(
                                    remaining
                                )
                            )
                        }
                    }

            } else {

                val allocated =
                    essentialInput +
                            nonEssentialInput

                val remaining =
                    totalAmount -
                            allocated

                dialogBinding.tvAllocationSummary.text =
                    String.format(
                        Locale.getDefault(),
                        "Allocated: ₱%,.2f of ₱%,.2f",
                        allocated,
                        totalAmount
                    )

                dialogBinding.tvAllocationRemaining.text =
                    when {

                        kotlin.math.abs(
                            remaining
                        ) <= 0.01 &&
                                totalAmount > 0.0 -> {
                            "Fully allocated ✓"
                        }

                        remaining >= 0.0 -> {
                            String.format(
                                Locale.getDefault(),
                                "Remaining to allocate: ₱%,.2f",
                                remaining
                            )
                        }

                        else -> {
                            String.format(
                                Locale.getDefault(),
                                "Over-allocated by: ₱%,.2f",
                                kotlin.math.abs(
                                    remaining
                                )
                            )
                        }
                    }
            }
        }


        val allocationWatcher =
            object : TextWatcher {

                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int
                ) {

                    clearAllocationErrors()

                    updateAllocationSummary()
                }

                override fun afterTextChanged(
                    s: Editable?
                ) = Unit
            }


        dialogBinding.etAmount
            .addTextChangedListener(
                allocationWatcher
            )

        dialogBinding.etEssentialBudget
            .addTextChangedListener(
                allocationWatcher
            )

        dialogBinding.etNonEssentialBudget
            .addTextChangedListener(
                allocationWatcher
            )


        // =========================================================
        // TOGGLE
        // =========================================================

        var initializingToggle =
            true

        dialogBinding.toggleAllocationMethod
            .addOnButtonCheckedListener {
                    _,
                    checkedId,
                    isChecked ->

                if (!isChecked) {
                    return@addOnButtonCheckedListener
                }

                allocationMethod =
                    if (
                        checkedId ==
                        R.id.btnAllocationPercentage
                    ) {

                        "Percentage"

                    } else {

                        "Amount"
                    }

                updateAllocationInputDecorations()

                /*
                 * In Edit mode, changing the input method should keep
                 * the existing budget values instead of clearing them.
                 */
                if (
                    isEditing &&
                    !initializingToggle
                ) {

                    setAllocationValuesFromCurrentAllowance()

                } else if (
                    !isEditing &&
                    !initializingToggle
                ) {

                    dialogBinding.etEssentialBudget.setText(
                        ""
                    )

                    dialogBinding.etNonEssentialBudget.setText(
                        ""
                    )
                }

                updateAllocationSummary()
            }


        if (
            allocationMethod ==
            "Percentage"
        ) {

            dialogBinding.toggleAllocationMethod.check(
                R.id.btnAllocationPercentage
            )

        } else {

            dialogBinding.toggleAllocationMethod.check(
                R.id.btnAllocationAmount
            )
        }

        updateAllocationInputDecorations()

        if (isEditing) {

            setAllocationValuesFromCurrentAllowance()
        }

        initializingToggle =
            false

        updateAllocationSummary()


        // =========================================================
        // CANCEL
        // =========================================================

        dialogBinding.btnCancel
            .setOnClickListener {

                dialog.dismiss()
            }


        // =========================================================
        // SAVE / UPDATE
        // =========================================================

        dialogBinding.btnSave
            .setOnClickListener {

                clearAllocationErrors()

                val amount =
                    dialogBinding.etAmount
                        .text
                        ?.toString()
                        ?.trim()
                        ?.toDoubleOrNull()

                if (
                    amount == null ||
                    amount <= 0.0
                ) {

                    dialogBinding.tilAmount.error =
                        when {

                            isEditing ->
                                "Enter a valid total allowance"

                            isAdding ->
                                "Enter a valid additional allowance"

                            else ->
                                "Enter a valid allowance amount"
                        }

                    return@setOnClickListener
                }


                val cycle =
                    if (
                        hasActiveCycle &&
                        currentAllowance != null
                    ) {

                        currentAllowance.allowanceCycle

                    } else {

                        dialogBinding.actvCycle
                            .text
                            ?.toString()
                            ?.trim()
                            .orEmpty()
                    }


                if (cycle.isBlank()) {

                    dialogBinding.tilCycle.error =
                        "Select a cycle"

                    return@setOnClickListener
                }


                val essentialInput =
                    dialogBinding.etEssentialBudget
                        .text
                        ?.toString()
                        ?.trim()
                        ?.toDoubleOrNull()

                val nonEssentialInput =
                    dialogBinding.etNonEssentialBudget
                        .text
                        ?.toString()
                        ?.trim()
                        ?.toDoubleOrNull()


                if (
                    essentialInput == null ||
                    essentialInput < 0.0
                ) {

                    dialogBinding.tilEssentialBudget.error =
                        "Enter a valid Essential allocation"

                    return@setOnClickListener
                }


                if (
                    nonEssentialInput == null ||
                    nonEssentialInput < 0.0
                ) {

                    dialogBinding.tilNonEssentialBudget.error =
                        "Enter a valid Non-Essential allocation"

                    return@setOnClickListener
                }


                val essentialBudget: Double
                val nonEssentialBudget: Double


                if (
                    allocationMethod ==
                    "Percentage"
                ) {

                    val percentageTotal =
                        essentialInput +
                                nonEssentialInput

                    if (
                        essentialInput > 100.0 ||
                        nonEssentialInput > 100.0
                    ) {

                        dialogBinding.tilNonEssentialBudget.error =
                            "Percentage cannot exceed 100%"

                        return@setOnClickListener
                    }

                    if (
                        kotlin.math.abs(
                            percentageTotal -
                                    100.0
                        ) > 0.01
                    ) {

                        dialogBinding.tilNonEssentialBudget.error =
                            "Essential and Non-Essential must total 100%"

                        return@setOnClickListener
                    }

                    essentialBudget =
                        amount *
                                (
                                        essentialInput /
                                                100.0
                                        )

                    nonEssentialBudget =
                        amount *
                                (
                                        nonEssentialInput /
                                                100.0
                                        )

                } else {

                    val allocationTotal =
                        essentialInput +
                                nonEssentialInput

                    if (
                        kotlin.math.abs(
                            allocationTotal -
                                    amount
                        ) > 0.01
                    ) {

                        dialogBinding.tilNonEssentialBudget.error =
                            "Category allocations must equal the allowance amount"

                        return@setOnClickListener
                    }

                    essentialBudget =
                        essentialInput

                    nonEssentialBudget =
                        nonEssentialInput
                }


                if (
                    isEditing &&
                    currentAllowance != null
                ) {

                    val alreadySpent =
                        (
                                currentAllowance.allowanceAmount -
                                        currentAllowance.remainingAllowance
                                )
                            .coerceAtLeast(
                                0.0
                            )

                    if (
                        amount + 0.01 <
                        alreadySpent
                    ) {

                        dialogBinding.tilAmount.error =
                            String.format(
                                Locale.getDefault(),
                                "Allowance cannot be lower than the ₱%,.2f already spent",
                                alreadySpent
                            )

                        return@setOnClickListener
                    }


                    AlertDialog.Builder(this)
                        .setTitle(
                            "Update Allowance?"
                        )
                        .setMessage(
                            "Your current allowance and category budgets will be corrected. Existing expenses and spending history will not be deleted."
                        )
                        .setNegativeButton(
                            "Cancel",
                            null
                        )
                        .setPositiveButton(
                            "Update"
                        ) { _, _ ->

                            executeEditAllowance(
                                amount =
                                    amount,

                                essentialBudget =
                                    essentialBudget,

                                nonEssentialBudget =
                                    nonEssentialBudget,

                                allocationMethod =
                                    allocationMethod
                            )

                            dialog.dismiss()
                        }
                        .show()

                    return@setOnClickListener
                }


                executeSaveAllowance(
                    amount =
                        amount,

                    cycle =
                        cycle,

                    essentialBudget =
                        essentialBudget,

                    nonEssentialBudget =
                        nonEssentialBudget,

                    allocationMethod =
                        allocationMethod,

                    isAdditionalAllowance =
                        isAdding
                )

                dialog.dismiss()
            }


        dialog.setOnShowListener {

            val width =
                (
                        resources.displayMetrics.widthPixels *
                                0.92f
                        )
                    .toInt()

            dialog.window
                ?.setLayout(
                    width,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                )
        }


        dialog.show()
    }

    // =========================================================
    // SAVE / ADD ALLOWANCE
    // =========================================================

    private fun executeSaveAllowance(
        amount: Double,
        cycle: String,
        essentialBudget: Double,
        nonEssentialBudget: Double,
        allocationMethod: String,
        isAdditionalAllowance: Boolean
    ) {

        val saved =
            viewModel.saveAllowance(

                amount =
                    amount,

                cycle =
                    cycle,

                essentialBudget =
                    essentialBudget,

                nonEssentialBudget =
                    nonEssentialBudget,

                allocationMethod =
                    allocationMethod
            )

        if (saved) {

            val message =
                if (isAdditionalAllowance) {

                    "Additional allowance added successfully"

                } else {

                    "Allowance cycle created successfully"
                }

            Toast.makeText(
                this,
                message,
                Toast.LENGTH_SHORT
            ).show()

        } else {

            Toast.makeText(
                this,
                "Unable to save allowance. Please check your allocation.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // =========================================================
    // UPDATE DASHBOARD UI
    // =========================================================

    private fun updateUI(
        data: HomeViewModel.DashboardData
    ) {

        renderBudgetUtilization(data)

        binding.tvRemainingAllowance.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                data.remainingAllowance
            )

        binding.progressAllowance.progress =
            data
                .progressPercentage
                .coerceIn(
                    0,
                    100
                )

        val statusColor =
            when (
                data.spendingStatus
            ) {

                "Overspending" ->
                    android.R.color.holo_red_dark

                "Warning" ->
                    android.R.color.holo_orange_dark

                else ->
                    android.R.color.holo_green_dark
            }

        binding.tvSpendingStatus.text =
            data.spendingStatus

        binding.tvSpendingStatus
            .setTextColor(
                ContextCompat.getColor(
                    this,
                    statusColor
                )
            )

        binding.tvTodayTotal.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                data.totalSpentToday
            )

        binding.tvWeeklyTotal.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                data.totalSpentWeekly
            )

        binding.tvEssentialPercent.text =
            "Essential ${data.essentialPercentage}%"

        binding.tvNonEssentialPercent.text =
            "Non-Essential ${data.nonEssentialPercentage}%"



        // -----------------------------------------------------
        // INSIGHT
        // -----------------------------------------------------

        binding.tvSpendInsight.text =
            data.insight

        // -----------------------------------------------------
        // FORECAST
        // -----------------------------------------------------
        /*
         * Forecast UI is rendered exclusively by setupForecastObserver().
         * Do not derive a forecast date or risk level from the allowance
         * cycle or spending percentage because that would look like a GRU
         * result even when no GRU forecast exists.
         */

        // -----------------------------------------------------
        // ALLOWANCE USED
        // -----------------------------------------------------

        binding.tvAllowanceUsed.text =
            viewModel
                .allowance
                .value
                ?.let { allowance ->

                    val used =
                        (
                                allowance.allowanceAmount -
                                        data.remainingAllowance
                                )
                            .coerceAtLeast(
                                0.0
                            )

                    String.format(
                        Locale.getDefault(),
                        "₱%,.2f",
                        used
                    )

                }
                ?: getString(
                    R.string.na_text
                )

        // -----------------------------------------------------
        // READ-ONLY STATE
        // -----------------------------------------------------

        binding.btnAddExpense.isEnabled =
            !data.isReadOnly

        binding.btnScanReceipt.isEnabled =
            !data.isReadOnly

        binding.btnEmptyAdd.isEnabled =
            !data.isReadOnly

        /*
         * Provider can manage their own allowance,
         * but should not modify the allowance of a
         * linked Student being monitored.
         */
        binding.btnSetAllowance.isEnabled =
            !data.isReadOnly

        // -----------------------------------------------------
        // RECOMMENDATION
        // -----------------------------------------------------

        if (
            data.recommendations.isNotEmpty()
        ) {

            binding.cardRecommendation.visibility =
                View.VISIBLE

            binding.tvRecommendationMessage.text =
                data
                    .recommendations
                    .first()
                    .message

        } else {

            binding.cardRecommendation.visibility =
                View.GONE
        }
    }


    // =========================================================
    // EDIT ACTIVE ALLOWANCE
    // =========================================================

    private fun executeEditAllowance(
        amount: Double,
        essentialBudget: Double,
        nonEssentialBudget: Double,
        allocationMethod: String
    ) {

        val updated =
            viewModel.editActiveAllowance(
                amount =
                    amount,

                essentialBudget =
                    essentialBudget,

                nonEssentialBudget =
                    nonEssentialBudget,

                allocationMethod =
                    allocationMethod
            )

        if (updated) {

            Toast.makeText(
                this,
                "Allowance updated successfully",
                Toast.LENGTH_SHORT
            ).show()

        } else {

            Toast.makeText(
                this,
                "Unable to update the current allowance.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // =========================================================
    // BOTTOM NAVIGATION
    // =========================================================

    private fun setupBottomNavigation() {

        NavigationHelper
            .setupProviderNavigation(
                this,
                binding.bottomNavigation
            )
    }
    // =========================================================
    // BUDGET UTILIZATION
    // =========================================================

    private fun renderBudgetUtilization(
        data: HomeViewModel.DashboardData
    ) {

        binding.tvOverallBudgetAmount.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f of ₱%,.2f used",
                data.totalSpent,
                data.totalAllowance
            )

        binding.tvOverallBudgetPercent.text =
            String.format(
                Locale.getDefault(),
                "%.1f%% utilized",
                data.overallUtilization
            )

        binding.progressOverallBudget.progress =
            data.overallUtilization
                .toInt()
                .coerceIn(0, 100)

        binding.tvEssentialBudgetAmount.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f of ₱%,.2f used",
                data.essentialSpent,
                data.essentialBudget
            )

        binding.tvEssentialBudgetPercent.text =
            String.format(
                Locale.getDefault(),
                "%.1f%% utilized",
                data.essentialBudgetUtilization
            )

        binding.progressEssentialBudget.progress =
            data.essentialBudgetUtilization
                .toInt()
                .coerceIn(0, 100)

        binding.tvEssentialBudgetStatus.text =
            data.essentialBudgetStatus

        applyBudgetStatusStyle(
            status = data.essentialBudgetStatus,
            statusView = binding.tvEssentialBudgetStatus,
            progressView = binding.progressEssentialBudget
        )

        binding.tvNonEssentialBudgetAmount.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f of ₱%,.2f used",
                data.nonEssentialSpent,
                data.nonEssentialBudget
            )

        binding.tvNonEssentialBudgetPercent.text =
            String.format(
                Locale.getDefault(),
                "%.1f%% utilized",
                data.nonEssentialBudgetUtilization
            )

        binding.progressNonEssentialBudget.progress =
            data.nonEssentialBudgetUtilization
                .toInt()
                .coerceIn(0, 100)

        binding.tvNonEssentialBudgetStatus.text =
            data.nonEssentialBudgetStatus

        applyBudgetStatusStyle(
            status = data.nonEssentialBudgetStatus,
            statusView = binding.tvNonEssentialBudgetStatus,
            progressView = binding.progressNonEssentialBudget
        )
    }

    private fun applyBudgetStatusStyle(
        status: String,
        statusView: android.widget.TextView,
        progressView: android.widget.ProgressBar
    ) {

        val colorRes =
            when (status) {

                "Budget Exceeded" ->
                    R.color.error_red

                "Approaching Limit" ->
                    R.color.warning_orange

                "Within Budget" ->
                    R.color.success_green

                else ->
                    R.color.text_secondary_light
            }

        val color =
            ContextCompat.getColor(
                this,
                colorRes
            )

        // Status text color
        statusView.setTextColor(color)

        // Progress bar color
        progressView.progressTintList =
            ColorStateList.valueOf(color)
    }

}

