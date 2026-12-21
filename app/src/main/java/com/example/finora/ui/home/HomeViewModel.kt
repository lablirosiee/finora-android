package com.example.finora.ui.home

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.local.ForecastEntity
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.data.model.Recommendation
import com.example.finora.data.model.User
import com.example.finora.data.remote.FirebaseAllowanceService
import com.example.finora.data.remote.FirebaseExpenseService
import com.example.finora.data.repository.AllowanceRepository
import com.example.finora.data.repository.AuthRepository
import com.example.finora.data.repository.ExpenseRepository
import com.example.finora.data.repository.ForecastRepository
import com.example.finora.data.repository.HomeRepository
import com.example.finora.data.repository.MonitoringRepository
import com.example.finora.data.repository.NotificationRepository
import com.example.finora.utils.RecommendationEngine
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HomeViewModel(
    application: Application
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "HomeViewModel"
        private const val ALLOWANCE_TAG = "ALLOWANCE_DEBUG"
    }

    // =========================================================
    // DATABASE
    // =========================================================

    private val database =
        AppDatabase.getDatabase(application)

    // =========================================================
    // REPOSITORIES
    // =========================================================

    private val repository =
        HomeRepository(
            database.expenseDao()
        )

    private val forecastRepository =
        ForecastRepository(
            application,
            database.forecastDao(),
            database.expenseDao(),
            database.allowanceDao(),
            FirebaseFirestore.getInstance(),
            FirebaseAuth.getInstance()
        )

    private val allowanceRepository =
        AllowanceRepository(
            database.allowanceDao(),
            FirebaseAllowanceService()
        )

    /*
     * Used to hydrate the authenticated user's Room expense cache
     * from Firestore and to recalculate the current allowance balance.
     *
     * Home still observes Room as its single reactive data source.
     */
    private val expenseRepository =
        ExpenseRepository(
            database.expenseDao(),
            FirebaseExpenseService()
        )

    private val authRepository =
        AuthRepository()

    /*
     * MonitoringRepository is used ONLY to retrieve the list
     * of linked Students for a Provider.
     *
     * It NEVER changes the Provider Home financial data.
     */
    private val monitoringRepository =
        MonitoringRepository()

    /*
     * Backend-owned financial notifications.
     *
     * HomeViewModel only decides WHEN a freshly generated forecast
     * qualifies as HIGH/CRITICAL. NotificationRepository then asks
     * FastAPI to create the in-app notification and attempt FCM.
     */
    private val notificationRepository =
        NotificationRepository()

    private val reminderPreferences =
        ReminderPreferencesManager(
            application.applicationContext
        )

    // =========================================================
    // CURRENT AUTHENTICATED USER
    // =========================================================

    private val _user =
        MutableLiveData<User?>()

    val user: LiveData<User?> =
        _user

    // =========================================================
    // REFRESH CURRENT ALLOWANCE FROM FIRESTORE
    // =========================================================

    fun refreshCurrentAllowanceFromRemote() {

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?.trim()
                .orEmpty()

        if (uid.isBlank()) {
            return
        }

        viewModelScope.launch {

            try {

                allowanceRepository
                    .refreshCurrentAllowanceFromRemote(
                        uid
                    )

                _allowanceCycleState.value =
                    allowanceRepository
                        .getAllowanceCycleState(
                            uid
                        )

                Log.d(
                    ALLOWANCE_TAG,
                    "Current allowance snapshot refreshed from Firestore for UID=$uid"
                )

            } catch (exception: Exception) {

                Log.e(
                    ALLOWANCE_TAG,
                    "Failed to refresh current allowance from Firestore: ${exception.message}",
                    exception
                )
            }
        }
    }


    // =========================================================
    // REAL-TIME CURRENT ALLOWANCE LISTENER
    // =========================================================

    fun startCurrentAllowanceRealtimeListener(
        uid: String
    ) {

        val normalizedUid =
            uid.trim()

        if (normalizedUid.isBlank()) {
            return
        }

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?.trim()

        if (
            authenticatedUid.isNullOrBlank() ||
            authenticatedUid != normalizedUid
        ) {

            stopCurrentAllowanceRealtimeListener()

            return
        }

        if (
            allowanceRealtimeUid == normalizedUid &&
            allowanceRealtimeListener != null
        ) {

            return
        }

        stopCurrentAllowanceRealtimeListener()

        allowanceRealtimeUid =
            normalizedUid

        allowanceRealtimeListener =
            FirebaseFirestore
                .getInstance()
                .collection(
                    "allowances"
                )
                .document(
                    normalizedUid
                )
                .addSnapshotListener { snapshot, error ->

                    if (error != null) {

                        Log.e(
                            ALLOWANCE_TAG,
                            "Real-time allowance listener failed for UID=$normalizedUid: ${error.message}",
                            error
                        )

                        return@addSnapshotListener
                    }

                    if (
                        snapshot == null ||
                        !snapshot.exists()
                    ) {

                        return@addSnapshotListener
                    }

                    val currentUid =
                        FirebaseAuth
                            .getInstance()
                            .currentUser
                            ?.uid
                            ?.trim()

                    if (currentUid != normalizedUid) {

                        stopCurrentAllowanceRealtimeListener()

                        return@addSnapshotListener
                    }

                    Log.d(
                        ALLOWANCE_TAG,
                        "REALTIME ALLOWANCE SNAPSHOT: uid=$normalizedUid, " +
                                "updatedAt=${snapshot.get("updatedAt")}, " +
                                "amount=${snapshot.get("allowanceAmount")}, " +
                                "essential=${snapshot.get("essentialBudget")}, " +
                                "nonEssential=${snapshot.get("nonEssentialBudget")}, " +
                                "configured=${snapshot.get("categoryAllocationConfigured")}"
                    )

                    /*
                     * Firestore has changed. Reuse AllowanceRepository
                     * restoration instead of mapping the document here.
                     */
                    refreshCurrentAllowanceFromRemote()
                }

        Log.d(
            ALLOWANCE_TAG,
            "Real-time allowance listener started for UID=$normalizedUid"
        )
    }


    private fun stopCurrentAllowanceRealtimeListener() {

        allowanceRealtimeListener
            ?.remove()

        allowanceRealtimeListener =
            null

        allowanceRealtimeUid =
            null
    }


    // =========================================================
    // LINKED STUDENTS
    //
    // IMPORTANT:
    // This list is only for opening Provider Monitoring.
    // Selecting/monitoring a Student must be handled by the
    // Provider Monitoring screen, NOT HomeViewModel.
    // =========================================================

    private val _linkedStudents =
        MutableLiveData<List<User>>(emptyList())

    val linkedStudents: LiveData<List<User>> =
        _linkedStudents

    // =========================================================
    // EXPENSES
    //
    // Always belongs to the currently authenticated user.
    // =========================================================

    private val _expenses =
        MediatorLiveData<List<ExpenseEntity>>()

    val expenses: LiveData<List<ExpenseEntity>> =
        _expenses

    private val _filteredExpenses =
        MutableLiveData<List<ExpenseEntity>>()

    val filteredExpenses: LiveData<List<ExpenseEntity>> =
        _filteredExpenses

    // =========================================================
    // ALLOWANCE
    //
    // Always belongs to the currently authenticated user.
    // =========================================================

    private val _allowance =
        MediatorLiveData<AllowanceEntity?>()

    val allowance: LiveData<AllowanceEntity?> =
        _allowance

    // =========================================================
    // ALLOWANCE CYCLE STATE
    //
    // Distinguishes:
    // - NoAllowance
    // - Active
    // - Expired
    //
    // The expired AllowanceEntity remains intact for history.
    // =========================================================

    private val _allowanceCycleState =
        MutableLiveData<AllowanceRepository.AllowanceCycleState>(
            AllowanceRepository.AllowanceCycleState.NoAllowance
        )

    val allowanceCycleState:
            LiveData<AllowanceRepository.AllowanceCycleState> =
        _allowanceCycleState

    // =========================================================
    // FORECAST
    //
    // Always belongs to the currently authenticated user.
    // =========================================================

    private val _forecast =
        MutableStateFlow<ForecastEntity?>(null)

    val forecast: StateFlow<ForecastEntity?> =
        _forecast.asStateFlow()

    private val _forecastState =
        MutableLiveData<ForecastState>(
            ForecastState.Idle
        )

    val forecastState: LiveData<ForecastState> =
        _forecastState

    sealed class ForecastState {

        object Idle : ForecastState()

        object Loading : ForecastState()

        object Success : ForecastState()

        object Offline : ForecastState()

        data class InsufficientHistory(
            val availableTransactions: Int,
            val requiredTransactions: Int = 5,
            val availableExpenseDays: Int,
            val requiredExpenseDays: Int = 3
        ) : ForecastState()

        data class Error(
            val message: String
        ) : ForecastState()
    }

    // =========================================================
    // DASHBOARD
    // =========================================================

    private val _dashboardData =
        MediatorLiveData<DashboardData>()

    val dashboardData: LiveData<DashboardData> =
        _dashboardData

    // =========================================================
    // RECOMMENDATION
    // =========================================================

    private val _recommendation =
        MutableLiveData<Recommendation?>()

    val recommendation: LiveData<Recommendation?> =
        _recommendation

    // =========================================================
    // INTERNAL STATE
    // =========================================================

    private var currentFilter =
        "All"

    private var currentExpensesSource:
            LiveData<List<ExpenseEntity>>? =
        null

    private var currentAllowanceSource:
            LiveData<AllowanceEntity?>? =
        null

    /*
     * Tracks which authenticated UID owns the currently attached
     * Room sources.
     *
     * This prevents repeated loadInitialData() calls from removing
     * and re-adding the same LiveData observers while a Firestore
     * hydration is still running.
     */
    private var currentExpensesSourceUid: String? =
        null

    private var currentAllowanceSourceUid: String? =
        null

    /*
     * Only one Home hydration job may run at a time for a UID.
     *
     * StudentHomeActivity can legitimately call loadInitialData()
     * from lifecycle/refresh events. Without this guard, two calls
     * can run almost simultaneously and race while attaching Room
     * sources and restoring Firestore data.
     */
    private var homeLoadJob: Job? =
        null

    private var homeLoadUid: String? =
        null

    private var forecastObservationJob: Job? =
        null

    /*
     * Only one GRU forecast request may run at a time.
     *
     * Home can call loadInitialData() from both onCreate/onResume.
     * Without this guard, multiple /forecast requests can overlap,
     * causing cancellations/timeouts and stale UI state.
     */
    private var forecastRefreshJob: Job? =
        null

    /*
     * Keeps Today / This Week and allowance-cycle state correct when
     * Home stays open across midnight.
     *
     * Without this job, Calendar-based totals are recalculated only
     * when another LiveData source changes or the Activity resumes.
     */
    private var midnightRefreshJob: Job? =
        null

    private var midnightRefreshUid: String? =
        null

    /*
     * Live Firestore listener for the authenticated user's current
     * allowance document.
     *
     * This is what allows a Provider top-up/new allowance to reach
     * Student Home immediately without logout, reopening Home, manual
     * refresh, or tapping the notification.
     */
    private var allowanceRealtimeListener:
            ListenerRegistration? =
        null

    private var allowanceRealtimeUid: String? =
        null

    // =========================================================
    // REACTIVE HOME SOURCES
    // =========================================================
    //
    // Restore the reliable observer pattern used by the older
    // working Home implementation:
    //
    // 1. When the authenticated Home user changes, attach that
    //    user's Room expense and allowance sources.
    // 2. Recalculate dashboardData whenever expenses, allowance,
    //    or forecast changes.
    //
    // The current UID/source guards below prevent duplicate
    // attachment, so this remains safe with loadInitialData().
    // =========================================================

    init {

        _expenses.addSource(
            _user
        ) { currentUser ->

            if (currentUser != null) {

                updateExpensesSource(
                    currentUser.uid
                )
            }
        }

        _allowance.addSource(
            _user
        ) { currentUser ->

            if (currentUser != null) {

                updateAllowanceSource(
                    currentUser.uid
                )
            }
        }

        _dashboardData.addSource(
            _expenses
        ) { expenseList ->

            calculateDashboardData(
                expenseList ?: emptyList()
            )
        }

        _dashboardData.addSource(
            _allowance
        ) {

            calculateDashboardData(
                _expenses.value
                    ?: emptyList()
            )
        }

        _dashboardData.addSource(
            _forecast.asLiveData(
                viewModelScope
            )
        ) {

            calculateDashboardData(
                _expenses.value
                    ?: emptyList()
            )
        }
    }

    // =========================================================
    // DASHBOARD MODEL
    // =========================================================

    data class DashboardData(

        // =========================================================
        // OVERALL ALLOWANCE
        // =========================================================

        val totalAllowance: Double = 0.0,

        val totalSpent: Double = 0.0,

        val remainingAllowance: Double = 0.0,

        /*
         * Overall allowance utilization.
         *
         * IMPORTANT:
         * This is NOT capped at 100%.
         *
         * Example:
         * Allowance = 2000
         * Spent = 2200
         * Utilization = 110%
         */
        val overallUtilization: Double = 0.0,

        // Existing progress bar value.
        // This remains capped at 100 because ProgressBar
        // normally accepts a 0-100 value.
        val progressPercentage: Int = 0,


        // =========================================================
        // ESSENTIAL BUDGET UTILIZATION
        // =========================================================

        val essentialBudget: Double = 0.0,

        val essentialSpent: Double = 0.0,

        /*
         * Essential spent / Essential allocated budget × 100
         *
         * NOT capped at 100%.
         */
        val essentialBudgetUtilization: Double = 0.0,

        val essentialBudgetStatus: String = "Within Budget",


        // =========================================================
        // NON-ESSENTIAL BUDGET UTILIZATION
        // =========================================================

        val nonEssentialBudget: Double = 0.0,

        val nonEssentialSpent: Double = 0.0,

        /*
         * Non-Essential spent / Non-Essential allocated budget × 100
         *
         * NOT capped at 100%.
         */
        val nonEssentialBudgetUtilization: Double = 0.0,

        val nonEssentialBudgetStatus: String = "Within Budget",


        // =========================================================
        // EXISTING HOME DASHBOARD VALUES
        // =========================================================

        val totalSpentToday: Double = 0.0,

        val totalSpentWeekly: Double = 0.0,

        /*
         * These existing percentages represent the DISTRIBUTION
         * of spending between Essential and Non-Essential.
         *
         * They are different from category budget utilization,
         * so we keep them for compatibility.
         */
        val essentialPercentage: Int = 0,

        val nonEssentialPercentage: Int = 0,

        val spendingStatus: String = "On Track",

        val insight: String = "Keep it up!",

        val forecastDate: String = "N/A",

        val riskLevel: String = "N/A",

        /*
         * Home screen always represents the authenticated
         * user's OWN finances.
         *
         * Provider Monitoring handles linked Student data.
         */
        val isReadOnly: Boolean = false,

        val isAllowanceConfigured: Boolean = false,

        val recommendations: List<Recommendation> = emptyList()
    )

    // =========================================================
    // EXPENSE SOURCE
    //
    // CURRENT AUTHENTICATED USER ONLY
    // =========================================================

    private fun updateExpensesSource(
        userId: String
    ) {

        if (userId.isBlank()) {
            return
        }

        /*
         * If this exact user's Room source is already attached,
         * keep it. Replacing the same source during hydration can
         * cause transient empty emissions and unnecessary observer
         * churn.
         */
        if (
            currentExpensesSourceUid == userId &&
            currentExpensesSource != null
        ) {

            Log.d(
                TAG,
                "Expense source already attached for UID=$userId"
            )

            return
        }

        currentExpensesSource?.let {

            _expenses.removeSource(
                it
            )
        }

        currentExpensesSourceUid =
            userId

        val newSource =
            repository.getLocalExpenses(
                userId
            )

        currentExpensesSource =
            newSource

        _expenses.addSource(
            newSource
        ) { list ->

            val safeList =
                list ?: emptyList()

            _expenses.value =
                safeList

            Log.e(
                "FINORA_DASHBOARD_AUDIT",
                "ROOM SOURCE UPDATE: userId=$userId, expenses=${safeList.size}"
            )

            safeList.forEachIndexed { index, expense ->
                Log.e(
                    "FINORA_DASHBOARD_AUDIT",
                    "EXPENSE[$index]: id=${expense.expenseId}, " +
                            "userId=${expense.userId}, " +
                            "amount=${expense.amount}, " +
                            "category=${expense.category}, " +
                            "subcategory=${expense.subcategory}, " +
                            "expenseDate=${expense.expenseDate}, " +
                            "createdAt=${expense.createdAt}, " +
                            "isDeleted=${expense.isDeleted}"
                )
            }

            applyFilter()

            calculateDashboardData(
                safeList
            )
        }
    }

    // =========================================================
    // ALLOWANCE SOURCE
    //
    // CURRENT AUTHENTICATED USER ONLY
    // =========================================================

    private fun updateAllowanceSource(
        userId: String
    ) {

        if (userId.isBlank()) {
            return
        }

        /*
         * Keep the existing allowance observer when the same
         * authenticated UID is already attached.
         */
        if (
            currentAllowanceSourceUid == userId &&
            currentAllowanceSource != null
        ) {

            Log.d(
                TAG,
                "Allowance source already attached for UID=$userId"
            )

            return
        }

        currentAllowanceSource?.let {

            _allowance.removeSource(
                it
            )
        }

        currentAllowanceSourceUid =
            userId

        val newSource =
            allowanceRepository.getAllowance(
                userId
            )

        currentAllowanceSource =
            newSource

        _allowance.addSource(
            newSource
        ) { data ->

            _allowance.value =
                data

            /*
             * Keep explicit ACTIVE / EXPIRED / NONE state in sync
             * with the latest Room allowance.
             */
            refreshAllowanceCycleState(
                userId
            )

            calculateDashboardData(
                _expenses.value
                    ?: emptyList()
            )
        }
    }

    // =========================================================
    // ALLOWANCE CYCLE STATE REFRESH
    // =========================================================

    private fun refreshAllowanceCycleState(
        userId: String
    ) {

        if (userId.isBlank()) {

            _allowanceCycleState.value =
                AllowanceRepository
                    .AllowanceCycleState
                    .NoAllowance

            return
        }

        viewModelScope.launch {

            _allowanceCycleState.value =
                allowanceRepository
                    .getAllowanceCycleState(
                        userId
                    )
        }
    }


    // =========================================================
    // MIDNIGHT CALENDAR ROLLOVER
    // =========================================================

    private fun startMidnightRollover(
        userId: String
    ) {

        val normalizedUid =
            userId.trim()

        if (normalizedUid.isBlank()) {
            return
        }

        if (
            midnightRefreshJob?.isActive == true &&
            midnightRefreshUid == normalizedUid
        ) {
            return
        }

        midnightRefreshJob?.cancel()

        midnightRefreshUid =
            normalizedUid

        midnightRefreshJob =
            viewModelScope.launch {

                while (true) {

                    val now =
                        System.currentTimeMillis()

                    val nextMidnight =
                        Calendar
                            .getInstance()
                            .apply {

                                timeInMillis =
                                    now

                                add(
                                    Calendar.DAY_OF_MONTH,
                                    1
                                )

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

                    val waitMillis =
                        (
                                nextMidnight -
                                        now
                                )
                            .coerceAtLeast(
                                1L
                            )

                    delay(
                        waitMillis
                    )

                    val authenticatedUid =
                        FirebaseAuth
                            .getInstance()
                            .currentUser
                            ?.uid
                            ?.trim()

                    if (
                        authenticatedUid != normalizedUid
                    ) {

                        Log.d(
                            TAG,
                            "Midnight rollover stopped because authenticated UID changed."
                        )

                        return@launch
                    }

                    /*
                     * It is now a new local calendar day.
                     *
                     * Recalculate immediately even if:
                     * - no expense was added,
                     * - no allowance changed,
                     * - the Activity never paused/resumed.
                     */
                    applyFilter()

                    calculateDashboardData(
                        _expenses.value
                            ?: emptyList()
                    )

                    refreshAllowanceCycleState(
                        normalizedUid
                    )

                    Log.d(
                        "FINORA_MIDNIGHT",
                        "Calendar day rolled over. " +
                                "Today / This Week / allowance-cycle state refreshed " +
                                "for UID=$normalizedUid"
                    )
                }
            }
    }


    // =========================================================
    // FILTER
    // =========================================================

    fun setFilter(
        filter: String
    ) {

        currentFilter =
            filter

        applyFilter()
    }

    private fun applyFilter() {

        val allExpenses =
            _expenses.value
                ?: emptyList()

        val nowCalendar =
            Calendar.getInstance().apply {

                firstDayOfWeek =
                    Calendar.MONDAY
            }

        val today =
            nowCalendar.get(
                Calendar.DAY_OF_YEAR
            )

        val week =
            nowCalendar.get(
                Calendar.WEEK_OF_YEAR
            )

        val year =
            nowCalendar.get(
                Calendar.YEAR
            )

        _filteredExpenses.value =
            when (currentFilter) {

                "Today" -> {

                    allExpenses.filter { expense ->

                        val expenseCalendar =
                            Calendar.getInstance().apply {

                                firstDayOfWeek =
                                    Calendar.MONDAY

                                timeInMillis =
                                    expense.expenseDate
                            }

                        expenseCalendar.get(
                            Calendar.DAY_OF_YEAR
                        ) == today &&
                                expenseCalendar.get(
                                    Calendar.YEAR
                                ) == year
                    }
                }

                "Weekly" -> {

                    allExpenses.filter { expense ->

                        val expenseCalendar =
                            Calendar.getInstance().apply {

                                firstDayOfWeek =
                                    Calendar.MONDAY

                                timeInMillis =
                                    expense.expenseDate
                            }

                        expenseCalendar.get(
                            Calendar.WEEK_OF_YEAR
                        ) == week &&
                                expenseCalendar.get(
                                    Calendar.YEAR
                                ) == year
                    }
                }

                else ->
                    allExpenses
            }
    }

    // =========================================================
    // LOAD INITIAL DATA
    //
    // UID MUST BE AUTHENTICATED USER
    // =========================================================

    fun loadInitialData(
        uid: String
    ) {

        if (uid.isBlank()) {
            return
        }

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (
            authenticatedUid.isNullOrBlank() ||
            authenticatedUid != uid
        ) {

            Log.e(
                TAG,
                "loadInitialData denied: uid does not match authenticated user."
            )

            return
        }

        /*
         * Start one exact local-midnight rollover job for this account.
         *
         * This is intentionally before the duplicate hydration guard so
         * the timer is still guaranteed to exist even when a second
         * loadInitialData() call is skipped.
         */
        startMidnightRollover(
            uid
        )

        /*
         * Prevent duplicate simultaneous hydration for the same UID.
         *
         * The logs previously showed two FETCH START events for one
         * account within milliseconds. The second run could detach and
         * re-attach the same Room observers while the first run was
         * still restoring data.
         */
        if (
            homeLoadJob?.isActive == true &&
            homeLoadUid == uid
        ) {

            Log.d(
                TAG,
                "Duplicate Home load skipped for UID=$uid"
            )

            return
        }

        /*
         * If a different account somehow starts loading before the
         * previous account's job finishes, cancel the old job so data
         * from two authenticated users can never overlap.
         */
        if (
            homeLoadJob?.isActive == true &&
            homeLoadUid != uid
        ) {

            homeLoadJob?.cancel()
        }

        homeLoadUid =
            uid

        Log.e(
            "FINORA_DASHBOARD_AUDIT",
            "HOME LOAD START: requestedUid=$uid, authenticatedUid=$authenticatedUid"
        )

        /*
         * Keep one live listener for this authenticated user's current
         * allowance document. Provider top-ups are therefore reflected
         * immediately while Student Home remains open.
         */
        startCurrentAllowanceRealtimeListener(
            uid
        )

        homeLoadJob =
            viewModelScope.launch {

                try {

                    authRepository
                        .getUserData(uid)
                        .onSuccess { fetchedUser ->

                            /*
                             * SECURITY / DATA ISOLATION:
                             *
                             * HomeViewModel must only represent
                             * the authenticated user's own account.
                             */
                            if (
                                fetchedUser.uid !=
                                authenticatedUid
                            ) {

                                Log.e(
                                    TAG,
                                    "Fetched user does not match authenticated user."
                                )

                                return@onSuccess
                            }

                            // =================================================
                            // CURRENT USER
                            // =================================================

                            _user.value =
                                fetchedUser

                            // =================================================
                            // PROVIDER LINKED STUDENTS (DECOUPLED)
                            //
                            // We launch this independently so the student list
                            // appears without waiting for financial hydration.
                            // =================================================

                            if (
                                fetchedUser.role.equals(
                                    "Provider",
                                    ignoreCase = true
                                )
                            ) {
                                fetchLinkedStudents(
                                    fetchedUser.uid
                                )
                            } else {
                                _linkedStudents.value =
                                    emptyList()
                            }

                            // =================================================
                            // RESTORE CURRENT USER ALLOWANCE
                            // =================================================
                            //
                            // Restore the allowance before hydrating expenses.
                            // ExpenseRepository recalculates remainingAllowance
                            // against the current allowance cycle, so the cycle
                            // must already exist in Room.
                            // =================================================

                            try {

                                allowanceRepository
                                    .fetchAndRestoreAllowance(
                                        fetchedUser.uid
                                    )

                                /*
                                 * Resolve ACTIVE / EXPIRED / NONE immediately
                                 * after restoration. This still works even if
                                 * the Room row itself did not change and its
                                 * LiveData therefore does not emit again.
                                 */
                                _allowanceCycleState.value =
                                    allowanceRepository
                                        .getAllowanceCycleState(
                                            fetchedUser.uid
                                        )

                            } catch (e: Exception) {

                                Log.e(
                                    ALLOWANCE_TAG,
                                    "Failed to restore allowance: ${e.message}",
                                    e
                                )

                                _allowanceCycleState.value =
                                    AllowanceRepository
                                        .AllowanceCycleState
                                        .NoAllowance
                            }

                            // =================================================
                            // OBSERVE CURRENT USER ALLOWANCE
                            // =================================================

                            updateAllowanceSource(
                                fetchedUser.uid
                            )

                            // =================================================
                            // OBSERVE CURRENT USER EXPENSES
                            // =================================================
                            //
                            // Room remains Home's reactive source. Any local
                            // insert/update/delete immediately refreshes:
                            //
                            // - remaining allowance
                            // - overall utilization
                            // - Essential utilization
                            // - Non-Essential utilization
                            // - Today / This Week totals
                            // =================================================

                            updateExpensesSource(
                                fetchedUser.uid
                            )

                            // =================================================
                            // HYDRATE EXPENSES FROM FIRESTORE
                            // =================================================
                            //
                            // Analytics may already have remote records that are
                            // not yet present in Home's local Room cache.
                            //
                            // This restores those records into Room and then
                            // recalculates remainingAllowance from the active-cycle
                            // expenses. Because Home is already observing Room,
                            // the dashboard updates automatically when hydration
                            // finishes.
                            // =================================================

                            try {

                                expenseRepository
                                    .fetchExpensesFromRemote(
                                        fetchedUser.uid
                                    )

                            } catch (e: Exception) {

                                Log.e(
                                    TAG,
                                    "Failed to restore expenses: ${e.message}",
                                    e
                                )
                            }

                            Log.e(
                                "FINORA_DASHBOARD_AUDIT",
                                "HOME HYDRATION COMPLETE: uid=${fetchedUser.uid}, " +
                                        "expenses=${_expenses.value?.size ?: 0}"
                            )

                            // =================================================
                            // CURRENT USER FORECAST ONLY
                            // =================================================

                            observeForecast(
                                fetchedUser.uid
                            )

                            refreshForecast(
                                showFeedback = false
                            )
                        }
                        .onFailure { error ->

                            Log.e(
                                TAG,
                                "Failed to load user: ${error.message}",
                                error
                            )
                        }

                } finally {

                    /*
                     * Clear the in-flight marker only if this is still
                     * the job associated with the same UID.
                     */
                    if (homeLoadUid == uid) {
                        homeLoadUid =
                            null
                    }
                }
            }
    }


    // =========================================================
    // LINKED STUDENTS
    //
    // ONLY FOR PROVIDER MONITORING NAVIGATION/LIST
    // =========================================================

    private fun fetchLinkedStudents(
        providerId: String
    ) {

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (
            authenticatedUid.isNullOrBlank() ||
            authenticatedUid != providerId
        ) {

            return
        }

        viewModelScope.launch {

            monitoringRepository
                .getLinkedStudents(
                    providerId
                )
                .onSuccess { accounts ->

                    val studentDeferred =
                        accounts.map { account ->
                            async {
                                monitoringRepository
                                    .getUserById(
                                        account.studentId
                                    )
                            }
                        }

                    _linkedStudents.value =
                        studentDeferred
                            .awaitAll()
                            .filterNotNull()
                }
                .onFailure { error ->

                    Log.e(
                        TAG,
                        "Failed to load linked Students: ${error.message}",
                        error
                    )

                    _linkedStudents.value =
                        emptyList()
                }
        }
    }

    // =========================================================
    // FORECAST
    //
    // AUTHENTICATED USER ONLY
    // =========================================================

    fun refreshForecast(
        showFeedback: Boolean = true
    ) {

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?: return

        val homeUserUid =
            _user.value
                ?.uid
                ?: return

        /*
         * Never generate a Home forecast for another account.
         */
        if (
            authenticatedUid !=
            homeUserUid
        ) {

            Log.e(
                TAG,
                "Forecast denied: Home user is not authenticated user."
            )

            return
        }

        if (forecastRefreshJob?.isActive == true) {

            Log.d(
                TAG,
                "Forecast refresh skipped because one is already running."
            )

            return
        }

        forecastRefreshJob =
            viewModelScope.launch {

                // -----------------------------------------------------
                // ACTIVE ALLOWANCE GUARD
                // -----------------------------------------------------
                //
                // An expired allowance is historical data only.
                // Finora must not generate a V9 forecast until the user
                // manually creates a new Weekly or Monthly cycle.
                // -----------------------------------------------------

                val currentAllowance =
                    allowanceRepository
                        .getAllowanceOnce(
                            authenticatedUid
                        )

                val now =
                    System.currentTimeMillis()

                val hasActiveAllowance =
                    currentAllowance != null &&
                            now >= currentAllowance.cycleStartDate &&
                            now <= currentAllowance.cycleEndDate

                if (!hasActiveAllowance) {

                    Log.d(
                        ALLOWANCE_TAG,
                        "Forecast skipped: no active allowance cycle."
                    )

                    _forecast.value =
                        null

                    _forecastState.value =
                        ForecastState.Idle

                    calculateDashboardData(
                        _expenses.value
                            ?: emptyList()
                    )

                    return@launch
                }

                _forecastState.value =
                    ForecastState.Loading

                forecastRepository
                    .generateAndSaveForecast(
                        authenticatedUid
                    )
                    .onSuccess { forecast ->

                        _forecastState.value =
                            ForecastState.Success

                        /*
                         * A successful V9 forecast is the authoritative
                         * point where Finora knows the current risk level.
                         *
                         * HIGH / CRITICAL -> request FINANCIAL_RISK
                         * LOW / MODERATE   -> no risk notification
                         *
                         * NotificationRepository respects the user's local
                         * notification preferences. FastAPI performs
                         * duplicate protection, writes the bell/history
                         * notification first, and then attempts FCM.
                         */
                        notificationRepository
                            .triggerFinancialRiskAlert(
                                userId =
                                    authenticatedUid,

                                riskLevel =
                                    forecast.riskLevel,

                                prefs =
                                    reminderPreferences
                            )
                            .onFailure { notificationError ->

                                /*
                                 * Forecast generation already succeeded.
                                 * A notification delivery failure must never
                                 * turn the forecast itself into an error.
                                 */
                                Log.e(
                                    TAG,
                                    "Unable to trigger FINANCIAL_RISK notification " +
                                            "for risk=${forecast.riskLevel}: " +
                                            "${notificationError.message}",
                                    notificationError
                                )
                            }
                    }
                    .onFailure { exception ->

                        _forecastState.value =
                            when (exception) {

                                is ForecastRepository.OfflineException -> {

                                    ForecastState.Offline
                                }

                                is ForecastRepository.InsufficientHistoryException -> {

                                    ForecastState.InsufficientHistory(
                                        availableTransactions =
                                            exception.availableTransactions,

                                        availableExpenseDays =
                                            exception.availableExpenseDays
                                    )
                                }

                                else -> {

                                    ForecastState.Error(
                                        exception.message
                                            ?: "Forecast temporarily unavailable."
                                    )
                                }
                            }
                    }
            }
    }




    // =================================================
    // NO ACTIVE CYCLE
    // CREATE NEW USER-SELECTED ALLOWANCE CYCLE
    // =================================================

    fun saveAllowance(
        amount: Double,
        cycle: String,
        essentialBudget: Double,
        nonEssentialBudget: Double,
        allocationMethod: String
    ): Boolean {

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?: return false

        val homeUserUid =
            _user.value
                ?.uid
                ?: authenticatedUid

        if (homeUserUid != authenticatedUid) {

            Log.e(
                ALLOWANCE_TAG,
                "Allowance save denied: user mismatch."
            )

            return false
        }

        // =========================================================
        // BASIC VALIDATION
        // =========================================================

        if (amount <= 0.0) {
            return false
        }

        if (
            essentialBudget < 0.0 ||
            nonEssentialBudget < 0.0
        ) {
            return false
        }

        val normalizedCycle =
            when {

                cycle.equals(
                    "Weekly",
                    ignoreCase = true
                ) -> "Weekly"

                cycle.equals(
                    "Monthly",
                    ignoreCase = true
                ) -> "Monthly"

                else -> return false
            }

        val normalizedAllocationMethod =
            if (
                allocationMethod.equals(
                    "Percentage",
                    ignoreCase = true
                )
            ) {
                "Percentage"
            } else {
                "Amount"
            }

        // =========================================================
        // SAVE
        // =========================================================

        viewModelScope.launch {

            try {

                val now =
                    System.currentTimeMillis()

                val existingAllowance =
                    allowanceRepository
                        .getAllowanceOnce(
                            authenticatedUid
                        )

                val hasActiveCycle =
                    existingAllowance != null &&
                            now >= existingAllowance.cycleStartDate &&
                            now <= existingAllowance.cycleEndDate

                // =================================================
                // ACTIVE CYCLE
                // ADD ADDITIONAL ALLOWANCE
                // =================================================

                if (hasActiveCycle) {

                    val activeAllowance =
                        existingAllowance!!

                    /*
                     * Category values passed from the Activity during
                     * a top-up represent ADDITIONAL allocations.
                     *
                     * Example:
                     *
                     * Current:
                     * Total = 2000
                     * Essential = 1400
                     * Non-Essential = 600
                     *
                     * Add:
                     * Total = 500
                     * Essential = 300
                     * Non-Essential = 200
                     *
                     * Result:
                     * Total = 2500
                     * Essential = 1700
                     * Non-Essential = 800
                     */

                    val allocationTotal =
                        essentialBudget +
                                nonEssentialBudget

                    if (
                        kotlin.math.abs(
                            allocationTotal - amount
                        ) > 0.01
                    ) {

                        Log.e(
                            ALLOWANCE_TAG,
                            "Top-up category allocation does not equal top-up amount."
                        )

                        return@launch
                    }

                    val updatedAllowance =
                        activeAllowance.copy(

                            allowanceAmount =
                                activeAllowance
                                    .allowanceAmount +
                                        amount,

                            remainingAllowance =
                                activeAllowance
                                    .remainingAllowance +
                                        amount,

                            essentialBudget =
                                activeAllowance
                                    .essentialBudget +
                                        essentialBudget,

                            nonEssentialBudget =
                                activeAllowance
                                    .nonEssentialBudget +
                                        nonEssentialBudget,

                            /*
                             * Store the most recently selected input
                             * method. The actual budgets remain stored
                             * as monetary amounts.
                             */
                            allocationMethod =
                                normalizedAllocationMethod,

                            /*
                             * IMPORTANT:
                             * Adding allowance must NOT restart,
                             * extend, or replace the active cycle.
                             */
                            allowanceCycle =
                                activeAllowance
                                    .allowanceCycle,

                            cycleStartDate =
                                activeAllowance
                                    .cycleStartDate,

                            cycleEndDate =
                                activeAllowance
                                    .cycleEndDate,

                            updatedAt =
                                now,

                            isSynced =
                                false
                        )

                    allowanceRepository
                        .updateAllowance(
                            updatedAllowance
                        )

                    authRepository
                        .updateUserAllowance(
                            uid =
                                authenticatedUid,

                            allowance =
                                updatedAllowance
                                    .allowanceAmount,

                            cycle =
                                updatedAllowance
                                    .allowanceCycle,

                            nextDate =
                                updatedAllowance
                                    .cycleEndDate
                        )

                    Log.d(
                        ALLOWANCE_TAG,
                        """
                    Additional allowance added.
                    User: $authenticatedUid
                    Added: $amount
                    Added Essential: $essentialBudget
                    Added Non-Essential: $nonEssentialBudget
                    Total Allowance: ${updatedAllowance.allowanceAmount}
                    Essential Budget: ${updatedAllowance.essentialBudget}
                    Non-Essential Budget: ${updatedAllowance.nonEssentialBudget}
                    Remaining: ${updatedAllowance.remainingAllowance}
                    Cycle: ${updatedAllowance.allowanceCycle}
                    Start: ${updatedAllowance.cycleStartDate}
                    End: ${updatedAllowance.cycleEndDate}
                    """.trimIndent()
                    )

                } else {

                    // =================================================
                    // NO ACTIVE CYCLE
                    // CREATE NEW USER-SELECTED CYCLE
                    // =================================================

                    val allocationTotal =
                        essentialBudget +
                                nonEssentialBudget

                    if (
                        kotlin.math.abs(
                            allocationTotal - amount
                        ) > 0.01
                    ) {

                        Log.e(
                            ALLOWANCE_TAG,
                            "Category allocation does not equal total allowance."
                        )

                        return@launch
                    }

                    val cycleStartDate =
                        getStartOfDay(
                            now
                        )

                    val cycleEndDate =
                        calculateCycleEndDate(
                            cycleStartDate,
                            normalizedCycle
                        )

                    val allowance =
                        AllowanceEntity(

                            userId =
                                authenticatedUid,

                            allowanceAmount =
                                amount,

                            remainingAllowance =
                                amount,

                            allowanceCycle =
                                normalizedCycle,

                            cycleStartDate =
                                cycleStartDate,

                            cycleEndDate =
                                cycleEndDate,

                            setBy =
                                "Student",

                            setByUserId =
                                authenticatedUid,

                            categoryAllocationConfigured =
                                true,

                            essentialBudget =
                                essentialBudget,

                            nonEssentialBudget =
                                nonEssentialBudget,

                            allocationMethod =
                                normalizedAllocationMethod,

                            isSynced =
                                false,

                            createdAt =
                                now,

                            updatedAt =
                                now
                        )

                    val allowanceId =
                        allowanceRepository
                            .saveAllowance(
                                allowance
                            )

                    authRepository
                        .updateUserAllowance(
                            uid =
                                authenticatedUid,

                            allowance =
                                amount,

                            cycle =
                                normalizedCycle,

                            nextDate =
                                cycleEndDate
                        )

                    Log.d(
                        ALLOWANCE_TAG,
                        """
                    New allowance cycle created.
                    User: $authenticatedUid
                    Allowance ID: $allowanceId
                    Amount: $amount
                    Essential Budget: $essentialBudget
                    Non-Essential Budget: $nonEssentialBudget
                    Allocation Method: $normalizedAllocationMethod
                    Cycle: $normalizedCycle
                    Start: $cycleStartDate
                    End: $cycleEndDate
                    """.trimIndent()
                    )
                }

                // =================================================
                // REFRESH HOME
                // =================================================

                updateAllowanceSource(
                    authenticatedUid
                )

                refreshAllowanceCycleState(
                    authenticatedUid
                )

                calculateDashboardData(
                    _expenses.value
                        ?: emptyList()
                )

            } catch (e: Exception) {

                Log.e(
                    ALLOWANCE_TAG,
                    "Failed to save allowance: ${e.message}",
                    e
                )
            }
        }

        return true
    }


    // =========================================================
    // CONFIGURE PROVIDER-SET CATEGORY ALLOCATION
    // =========================================================

    fun configureProviderCategoryAllocation(
        essentialBudget: Double,
        nonEssentialBudget: Double,
        allocationMethod: String,
        onResult: (Boolean, String?) -> Unit
    ) {

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (authenticatedUid.isNullOrBlank()) {

            onResult(
                false,
                "Student account not found."
            )

            return
        }

        viewModelScope.launch {

            try {

                val currentAllowance =
                    allowanceRepository
                        .getAllowanceOnce(
                            authenticatedUid
                        )

                if (currentAllowance == null) {

                    onResult(
                        false,
                        "No active allowance was found."
                    )

                    return@launch
                }

                if (
                    !currentAllowance.setBy.equals(
                        "Provider",
                        ignoreCase = true
                    )
                ) {

                    onResult(
                        false,
                        "This allowance was not assigned by a Provider."
                    )

                    return@launch
                }

                val success =
                    allowanceRepository
                        .configureCategoryAllocation(
                            userId =
                                authenticatedUid,

                            essentialBudget =
                                essentialBudget,

                            nonEssentialBudget =
                                nonEssentialBudget,

                            allocationMethod =
                                allocationMethod
                        )

                if (success) {

                    onResult(
                        true,
                        null
                    )

                } else {

                    onResult(
                        false,
                        "Unable to save the category allocation."
                    )
                }

            } catch (e: Exception) {

                Log.e(
                    ALLOWANCE_TAG,
                    "Provider-set category allocation failed: ${e.message}",
                    e
                )

                onResult(
                    false,
                    e.message
                        ?: "Unable to save the category allocation."
                )
            }
        }
    }


    // =========================================================
    // EDIT ACTIVE ALLOWANCE
    // =========================================================

    /**
     * Corrects the CURRENT active allowance without creating a new
     * allowance cycle and without deleting any recorded expenses.
     *
     * The amount already spent is preserved:
     *
     * spent = old total allowance - old remaining allowance
     * new remaining = corrected total allowance - spent
     *
     * Example:
     * old total = 900
     * already spent = 200
     * corrected total = 1000
     * new remaining = 800
     */
    fun editActiveAllowance(
        amount: Double,
        essentialBudget: Double,
        nonEssentialBudget: Double,
        allocationMethod: String
    ): Boolean {

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?: return false

        val homeUserUid =
            _user.value
                ?.uid
                ?: authenticatedUid

        if (
            homeUserUid !=
            authenticatedUid
        ) {

            Log.e(
                ALLOWANCE_TAG,
                "Allowance edit denied: user mismatch."
            )

            return false
        }


        if (
            amount <= 0.0 ||
            essentialBudget < 0.0 ||
            nonEssentialBudget < 0.0
        ) {

            return false
        }


        val allocationTotal =
            essentialBudget +
                    nonEssentialBudget

        if (
            kotlin.math.abs(
                allocationTotal -
                        amount
            ) > 0.01
        ) {

            Log.e(
                ALLOWANCE_TAG,
                "Allowance edit denied: category budgets do not equal total allowance."
            )

            return false
        }


        val normalizedAllocationMethod =
            if (
                allocationMethod.equals(
                    "Percentage",
                    ignoreCase = true
                )
            ) {

                "Percentage"

            } else {

                "Amount"
            }


        viewModelScope.launch {

            try {

                val now =
                    System.currentTimeMillis()

                val activeAllowance =
                    allowanceRepository
                        .getAllowanceOnce(
                            authenticatedUid
                        )
                        ?: run {

                            Log.e(
                                ALLOWANCE_TAG,
                                "Allowance edit failed: no allowance found."
                            )

                            return@launch
                        }


                if (
                    activeAllowance.setBy.equals(
                        "Provider",
                        ignoreCase = true
                    )
                ) {

                    Log.e(
                        ALLOWANCE_TAG,
                        "Allowance edit denied: total/cycle was set by Provider."
                    )

                    return@launch
                }


                val isActive =
                    now >=
                            activeAllowance.cycleStartDate &&
                            now <=
                            activeAllowance.cycleEndDate


                if (!isActive) {

                    Log.e(
                        ALLOWANCE_TAG,
                        "Allowance edit failed: allowance cycle is no longer active."
                    )

                    return@launch
                }


                val alreadySpent =
                    (
                            activeAllowance.allowanceAmount -
                                    activeAllowance.remainingAllowance
                            )
                        .coerceAtLeast(
                            0.0
                        )


                if (
                    amount + 0.01 <
                    alreadySpent
                ) {

                    Log.e(
                        ALLOWANCE_TAG,
                        "Allowance edit denied: corrected amount is lower than amount already spent."
                    )

                    return@launch
                }


                val correctedRemaining =
                    (
                            amount -
                                    alreadySpent
                            )
                        .coerceAtLeast(
                            0.0
                        )


                val updatedAllowance =
                    activeAllowance.copy(

                        allowanceAmount =
                            amount,

                        remainingAllowance =
                            correctedRemaining,

                        essentialBudget =
                            essentialBudget,

                        nonEssentialBudget =
                            nonEssentialBudget,

                        allocationMethod =
                            normalizedAllocationMethod,

                        /*
                         * Editing corrects input only.
                         * It does NOT restart or change the cycle.
                         */
                        allowanceCycle =
                            activeAllowance.allowanceCycle,

                        cycleStartDate =
                            activeAllowance.cycleStartDate,

                        cycleEndDate =
                            activeAllowance.cycleEndDate,

                        createdAt =
                            activeAllowance.createdAt,

                        updatedAt =
                            now,

                        isSynced =
                            false
                    )


                allowanceRepository
                    .updateAllowance(
                        updatedAllowance
                    )


                authRepository
                    .updateUserAllowance(
                        uid =
                            authenticatedUid,

                        allowance =
                            updatedAllowance.allowanceAmount,

                        cycle =
                            updatedAllowance.allowanceCycle,

                        nextDate =
                            updatedAllowance.cycleEndDate
                    )


                Log.d(
                    ALLOWANCE_TAG,
                    """
                    Active allowance corrected.
                    User: $authenticatedUid
                    Old total: ${activeAllowance.allowanceAmount}
                    New total: ${updatedAllowance.allowanceAmount}
                    Already spent preserved: $alreadySpent
                    New remaining: ${updatedAllowance.remainingAllowance}
                    Essential budget: ${updatedAllowance.essentialBudget}
                    Non-Essential budget: ${updatedAllowance.nonEssentialBudget}
                    Cycle unchanged: ${updatedAllowance.allowanceCycle}
                    """.trimIndent()
                )


                updateAllowanceSource(
                    authenticatedUid
                )

                refreshAllowanceCycleState(
                    authenticatedUid
                )

                calculateDashboardData(
                    _expenses.value
                        ?: emptyList()
                )

            } catch (
                e: Exception
            ) {

                Log.e(
                    ALLOWANCE_TAG,
                    "Failed to edit allowance: ${e.message}",
                    e
                )
            }
        }


        return true
    }

    // =========================================================
    // ALLOWANCE DATE HELPERS
    // =========================================================

    private fun getStartOfDay(
        timestamp: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                timeInMillis =
                    timestamp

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

    /**
     * Weekly:
     * Sept 9 -> Sept 15 23:59:59.999
     *
     * Monthly:
     * Sept 9 -> Oct 8 23:59:59.999
     */
    private fun calculateCycleEndDate(
        cycleStartDate: Long,
        cycle: String
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                timeInMillis =
                    cycleStartDate

                when (cycle) {

                    "Weekly" -> {

                        add(
                            Calendar.DAY_OF_YEAR,
                            7
                        )
                    }

                    "Monthly" -> {

                        add(
                            Calendar.MONTH,
                            1
                        )
                    }
                }

                /*
                 * Move back 1 ms so:
                 *
                 * Sept 9 + 7 days = Sept 16 00:00
                 * becomes
                 * Sept 15 23:59:59.999
                 */
                add(
                    Calendar.MILLISECOND,
                    -1
                )
            }
            .timeInMillis
    }

    // =========================================================
    // DELETE EXPENSE
    // =========================================================

    fun deleteExpense(
        expense: ExpenseEntity,
        onResult: (Boolean) -> Unit = {}
    ) {
        // Home and Expense Dashboard must use the SAME deletion path.
        // ExpenseRepository handles Room, Firestore, allowance recalculation,
        // and follow-up notification evaluation.
        val authenticatedUid = FirebaseAuth.getInstance().currentUser?.uid
        if (authenticatedUid.isNullOrBlank() ||
            expense.userId != authenticatedUid ||
            expense.expenseId.isBlank()
        ) {
            Log.e(TAG, "Expense deletion rejected: invalid expense or account.")
            onResult(false)
            return
        }

        viewModelScope.launch {
            try {
                expenseRepository.deleteExpense(expense)
                onResult(true)
            } catch (exception: kotlinx.coroutines.CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Log.e(TAG, "Failed to delete expense ${expense.expenseId}", exception)
                onResult(false)
            }
        }
    }

    // =========================================================
    // RESTORE EXPENSE
    // =========================================================

    fun restoreExpense(
        expense: ExpenseEntity
    ) {

        viewModelScope.launch {

            repository.saveExpense(
                expense
            )
        }
    }

    // =========================================================
    // EXPENSE FLOW
    // =========================================================

    fun getExpensesFlow(
        userId: String
    ): Flow<List<ExpenseEntity>> {

        /*
         * Kept for compatibility with existing screens.
         *
         * HomeActivity itself should pass the authenticated UID.
         */
        return repository
            .getExpensesFlow(
                userId
            )
    }

    // =========================================================
    // OBSERVE FORECAST
    //
    // AUTHENTICATED USER ONLY
    // =========================================================

    private fun observeForecast(
        uid: String
    ) {

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?: return

        if (
            uid !=
            authenticatedUid
        ) {

            Log.e(
                TAG,
                "Forecast observation denied for non-authenticated user."
            )

            return
        }

        forecastObservationJob
            ?.cancel()

        _forecast.value =
            null

        forecastObservationJob =
            viewModelScope.launch {

                forecastRepository
                    .observeLatestForecast(
                        authenticatedUid
                    )
                    .collectLatest { forecast ->

                        Log.d(
                            "FORECAST_HOME",
                            "Room forecast emitted: " +
                                    "days=${forecast?.predictedDaysRemaining}, " +
                                    "date=${forecast?.predictedDepletionDate}, " +
                                    "risk=${forecast?.riskLevel}, " +
                                    "generatedAt=${forecast?.forecastGeneratedAt}"
                        )

                        _forecast.value =
                            forecast

                        calculateDashboardData(
                            _expenses.value
                                ?: emptyList()
                        )
                    }
            }
    }

    // =========================================================
    // DASHBOARD CALCULATION
    //
    // IMPORTANT:
    // Everything here represents CURRENT AUTHENTICATED USER.
    // =========================================================

    private fun calculateDashboardData(
        expenses: List<ExpenseEntity>
    ) {

        val currentUser =
            _user.value
                ?: return

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?: return

        /*
         * Final safety check:
         *
         * Never calculate Home using another user's data.
         */
        if (
            currentUser.uid !=
            authenticatedUid
        ) {

            Log.e(
                TAG,
                "Dashboard calculation denied: user mismatch."
            )

            return
        }

        val allowanceEntity =
            _allowance.value

        val now =
            System.currentTimeMillis()

        val hasActiveAllowance =
            allowanceEntity != null &&
                    now >= allowanceEntity.cycleStartDate &&
                    now <= allowanceEntity.cycleEndDate

        /*
         * Expired allowance records remain in Room/Firestore as
         * historical cycles, but they must not behave like the
         * user's current allowance.
         */
        val activeAllowanceEntity =
            if (hasActiveAllowance) {
                allowanceEntity
            } else {
                null
            }

        /*
         * A forecast from an expired allowance cycle is also
         * historical. Do not display or use it on the current Home
         * dashboard while no active allowance exists.
         */
        val forecastEntity =
            if (hasActiveAllowance) {
                _forecast.value
            } else {
                null
            }

        val recommendations =
            RecommendationEngine
                .generateRecommendations(
                    activeAllowanceEntity,
                    expenses,
                    forecastEntity
                )

        _recommendation.value =
            recommendations.firstOrNull()

        // =====================================================
        // CURRENT ACTIVE ALLOWANCE CYCLE
        // =====================================================

        val normalizedCycleStart =
            activeAllowanceEntity?.let {

                Calendar
                    .getInstance()
                    .apply {

                        timeInMillis =
                            it.cycleStartDate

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

            } ?: 0L

        val normalizedCycleEnd =
            activeAllowanceEntity?.let {

                Calendar
                    .getInstance()
                    .apply {

                        timeInMillis =
                            it.cycleEndDate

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

            } ?: 0L

        // =====================================================
        // VALID EXPENSE SOURCE
        // =====================================================
        //
        // Home's Today / This Week cards represent the user's actual
        // saved expenses for those calendar periods. They must NOT be
        // restricted to the current allowance cycle.
        //
        // Category budget utilization, however, belongs to the active
        // allowance cycle, so it continues to use cycleExpenses below.
        // =====================================================

        val validExpenses =
            expenses.filter { expense ->

                expense.userId ==
                        authenticatedUid &&
                        !expense.isDeleted &&
                        expense.amount.isFinite() &&
                        expense.amount > 0.0
            }

        /*
         * CURRENT + LEGACY DATE COMPATIBILITY
         *
         * New Finora records save both:
         * - expenseDate = the transaction date selected by the user
         * - createdAt   = the time the record was saved
         *
         * Some older Student test records were created before the
         * current date-handling flow was stabilized. For those rows,
         * expenseDate may fall outside the current dashboard period
         * even though createdAt correctly represents when the expense
         * was recorded.
         *
         * We therefore treat an expense as belonging to a dashboard
         * range when EITHER timestamp is inside that range. Each row is
         * still counted only once.
         */
        fun isExpenseInsideRange(
            expense: ExpenseEntity,
            start: Long,
            end: Long
        ): Boolean {

            val expenseDateInside =
                expense.expenseDate > 0L &&
                        expense.expenseDate in start..end

            val createdAtInside =
                expense.createdAt > 0L &&
                        expense.createdAt in start..end

            return expenseDateInside ||
                    createdAtInside
        }

        /*
         * Backward-compatible category normalization.
         *
         * Current records use:
         * Essential / Non-Essential
         *
         * Older Student test rows may contain a subcategory/category
         * value such as Food, School, Gaming, Shopping, etc.
         */
        fun normalizedExpenseType(
            expense: ExpenseEntity
        ): String {

            fun clean(
                value: String
            ): String =
                value
                    .trim()
                    .replace("-", "")
                    .replace(" ", "")
                    .replace("/", "")
                    .lowercase(Locale.ROOT)

            val category =
                clean(
                    expense.category
                )

            if (category == "essential") {
                return "essential"
            }

            if (category == "nonessential") {
                return "nonessential"
            }

            val legacyValue =
                if (category.isNotBlank()) {
                    category
                } else {
                    clean(
                        expense.subcategory
                    )
                }

            val essentialLegacyValues =
                setOf(
                    "food",
                    "rent",
                    "electricity",
                    "transportation",
                    "school",
                    "schoolsupplies",
                    "medicine",
                    "bills",
                    "printing",
                    "projects",
                    "internetdata",
                    "mobileload",
                    "groceries",
                    "waterbill",
                    "internetbill",
                    "toiletries",
                    "laundry"
                )

            val nonEssentialLegacyValues =
                setOf(
                    "entertainment",
                    "shopping",
                    "gaming",
                    "diningout",
                    "travel",
                    "subscriptions",
                    "subscription",
                    "lifestyle",
                    "snacks",
                    "nightout",
                    "loadgames",
                    "onlineshopping",
                    "clothes",
                    "accessories"
                )

            return when {

                legacyValue in essentialLegacyValues ->
                    "essential"

                legacyValue in nonEssentialLegacyValues ->
                    "nonessential"

                else -> {

                    val subcategory =
                        clean(
                            expense.subcategory
                        )

                    when {

                        subcategory in essentialLegacyValues ->
                            "essential"

                        subcategory in nonEssentialLegacyValues ->
                            "nonessential"

                        else ->
                            ""
                    }
                }
            }
        }

        // =====================================================
        // EXPENSES INSIDE CURRENT ACTIVE CYCLE
        // =====================================================

        val cycleExpenses =
            if (activeAllowanceEntity != null) {

                validExpenses.filter { expense ->

                    isExpenseInsideRange(
                        expense = expense,
                        start = normalizedCycleStart,
                        end = normalizedCycleEnd
                    )
                }

            } else {

                emptyList()
            }

        // =====================================================
        // TODAY / THIS WEEK DATE BOUNDARIES
        // =====================================================
        //
        // Use explicit millisecond ranges instead of DAY_OF_YEAR /
        // WEEK_OF_YEAR comparisons. This avoids week/year edge cases
        // and keeps all calculations in the device's local timezone.
        // =====================================================

        val todayStart =
            Calendar.getInstance().apply {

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

        val todayEnd =
            Calendar.getInstance().apply {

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

        val weekStartCalendar =
            Calendar.getInstance().apply {

                firstDayOfWeek =
                    Calendar.MONDAY

                set(
                    Calendar.DAY_OF_WEEK,
                    Calendar.MONDAY
                )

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

        val weekStart =
            weekStartCalendar
                .timeInMillis

        val weekEnd =
            (weekStartCalendar.clone() as Calendar)
                .apply {

                    add(
                        Calendar.DAY_OF_MONTH,
                        6
                    )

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

        // =====================================================
        // TODAY / THIS WEEK TOTALS
        // =====================================================
        //
        // These totals intentionally use ALL valid saved expenses,
        // not just expenses inside the current allowance cycle.
        // =====================================================

        val todayTotal =
            validExpenses
                .filter { expense ->

                    isExpenseInsideRange(
                        expense = expense,
                        start = todayStart,
                        end = todayEnd
                    )
                }
                .sumOf {

                    it.amount
                }

        val weekTotal =
            validExpenses
                .filter { expense ->

                    isExpenseInsideRange(
                        expense = expense,
                        start = weekStart,
                        end = weekEnd
                    )
                }
                .sumOf {

                    it.amount
                }

        // =====================================================
        // CATEGORY TOTALS — CURRENT ALLOWANCE CYCLE ONLY
        // =====================================================

        val essentialTotal =
            cycleExpenses
                .filter { expense ->

                    normalizedExpenseType(
                        expense
                    ) == "essential"
                }
                .sumOf {

                    it.amount
                }

        val nonEssentialTotal =
            cycleExpenses
                .filter { expense ->

                    normalizedExpenseType(
                        expense
                    ) == "nonessential"
                }
                .sumOf {

                    it.amount
                }

        Log.e(
            "FINORA_DASHBOARD_AUDIT",
            """
            Dashboard expense audit:
            uid=$authenticatedUid
            allExpenses=${expenses.size}
            validExpenses=${validExpenses.size}
            cycleExpenses=${cycleExpenses.size}
            todayTotal=$todayTotal
            weekTotal=$weekTotal
            essentialTotal=$essentialTotal
            nonEssentialTotal=$nonEssentialTotal
            cycleStart=$normalizedCycleStart
            cycleEnd=$normalizedCycleEnd
            """.trimIndent()
        )

        // =====================================================
        // ALLOWANCE
        // =====================================================

        val allowanceAmount =
            activeAllowanceEntity
                ?.allowanceAmount
                ?: 0.0

        val remaining =
            if (hasActiveAllowance) {

                activeAllowanceEntity
                    ?.remainingAllowance
                    ?.coerceIn(
                        0.0,
                        allowanceAmount
                    )
                    ?: 0.0

            } else {

                0.0
            }

        /*
         * Overall allowance utilization must stay aligned with the
         * persisted remaining balance even when Room/Firestore expense
         * hydration or cycle-date filtering has not yet produced a
         * complete cycleExpenses list.
         *
         * We therefore calculate spending from BOTH sources:
         *
         * 1. Current-cycle expense records
         * 2. Persisted allowance balance:
         *      allowanceAmount - remainingAllowance
         *
         * maxOf() keeps the expense-list value when it is larger
         * (for example, spending beyond the original allowance after
         * remainingAllowance has already reached zero).
         */
        val expenseTotalFromList =
            cycleExpenses
                .sumOf {
                    it.amount
                }
                .coerceAtLeast(0.0)

        val spentFromPersistedBalance =
            if (
                hasActiveAllowance &&
                allowanceAmount > 0.0
            ) {

                (allowanceAmount - remaining)
                    .coerceAtLeast(0.0)

            } else {

                0.0
            }

        val cycleTotalSpent =
            maxOf(
                expenseTotalFromList,
                spentFromPersistedBalance
            )

        // =====================================================
        // PROGRESS
        // =====================================================

        val progress =
            if (
                hasActiveAllowance &&
                allowanceAmount > 0.0
            ) {

                (
                        (
                                cycleTotalSpent /
                                        allowanceAmount
                                ) * 100
                        )
                    .toInt()
                    .coerceIn(
                        0,
                        100
                    )

            } else {

                0
            }

        // =====================================================
        // CATEGORY PERCENTAGES
        // =====================================================

        val totalCategory =
            essentialTotal +
                    nonEssentialTotal

        val essentialPercent =
            if (
                totalCategory > 0.0
            ) {

                (
                        (
                                essentialTotal /
                                        totalCategory
                                ) * 100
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
                totalCategory > 0.0
            ) {

                100 -
                        essentialPercent

            } else {

                0
            }

        // =====================================================
        // SPENDING STATUS
        // =====================================================

        val status =
            when {

                !hasActiveAllowance ->
                    "No Active Allowance"

                progress > 80 ->
                    "Overspending"

                progress > 50 ->
                    "Warning"

                else ->
                    "On Track"
            }

        // =====================================================
        // INSIGHT
        // =====================================================

        val insight =
            when {

                !hasActiveAllowance &&
                        allowanceEntity != null ->
                    "Your allowance cycle has ended. Set a new allowance to continue."

                !hasActiveAllowance ->
                    "Set up an allowance to start tracking."

                nonEssentialPercent > 50 ->
                    "High non-essential spending detected"

                progress > 70 ->
                    "You may run out of allowance soon"

                cycleExpenses.isEmpty() ->
                    "No expenses recorded in this allowance cycle"

                else ->
                    "Most of your expenses are essential"
            }

        // =====================================================
        // FORECAST DATE
        // =====================================================

        val forecastDate =
            when {

                !hasActiveAllowance ->
                    "N/A"

                forecastEntity == null ->
                    "N/A"

                forecastEntity.predictedDaysRemaining < 0 ||
                        forecastEntity.predictedDepletionDate <= 0L ->

                    "Not expected before next allowance"

                else ->

                    SimpleDateFormat(
                        "MMM dd, yyyy",
                        Locale.getDefault()
                    )
                        .format(
                            Date(
                                forecastEntity
                                    .predictedDepletionDate
                            )
                        )
            }

        // =====================================================
        // FORECAST RISK
        // =====================================================

        val displayRiskLevel =
            if (hasActiveAllowance) {

                forecastEntity
                    ?.riskLevel
                    ?.takeIf {

                        it.isNotBlank()
                    }
                    ?: "N/A"

            } else {

                "N/A"
            }

        // =====================================================
        // OVERALL + CATEGORY BUDGET UTILIZATION
        // =====================================================

        val overallUtilization =
            if (hasActiveAllowance && allowanceAmount > 0.0) {
                (cycleTotalSpent / allowanceAmount) * 100.0
            } else {
                0.0
            }

        val essentialBudget =
            activeAllowanceEntity?.essentialBudget ?: 0.0

        val nonEssentialBudget =
            activeAllowanceEntity?.nonEssentialBudget ?: 0.0

        val essentialBudgetUtilization =
            if (hasActiveAllowance && essentialBudget > 0.0) {
                (essentialTotal / essentialBudget) * 100.0
            } else {
                0.0
            }

        val nonEssentialBudgetUtilization =
            if (hasActiveAllowance && nonEssentialBudget > 0.0) {
                (nonEssentialTotal / nonEssentialBudget) * 100.0
            } else {
                0.0
            }

        fun categoryBudgetStatus(
            spent: Double,
            budget: Double
        ): String {
            if (!hasActiveAllowance || budget <= 0.0) {
                return "Within Budget"
            }

            val utilization = (spent / budget) * 100.0

            return when {
                utilization >= 100.0 -> "Budget Exceeded"
                utilization >= 80.0 -> "Approaching Limit"
                else -> "Within Budget"
            }
        }

        val essentialBudgetStatus =
            categoryBudgetStatus(
                spent = essentialTotal,
                budget = essentialBudget
            )

        val nonEssentialBudgetStatus =
            categoryBudgetStatus(
                spent = nonEssentialTotal,
                budget = nonEssentialBudget
            )

        // =====================================================
        // DASHBOARD OUTPUT
        // =====================================================

        _dashboardData.value =
            DashboardData(

                totalAllowance =
                    allowanceAmount,

                totalSpent =
                    cycleTotalSpent,

                remainingAllowance =
                    remaining,

                overallUtilization =
                    overallUtilization,

                essentialBudget =
                    essentialBudget,

                essentialSpent =
                    essentialTotal,

                essentialBudgetUtilization =
                    essentialBudgetUtilization,

                essentialBudgetStatus =
                    essentialBudgetStatus,

                nonEssentialBudget =
                    nonEssentialBudget,

                nonEssentialSpent =
                    nonEssentialTotal,

                nonEssentialBudgetUtilization =
                    nonEssentialBudgetUtilization,

                nonEssentialBudgetStatus =
                    nonEssentialBudgetStatus,

                totalSpentToday =
                    todayTotal,

                totalSpentWeekly =
                    weekTotal,

                essentialPercentage =
                    essentialPercent,

                nonEssentialPercentage =
                    nonEssentialPercent,

                progressPercentage =
                    progress,

                spendingStatus =
                    status,

                insight =
                    insight,

                forecastDate =
                    forecastDate,

                riskLevel =
                    displayRiskLevel,

                /*
                 * Own Home is always editable.
                 */
                isReadOnly =
                    false,

                isAllowanceConfigured =
                    hasActiveAllowance,

                recommendations =
                    recommendations
            )
    }

    override fun onCleared() {

        stopCurrentAllowanceRealtimeListener()

        midnightRefreshJob
            ?.cancel()

        midnightRefreshJob =
            null

        midnightRefreshUid =
            null

        super.onCleared()
    }

}

// =============================================================
// STATEFLOW -> LIVEDATA BRIDGE
// =============================================================

fun <T> StateFlow<T>.asLiveData(
    scope: kotlinx.coroutines.CoroutineScope
): LiveData<T> =

    MutableLiveData<T>().apply {

        scope.launch {

            collect {

                value =
                    it
            }
        }
    }

