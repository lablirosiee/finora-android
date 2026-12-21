package com.example.finora.ui.home

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.bumptech.glide.signature.ObjectKey
import com.example.finora.R
import com.example.finora.databinding.ActivityHomeBinding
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
import kotlin.math.max
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.data.repository.NotificationRepository
import com.example.finora.service.ExpenseReminderScheduler
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import com.google.android.material.button.MaterialButton
import java.text.NumberFormat

class StudentHomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHomeBinding

    private val viewModel: HomeViewModel by viewModels()

    private val allowanceViewModel: AllowanceViewModel by viewModels()

    private val notificationViewModel: NotificationViewModel by viewModels()

    private val notificationRepository by lazy {
        NotificationRepository()
    }

    private lateinit var expenseAdapter: ExpenseAdapter

    private lateinit var reminderPreferences:
            ReminderPreferencesManager

    /*
     * Tracks the exact pending Provider allocation state already
     * presented to the Student.
     *
     * Do NOT use updatedAt alone here. Provider top-ups may reuse the
     * same active cycle, while the important UI state is the amount
     * that is still unallocated.
     */
    private var lastProviderAllocationPromptKey: String? =
        null

    /*
     * Prevent the expired-cycle message from being shown
     * repeatedly for the same ended allowance cycle while
     * this Activity instance is alive.
     */
    private var expiredCyclePromptEndDate: Long? =
        null

    /*
     * True only when Home was opened from a Provider allowance
     * notification. The refreshed Firestore allowance then decides
     * whether the allocation dialog must be shown.
     */
    private var pendingProviderAllowanceRefresh: Boolean =
        false

    companion object {

        private const val EVENT_PROVIDER_ALLOWANCE_SET =
            "PROVIDER_ALLOWANCE_SET"

        private const val EVENT_PROVIDER_ALLOWANCE_ADDED =
            "PROVIDER_ALLOWANCE_ADDED"

        private const val EXTRA_NOTIFICATION_TYPE =
            "type"
    }

// =========================================================
// ANDROID 13+ NOTIFICATION PERMISSION
// =========================================================

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            /*
             * This is a device-level state.
             *
             * Regardless of whether the user grants or denies the
             * Android dialog, Finora records that the automatic prompt
             * has already been shown.
             */
            if (
                ::reminderPreferences.isInitialized
            ) {

                reminderPreferences
                    .notificationPermissionPrompted =
                    true
            }

            if (!granted) {

                /*
                 * Do not repeatedly ask here.
                 *
                 * The user can still enable notifications later from
                 * Finora Notification Settings or Android Settings.
                 */
                android.util.Log.d(
                    "NOTIFICATION_PERMISSION",
                    "POST_NOTIFICATIONS permission denied from StudentHomeActivity."
                )

            } else {

                android.util.Log.d(
                    "NOTIFICATION_PERMISSION",
                    "POST_NOTIFICATIONS permission granted from StudentHomeActivity."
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
            ActivityHomeBinding.inflate(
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
         * This is a fallback permission check.
         *
         * SplashActivity normally handles the first Android 13+
         * notification permission request.
         *
         * This protects flows that navigate directly here after
         * login/signup without passing through SplashActivity.
         */
        ensureNotificationPermission()

        /*
         * Reminder settings are UID-scoped.
         *
         * Reschedule when this authenticated account reaches its
         * home screen so an account switch immediately applies that
         * account's own reminder time/settings.
         *
         * Example:
         *
         * Student A = 8:00 PM
         * logout
         * Student B = 6:30 PM
         *
         * Student B's schedule replaces Student A's device schedule.
         */
        rescheduleReminderForCurrentUser()

        setupRecyclerView()

        setupListeners()

        setupBottomNavigation()

        observeViewModel()

        setupForecastObserver()

        setupNotificationBadge()

        loadInitialData()

        FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?.trim()
            ?.takeIf {
                it.isNotBlank()
            }
            ?.let { uid ->

                viewModel
                    .startCurrentAllowanceRealtimeListener(
                        uid
                    )
            }

        handleProviderAllowanceNotificationIntent(
            intent
        )
    }

    override fun onResume() {
        super.onResume()

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (!uid.isNullOrBlank()) {

            viewModel.loadInitialData(uid)

            /*
             * Start the real-time listener independently from Home
             * hydration. This is important because loadInitialData()
             * can be duplicate-skipped while the Activity is already
             * alive.
             */
            viewModel
                .startCurrentAllowanceRealtimeListener(
                    uid
                )

            /*
             * Fallback one-shot refresh after returning to Home.
             */
            viewModel
                .refreshCurrentAllowanceFromRemote()
        }
    }


    override fun onNewIntent(
        intent: Intent
    ) {

        super.onNewIntent(
            intent
        )

        setIntent(
            intent
        )

        handleProviderAllowanceNotificationIntent(
            intent
        )
    }


    private fun handleProviderAllowanceNotificationIntent(
        sourceIntent: Intent?
    ) {

        val notificationType =
            sourceIntent
                ?.getStringExtra(
                    EXTRA_NOTIFICATION_TYPE
                )
                ?.trim()
                ?.uppercase(
                    Locale.getDefault()
                )
                .orEmpty()

        val isProviderAllowanceEvent =
            notificationType ==
                    EVENT_PROVIDER_ALLOWANCE_SET ||
                    notificationType ==
                    EVENT_PROVIDER_ALLOWANCE_ADDED

        if (!isProviderAllowanceEvent) {
            return
        }

        pendingProviderAllowanceRefresh =
            true

        viewModel
            .refreshCurrentAllowanceFromRemote()

        sourceIntent?.removeExtra(
            EXTRA_NOTIFICATION_TYPE
        )
    }

    // =========================================================
// NOTIFICATION PERMISSION
// =========================================================

    private fun ensureNotificationPermission() {

        /*
         * Runtime POST_NOTIFICATIONS permission exists only on
         * Android 13 (API 33) and above.
         */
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
         * SplashActivity may already have shown the permission
         * dialog. Never automatically show it again.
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
         * HomeViewModel is the single owner of Home financial
         * hydration: user -> allowance -> Room expenses -> Firestore
         * expense restore.
         *
         * Keeping a second allowance restore here can race with that
         * sequence and make Remaining Allowance disagree with the
         * expense/category totals shown on Home.
         */
        viewModel.loadInitialData(uid)

        /*
         * Retrying genuinely unsynced local allowance changes is still
         * safe and remains separate from remote restoration.
         */
        allowanceViewModel
            .syncUnsyncedAllowances()

        notificationViewModel
            .startUnreadCountListener(uid)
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
            .startUnreadCountListener(currentUid)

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
    // FORECAST
    // =========================================================

    /**
     * A forecast is valid for display only while the currently
     * loaded allowance cycle is active.
     *
     * Expired AllowanceEntity rows remain in Room/Firestore for
     * history, so simply checking allowance != null is not enough.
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
     * Removes every forecast-only element from Home when there is
     * no active allowance cycle. This prevents an old saved
     * ForecastEntity from a previous cycle from remaining visible.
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


    /**
     * Re-evaluates the current forecast after allowance state changes.
     *
     * This is needed because allowance and forecast are observed
     * independently and may arrive in either order.
     */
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

                        updateCycleEndLabel()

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

        /*
         * Forecast state is separate from the saved ForecastEntity.
         * This lets Home match Analytics and correctly distinguish:
         * insufficient history, offline, loading, and actual failures.
         */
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

    private fun updateCycleEndLabel() {

        val allowance =
            viewModel.allowance.value

        val now =
            System.currentTimeMillis()

        val isActive =
            allowance != null &&
                    now >= allowance.cycleStartDate &&
                    now <= allowance.cycleEndDate &&
                    allowance.allowanceAmount > 0.0

        binding.tvNextAllowance.text =
            if (
                allowance != null &&
                isActive
            ) {

                val date =
                    SimpleDateFormat(
                        "MMM dd",
                        Locale.getDefault()
                    ).format(
                        Date(
                            allowance.cycleEndDate
                        )
                    )

                "Cycle Ends: $date"

            } else {

                "Cycle Ends: --"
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
            "Student: days=${forecast.predictedDaysRemaining}, " +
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

        /*
         * Allowance Used is a real current-cycle value, not an AI output.
         * Keep it visible even while the GRU is still learning.
         */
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

                "CRITICAL" ->
                    getColor(
                        R.color.error_red
                    )

                "HIGH" ->
                    getColor(
                        R.color.error_red
                    )

                "MODERATE" ->
                    getColor(
                        R.color.warning_orange
                    )

                else ->
                    getColor(
                        R.color.success_green
                    )
            }

        binding.tvRiskLevel
            .setTextColor(
                riskColor
            )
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

                    startActivity(intent)
                }
            )

        binding.rvExpenses.apply {

            layoutManager =
                LinearLayoutManager(
                    this@StudentHomeActivity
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

        binding.layoutToday
            .setOnClickListener {

                viewModel.setFilter(
                    "Today"
                )

                Toast.makeText(
                    this,
                    "Showing today's expenses",
                    Toast.LENGTH_SHORT
                ).show()
            }

        binding.layoutWeekly
            .setOnClickListener {

                viewModel.setFilter(
                    "Weekly"
                )

                Toast.makeText(
                    this,
                    "Showing this week's expenses",
                    Toast.LENGTH_SHORT
                ).show()
            }

        binding.btnSetAllowance
            .setOnClickListener {

                val allowance =
                    viewModel.allowance.value

                val now =
                    System.currentTimeMillis()

                val needsProviderAllocation =
                    allowance != null &&
                            allowance.setBy.equals(
                                "Provider",
                                ignoreCase = true
                            ) &&
                            !allowance.categoryAllocationConfigured &&
                            now >= allowance.cycleStartDate &&
                            now <= allowance.cycleEndDate

                if (
                    needsProviderAllocation &&
                    allowance != null
                ) {

                    showProviderCategoryAllocationDialog(
                        allowance
                    )

                } else {

                    showSetAllowanceDialog()
                }
            }

        binding.btnEditAllowance
            .setOnClickListener {

                showEditAllowanceDialog()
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

        binding.btnAddExpense
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        ExpenseActivity::class.java
                    )
                )
            }

        /*
         * Current activity_home.xml uses btnScanReceipt
         * as the Simulation dashboard action.
         */
        binding.btnScanReceipt
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        SimulationActivity::class.java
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
                     * HomeViewModel.loadInitialData() already restores
                     * the authenticated Student's allowance and hydrates
                     * expenses from Firestore into Room.
                     *
                     * Do not trigger a second allowance restore here.
                     * Keeping only one hydration owner prevents stale
                     * allowance state from racing against the expense
                     * recalculation used by Today / This Week and
                     * Essential / Non-Essential utilization.
                     */
                    viewModel
                        .loadInitialData(
                            uid
                        )

                    viewModel
                        .refreshCurrentAllowanceFromRemote()
                }

                binding.swipeRefresh.isRefreshing =
                    false
            }
    }

    // =========================================================
    // EXPIRED ALLOWANCE CYCLE
    // =========================================================

    private fun showExpiredAllowanceCycleDialog(
        allowance: com.example.finora.data.local.AllowanceEntity
    ) {

        val endedOn =
            SimpleDateFormat(
                "MMM dd, yyyy",
                Locale.getDefault()
            ).format(
                Date(
                    allowance.cycleEndDate
                )
            )

        AlertDialog.Builder(this)
            .setTitle(
                "Allowance Cycle Ended"
            )
            .setMessage(
                "Your ${allowance.allowanceCycle.lowercase(Locale.getDefault())} " +
                        "allowance cycle ended on $endedOn. " +
                        "Set a new allowance to continue budget tracking, " +
                        "or wait for your linked Provider to assign the next allowance."
            )
            .setNegativeButton(
                "Later",
                null
            )
            .setPositiveButton(
                "Set Allowance"
            ) { _, _ ->

                /*
                 * showAllowanceDialog() automatically enters NEW-CYCLE
                 * mode because the old allowance is already expired.
                 *
                 * Amount, cycle, Essential budget and Non-Essential
                 * budget therefore start fresh instead of carrying
                 * values from the historical cycle.
                 */
                showSetAllowanceDialog()
            }
            .show()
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

        if (
            allowance.setBy.equals(
                "Provider",
                ignoreCase = true
            )
        ) {

            Toast.makeText(
                this,
                "The total allowance and cycle were set by your Provider and cannot be edited.",
                Toast.LENGTH_LONG
            ).show()

            return
        }

        showAllowanceDialog(
            editMode = true
        )
    }


    // =========================================================
    // PROVIDER-SET CATEGORY ALLOCATION
    // =========================================================

    private fun showProviderCategoryAllocationDialog(
        allowance: com.example.finora.data.local.AllowanceEntity
    ) {

        val now =
            System.currentTimeMillis()

        val isActive =
            now >= allowance.cycleStartDate &&
                    now <= allowance.cycleEndDate

        if (
            !isActive ||
            !allowance.setBy.equals(
                "Provider",
                ignoreCase = true
            )
        ) {
            return
        }

        /*
         * IMPORTANT:
         *
         * Provider top-ups do NOT erase the Student's previous
         * Essential / Non-Essential allocation.
         *
         * Example:
         *   Existing total = 1,000
         *   Essential     =   700
         *   Non-Essential =   300
         *   Provider adds =   500
         *
         * Only the unallocated 500 is allocated here.
         * The previous 700 / 300 remains intact.
         */
        val existingEssentialBudget =
            allowance.essentialBudget
                .coerceAtLeast(
                    0.0
                )

        val existingNonEssentialBudget =
            allowance.nonEssentialBudget
                .coerceAtLeast(
                    0.0
                )

        val alreadyAllocated =
            existingEssentialBudget +
                    existingNonEssentialBudget

        val amountToAllocate =
            (
                    allowance.allowanceAmount -
                            alreadyAllocated
                    )
                .coerceAtLeast(
                    0.0
                )

        /*
         * Defensive safeguard:
         * if Room already says everything is allocated, there is
         * nothing meaningful for this dialog to do.
         */
        if (amountToAllocate <= 0.01) {

            Toast.makeText(
                this,
                "This allowance is already fully allocated.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val isAdditionalAllocation =
            alreadyAllocated > 0.01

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
                .setCancelable(
                    true
                )
                .create()

        dialogBinding.tvDialogTitle.text =
            if (isAdditionalAllocation) {
                "Allocate Additional Allowance"
            } else {
                "Allocate Your Allowance"
            }

        dialogBinding.tvDialogSubtitle.text =
            if (isAdditionalAllocation) {

                String.format(
                    Locale.getDefault(),
                    "Your Provider added ₱%,.2f to the current allowance. " +
                            "Allocate only this additional amount. " +
                            "Your previous category budgets will remain unchanged.",
                    amountToAllocate
                )

            } else {

                "Your Provider set the total allowance and cycle. " +
                        "Choose how much goes to Essential and Non-Essential."
            }

        dialogBinding.cardEditNotice.visibility =
            View.VISIBLE

        dialogBinding.tvEditNotice.text =
            if (isAdditionalAllocation) {

                String.format(
                    Locale.getDefault(),
                    "Existing allocation: Essential ₱%,.2f • Non-Essential ₱%,.2f. " +
                            "These amounts will be preserved and the new allocation will be added to them.",
                    existingEssentialBudget,
                    existingNonEssentialBudget
                )

            } else {

                "Provider-set total and cycle are locked. " +
                        "You can only configure the category allocation."
            }

        /*
         * The locked amount field intentionally shows ONLY the amount
         * that still needs category allocation, not the entire total.
         */
        dialogBinding.etAmount.setText(
            String.format(
                Locale.US,
                "%.2f",
                amountToAllocate
            )
        )

        dialogBinding.etAmount.isEnabled =
            false

        dialogBinding.tilAmount.isEnabled =
            false

        dialogBinding.tilAmount.hint =
            if (isAdditionalAllocation) {
                "Additional Allowance to Allocate"
            } else {
                "Allowance to Allocate"
            }

        dialogBinding.actvCycle.setText(
            allowance.allowanceCycle,
            false
        )

        dialogBinding.actvCycle.isEnabled =
            false

        dialogBinding.tilCycle.isEnabled =
            false

        dialogBinding.btnSave.text =
            "Save Allocation"

        dialogBinding.tvAllocationInfo.text =
            if (isAdditionalAllocation) {

                String.format(
                    Locale.getDefault(),
                    "Essential and Non-Essential must equal only the additional ₱%,.2f.",
                    amountToAllocate
                )

            } else {

                "Essential and Non-Essential must equal the Provider-set allowance."
            }

        dialogBinding.tvCycleInfo.text =
            "The Provider-set allowance amount and cycle cannot be changed by the Student."

        var allocationMethod =
            "Amount"

        fun updateInputMode() {

            val percentageMode =
                allocationMethod ==
                        "Percentage"

            dialogBinding.tilEssentialBudget.hint =
                if (percentageMode) {
                    "Essential Percentage"
                } else {
                    if (isAdditionalAllocation) {
                        "Additional Essential Budget"
                    } else {
                        "Essential Budget"
                    }
                }

            dialogBinding.tilNonEssentialBudget.hint =
                if (percentageMode) {
                    "Non-Essential Percentage"
                } else {
                    if (isAdditionalAllocation) {
                        "Additional Non-Essential Budget"
                    } else {
                        "Non-Essential Budget"
                    }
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

            dialogBinding.etEssentialBudget.setText("")
            dialogBinding.etNonEssentialBudget.setText("")
        }

        fun updateSummary() {

            val essential =
                dialogBinding.etEssentialBudget
                    .text
                    ?.toString()
                    ?.trim()
                    ?.toDoubleOrNull()
                    ?: 0.0

            val nonEssential =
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

                val totalPercent =
                    essential +
                            nonEssential

                dialogBinding.tvAllocationSummary.text =
                    String.format(
                        Locale.getDefault(),
                        "Additional allocation: %.1f%% of 100%%",
                        totalPercent
                    )

                dialogBinding.tvAllocationRemaining.text =
                    String.format(
                        Locale.getDefault(),
                        "Remaining to allocate: %.1f%%",
                        (100.0 - totalPercent)
                            .coerceAtLeast(
                                0.0
                            )
                    )

            } else {

                val allocated =
                    essential +
                            nonEssential

                dialogBinding.tvAllocationSummary.text =
                    String.format(
                        Locale.getDefault(),
                        "Allocated: ₱%,.2f of ₱%,.2f",
                        allocated,
                        amountToAllocate
                    )

                dialogBinding.tvAllocationRemaining.text =
                    String.format(
                        Locale.getDefault(),
                        "Remaining to allocate: ₱%,.2f",
                        (
                                amountToAllocate -
                                        allocated
                                )
                            .coerceAtLeast(
                                0.0
                            )
                    )
            }
        }

        dialogBinding.toggleAllocationMethod
            .check(
                dialogBinding.btnAllocationAmount.id
            )

        updateInputMode()
        updateSummary()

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
                        dialogBinding
                            .btnAllocationPercentage
                            .id
                    ) {
                        "Percentage"
                    } else {
                        "Amount"
                    }

                updateInputMode()
                updateSummary()
            }

        val watcher =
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

                    updateSummary()
                }

                override fun afterTextChanged(
                    s: Editable?
                ) = Unit
            }

        dialogBinding.etEssentialBudget
            .addTextChangedListener(
                watcher
            )

        dialogBinding.etNonEssentialBudget
            .addTextChangedListener(
                watcher
            )

        dialogBinding.btnCancel
            .setOnClickListener {

                dialog.dismiss()
            }

        dialogBinding.btnSave
            .setOnClickListener {

                dialogBinding.tilEssentialBudget.error =
                    null

                dialogBinding.tilNonEssentialBudget.error =
                    null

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

                val additionalEssentialBudget: Double
                val additionalNonEssentialBudget: Double

                if (
                    allocationMethod ==
                    "Percentage"
                ) {

                    if (
                        essentialInput > 100.0 ||
                        nonEssentialInput > 100.0 ||
                        kotlin.math.abs(
                            essentialInput +
                                    nonEssentialInput -
                                    100.0
                        ) > 0.01
                    ) {

                        dialogBinding.tilNonEssentialBudget.error =
                            "Essential and Non-Essential must total 100%"

                        return@setOnClickListener
                    }

                    /*
                     * Percentages apply ONLY to the new/unallocated amount.
                     */
                    additionalEssentialBudget =
                        amountToAllocate *
                                (
                                        essentialInput /
                                                100.0
                                        )

                    additionalNonEssentialBudget =
                        amountToAllocate *
                                (
                                        nonEssentialInput /
                                                100.0
                                        )

                } else {

                    if (
                        kotlin.math.abs(
                            essentialInput +
                                    nonEssentialInput -
                                    amountToAllocate
                        ) > 0.01
                    ) {

                        dialogBinding.tilNonEssentialBudget.error =
                            if (isAdditionalAllocation) {
                                "Additional allocations must equal the amount added by the Provider"
                            } else {
                                "Category allocations must equal the Provider-set allowance"
                            }

                        return@setOnClickListener
                    }

                    additionalEssentialBudget =
                        essentialInput

                    additionalNonEssentialBudget =
                        nonEssentialInput
                }

                /*
                 * HomeViewModel / AllowanceRepository expect FINAL category
                 * totals whose sum equals allowanceAmount.
                 *
                 * Therefore only the dialog works with the new amount;
                 * before saving, Finora adds it to the preserved budgets.
                 */
                val finalEssentialBudget =
                    existingEssentialBudget +
                            additionalEssentialBudget

                val finalNonEssentialBudget =
                    existingNonEssentialBudget +
                            additionalNonEssentialBudget

                if (
                    kotlin.math.abs(
                        finalEssentialBudget +
                                finalNonEssentialBudget -
                                allowance.allowanceAmount
                    ) > 0.01
                ) {

                    dialogBinding.tilNonEssentialBudget.error =
                        "Unable to reconcile the category allocation with the total allowance."

                    return@setOnClickListener
                }

                dialogBinding.btnSave.isEnabled =
                    false

                viewModel
                    .configureProviderCategoryAllocation(
                        essentialBudget =
                            finalEssentialBudget,

                        nonEssentialBudget =
                            finalNonEssentialBudget,

                        allocationMethod =
                            allocationMethod
                    ) { success, message ->

                        dialogBinding.btnSave.isEnabled =
                            true

                        if (success) {

                            /*
                             * The Room observer will clear the prompt key
                             * when categoryAllocationConfigured becomes true.
                             */

                            Toast.makeText(
                                this,
                                if (isAdditionalAllocation) {
                                    "Additional category allocation saved."
                                } else {
                                    "Category budget allocation saved."
                                },
                                Toast.LENGTH_SHORT
                            ).show()

                            dialog.dismiss()

                        } else {

                            Toast.makeText(
                                this,
                                message
                                    ?: "Unable to save category allocation.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
            }

        dialog.show()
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
                    "Set a fresh allowance for your new cycle and divide it between Essential and Non-Essential expenses."

                dialogBinding.cardEditNotice.visibility =
                    View.GONE

                /*
                 * IMPORTANT:
                 * Expired-cycle values are historical only.
                 * Start the next cycle with completely fresh inputs.
                 */
                dialogBinding.etAmount.setText(
                    ""
                )

                dialogBinding.etEssentialBudget.setText(
                    ""
                )

                dialogBinding.etNonEssentialBudget.setText(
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
            .setupStudentNavigation(
                this,
                binding.bottomNavigation
            )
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
                 * Complete name remains stored in Firestore.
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
                        this@StudentHomeActivity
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
        // ALLOWANCE
        // -----------------------------------------------------

        viewModel.allowance
            .observe(this) { allowance ->

                val now =
                    System.currentTimeMillis()

                val isActive =
                    allowance != null &&
                            now >= allowance.cycleStartDate &&
                            now <= allowance.cycleEndDate

                if (
                    allowance != null &&
                    isActive
                ) {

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
                        "Cycle Ends: ${
                            SimpleDateFormat(
                                "MMM dd",
                                Locale.getDefault()
                            ).format(
                                Date(
                                    allowance.cycleEndDate
                                )
                            )
                        }"

                    val providerSet =
                        allowance.setBy.equals(
                            "Provider",
                            ignoreCase = true
                        )

                    val alreadyAllocated =
                        allowance.essentialBudget.coerceAtLeast(0.0) +
                                allowance.nonEssentialBudget.coerceAtLeast(0.0)

                    val pendingProviderAllocation =
                        (
                                allowance.allowanceAmount -
                                        alreadyAllocated
                                )
                            .coerceAtLeast(0.0)

                    val needsProviderAllocation =
                        providerSet &&
                                !allowance.categoryAllocationConfigured &&
                                pendingProviderAllocation > 0.01

                    /*
                     * The prompt key represents the actual pending budget
                     * state, not only updatedAt.
                     *
                     * Example:
                     * total 1000 / allocated 1000 -> no prompt
                     * Provider +500:
                     * total 1500 / allocated 1000 -> prompt key changes
                     * Student allocates -> pending becomes 0 and key resets
                     * Provider +200:
                     * total 1700 / allocated 1500 -> a new key -> popup again
                     */
                    val providerAllocationPromptKey =
                        if (needsProviderAllocation) {
                            "${allowance.cycleId}|" +
                                    "${allowance.allowanceAmount}|" +
                                    "${allowance.essentialBudget}|" +
                                    "${allowance.nonEssentialBudget}|" +
                                    "$pendingProviderAllocation"
                        } else {
                            null
                        }

                    android.util.Log.d(
                        "PROVIDER_ALLOWANCE_POPUP",
                        "Allowance emission: " +
                                "amount=${allowance.allowanceAmount}, " +
                                "essential=${allowance.essentialBudget}, " +
                                "nonEssential=${allowance.nonEssentialBudget}, " +
                                "pending=$pendingProviderAllocation, " +
                                "configured=${allowance.categoryAllocationConfigured}, " +
                                "promptKey=$providerAllocationPromptKey, " +
                                "lastPromptKey=$lastProviderAllocationPromptKey, " +
                                "needsPrompt=$needsProviderAllocation"
                    )

                    binding.btnSetAllowance.text =
                        when {

                            needsProviderAllocation ->
                                "Set Category Budget"

                            else ->
                                "Add Allowance"
                        }

                    binding.btnEditAllowance.visibility =
                        if (!providerSet) {
                            View.VISIBLE
                        } else {
                            View.GONE
                        }

                    /*
                     * Once the Student has fully allocated the current
                     * allowance, clear the old prompt key. The next
                     * Provider top-up can then trigger a fresh popup.
                     */
                    if (!needsProviderAllocation) {

                        lastProviderAllocationPromptKey =
                            null

                        pendingProviderAllowanceRefresh =
                            false
                    }

                    if (
                        needsProviderAllocation &&
                        (
                                providerAllocationPromptKey !=
                                        lastProviderAllocationPromptKey ||
                                        pendingProviderAllowanceRefresh
                                )
                    ) {

                        lastProviderAllocationPromptKey =
                            providerAllocationPromptKey

                        pendingProviderAllowanceRefresh =
                            false

                        binding.root.post {

                            if (
                                !isFinishing &&
                                !isDestroyed
                            ) {

                                showProviderCategoryAllocationDialog(
                                    allowance
                                )
                            }
                        }
                    }

                } else {

                    /*
                     * NO ACTIVE CYCLE
                     *
                     * The old AllowanceEntity may still exist because
                     * expired cycles are preserved for history.
                     *
                     * Home must display a fresh/current-cycle state,
                     * not the old historical allowance amount.
                     */
                    binding.tvCurrentAllowance.text =
                        "₱0.00"

                    binding.tvAllowanceCycleDisplay.text =
                        if (allowance != null) {
                            "Allowance cycle ended"
                        } else {
                            "No allowance set"
                        }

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

                /*
                 * Today / This Week remain independent from
                 * allowance status, while allowance-dependent cards
                 * display zero / Not Set when no active cycle exists.
                 */
                refreshStudentFinancialCards()

                /*
                 * Allowance and forecast can update independently.
                 * Re-check visibility whenever allowance changes.
                 */
                refreshForecastForCurrentCycle()
            }


        // -----------------------------------------------------
        // EXPLICIT ALLOWANCE CYCLE STATE
        // -----------------------------------------------------

        viewModel.allowanceCycleState
            .observe(this) { state ->

                when (state) {

                    is com.example.finora.data.repository
                    .AllowanceRepository
                    .AllowanceCycleState.Active -> {

                        /*
                         * A new active cycle exists, so a future
                         * expired cycle may prompt again.
                         */
                        expiredCyclePromptEndDate =
                            null

                        refreshForecastForCurrentCycle()
                    }

                    is com.example.finora.data.repository
                    .AllowanceRepository
                    .AllowanceCycleState.Expired -> {

                        val expiredAllowance =
                            state.allowance

                        /*
                         * Ignore a stale Expired result when Home already
                         * holds a newer active allowance cycle.
                         *
                         * This prevents "Allowance Cycle Ended" from
                         * appearing after the Student or Provider has
                         * already created a new active cycle.
                         */
                        val currentAllowance =
                            viewModel.allowance.value

                        val currentTime =
                            System.currentTimeMillis()

                        val currentAllowanceIsActive =
                            currentAllowance != null &&
                                    currentTime >=
                                    currentAllowance.cycleStartDate &&
                                    currentTime <=
                                    currentAllowance.cycleEndDate &&
                                    currentAllowance.allowanceAmount > 0.0

                        val currentIsNewerOrDifferentCycle =
                            currentAllowance != null &&
                                    (
                                            currentAllowance.cycleId !=
                                                    expiredAllowance.cycleId ||
                                                    currentAllowance.cycleStartDate >=
                                                    expiredAllowance.cycleStartDate
                                            )

                        if (
                            currentAllowanceIsActive &&
                            currentIsNewerOrDifferentCycle
                        ) {

                            expiredCyclePromptEndDate =
                                null

                            android.util.Log.d(
                                "ALLOWANCE_CYCLE_UI",
                                "Ignored stale Expired state. " +
                                        "activeCycleId=${currentAllowance?.cycleId}, " +
                                        "expiredCycleId=${expiredAllowance.cycleId}"
                            )

                            refreshForecastForCurrentCycle()

                            return@observe
                        }

                        /*
                         * Current-cycle UI is intentionally reset.
                         * The expired record itself remains untouched
                         * in Room / Firebase for allowance history.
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

                        refreshStudentFinancialCards()

                        hideForecastForInactiveCycle()

                        lifecycleScope.launch {

                            notificationRepository
                                .notifyAllowanceCycleEnded()
                                .onFailure { exception ->

                                    android.util.Log.e(
                                        "ALLOWANCE_CYCLE_NOTIFICATION",
                                        "Unable to send cycle-ended notification.",
                                        exception
                                    )
                                }
                        }

                        if (
                            expiredCyclePromptEndDate !=
                            expiredAllowance.cycleEndDate
                        ) {

                            expiredCyclePromptEndDate =
                                expiredAllowance.cycleEndDate

                            binding.root.post {

                                if (
                                    !isFinishing &&
                                    !isDestroyed
                                ) {

                                    showExpiredAllowanceCycleDialog(
                                        expiredAllowance
                                    )
                                }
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

                        refreshStudentFinancialCards()

                        hideForecastForInactiveCycle()
                    }
                }
            }


        // -----------------------------------------------------
        // EXPENSES
        // -----------------------------------------------------

        /*
         * RECENT TRANSACTIONS
         *
         * Observe the complete Room-backed expense list just like
         * Provider Home. Today/This Week totals remain calculated
         * independently by HomeViewModel.dashboardData.
         *
         * This prevents a stale/empty filter state from hiding
         * valid Student transactions.
         */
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

                refreshStudentFinancialCards()
            }

        // -----------------------------------------------------
        // DASHBOARD DATA
        // -----------------------------------------------------

        viewModel.dashboardData
            .observe(this) { data ->

                /*
                 * Keep descriptive dashboard state here.
                 * Financial amounts are rendered from a single,
                 * consistent snapshot in refreshStudentFinancialCards().
                 */
                binding.tvSpendingStatus.text =
                    data.spendingStatus

                binding.tvSpendInsight.text =
                    "“${data.insight}”"

                refreshStudentFinancialCards()
            }

        // -----------------------------------------------------
        // SMART RECOMMENDATION
        // -----------------------------------------------------

        viewModel.recommendation
            .observe(this) { recommendation ->

                if (recommendation != null) {

                    binding.cardRecommendation.visibility =
                        View.VISIBLE

                    binding.tvRecommendationMessage.text =
                        recommendation.message

                    val recommendationColor =
                        when (
                            recommendation.priority
                        ) {

                            com.example.finora.data.model
                                .Priority.CRITICAL ->

                                getColor(
                                    R.color.error_red
                                )

                            com.example.finora.data.model
                                .Priority.HIGH ->

                                getColor(
                                    R.color.warning_orange
                                )

                            else ->

                                getColor(
                                    R.color.finora_blue_primary
                                )
                        }

                    binding.ivRecommendationIcon
                        .setColorFilter(
                            recommendationColor
                        )

                } else {

                    binding.cardRecommendation.visibility =
                        View.GONE
                }
            }
    }
    // =========================================================
    // STUDENT HOME FINANCIAL CARDS
    // =========================================================

    private fun refreshStudentFinancialCards() {

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?: return

        val expenses =
            viewModel
                .expenses
                .value
                .orEmpty()
                .filter { expense ->

                    expense.userId ==
                            currentUid &&
                            !expense.isDeleted &&
                            expense.amount.isFinite() &&
                            expense.amount > 0.0 &&
                            expense.expenseDate > 0L
                }

        val now =
            System.currentTimeMillis()

        // -----------------------------------------------------
        // TODAY
        // -----------------------------------------------------

        val todayStart =
            java.util.Calendar
                .getInstance()
                .apply {

                    timeInMillis =
                        now

                    set(
                        java.util.Calendar.HOUR_OF_DAY,
                        0
                    )

                    set(
                        java.util.Calendar.MINUTE,
                        0
                    )

                    set(
                        java.util.Calendar.SECOND,
                        0
                    )

                    set(
                        java.util.Calendar.MILLISECOND,
                        0
                    )
                }
                .timeInMillis

        val todayEnd =
            java.util.Calendar
                .getInstance()
                .apply {

                    timeInMillis =
                        todayStart

                    add(
                        java.util.Calendar.DAY_OF_YEAR,
                        1
                    )

                    add(
                        java.util.Calendar.MILLISECOND,
                        -1
                    )
                }
                .timeInMillis

        val todayTotal =
            expenses
                .filter {
                    it.expenseDate in
                            todayStart..todayEnd
                }
                .sumOf {
                    it.amount
                }

        // -----------------------------------------------------
        // CURRENT WEEK — MONDAY TO SUNDAY
        // -----------------------------------------------------

        val weekStart =
            java.util.Calendar
                .getInstance()
                .apply {

                    firstDayOfWeek =
                        java.util.Calendar.MONDAY

                    timeInMillis =
                        now

                    set(
                        java.util.Calendar.DAY_OF_WEEK,
                        java.util.Calendar.MONDAY
                    )

                    set(
                        java.util.Calendar.HOUR_OF_DAY,
                        0
                    )

                    set(
                        java.util.Calendar.MINUTE,
                        0
                    )

                    set(
                        java.util.Calendar.SECOND,
                        0
                    )

                    set(
                        java.util.Calendar.MILLISECOND,
                        0
                    )
                }
                .timeInMillis

        val weekEnd =
            java.util.Calendar
                .getInstance()
                .apply {

                    timeInMillis =
                        weekStart

                    add(
                        java.util.Calendar.DAY_OF_YEAR,
                        7
                    )

                    add(
                        java.util.Calendar.MILLISECOND,
                        -1
                    )
                }
                .timeInMillis

        val weekTotal =
            expenses
                .filter {
                    it.expenseDate in
                            weekStart..weekEnd
                }
                .sumOf {
                    it.amount
                }

        binding.tvTodayTotal.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                todayTotal
            )

        binding.tvWeeklyTotal.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                weekTotal
            )

        // -----------------------------------------------------
        // ACTIVE ALLOWANCE
        // -----------------------------------------------------

        val allowance =
            viewModel
                .allowance
                .value

        val hasActiveAllowance =
            allowance != null &&
                    now >= allowance.cycleStartDate &&
                    now <= allowance.cycleEndDate &&
                    allowance.allowanceAmount > 0.0

        if (
            !hasActiveAllowance ||
            allowance == null
        ) {

            binding.tvRemainingAllowance.text =
                "₱0.00"

            binding.tvAllowanceUsed.text =
                "₱0.00"

            binding.progressAllowance.progress =
                0

            binding.tvEssentialPercent.text =
                "Essential 0%"

            binding.tvNonEssentialPercent.text =
                "Non-Essential 0%"

            binding.tvOverallBudgetAmount.text =
                "₱0.00 of ₱0.00 used"

            binding.tvOverallBudgetPercent.text =
                "0.0% utilized"

            binding.progressOverallBudget.progress =
                0

            binding.tvEssentialBudgetAmount.text =
                "₱0.00 of ₱0.00 used"

            binding.tvEssentialBudgetPercent.text =
                "0.0% utilized"

            binding.progressEssentialBudget.progress =
                0

            binding.tvEssentialBudgetStatus.text =
                "Not Set"

            applyBudgetStatusStyle(
                status =
                    "Not Set",
                statusView =
                    binding.tvEssentialBudgetStatus,
                progressView =
                    binding.progressEssentialBudget
            )

            binding.tvNonEssentialBudgetAmount.text =
                "₱0.00 of ₱0.00 used"

            binding.tvNonEssentialBudgetPercent.text =
                "0.0% utilized"

            binding.progressNonEssentialBudget.progress =
                0

            binding.tvNonEssentialBudgetStatus.text =
                "Not Set"

            applyBudgetStatusStyle(
                status =
                    "Not Set",
                statusView =
                    binding.tvNonEssentialBudgetStatus,
                progressView =
                    binding.progressNonEssentialBudget
            )

            return
        }

        // -----------------------------------------------------
        // CURRENT ALLOWANCE CYCLE
        // -----------------------------------------------------

        val cycleExpenses =
            expenses
                .filter {
                    it.expenseDate in
                            allowance.cycleStartDate..
                            allowance.cycleEndDate
                }

        val totalSpent =
            cycleExpenses
                .sumOf {
                    it.amount
                }
                .coerceAtLeast(
                    0.0
                )

        val remaining =
            (
                    allowance.allowanceAmount -
                            totalSpent
                    )
                .coerceAtLeast(
                    0.0
                )

        val overallUtilization =
            if (
                allowance.allowanceAmount >
                0.0
            ) {

                totalSpent /
                        allowance.allowanceAmount *
                        100.0

            } else {

                0.0
            }

        binding.tvRemainingAllowance.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                remaining
            )

        binding.tvAllowanceUsed.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                totalSpent
            )

        binding.progressAllowance.progress =
            overallUtilization
                .toInt()
                .coerceIn(
                    0,
                    100
                )

        binding.tvOverallBudgetAmount.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f of ₱%,.2f used",
                totalSpent,
                allowance.allowanceAmount
            )

        binding.tvOverallBudgetPercent.text =
            String.format(
                Locale.getDefault(),
                "%.1f%% utilized",
                overallUtilization
            )

        binding.progressOverallBudget.progress =
            overallUtilization
                .toInt()
                .coerceIn(
                    0,
                    100
                )

        // -----------------------------------------------------
        // CATEGORY TOTALS
        // -----------------------------------------------------

        val essentialSpent =
            cycleExpenses
                .filter {
                    it.category.equals(
                        "Essential",
                        ignoreCase = true
                    )
                }
                .sumOf {
                    it.amount
                }

        val nonEssentialSpent =
            cycleExpenses
                .filter {
                    it.category.equals(
                        "Non-Essential",
                        ignoreCase = true
                    )
                }
                .sumOf {
                    it.amount
                }

        val categorizedSpent =
            essentialSpent +
                    nonEssentialSpent

        val essentialPercent =
            if (
                categorizedSpent > 0.0
            ) {

                (
                        essentialSpent /
                                categorizedSpent *
                                100.0
                        )
                    .toInt()
                    .coerceIn(
                        0,
                        100
                    )

            } else {

                0
            }

        val nonEssentialPercent =
            if (
                categorizedSpent > 0.0
            ) {

                100 -
                        essentialPercent

            } else {

                0
            }

        binding.tvEssentialPercent.text =
            "Essential $essentialPercent%"

        binding.tvNonEssentialPercent.text =
            "Non-Essential $nonEssentialPercent%"

        // -----------------------------------------------------
        // CATEGORY BUDGET UTILIZATION
        // -----------------------------------------------------

        val configured =
            allowance.categoryAllocationConfigured

        val essentialBudget =
            if (configured) {
                allowance.essentialBudget
                    .coerceAtLeast(
                        0.0
                    )
            } else {
                0.0
            }

        val nonEssentialBudget =
            if (configured) {
                allowance.nonEssentialBudget
                    .coerceAtLeast(
                        0.0
                    )
            } else {
                0.0
            }

        val essentialUtilization =
            if (
                configured &&
                essentialBudget > 0.0
            ) {

                essentialSpent /
                        essentialBudget *
                        100.0

            } else {

                0.0
            }

        val nonEssentialUtilization =
            if (
                configured &&
                nonEssentialBudget > 0.0
            ) {

                nonEssentialSpent /
                        nonEssentialBudget *
                        100.0

            } else {

                0.0
            }

        fun budgetStatus(
            spent: Double,
            budget: Double
        ): String {

            if (
                !configured ||
                budget <= 0.0
            ) {
                return "Not Set"
            }

            val utilization =
                spent /
                        budget *
                        100.0

            return when {

                utilization >= 100.0 ->
                    "Budget Exceeded"

                utilization >= 80.0 ->
                    "Approaching Limit"

                else ->
                    "Within Budget"
            }
        }

        val essentialStatus =
            budgetStatus(
                spent =
                    essentialSpent,
                budget =
                    essentialBudget
            )

        val nonEssentialStatus =
            budgetStatus(
                spent =
                    nonEssentialSpent,
                budget =
                    nonEssentialBudget
            )

        binding.tvEssentialBudgetAmount.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f of ₱%,.2f used",
                essentialSpent,
                essentialBudget
            )

        binding.tvEssentialBudgetPercent.text =
            String.format(
                Locale.getDefault(),
                "%.1f%% utilized",
                essentialUtilization
            )

        binding.progressEssentialBudget.progress =
            essentialUtilization
                .toInt()
                .coerceIn(
                    0,
                    100
                )

        binding.tvEssentialBudgetStatus.text =
            essentialStatus

        applyBudgetStatusStyle(
            status =
                essentialStatus,
            statusView =
                binding.tvEssentialBudgetStatus,
            progressView =
                binding.progressEssentialBudget
        )

        binding.tvNonEssentialBudgetAmount.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f of ₱%,.2f used",
                nonEssentialSpent,
                nonEssentialBudget
            )

        binding.tvNonEssentialBudgetPercent.text =
            String.format(
                Locale.getDefault(),
                "%.1f%% utilized",
                nonEssentialUtilization
            )

        binding.progressNonEssentialBudget.progress =
            nonEssentialUtilization
                .toInt()
                .coerceIn(
                    0,
                    100
                )

        binding.tvNonEssentialBudgetStatus.text =
            nonEssentialStatus

        applyBudgetStatusStyle(
            status =
                nonEssentialStatus,
            statusView =
                binding.tvNonEssentialBudgetStatus,
            progressView =
                binding.progressNonEssentialBudget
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
