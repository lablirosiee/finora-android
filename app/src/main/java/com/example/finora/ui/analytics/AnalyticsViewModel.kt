package com.example.finora.ui.analytics

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.local.ForecastEntity
import com.example.finora.data.model.MonitoringSummary
import com.example.finora.data.repository.AnalyticsRepository
import com.example.finora.data.repository.AuthRepository
import com.example.finora.data.repository.ForecastRepository
import com.example.finora.data.repository.ExpenseRepository
import com.example.finora.data.repository.MonitoringRepository
import com.example.finora.utils.RecommendationEngine
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.TimeUnit

class AnalyticsViewModel(
    private val repository: AnalyticsRepository,
    private val forecastRepository: ForecastRepository,
    private val authRepository: AuthRepository,
    private val expenseRepository: ExpenseRepository
) : ViewModel() {

    private val userId: String =
        FirebaseAuth.getInstance().currentUser?.uid.orEmpty()

    private var isProvider: Boolean? = null

    // =========================================================
    // UI STATE
    // =========================================================

    private val _analyticsState =
        MutableLiveData<AnalyticsData>()

    val analyticsState: LiveData<AnalyticsData> =
        _analyticsState

    private var latestExpenses:
            List<ExpenseEntity> = emptyList()

    private var currentAllowance:
            AllowanceEntity? = null

    // =========================================================
    // PROVIDER MONITORING
    // =========================================================

    private val _selectedStudentId =
        MutableLiveData<String?>(null)

    val selectedStudentId:
            LiveData<String?> = _selectedStudentId

    private val _monitoringSummary =
        MutableLiveData<MonitoringSummary?>(null)

    val monitoringSummary:
            LiveData<MonitoringSummary?> =
        _monitoringSummary

    private val monitoringRepository =
        MonitoringRepository()

    // =========================================================
    // FORECAST
    // =========================================================

    private val _forecastState =
        MutableStateFlow<ForecastEntity?>(null)

    val forecastState:
            StateFlow<ForecastEntity?> =
        _forecastState.asStateFlow()

    private val _forecastLoading =
        MutableStateFlow(false)

    val forecastLoading:
            StateFlow<Boolean> =
        _forecastLoading.asStateFlow()

    private val _forecastError =
        MutableStateFlow<String?>(null)

    val forecastError:
            StateFlow<String?> =
        _forecastError.asStateFlow()

    private val _isOffline =
        MutableStateFlow(false)

    val isOffline:
            StateFlow<Boolean> =
        _isOffline.asStateFlow()

    sealed class ForecastAvailability {
        data object Idle : ForecastAvailability()
        data object Loading : ForecastAvailability()
        data object Ready : ForecastAvailability()
        data object NoAllowance : ForecastAvailability()
        data object Offline : ForecastAvailability()

        data class InsufficientHistory(
            val availableTransactions: Int,
            val requiredTransactions: Int = 5,
            val availableExpenseDays: Int,
            val requiredExpenseDays: Int = 3
        ) : ForecastAvailability()

        data class Error(
            val message: String
        ) : ForecastAvailability()
    }

    private val _forecastAvailability =
        MutableStateFlow<ForecastAvailability>(
            ForecastAvailability.Idle
        )

    val forecastAvailability:
            StateFlow<ForecastAvailability> =
        _forecastAvailability.asStateFlow()

    // =========================================================
    // TREND FILTER
    // =========================================================

    private val _timeFilter =
        MutableLiveData(TimeFilter.WEEKLY)

    val timeFilter:
            LiveData<TimeFilter> =
        _timeFilter

    // =========================================================
    // INIT
    // =========================================================

    init {
        fetchUserRole()
    }

    // =========================================================
    // PROVIDER STUDENT SELECTION
    // =========================================================

    fun selectStudent(
        studentId: String?
    ) {

        _selectedStudentId.value =
            studentId

        if (studentId != null) {

            loadStudentSummary(
                studentId
            )

        } else {

            _monitoringSummary.value =
                null

            calculateAnalytics()
        }
    }

    private fun loadStudentSummary(
        studentId: String
    ) {

        viewModelScope.launch {

            monitoringRepository
                .getStudentMonitoringSummary(
                    studentId
                )
                .onSuccess { summary ->

                    _monitoringSummary.value =
                        summary

                    updateAnalyticsFromSummary(
                        summary
                    )
                }
        }
    }

    private fun updateAnalyticsFromSummary(
        summary: MonitoringSummary
    ) {

        val roleIsProvider =
            isProvider ?: return

        val totalExpenses =
            summary.totalEssentialExpenses +
                    summary.totalNonEssentialExpenses

        val essentialPercent =
            if (totalExpenses > 0.0) {

                (
                        summary.totalEssentialExpenses /
                                totalExpenses *
                                100
                        ).toFloat()

            } else {
                0f
            }

        val nonEssentialPercent =
            if (totalExpenses > 0.0) {

                (
                        summary.totalNonEssentialExpenses /
                                totalExpenses *
                                100
                        ).toFloat()

            } else {
                0f
            }

        val depletionDate =
            if (
                summary.predictedDepletionDate > 0L
            ) {

                SimpleDateFormat(
                    "MMM d, yyyy",
                    Locale.getDefault()
                ).format(
                    Date(
                        summary.predictedDepletionDate
                    )
                )

            } else {
                "N/A"
            }

        _analyticsState.value =
            AnalyticsData(
                trendPoints =
                    emptyMap(),

                essentialPercent =
                    essentialPercent,

                nonEssentialPercent =
                    nonEssentialPercent,

                essentialSubcategories =
                    emptyMap(),

                nonEssentialSubcategories =
                    emptyMap(),

                remainingAllowance =
                    summary.remainingAllowance
                        .coerceAtLeast(0.0),

                allowanceUsedPercent =
                    summary.allowanceUsedPercentage
                        .coerceAtLeast(0.0)
                        .toInt(),

                safeDailyLimit =
                    0.0,

                estimatedRemainingDays =
                    summary.predictedDaysRemaining,

                weeklyIncreasePercent =
                    if (
                        summary.spendingTrend ==
                        "Spending Increased"
                    ) {
                        20.0
                    } else {
                        0.0
                    },

                monthlyIncreasePercent =
                    0.0,

                avgDailySpend =
                    0.0,

                forecastDepletionDate =
                    depletionDate,

                riskLevel =
                    summary.riskLevel
                        .uppercase(),

                insights =
                    summary.alerts,

                recommendations =
                    emptyList(),

                topSpendingCategory =
                    summary.topSpendingArea,

                isProvider =
                    roleIsProvider,

                isMonitoringMode =
                    true
            )
    }

    // =========================================================
    // USER ROLE
    // =========================================================

    private fun fetchUserRole() {

        if (userId.isBlank()) {
            return
        }

        viewModelScope.launch {

            authRepository
                .getUserData(userId)
                .onSuccess { user ->

                    isProvider =
                        user.role == "Provider"

                    // Observe Room first so Analytics can render cached data immediately.
                    // Any historical expenses fetched from Firestore will then
                    // update the Flow automatically.
                    observeExpenses()

                    observeAllowance()

                    observeForecast()

                    // Refresh the authenticated user's complete expense history
                    // from Firestore into Room when Analytics opens.
                    viewModelScope.launch {
                        expenseRepository.fetchExpensesFromRemote(
                            userId
                        )
                    }

                    /*
                     * Forecast refresh is triggered by observeAllowance().
                     *
                     * This is important for cycle changes: a newly-created
                     * allowance cycle must first invalidate any forecast
                     * generated for the previous cycle, then re-check the
                     * current cycle's 5-transaction / 3-day eligibility.
                     */
                }
        }
    }

    // =========================================================
    // CURRENT-CYCLE FORECAST VALIDATION
    // =========================================================

    private fun isAllowanceActive(
        allowance: AllowanceEntity?
    ): Boolean {

        if (allowance == null) {
            return false
        }

        val now =
            System.currentTimeMillis()

        return now >= allowance.cycleStartDate &&
                now <= allowance.cycleEndDate &&
                allowance.allowanceAmount > 0.0
    }


    /**
     * ForecastEntity is currently keyed only by userId, so an older
     * cycle's row can still exist after a new allowance cycle begins.
     *
     * forecastGeneratedAt must be on/after the creation boundary of
     * the current allowance cycle before Analytics may use it.
     */
    private fun isForecastForCurrentCycle(
        forecast: ForecastEntity?,
        allowance: AllowanceEntity?
    ): Boolean {

        if (
            forecast == null ||
            allowance == null ||
            !isAllowanceActive(allowance)
        ) {
            return false
        }

        val cycleIdentityStart =
            maxOf(
                allowance.cycleStartDate,
                allowance.createdAt
            )

        return forecast.forecastGeneratedAt >=
                cycleIdentityStart &&
                forecast.forecastGeneratedAt <=
                allowance.cycleEndDate
    }


    private fun invalidateDisplayedForecastForNewCycle() {

        _forecastState.value =
            null

        _forecastAvailability.value =
            ForecastAvailability.Loading
    }


    // =========================================================
    // FORECAST OBSERVER
    // =========================================================

    private fun observeForecast() {

        viewModelScope.launch {

            forecastRepository
                .observeLatestForecast(
                    userId
                )
                .collectLatest { forecast ->

                    val allowance =
                        currentAllowance

                    val validForecast =
                        forecast
                            ?.takeIf {
                                isForecastForCurrentCycle(
                                    forecast = it,
                                    allowance = allowance
                                )
                            }

                    /*
                     * Never expose the previous cycle's saved forecast
                     * to Analytics.
                     */
                    _forecastState.value =
                        validForecast

                    if (validForecast != null) {

                        _forecastAvailability.value =
                            ForecastAvailability.Ready

                    } else if (
                        !isAllowanceActive(
                            allowance
                        )
                    ) {

                        _forecastAvailability.value =
                            ForecastAvailability.NoAllowance
                    }

                    calculateAnalytics()
                }
        }
    }


    fun refreshForecast(
        showFeedback: Boolean = true
    ) {

        if (userId.isBlank()) {
            return
        }

        viewModelScope.launch {

            val allowance =
                currentAllowance

            if (!isAllowanceActive(allowance)) {

                _forecastState.value =
                    null

                _forecastAvailability.value =
                    ForecastAvailability.NoAllowance

                _forecastLoading.value =
                    false

                return@launch
            }

            _forecastLoading.value =
                true

            _forecastError.value =
                null

            _isOffline.value =
                false

            /*
             * If there is no valid forecast for THIS allowance cycle,
             * show the loading/eligibility state instead of reusing the
             * previous cycle's saved result.
             */
            if (
                !isForecastForCurrentCycle(
                    forecast = _forecastState.value,
                    allowance = allowance
                )
            ) {

                _forecastState.value =
                    null

                _forecastAvailability.value =
                    ForecastAvailability.Loading
            }

            val result =
                forecastRepository
                    .generateAndSaveForecast(
                        userId
                    )

            result
                .onSuccess {

                    /*
                     * The Room observer will receive the newly saved
                     * current-cycle ForecastEntity and set Ready.
                     */
                    _forecastAvailability.value =
                        ForecastAvailability.Ready
                }
                .onFailure { error ->

                    when (error) {

                        is ForecastRepository.OfflineException -> {

                            /*
                             * Offline may reuse a saved forecast only if
                             * that saved result belongs to this same cycle.
                             */
                            if (
                                isForecastForCurrentCycle(
                                    forecast = _forecastState.value,
                                    allowance = currentAllowance
                                )
                            ) {

                                _forecastAvailability.value =
                                    ForecastAvailability.Ready

                            } else {

                                _forecastState.value =
                                    null

                                _forecastAvailability.value =
                                    ForecastAvailability.Offline
                            }

                            if (showFeedback) {
                                _isOffline.value =
                                    true
                            }
                        }

                        is ForecastRepository.InsufficientHistoryException -> {

                            /*
                             * This is the expected state for a fresh cycle.
                             * The repository also removes the stale persisted
                             * forecast, so the old cycle can never reappear.
                             */
                            _forecastState.value =
                                null

                            _forecastAvailability.value =
                                ForecastAvailability.InsufficientHistory(
                                    availableTransactions =
                                        error.availableTransactions,
                                    availableExpenseDays =
                                        error.availableExpenseDays
                                )
                        }

                        else -> {

                            val message =
                                error.message
                                    ?: "Forecast temporarily unavailable. Please try again."

                            if (
                                message.contains(
                                    "No allowance found",
                                    ignoreCase = true
                                ) ||
                                message.contains(
                                    "No active allowance",
                                    ignoreCase = true
                                )
                            ) {

                                _forecastState.value =
                                    null

                                _forecastAvailability.value =
                                    ForecastAvailability.NoAllowance

                            } else {

                                _forecastAvailability.value =
                                    ForecastAvailability.Error(
                                        message
                                    )

                                if (showFeedback) {
                                    _forecastError.value =
                                        message
                                }
                            }
                        }
                    }
                }

            _forecastLoading.value =
                false

            calculateAnalytics()
        }
    }

    // =========================================================
    // ROOM OBSERVERS
    // =========================================================

    private fun observeAllowance() {

        viewModelScope.launch {

            repository
                .getAllowance(userId)
                .asFlow()
                .collectLatest { allowance ->

                    val previousAllowance =
                        currentAllowance

                    val cycleChanged =
                        previousAllowance?.cycleStartDate !=
                                allowance?.cycleStartDate ||
                                previousAllowance?.cycleEndDate !=
                                allowance?.cycleEndDate ||
                                previousAllowance?.createdAt !=
                                allowance?.createdAt

                    currentAllowance =
                        allowance

                    if (!isAllowanceActive(allowance)) {

                        _forecastState.value =
                            null

                        _forecastAvailability.value =
                            ForecastAvailability.NoAllowance

                    } else {

                        val existingForecast =
                            _forecastState.value

                        if (
                            cycleChanged ||
                            !isForecastForCurrentCycle(
                                forecast = existingForecast,
                                allowance = allowance
                            )
                        ) {

                            /*
                             * Fresh allowance cycle:
                             * immediately stop displaying the previous
                             * cycle's forecast and re-check 5 / 3.
                             */
                            invalidateDisplayedForecastForNewCycle()

                            refreshForecast(
                                showFeedback = false
                            )
                        }
                    }

                    calculateAnalytics()
                }
        }
    }

    private fun observeExpenses() {

        viewModelScope.launch {

            repository
                .getExpensesFlow(userId)
                .collectLatest { expenses ->

                    /*
                     * DAO already filters deleted expenses,
                     * but we retain defensive filtering in
                     * calculateAnalytics().
                     */
                    latestExpenses =
                        expenses

                    calculateAnalytics()
                }
        }
    }

    // =========================================================
    // TREND FILTER
    // =========================================================

    fun setTimeFilter(
        filter: TimeFilter
    ) {

        _timeFilter.value =
            filter

        calculateAnalytics()
    }

    // =========================================================
    // MAIN ANALYTICS
    // =========================================================

    private fun calculateAnalytics() {

        /*
         * Provider monitoring is populated through
         * MonitoringSummary instead.
         */
        if (
            _selectedStudentId.value != null
        ) {
            return
        }

        val allowance =
            currentAllowance

        val filter =
            _timeFilter.value
                ?: TimeFilter.WEEKLY

        // -----------------------------------------------------
        // ALLOWANCE CYCLE
        // -----------------------------------------------------

        val normalizedStart =
            allowance?.let {
                startOfDay(
                    it.cycleStartDate
                )
            } ?: 0L

        val normalizedEnd =
            allowance?.let {
                endOfDay(
                    it.cycleEndDate
                )
            } ?: Long.MAX_VALUE

        val cycleExpenses =
            if (allowance != null) {

                latestExpenses.filter {
                        expense ->

                    !expense.isDeleted &&
                            expense.expenseDate in
                            normalizedStart..normalizedEnd
                }

            } else {

                emptyList()
            }

        // -----------------------------------------------------
        // TREND
        //
        // W/M/Y affects ONLY the spending trend chart.
        // Other analytics remain allowance-cycle based.
        // -----------------------------------------------------

        val trendData =
            calculateTrend(
                latestExpenses.filter {
                    !it.isDeleted
                },
                filter
            )

        val userAllowance =
            allowance
                ?.allowanceAmount
                ?.coerceAtLeast(0.0)
                ?: 0.0

        // -----------------------------------------------------
        // EMPTY CYCLE
        // -----------------------------------------------------

        if (cycleExpenses.isEmpty()) {

            val roleIsProvider =
                isProvider ?: false

            _analyticsState.value =
                AnalyticsData(
                    trendPoints =
                        trendData,

                    essentialPercent =
                        0f,

                    nonEssentialPercent =
                        0f,

                    essentialSubcategories =
                        emptyMap(),

                    nonEssentialSubcategories =
                        emptyMap(),

                    remainingAllowance =
                        userAllowance,

                    allowanceUsedPercent =
                        0,

                    safeDailyLimit =
                        calculateSafeDailyLimit(
                            allowance = allowance,
                            remainingAllowance =
                                userAllowance
                        ),

                    estimatedRemainingDays =
                        _forecastState
                            .value
                            ?.predictedDaysRemaining
                            ?: 0,

                    weeklyIncreasePercent =
                        0.0,

                    monthlyIncreasePercent =
                        0.0,

                    avgDailySpend =
                        0.0,

                    forecastDepletionDate =
                        formatForecastDate(
                            _forecastState.value
                        ),

                    riskLevel =
                        _forecastState
                            .value
                            ?.riskLevel
                            ?.uppercase()
                            ?: "LOW",

                    insights =
                        emptyList(),

                    recommendations =
                        RecommendationEngine
                            .generateRecommendations(
                                allowance,
                                emptyList(),
                                _forecastState.value
                            ),

                    topSpendingCategory =
                        "N/A",

                    topSpendingCategoryTotal =
                        0.0,

                    topSpendingCategoryPercent =
                        0,

                    mostSpentProducts =
                        emptyList(),

                    isProvider =
                        roleIsProvider,

                    isMonitoringMode =
                        false
                )

            return
        }

        // -----------------------------------------------------
        // TOTALS
        // -----------------------------------------------------

        val totalSpentCycle =
            cycleExpenses.sumOf {
                it.amount
            }

        val essentialExpenses =
            cycleExpenses.filter {

                it.category.equals(
                    "Essential",
                    ignoreCase = true
                )
            }

        val nonEssentialExpenses =
            cycleExpenses.filter {

                it.category.equals(
                    "Non-Essential",
                    ignoreCase = true
                )
            }

        val essentialTotal =
            essentialExpenses.sumOf {
                it.amount
            }

        val nonEssentialTotal =
            nonEssentialExpenses.sumOf {
                it.amount
            }

        val essentialPercent =
            if (totalSpentCycle > 0.0) {

                (
                        essentialTotal /
                                totalSpentCycle *
                                100.0
                        ).toFloat()

            } else {
                0f
            }

        val nonEssentialPercent =
            if (totalSpentCycle > 0.0) {

                (
                        nonEssentialTotal /
                                totalSpentCycle *
                                100.0
                        ).toFloat()

            } else {
                0f
            }

        // -----------------------------------------------------
        // SUBCATEGORIES
        // -----------------------------------------------------

        val essentialSubMap =
            essentialExpenses
                .groupBy {
                    it.subcategory
                }
                .mapValues {
                        entry ->

                    entry.value.sumOf {
                            expense ->
                        expense.amount
                    }
                }

        val nonEssentialSubMap =
            nonEssentialExpenses
                .groupBy {
                    it.subcategory
                }
                .mapValues {
                        entry ->

                    entry.value.sumOf {
                            expense ->
                        expense.amount
                    }
                }

        // -----------------------------------------------------
        // ALLOWANCE HEALTH
        // -----------------------------------------------------

        /*
         * Keep the real used percentage.
         *
         * Example:
         * ₱1,200 spent from ₱1,000 allowance = 120%.
         *
         * Activity will clamp only the visual progress bar.
         */
        val usedPercent =
            if (userAllowance > 0.0) {

                (
                        totalSpentCycle /
                                userAllowance *
                                100.0
                        ).toInt()

            } else {
                0
            }

        val remaining =
            (
                    userAllowance -
                            totalSpentCycle
                    )
                .coerceIn(
                    0.0,
                    userAllowance
                )

        val safeDailyLimit =
            calculateSafeDailyLimit(
                allowance =
                    allowance,

                remainingAllowance =
                    remaining
            )

        // -----------------------------------------------------
        // FORECAST
        // -----------------------------------------------------

        val forecast =
            _forecastState.value

        val riskLevel =
            forecast
                ?.riskLevel
                ?.uppercase()
                ?: "LOW"

        val forecastDepletionDate =
            formatForecastDate(
                forecast
            )

        val estimatedRemainingDays =
            forecast
                ?.predictedDaysRemaining
                ?: 0

        // -----------------------------------------------------
        // COMPARISONS
        // -----------------------------------------------------

        val (
            weeklyIncrease,
            monthlyIncrease
        ) =
            calculateComparisons(
                latestExpenses.filter {
                    !it.isDeleted
                }
            )

        // -----------------------------------------------------
        // AVERAGE DAILY SPEND
        // -----------------------------------------------------

        val avgDailySpend =
            calculateAverageDailySpend(
                cycleExpenses,
                normalizedStart,
                normalizedEnd
            )

        // -----------------------------------------------------
        // INSIGHTS
        // -----------------------------------------------------

        val insights =
            generateInsights(
                expenses =
                    cycleExpenses,

                essPercent =
                    essentialPercent,

                nonEssPercent =
                    nonEssentialPercent,

                essSub =
                    essentialSubMap,

                nonEssSub =
                    nonEssentialSubMap,

                usedPercent =
                    usedPercent,

                weeklyInc =
                    weeklyIncrease
            )

        // -----------------------------------------------------
        // RECOMMENDATIONS
        // -----------------------------------------------------

        val recommendations =
            RecommendationEngine
                .generateRecommendations(
                    allowance,
                    cycleExpenses,
                    forecast
                )

        // -----------------------------------------------------
        // TOP SPENDING CATEGORY
        // -----------------------------------------------------

        val allCategoryMap =
            cycleExpenses
                .filter {
                    it.subcategory.isNotBlank()
                }
                .groupBy {
                    it.subcategory
                }
                .mapValues {
                        entry ->

                    entry.value.sumOf {
                            expense ->
                        expense.amount
                    }
                }

        val topCategoryEntry =
            allCategoryMap
                .maxByOrNull {
                    it.value
                }

        val topSpendingCategory =
            topCategoryEntry
                ?.key
                ?: "N/A"

        val topSpendingCategoryTotal =
            topCategoryEntry
                ?.value
                ?: 0.0

        val topSpendingCategoryPercent =
            if (
                totalSpentCycle > 0.0
            ) {

                (
                        topSpendingCategoryTotal /
                                totalSpentCycle *
                                100.0
                        ).toInt()

            } else {
                0
            }

        // -----------------------------------------------------
        // MOST SPENT PRODUCTS
        // -----------------------------------------------------

        val mostSpentProducts =
            cycleExpenses
                .filter {
                    it.productName.isNotBlank()
                }
                .groupBy {
                    it.productName
                        .trim()
                        .lowercase(
                            Locale.getDefault()
                        )
                }
                .map { (_, expenses) ->

                    val displayName =
                        expenses
                            .first()
                            .productName
                            .trim()

                    val total =
                        expenses.sumOf {
                            it.amount
                        }

                    displayName to total
                }
                .sortedByDescending {
                    it.second
                }
                .take(5)
                .map {
                    ProductRank(
                        name =
                            it.first,

                        value =
                            String.format(
                                Locale.getDefault(),
                                "₱%,.2f",
                                it.second
                            )
                    )
                }

        val roleIsProvider =
            isProvider ?: return

        // -----------------------------------------------------
        // FINAL STATE
        // -----------------------------------------------------

        _analyticsState.value =
            AnalyticsData(
                trendPoints =
                    trendData,

                essentialPercent =
                    essentialPercent,

                nonEssentialPercent =
                    nonEssentialPercent,

                essentialSubcategories =
                    essentialSubMap,

                nonEssentialSubcategories =
                    nonEssentialSubMap,

                remainingAllowance =
                    remaining,

                allowanceUsedPercent =
                    usedPercent,

                safeDailyLimit =
                    safeDailyLimit,

                estimatedRemainingDays =
                    estimatedRemainingDays,

                weeklyIncreasePercent =
                    weeklyIncrease,

                monthlyIncreasePercent =
                    monthlyIncrease,

                avgDailySpend =
                    avgDailySpend,

                forecastDepletionDate =
                    forecastDepletionDate,

                riskLevel =
                    riskLevel,

                insights =
                    insights,

                recommendations =
                    recommendations,

                topSpendingCategory =
                    topSpendingCategory,

                topSpendingCategoryTotal =
                    topSpendingCategoryTotal,

                topSpendingCategoryPercent =
                    topSpendingCategoryPercent,

                mostSpentProducts =
                    mostSpentProducts,

                isProvider =
                    roleIsProvider,

                isMonitoringMode =
                    false
            )
    }

    // =========================================================
    // TREND CALCULATION
    // =========================================================

    private fun calculateTrend(
        expenses: List<ExpenseEntity>,
        filter: TimeFilter
    ): Map<String, Double> {

        val now =
            System.currentTimeMillis()

        return when (filter) {

            // -------------------------------------------------
            // WEEKLY
            // Current Monday -> Sunday.
            // Every day is represented, including zero-spend days.
            // -------------------------------------------------

            TimeFilter.WEEKLY -> {

                val start =
                    startOfCurrentWeek(now)

                val end =
                    endOfCurrentWeek(now)

                buildCompleteDailyTrend(
                    expenses = expenses,
                    start = start,
                    end = end,
                    displayPattern = "EEE"
                )
            }

            // -------------------------------------------------
            // MONTHLY
            // Current calendar month.
            // Every calendar date is represented; days without
            // expenses have a spending value of 0.
            // -------------------------------------------------

            TimeFilter.MONTHLY -> {

                val start =
                    startOfCurrentMonth(now)

                val end =
                    endOfCurrentMonth(now)

                buildCompleteDailyTrend(
                    expenses = expenses,
                    start = start,
                    end = end,
                    displayPattern = "MMM d"
                )
            }

            // -------------------------------------------------
            // YEARLY
            // Current calendar year.
            // Jan -> Dec is always complete; months without
            // expenses have a spending value of 0.
            // -------------------------------------------------

            TimeFilter.YEARLY -> {

                val start =
                    startOfCurrentYear(now)

                val end =
                    endOfCurrentYear(now)

                buildCompleteMonthlyTrend(
                    expenses = expenses,
                    start = start,
                    end = end
                )
            }
        }
    }

    private fun buildCompleteDailyTrend(
        expenses: List<ExpenseEntity>,
        start: Long,
        end: Long,
        displayPattern: String
    ): Map<String, Double> {

        val dayKeyFormat =
            SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.US
            )

        val displayFormat =
            SimpleDateFormat(
                displayPattern,
                Locale.getDefault()
            )

        val totalsByDay =
            expenses
                .asSequence()
                .filter { expense ->
                    !expense.isDeleted &&
                            expense.expenseDate in start..end
                }
                .groupBy { expense ->
                    dayKeyFormat.format(
                        Date(expense.expenseDate)
                    )
                }
                .mapValues { (_, dayExpenses) ->
                    dayExpenses.sumOf { expense ->
                        expense.amount
                    }
                }

        val result =
            LinkedHashMap<String, Double>()

        val calendar =
            Calendar.getInstance().apply {
                timeInMillis = start
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

        while (calendar.timeInMillis <= end) {

            val dayTime =
                calendar.timeInMillis

            val key =
                dayKeyFormat.format(
                    Date(dayTime)
                )

            val label =
                displayFormat.format(
                    Date(dayTime)
                )

            result[label] =
                totalsByDay[key] ?: 0.0

            calendar.add(
                Calendar.DAY_OF_MONTH,
                1
            )
        }

        return result
    }

    private fun buildCompleteMonthlyTrend(
        expenses: List<ExpenseEntity>,
        start: Long,
        end: Long
    ): Map<String, Double> {

        val keyFormat =
            SimpleDateFormat(
                "yyyy-MM",
                Locale.US
            )

        val displayFormat =
            SimpleDateFormat(
                "MMM",
                Locale.getDefault()
            )

        val totalsByMonth =
            expenses
                .asSequence()
                .filter { expense ->
                    !expense.isDeleted &&
                            expense.expenseDate in start..end
                }
                .groupBy { expense ->
                    keyFormat.format(
                        Date(expense.expenseDate)
                    )
                }
                .mapValues { (_, monthExpenses) ->
                    monthExpenses.sumOf { expense ->
                        expense.amount
                    }
                }

        val result =
            LinkedHashMap<String, Double>()

        val calendar =
            Calendar.getInstance().apply {
                timeInMillis = start
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

        while (calendar.timeInMillis <= end) {

            val monthTime =
                calendar.timeInMillis

            val key =
                keyFormat.format(
                    Date(monthTime)
                )

            val label =
                displayFormat.format(
                    Date(monthTime)
                )

            result[label] =
                totalsByMonth[key] ?: 0.0

            calendar.add(
                Calendar.MONTH,
                1
            )
        }

        return result
    }

    // =========================================================
    // WEEK / MONTH COMPARISONS
    // =========================================================

    private fun calculateComparisons(
        expenses: List<ExpenseEntity>
    ): Pair<Double, Double> {

        val now =
            System.currentTimeMillis()

        // -----------------------------------------------------
        // CURRENT WEEK
        // -----------------------------------------------------

        val currentWeekStart =
            startOfCurrentWeek(now)

        val currentWeekEnd =
            endOfCurrentWeek(now)

        // -----------------------------------------------------
        // PREVIOUS WEEK
        // -----------------------------------------------------

        val previousWeekCalendar =
            Calendar.getInstance().apply {

                timeInMillis =
                    currentWeekStart

                add(
                    Calendar.WEEK_OF_YEAR,
                    -1
                )
            }

        val previousWeekStart =
            startOfCurrentWeek(
                previousWeekCalendar
                    .timeInMillis
            )

        val previousWeekEnd =
            endOfCurrentWeek(
                previousWeekCalendar
                    .timeInMillis
            )

        // -----------------------------------------------------
        // CURRENT MONTH
        // -----------------------------------------------------

        val currentMonthStart =
            startOfCurrentMonth(now)

        val currentMonthEnd =
            endOfCurrentMonth(now)

        // -----------------------------------------------------
        // PREVIOUS MONTH
        // -----------------------------------------------------

        val previousMonthCalendar =
            Calendar.getInstance().apply {

                timeInMillis =
                    currentMonthStart

                add(
                    Calendar.MONTH,
                    -1
                )
            }

        val previousMonthStart =
            startOfCurrentMonth(
                previousMonthCalendar
                    .timeInMillis
            )

        val previousMonthEnd =
            endOfCurrentMonth(
                previousMonthCalendar
                    .timeInMillis
            )

        val thisWeek =
            expenses
                .filter {
                    it.expenseDate in
                            currentWeekStart..
                            currentWeekEnd
                }
                .sumOf {
                    it.amount
                }

        val lastWeek =
            expenses
                .filter {
                    it.expenseDate in
                            previousWeekStart..
                            previousWeekEnd
                }
                .sumOf {
                    it.amount
                }

        val thisMonth =
            expenses
                .filter {
                    it.expenseDate in
                            currentMonthStart..
                            currentMonthEnd
                }
                .sumOf {
                    it.amount
                }

        val lastMonth =
            expenses
                .filter {
                    it.expenseDate in
                            previousMonthStart..
                            previousMonthEnd
                }
                .sumOf {
                    it.amount
                }

        val weeklyIncrease =
            calculatePercentageChange(
                current = thisWeek,
                previous = lastWeek
            )

        val monthlyIncrease =
            calculatePercentageChange(
                current = thisMonth,
                previous = lastMonth
            )

        return Pair(
            weeklyIncrease,
            monthlyIncrease
        )
    }

    private fun calculatePercentageChange(
        current: Double,
        previous: Double
    ): Double {

        return when {

            previous > 0.0 -> {

                (
                        (current - previous) /
                                previous *
                                100.0
                        )
            }

            current > 0.0 -> {

                /*
                 * There was no previous spending,
                 * but spending exists now.
                 *
                 * Avoid division by zero.
                 */
                100.0
            }

            else ->
                0.0
        }
    }

    // =========================================================
    // AVERAGE DAILY SPENDING
    // =========================================================

    private fun calculateAverageDailySpend(
        expenses: List<ExpenseEntity>,
        cycleStart: Long,
        cycleEnd: Long
    ): Double {

        if (expenses.isEmpty()) {
            return 0.0
        }

        val now =
            System.currentTimeMillis()

        val effectiveEnd =
            minOf(
                now,
                cycleEnd
            )

        if (
            effectiveEnd <
            cycleStart
        ) {
            return 0.0
        }

        val daysElapsed =
            (
                    TimeUnit.MILLISECONDS
                        .toDays(
                            endOfDay(effectiveEnd) -
                                    startOfDay(cycleStart)
                        ) + 1L
                    )
                .coerceAtLeast(1L)

        val totalSpent =
            expenses.sumOf {
                it.amount
            }

        return totalSpent /
                daysElapsed.toDouble()
    }

    // =========================================================
    // SAFE DAILY LIMIT
    // =========================================================

    private fun calculateSafeDailyLimit(
        allowance: AllowanceEntity?,
        remainingAllowance: Double
    ): Double {

        if (allowance == null) {
            return 0.0
        }

        val end =
            endOfDay(
                allowance.cycleEndDate
            )

        val now =
            System.currentTimeMillis()

        if (now > end) {
            return 0.0
        }

        /*
         * Include today because the user can still spend
         * during the current day.
         */
        val remainingDays =
            (
                    TimeUnit.MILLISECONDS
                        .toDays(
                            end -
                                    startOfDay(now)
                        ) + 1L
                    )
                .coerceAtLeast(1L)

        return (
                remainingAllowance /
                        remainingDays.toDouble()
                )
            .coerceAtLeast(0.0)
    }

    // =========================================================
    // NEXT ALLOWANCE DATE
    // =========================================================

    fun getCurrentAllowanceEndDateDisplay(): String {

        val allowance =
            currentAllowance
                ?: return "N/A"

        if (allowance.cycleEndDate <= 0L) {
            return "N/A"
        }

        return SimpleDateFormat(
            "MMMM d, yyyy",
            Locale.getDefault()
        ).format(
            Date(
                allowance.cycleEndDate
            )
        )
    }

    // =========================================================
    // FORECAST DATE
    // =========================================================

    private fun formatForecastDate(
        forecast: ForecastEntity?
    ): String {

        if (forecast == null) {
            return "N/A"
        }

        if (
            forecast.predictedDaysRemaining < 0 ||
            forecast.predictedDepletionDate <= 0L
        ) {
            return "Not expected before next allowance"
        }

        return SimpleDateFormat(
            "MMM d, yyyy",
            Locale.getDefault()
        ).format(
            Date(
                forecast.predictedDepletionDate
            )
        )
    }

    // =========================================================
    // INSIGHTS
    // =========================================================

    private fun generateInsights(
        expenses: List<ExpenseEntity>,
        essPercent: Float,
        nonEssPercent: Float,
        essSub: Map<String, Double>,
        nonEssSub: Map<String, Double>,
        usedPercent: Int,
        weeklyInc: Double
    ): List<String> {

        val insights =
            mutableListOf<String>()

        if (
            essPercent >
            nonEssPercent
        ) {

            insights.add(
                "Your spending is healthy; most expenses are essential."
            )

        } else if (
            nonEssPercent >
            0f
        ) {

            insights.add(
                "Non-essential spending is currently " +
                        "${nonEssPercent.toInt()}% of your spending."
            )
        }

        val topEss =
            essSub.maxByOrNull {
                it.value
            }

        val topNonEss =
            nonEssSub.maxByOrNull {
                it.value
            }

        topEss?.let {

            insights.add(
                "${it.key} is your highest essential expense " +
                        "(₱${
                            String.format(
                                Locale.getDefault(),
                                "%,.2f",
                                it.value
                            )
                        })."
            )
        }

        topNonEss?.let {

            insights.add(
                "${it.key} is your highest non-essential spending area."
            )
        }

        when {

            usedPercent >= 100 -> {

                insights.add(
                    "Critical: You have used ${usedPercent}% of your allowance."
                )
            }

            usedPercent > 80 -> {

                insights.add(
                    "Critical: You have used ${usedPercent}% of your allowance. Slow down!"
                )
            }

            usedPercent > 50 -> {

                insights.add(
                    "Warning: Over half of your allowance has been used."
                )
            }
        }

        if (
            weeklyInc > 15.0
        ) {

            insights.add(
                "Alert: Spending increased by " +
                        "${weeklyInc.toInt()}% compared to last week."
            )
        }

        val weekendSpend =
            expenses
                .filter { expense ->

                    val calendar =
                        Calendar.getInstance()

                    calendar.timeInMillis =
                        expense.expenseDate

                    val day =
                        calendar.get(
                            Calendar.DAY_OF_WEEK
                        )

                    day == Calendar.SATURDAY ||
                            day == Calendar.SUNDAY
                }
                .sumOf {
                    it.amount
                }

        val total =
            expenses.sumOf {
                it.amount
            }

        if (
            total > 0.0 &&
            weekendSpend >
            total * 0.4
        ) {

            insights.add(
                "Data shows a spending spike during weekends."
            )
        }

        return insights
    }

    // =========================================================
    // DATE HELPERS
    // =========================================================

    private fun startOfDay(
        time: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                timeInMillis =
                    time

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

    private fun endOfDay(
        time: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                timeInMillis =
                    time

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

    private fun startOfCurrentWeek(
        time: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                firstDayOfWeek =
                    Calendar.MONDAY

                timeInMillis =
                    time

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
            .timeInMillis
    }

    private fun endOfCurrentWeek(
        time: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                firstDayOfWeek =
                    Calendar.MONDAY

                timeInMillis =
                    startOfCurrentWeek(time)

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
    }

    private fun startOfCurrentMonth(
        time: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                timeInMillis =
                    time

                set(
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
    }

    private fun endOfCurrentMonth(
        time: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                timeInMillis =
                    time

                set(
                    Calendar.DAY_OF_MONTH,
                    getActualMaximum(
                        Calendar.DAY_OF_MONTH
                    )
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
    }

    private fun startOfCurrentYear(
        time: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                timeInMillis =
                    time

                set(
                    Calendar.MONTH,
                    Calendar.JANUARY
                )

                set(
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
    }

    private fun endOfCurrentYear(
        time: Long
    ): Long {

        return Calendar
            .getInstance()
            .apply {

                timeInMillis =
                    time

                set(
                    Calendar.MONTH,
                    Calendar.DECEMBER
                )

                set(
                    Calendar.DAY_OF_MONTH,
                    31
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
    }

    // =========================================================
    // DATA CLASSES
    // =========================================================

    data class AnalyticsData(

        val trendPoints:
        Map<String, Double>,

        val essentialPercent:
        Float,

        val nonEssentialPercent:
        Float,

        val essentialSubcategories:
        Map<String, Double>,

        val nonEssentialSubcategories:
        Map<String, Double>,

        val remainingAllowance:
        Double,

        val allowanceUsedPercent:
        Int,

        val safeDailyLimit:
        Double,

        val estimatedRemainingDays:
        Int,

        val weeklyIncreasePercent:
        Double,

        val monthlyIncreasePercent:
        Double,

        val avgDailySpend:
        Double,

        val forecastDepletionDate:
        String,

        val riskLevel:
        String,

        val insights:
        List<String>,

        val recommendations:
        List<com.example.finora.data.model.Recommendation> =
            emptyList(),

        val topSpendingCategory:
        String = "N/A",

        val topSpendingCategoryTotal:
        Double = 0.0,

        val topSpendingCategoryPercent:
        Int = 0,

        val mostSpentProducts:
        List<ProductRank> =
            emptyList(),

        val isProvider:
        Boolean = false,

        val isMonitoringMode:
        Boolean = false
    )

    data class ProductRank(
        val name: String,
        val value: String
    )

    enum class TimeFilter {
        WEEKLY,
        MONTHLY,
        YEARLY
    }
}

// =============================================================
// FACTORY
// =============================================================

class AnalyticsViewModelFactory(
    private val repository:
    AnalyticsRepository,

    private val forecastRepository:
    ForecastRepository,

    private val authRepository:
    AuthRepository,

    private val expenseRepository:
    ExpenseRepository
) : ViewModelProvider.Factory {

    override fun <T : ViewModel> create(
        modelClass: Class<T>
    ): T {

        if (
            modelClass.isAssignableFrom(
                AnalyticsViewModel::class.java
            )
        ) {

            @Suppress("UNCHECKED_CAST")

            return AnalyticsViewModel(
                repository,
                forecastRepository,
                authRepository,
                expenseRepository
            ) as T
        }

        throw IllegalArgumentException(
            "Unknown ViewModel class"
        )
    }
}
