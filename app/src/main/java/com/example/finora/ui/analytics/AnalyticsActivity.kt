package com.example.finora.ui.analytics

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.asFlow
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.finora.R
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.local.ForecastEntity
import com.example.finora.data.model.ForecastPoint
import com.example.finora.data.model.Priority
import com.example.finora.data.model.Recommendation
import com.example.finora.data.remote.FirebaseExpenseService
import com.example.finora.data.repository.AnalyticsRepository
import com.example.finora.data.repository.AuthRepository
import com.example.finora.data.repository.ExpenseRepository
import com.example.finora.data.repository.ForecastRepository
import com.example.finora.databinding.ActivityAnalyticsBinding
import com.example.finora.utils.NavigationHelper
import com.example.finora.utils.NetworkUtils
import com.github.mikephil.charting.animation.Easing
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.charts.PieChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.data.PieData
import com.github.mikephil.charting.data.PieDataSet
import com.github.mikephil.charting.data.PieEntry
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter
import com.github.mikephil.charting.formatter.PercentFormatter
import com.github.mikephil.charting.formatter.ValueFormatter
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


class AnalyticsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAnalyticsBinding

    private val authRepository by lazy {
        AuthRepository()
    }

    /*
     * Analytics observes the current Room allowance directly so stale
     * saved forecasts from an ended cycle can never remain visible.
     */
    private val allowanceDao by lazy {
        AppDatabase
            .getDatabase(this)
            .allowanceDao()
    }

    private var hasActiveAllowanceCycleForForecast =
        false

    private var bottomNavigationConfigured =
        false

    /*
     * Prevent Analytics from rebuilding the BottomNavigationView
     * after it has already been configured for the current role.
     */
    private var configuredNavigationRole: String? =
        null

    /*
     * Only Most Spent Products remains.
     * Largest Purchases has intentionally been removed.
     */
    private val mostSpentAdapter =
        RankingAdapter()

    // =========================================================
    // COLORS
    // =========================================================

    private val colorOnSurface by lazy {
        MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnSurface,
            Color.GRAY
        )
    }

    private val colorPrimary by lazy {
        MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorPrimary,
            Color.BLUE
        )
    }

    private val colorError by lazy {
        MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorError,
            Color.RED
        )
    }

    private val colorSuccess by lazy {
        ContextCompat.getColor(
            this,
            R.color.success_green
        )
    }

    private val colorWarning by lazy {
        ContextCompat.getColor(
            this,
            R.color.warning_orange
        )
    }

    // =========================================================
    // VIEWMODEL
    // =========================================================

    private val viewModel: AnalyticsViewModel by viewModels {

        val database =
            AppDatabase.getDatabase(this)

        AnalyticsViewModelFactory(
            AnalyticsRepository(
                database.expenseDao(),
                database.allowanceDao()
            ),
            ForecastRepository(
                this,
                database.forecastDao(),
                database.expenseDao(),
                database.allowanceDao(),
                FirebaseFirestore.getInstance(),
                FirebaseAuth.getInstance()
            ),
            authRepository,
            ExpenseRepository(
                database.expenseDao(),
                FirebaseExpenseService()
            )
        )
    }

    // =========================================================
    // ON CREATE
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(savedInstanceState)

        binding =
            ActivityAnalyticsBinding.inflate(
                layoutInflater
            )

        setContentView(binding.root)

        setupCharts()

        setupRankingLists()

        setupListeners()

        setupBottomNavigation()

        observeViewModel()

        setupForecastObservers()

    }



    override fun onResume() {

        super.onResume()

        NavigationHelper.refreshCurrentSelection(
            this,
            binding.bottomNavigation
        )
    }


    // =========================================================
    // RISK CARD
    // =========================================================

    private fun updateRiskCard(
        forecast: ForecastEntity?
    ) {

        if (!hasActiveAllowanceCycleForForecast) {

            binding.layoutRiskCard.root.visibility =
                View.GONE

            return
        }

        if (forecast == null) {

            binding.layoutRiskCard.root.visibility =
                View.GONE

            return
        }

        binding.layoutRiskCard.root.visibility =
            View.VISIBLE

        binding.layoutRiskCard.tvRiskLevel.text =
            forecast.riskLevel

        binding.layoutRiskCard.tvRiskScore.text =
            "Score: ${forecast.riskScore}/100"

        binding.layoutRiskCard.progressRiskScore.progress =
            forecast.riskScore.coerceIn(0, 100)

        binding.layoutRiskCard.tvRiskMessage.text =
            forecast.riskMessage

        binding.layoutRiskCard.tvDepletionDate.text =
            if (forecast.predictedDepletionDate > 0L) {
                formatDate(
                    forecast.predictedDepletionDate
                )
            } else {
                "Not expected before next allowance"
            }

        binding.layoutRiskCard.tvDaysRemaining.text =
            if (forecast.predictedDaysRemaining >= 0) {
                when (forecast.predictedDaysRemaining) {
                    0 -> "Today"
                    1 -> "1 Day"
                    else -> "${forecast.predictedDaysRemaining} Days"
                }
            } else {
                "Not expected"
            }

        val riskColor =
            when (
                forecast.riskLevel.uppercase(
                    Locale.getDefault()
                )
            ) {
                "CRITICAL",
                "HIGH" ->
                    colorError

                "MODERATE" ->
                    colorWarning

                else ->
                    colorSuccess
            }

        binding.layoutRiskCard.tvRiskLevel
            .setTextColor(
                riskColor
            )

        binding.layoutRiskCard
            .progressRiskScore
            .setIndicatorColor(
                riskColor
            )
    }

    // =========================================================
    // RANKING LIST
    // =========================================================

    private fun setupRankingLists() {

        binding.rvMostSpentProducts.apply {

            adapter =
                mostSpentAdapter

            layoutManager =
                LinearLayoutManager(
                    this@AnalyticsActivity
                )

            /*
             * RecyclerView is inside NestedScrollView.
             */
            isNestedScrollingEnabled =
                false
        }
    }

    // =========================================================
    // FORECAST OBSERVERS
    // =========================================================

    private fun setupForecastObservers() {

        // -----------------------------------------------------
        // ACTIVE ALLOWANCE CYCLE
        // -----------------------------------------------------

        lifecycleScope.launch {

            val uid =
                FirebaseAuth
                    .getInstance()
                    .currentUser
                    ?.uid
                    .orEmpty()

            if (uid.isBlank()) {

                hasActiveAllowanceCycleForForecast =
                    false

                hideForecastForInactiveCycle()

                return@launch
            }

            allowanceDao
                .getAllowance(uid)
                .asFlow()
                .collectLatest { allowance ->

                    val now =
                        System.currentTimeMillis()

                    hasActiveAllowanceCycleForForecast =
                        allowance != null &&
                                now >= allowance.cycleStartDate &&
                                now <= allowance.cycleEndDate &&
                                allowance.allowanceAmount > 0.0

                    if (!hasActiveAllowanceCycleForForecast) {

                        hideForecastForInactiveCycle()

                    } else {

                        binding.layoutForecast.root.visibility =
                            View.VISIBLE

                        updateForecastUI(
                            viewModel.forecastState.value
                        )

                        updateRiskCard(
                            viewModel.forecastState.value
                        )

                        updateForecastAvailabilityUI(
                            viewModel.forecastAvailability.value
                        )
                    }
                }
        }

        // -----------------------------------------------------
        // FORECAST STATE
        // -----------------------------------------------------

        lifecycleScope.launch {

            viewModel.forecastState
                .collectLatest { forecast ->

                    if (!hasActiveAllowanceCycleForForecast) {

                        hideForecastForInactiveCycle()
                        return@collectLatest
                    }

                    updateForecastUI(
                        forecast
                    )

                    updateRiskCard(
                        forecast
                    )
                }
        }

        lifecycleScope.launch {

            viewModel.forecastAvailability
                .collectLatest { availability ->

                    if (!hasActiveAllowanceCycleForForecast) {

                        hideForecastForInactiveCycle()
                        return@collectLatest
                    }

                    updateForecastAvailabilityUI(
                        availability
                    )
                }
        }

        // -----------------------------------------------------
        // OFFLINE STATE
        // -----------------------------------------------------

        lifecycleScope.launch {

            viewModel.isOffline
                .collectLatest { isOffline ->

                    if (
                        isOffline &&
                        hasActiveAllowanceCycleForForecast
                    ) {

                        Snackbar.make(
                            binding.root,
                            "Forecasting requires an internet connection. " +
                                    "Showing your last saved forecast.",
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                }
        }

        // -----------------------------------------------------
        // FORECAST LOADING
        // -----------------------------------------------------

        lifecycleScope.launch {

            viewModel.forecastLoading
                .collectLatest { isLoading ->

                    binding.layoutForecast
                        .btnRetryForecast
                        .isEnabled =
                        !isLoading

                    binding.layoutForecast
                        .btnRetryForecast
                        .text =
                        if (isLoading) {
                            "Updating..."
                        } else {
                            "Retry"
                        }
                }
        }

        // -----------------------------------------------------
        // FORECAST ERROR
        // -----------------------------------------------------

        lifecycleScope.launch {

            viewModel.forecastError
                .collectLatest { error ->

                    error?.let {

                        if (!hasActiveAllowanceCycleForForecast) {
                            return@collectLatest
                        }

                        Snackbar.make(
                            binding.root,
                            it,
                            Snackbar.LENGTH_LONG
                        )
                            .setAction(
                                "Retry"
                            ) {

                                viewModel
                                    .refreshForecast()
                            }
                            .show()
                    }
                }
        }

        // -----------------------------------------------------
        // 7 DAY / 30 DAY FORECAST TABS
        // -----------------------------------------------------

        binding.layoutForecast
            .tabForecastPeriod
            .addOnTabSelectedListener(

                object :
                    com.google.android.material.tabs.TabLayout
                    .OnTabSelectedListener {

                    override fun onTabSelected(
                        tab: com.google.android.material.tabs.TabLayout.Tab?
                    ) {

                        if (!hasActiveAllowanceCycleForForecast) {
                            return
                        }

                        val forecast =
                            viewModel.forecastState.value
                                ?: return

                        when (
                            tab?.position
                        ) {

                            0 -> {
                                updateForecastChart(
                                    forecast.forecastNext7Days
                                )
                            }

                            else -> {
                                updateForecastChart(
                                    forecast.forecastNext30Days
                                )
                            }
                        }
                    }

                    override fun onTabUnselected(
                        tab: com.google.android.material.tabs.TabLayout.Tab?
                    ) = Unit

                    override fun onTabReselected(
                        tab: com.google.android.material.tabs.TabLayout.Tab?
                    ) = Unit
                }
            )
    }

    /**
     * Completely hide forecast and forecast-risk UI whenever there is
     * no active allowance cycle. The saved forecast remains in Room
     * for history/cache purposes, but it is not valid for display.
     */
    private fun hideForecastForInactiveCycle() {

        binding.layoutForecast.root.visibility =
            View.GONE

        binding.layoutForecast.layoutForecastContent.visibility =
            View.GONE

        binding.layoutForecast.layoutForecastStatus.visibility =
            View.GONE

        binding.layoutForecast.layoutNoInternet.visibility =
            View.GONE

        binding.layoutRiskCard.root.visibility =
            View.GONE
    }


    // =========================================================
    // FORECAST UI
    // =========================================================

    private fun updateForecastUI(
        forecast: ForecastEntity?
    ) {

        if (!hasActiveAllowanceCycleForForecast) {

            hideForecastForInactiveCycle()
            return
        }

        binding.layoutForecast.root.visibility =
            View.VISIBLE

        if (forecast == null) {
            binding.layoutForecast
                .layoutForecastContent
                .visibility =
                View.GONE

            return
        }

        binding.layoutForecast
            .layoutForecastContent
            .visibility =
            View.VISIBLE

        binding.layoutForecast
            .layoutForecastStatus
            .visibility =
            View.GONE

        binding.layoutForecast
            .layoutNoInternet
            .visibility =
            View.GONE

        // =========================================================
        // CURRENT REMAINING
        // =========================================================

        binding.layoutForecast
            .tvPredictedRemaining
            .text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                forecast.predictedRemainingAllowance
                    .coerceAtLeast(0.0)
            )

        // =========================================================
        // V8 DEPLETION RESULT
        // =========================================================

        val depletionExpected =
            forecast.predictedDaysRemaining >= 0 &&
                    forecast.predictedDepletionDate > 0L

        if (depletionExpected) {

            binding.layoutForecast
                .tvDaysRemaining
                .text =
                when (forecast.predictedDaysRemaining) {
                    0 -> "Today"
                    1 -> "1 day"
                    else -> "${forecast.predictedDaysRemaining} days"
                }

            binding.layoutForecast
                .tvDepletionDate
                .text =
                formatDate(
                    forecast.predictedDepletionDate
                )

        } else {

            binding.layoutForecast
                .tvDaysRemaining
                .text =
                "Not expected before next allowance"

            binding.layoutForecast
                .tvDepletionDate
                .text =
                "Not expected"
        }

        // =========================================================
        // NEXT ALLOWANCE
        // =========================================================

        binding.layoutForecast
            .tvNextAllowanceDate
            .text =
            viewModel.getCurrentAllowanceEndDateDisplay()

        // =========================================================
        // RISK
        // =========================================================

        binding.layoutForecast
            .tvRiskLevel
            .text =
            forecast.riskLevel

        binding.layoutForecast
            .tvForecastRiskMessage
            .text =
            forecast.riskMessage

        // =========================================================
        // MODEL LABEL
        // =========================================================

        binding.layoutForecast
            .tvModelType
            .text =
            when (forecast.modelType) {
                "V8_TWO_STAGE_GRU" ->
                    "Forecast Model: V8 Two-Stage GRU"

                else ->
                    "Forecast Model: ${forecast.modelType}"
            }

        // =========================================================
        // FORECAST CHART
        // =========================================================

        val currentTab =
            binding.layoutForecast
                .tabForecastPeriod
                .selectedTabPosition

        if (currentTab == 0) {
            updateForecastChart(
                forecast.forecastNext7Days
            )
        } else {
            updateForecastChart(
                forecast.forecastNext30Days
            )
        }

        // =========================================================
        // SUPPORTING VALUES
        // =========================================================

        val sevenDayValue =
            forecast.forecastNext7Days
                .lastOrNull()
                ?.predictedBalance
                ?.coerceAtLeast(0.0)
                ?: 0.0

        val thirtyDayValue =
            forecast.forecastNext30Days
                .lastOrNull()
                ?.predictedBalance
                ?.coerceAtLeast(0.0)
                ?: 0.0

        binding.layoutForecast
            .tv7DayRemainingFull
            .text =
            String.format(
                Locale.getDefault(),
                "₱%,.0f",
                sevenDayValue
            )

        binding.layoutForecast
            .tv30DayRemainingFull
            .text =
            String.format(
                Locale.getDefault(),
                "₱%,.0f",
                thirtyDayValue
            )

        val riskColor =
            when (
                forecast.riskLevel.uppercase(
                    Locale.getDefault()
                )
            ) {
                "CRITICAL",
                "HIGH" -> colorError
                "MODERATE" -> colorWarning
                else -> colorSuccess
            }

        binding.layoutForecast
            .tvRiskLevel
            .setTextColor(
                riskColor
            )
    }

    private fun updateForecastAvailabilityUI(
        availability: AnalyticsViewModel.ForecastAvailability
    ) {

        if (!hasActiveAllowanceCycleForForecast) {

            hideForecastForInactiveCycle()
            return
        }

        binding.layoutForecast.root.visibility =
            View.VISIBLE

        val hasSavedForecast =
            viewModel.forecastState.value != null

        /*
         * If a saved forecast exists, continue displaying it.
         * Status messages are used only when no forecast exists yet.
         */
        if (hasSavedForecast) {
            binding.layoutForecast.layoutForecastStatus.visibility =
                View.GONE

            binding.layoutForecast.layoutNoInternet.visibility =
                View.GONE

            return
        }

        binding.layoutForecast.layoutForecastContent.visibility =
            View.GONE

        binding.layoutForecast.layoutForecastStatus.visibility =
            View.GONE

        binding.layoutForecast.layoutNoInternet.visibility =
            View.GONE

        binding.layoutForecast.progressForecastStatus.visibility =
            View.GONE

        binding.layoutForecast.tvForecastHistoryProgress.visibility =
            View.GONE

        binding.layoutForecast.progressForecastHistory.visibility =
            View.GONE

        binding.layoutForecast.btnForecastStatusRetry.visibility =
            View.GONE

        when (availability) {

            AnalyticsViewModel.ForecastAvailability.Idle,
            AnalyticsViewModel.ForecastAvailability.Loading -> {
                binding.layoutForecast.layoutForecastStatus.visibility =
                    View.VISIBLE

                binding.layoutForecast.progressForecastStatus.visibility =
                    View.VISIBLE

                binding.layoutForecast.tvForecastStatusTitle.text =
                    "Preparing your forecast"

                binding.layoutForecast.tvForecastStatusMessage.text =
                    "Finora is checking your recent expense transactions."
            }

            AnalyticsViewModel.ForecastAvailability.Ready -> {
                /* ForecastState renders the successful forecast. */
            }

            AnalyticsViewModel.ForecastAvailability.NoAllowance -> {

                /*
                 * No active allowance means no allowance forecast UI.
                 */
                hideForecastForInactiveCycle()
            }

            is AnalyticsViewModel.ForecastAvailability.InsufficientHistory -> {

                val transactionProgress =
                    availability.availableTransactions
                        .coerceIn(
                            0,
                            availability.requiredTransactions
                        )

                val expenseDayProgress =
                    availability.availableExpenseDays
                        .coerceIn(
                            0,
                            availability.requiredExpenseDays
                        )

                binding.layoutForecast.layoutForecastStatus.visibility =
                    View.VISIBLE

                binding.layoutForecast.tvForecastStatusTitle.text =
                    "Finora is learning your spending pattern"

                binding.layoutForecast.tvForecastStatusMessage.text =
                    "Record at least ${availability.requiredTransactions} expense transactions " +
                            "across ${availability.requiredExpenseDays} different days " +
                            "to unlock your allowance forecast."

                binding.layoutForecast.tvForecastHistoryProgress.visibility =
                    View.VISIBLE

                binding.layoutForecast.tvForecastHistoryProgress.text =
                    "$transactionProgress of ${availability.requiredTransactions} transactions • " +
                            "$expenseDayProgress of ${availability.requiredExpenseDays} expense days"

                binding.layoutForecast.progressForecastHistory.visibility =
                    View.VISIBLE

                binding.layoutForecast.progressForecastHistory.max =
                    availability.requiredTransactions

                binding.layoutForecast.progressForecastHistory.progress =
                    transactionProgress
            }

            AnalyticsViewModel.ForecastAvailability.Offline -> {
                binding.layoutForecast.layoutNoInternet.visibility =
                    View.VISIBLE
            }

            is AnalyticsViewModel.ForecastAvailability.Error -> {
                binding.layoutForecast.layoutForecastStatus.visibility =
                    View.VISIBLE

                binding.layoutForecast.tvForecastStatusTitle.text =
                    "Forecast temporarily unavailable"

                binding.layoutForecast.tvForecastStatusMessage.text =
                    availability.message

                binding.layoutForecast.btnForecastStatusRetry.visibility =
                    View.VISIBLE
            }
        }
    }

    // =========================================================
    // CHART SETUP
    // =========================================================

    private fun setupCharts() {

        configureLineChart(
            binding.lineChartTrend
        )

        configurePieChart(
            binding.pieChartCategories,
            "Categories"
        )

        configurePieChart(
            binding.pieChartEssential,
            "Essential"
        )

        configureSubcategoryPieChart(
            binding.pieChartEssential
        )

        configurePieChart(
            binding.pieChartNonEssential,
            "Non-Essential"
        )

        configureSubcategoryPieChart(
            binding.pieChartNonEssential
        )
    }

    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }

        binding.layoutForecast
            .btnRetryForecast
            .setOnClickListener {

                if (
                    NetworkUtils
                        .isInternetAvailable(
                            this
                        )
                ) {

                    viewModel
                        .refreshForecast()

                } else {

                    Snackbar.make(
                        binding.root,
                        "No internet connection. " +
                                "The last saved forecast will be shown.",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }

        binding.layoutForecast
            .btnForecastStatusRetry
            .setOnClickListener {
                viewModel.refreshForecast()
            }

        /*
         * W / M / Y changes only the Spending Trend graph.
         *
         * Other analytics continue to represent the
         * current allowance cycle.
         */
        binding.toggleGroupTrend
            .addOnButtonCheckedListener {
                    _, checkedId, isChecked ->

                if (!isChecked) {
                    return@addOnButtonCheckedListener
                }

                when (checkedId) {

                    R.id.btnWeekly -> {

                        viewModel.setTimeFilter(
                            AnalyticsViewModel
                                .TimeFilter
                                .WEEKLY
                        )
                    }

                    R.id.btnMonthly -> {

                        viewModel.setTimeFilter(
                            AnalyticsViewModel
                                .TimeFilter
                                .MONTHLY
                        )
                    }

                    R.id.btnYearly -> {

                        viewModel.setTimeFilter(
                            AnalyticsViewModel
                                .TimeFilter
                                .YEARLY
                        )
                    }
                }
            }

        /*
         * Ensure Weekly is visually selected by default
         * to match the ViewModel's default filter.
         */
        if (
            binding.toggleGroupTrend
                .checkedButtonId ==
            View.NO_ID
        ) {

            binding.toggleGroupTrend.check(
                R.id.btnWeekly
            )
        }
    }

    // =========================================================
    // BOTTOM NAVIGATION
    // =========================================================

    private fun setupBottomNavigation() {

        /*
         * Bottom-navigation taps already know whether the current
         * account is Student or Provider. Use that role immediately
         * so Analytics does not first render one nav state and then
         * visibly rebuild/re-space it after an async user lookup.
         */
        val roleFromNavigation =
            intent.getStringExtra(
                NavigationHelper.EXTRA_NAVIGATION_ROLE
            )

        when {

            roleFromNavigation.equals(
                "Student",
                ignoreCase = true
            ) -> {

                if (
                    configuredNavigationRole !=
                    "Student"
                ) {

                    configuredNavigationRole =
                        "Student"

                    NavigationHelper
                        .setupStudentNavigation(
                            this,
                            binding.bottomNavigation
                        )
                }

                return
            }


            roleFromNavigation.equals(
                "Provider",
                ignoreCase = true
            ) -> {

                if (
                    configuredNavigationRole !=
                    "Provider"
                ) {

                    configuredNavigationRole =
                        "Provider"

                    NavigationHelper
                        .setupProviderNavigation(
                            this,
                            binding.bottomNavigation
                        )
                }

                return
            }
        }


        /*
         * Fallback for Analytics opened from somewhere other than
         * the bottom navigation. Resolve the role once, then configure
         * the nav only if it has not already been configured.
         */
        val currentUser =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?: return

        lifecycleScope.launch {

            val result =
                authRepository
                    .getUserData(
                        currentUser.uid
                    )

            result.fold(

                onSuccess = {
                        userData ->

                    val navigationRole =
                        if (
                            userData.role.equals(
                                "Provider",
                                ignoreCase = true
                            )
                        ) {
                            "Provider"
                        } else {
                            "Student"
                        }

                    if (
                        configuredNavigationRole ==
                        navigationRole
                    ) {

                        return@fold
                    }

                    configuredNavigationRole =
                        navigationRole

                    if (
                        navigationRole ==
                        "Provider"
                    ) {

                        NavigationHelper
                            .setupProviderNavigation(
                                this@AnalyticsActivity,
                                binding.bottomNavigation
                            )

                    } else {

                        NavigationHelper
                            .setupStudentNavigation(
                                this@AnalyticsActivity,
                                binding.bottomNavigation
                            )
                    }
                },

                onFailure = {

                    if (
                        configuredNavigationRole ==
                        null
                    ) {

                        configuredNavigationRole =
                            "Student"

                        NavigationHelper
                            .setupStudentNavigation(
                                this@AnalyticsActivity,
                                binding.bottomNavigation
                            )
                    }
                }
            )
        }
    }


    // =========================================================
    // ANALYTICS OBSERVER
    // =========================================================

    private fun observeViewModel() {

        viewModel.analyticsState
            .observe(this) { data ->

                updateTrendChart(
                    data.trendPoints
                )

                updateCategoryChart(
                    data.essentialPercent,
                    data.nonEssentialPercent
                )

                updateSubcategoryCharts(
                    data.essentialSubcategories,
                    data.nonEssentialSubcategories
                )

                updateTopCategoryUI(
                    data
                )

                updateRankingUI(
                    data
                )

                updateBudgetAndRisk(
                    data
                )

                updateInsights(
                    data.insights
                )

                updateRecommendations(
                    data.recommendations
                )
            }
    }

    // =========================================================
    // RECOMMENDATIONS
    // =========================================================

    private fun updateRecommendations(
        recommendations: List<Recommendation>
    ) {

        binding.layoutRecommendations
            .removeAllViews()

        if (
            recommendations.isEmpty()
        ) {

            val emptyView =
                LayoutInflater
                    .from(this)
                    .inflate(
                        R.layout.item_no_recommendations,
                        binding.layoutRecommendations,
                        false
                    )

            binding.layoutRecommendations
                .addView(
                    emptyView
                )

            return
        }

        recommendations.forEach {
                recommendation ->

            val view =
                LayoutInflater
                    .from(this)
                    .inflate(
                        R.layout.item_recommendation,
                        binding.layoutRecommendations,
                        false
                    )

            val tvTitle =
                view.findViewById<TextView>(
                    R.id.tvRecTitle
                )

            val tvMessage =
                view.findViewById<TextView>(
                    R.id.tvRecMessage
                )

            val ivIcon =
                view.findViewById<android.widget.ImageView>(
                    R.id.ivRecIcon
                )

            tvTitle.text =
                recommendation.title

            tvMessage.text =
                recommendation.message

            val color =
                when (
                    recommendation.priority
                ) {

                    Priority.CRITICAL ->
                        colorError

                    Priority.HIGH ->
                        colorWarning

                    else ->
                        colorPrimary
                }

            tvTitle.setTextColor(
                color
            )

            ivIcon.setColorFilter(
                color
            )

            binding.layoutRecommendations
                .addView(
                    view
                )
        }
    }

    // =========================================================
    // TOP CATEGORY
    // =========================================================

    private fun updateTopCategoryUI(
        data: AnalyticsViewModel.AnalyticsData
    ) {

        binding.tvTopCategoryName.text =
            data.topSpendingCategory

        binding.tvTopCategoryDetails.text =
            if (
                data.topSpendingCategory ==
                "N/A"
            ) {

                "No spending data available"

            } else {

                "Total Spent: ₱${
                    String.format(
                        Locale.getDefault(),
                        "%,.0f",
                        data.topSpendingCategoryTotal
                    )
                } (${data.topSpendingCategoryPercent}%)"
            }
    }

    // =========================================================
    // MOST SPENT PRODUCTS
    // =========================================================

    private fun updateRankingUI(
        data: AnalyticsViewModel.AnalyticsData
    ) {

        /*
         * Providers currently receive summarized monitoring
         * analytics, so detailed product rankings remain hidden.
         */
        if (
            data.isProvider ||
            data.mostSpentProducts.isEmpty()
        ) {

            binding.cardMostSpentProducts
                .visibility =
                View.GONE

            mostSpentAdapter.submitList(
                emptyList()
            )

            return
        }

        binding.cardMostSpentProducts
            .visibility =
            View.VISIBLE

        mostSpentAdapter.submitList(
            data.mostSpentProducts
        )
    }

    // =========================================================
    // FORECAST CHART
    // =========================================================

    private fun updateForecastChart(
        points: List<ForecastPoint>
    ) {

        if (points.isEmpty()) {

            binding.layoutForecast
                .lineChartForecast
                .clear()

            binding.layoutForecast
                .lineChartForecast
                .visibility =
                View.GONE

            return
        }

        binding.layoutForecast
            .lineChartForecast
            .visibility =
            View.VISIBLE

        val entries =
            points.map {

                Entry(
                    it.day.toFloat(),
                    it.predictedBalance
                        .coerceAtLeast(0.0)
                        .toFloat()
                )
            }

        val dataSet =
            LineDataSet(
                entries,
                "Predicted Balance"
            ).apply {

                color =
                    colorPrimary

                setDrawCircles(
                    true
                )

                setCircleColor(
                    colorPrimary
                )

                lineWidth =
                    2f

                circleRadius =
                    3f

                setDrawValues(
                    false
                )

                mode =
                    LineDataSet.Mode
                        .CUBIC_BEZIER

                setDrawFilled(
                    true
                )

                fillColor =
                    colorPrimary

                fillAlpha =
                    30
            }

        binding.layoutForecast
            .lineChartForecast
            .apply {

                data =
                    LineData(
                        dataSet
                    )

                description.isEnabled =
                    false

                legend.isEnabled =
                    false

                xAxis.apply {

                    position =
                        XAxis.XAxisPosition
                            .BOTTOM

                    setDrawGridLines(
                        false
                    )

                    granularity =
                        1f

                    textColor =
                        colorOnSurface

                    valueFormatter =
                        object :
                            ValueFormatter() {

                            override fun getFormattedValue(
                                value: Float
                            ): String {

                                return "Day ${value.toInt()}"
                            }
                        }
                }

                axisLeft.apply {

                    setDrawGridLines(
                        true
                    )

                    textColor =
                        colorOnSurface

                    gridColor =
                        colorOnSurface
                            .adjustAlpha(
                                0.1f
                            )

                    axisMinimum =
                        0f
                }

                axisRight.isEnabled =
                    false

                notifyDataSetChanged()

                invalidate()
            }
    }

    // =========================================================
    // LINE CHART CONFIGURATION
    // =========================================================

    private fun configureLineChart(
        chart: LineChart
    ) {

        chart.apply {

            description.isEnabled =
                false

            setTouchEnabled(
                true
            )

            isDragEnabled =
                true

            setScaleEnabled(
                false
            )

            setPinchZoom(
                false
            )

            setDrawGridBackground(
                false
            )

            setNoDataText(
                "No spending data for this period"
            )

            setNoDataTextColor(
                colorOnSurface
            )

            /*
             * Give the chart its own breathing room so the date labels
             * never look attached to the content below the Spending Trend
             * card. These offsets are inside MPAndroidChart itself, so they
             * work even when the surrounding XML/card spacing is unchanged.
             */
            setExtraOffsets(
                8f,
                8f,
                8f,
                24f
            )

            minOffset =
                12f

            xAxis.apply {

                position =
                    XAxis.XAxisPosition
                        .BOTTOM

                setDrawGridLines(
                    false
                )

                granularity =
                    1f

                textColor =
                    colorOnSurface

                textSize =
                    10f

                yOffset =
                    10f

                setAvoidFirstLastClipping(
                    true
                )

                alpha =
                    0.7f
            }

            axisLeft.apply {

                setDrawGridLines(
                    true
                )

                gridColor =
                    colorOnSurface
                        .adjustAlpha(
                            0.1f
                        )

                textColor =
                    colorOnSurface

                alpha =
                    0.7f

                axisMinimum =
                    0f
            }

            axisRight.isEnabled =
                false

            legend.isEnabled =
                false

            animateX(
                1000
            )
        }
    }

    // =========================================================
    // PIE CHART CONFIGURATION
    // =========================================================

    private fun configurePieChart(
        chart: PieChart,
        centerText: String
    ) {

        chart.apply {

            setUsePercentValues(
                true
            )

            description.isEnabled =
                false

            setExtraOffsets(
                5f,
                10f,
                5f,
                5f
            )

            dragDecelerationFrictionCoef =
                0.95f

            isDrawHoleEnabled =
                true

            setHoleColor(
                Color.TRANSPARENT
            )

            setTransparentCircleColor(
                Color.TRANSPARENT
            )

            setTransparentCircleAlpha(
                0
            )

            holeRadius =
                58f

            transparentCircleRadius =
                61f

            setDrawCenterText(
                true
            )

            setCenterTextColor(
                colorOnSurface
            )

            this.centerText =
                centerText

            rotationAngle =
                0f

            isRotationEnabled =
                true

            isHighlightPerTapEnabled =
                true

            animateY(
                1400,
                Easing.EaseInOutQuad
            )

            legend.isEnabled =
                false

            setEntryLabelColor(
                colorOnSurface
            )

            setEntryLabelTextSize(
                10f
            )

            setNoDataText(
                "No spending data"
            )

            setNoDataTextColor(
                colorOnSurface
            )
        }
    }

    /**
     * Keep the detail donuts in the original side-by-side layout.
     * Labels stay inside the pie, matching the existing printed UI.
     */
    private fun configureSubcategoryPieChart(
        chart: PieChart
    ) {

        chart.apply {

            setDrawEntryLabels(
                true
            )

            setEntryLabelColor(
                colorOnSurface
            )

            setEntryLabelTextSize(
                8f
            )

            setExtraOffsets(
                3f,
                4f,
                3f,
                4f
            )

            holeRadius =
                58f

            transparentCircleRadius =
                61f

            legend.isEnabled =
                false
        }
    }

    // =========================================================
    // SPENDING TREND CHART
    // =========================================================

    private fun updateTrendChart(
        points: Map<String, Double>
    ) {

        if (points.isEmpty()) {

            binding.lineChartTrend.clear()
            binding.lineChartTrend.invalidate()
            return
        }

        /*
         * The ViewModel may provide every calendar day for Monthly.
         * Keep those values in analytics data, but render only dates with
         * actual spending when the map is a dense daily month (28-31 days).
         * This preserves the familiar printed UI and prevents a crowded axis.
         */
        val displayPoints =
            if (points.size > 20) {
                points.filterValues { value ->
                    value > 0.0
                }
            } else {
                points
            }

        if (displayPoints.isEmpty()) {

            binding.lineChartTrend.clear()
            binding.lineChartTrend.invalidate()
            return
        }

        val labels =
            displayPoints.keys.toList()

        val entries =
            displayPoints.values
                .mapIndexed { index, value ->

                    Entry(
                        index.toFloat(),
                        value.toFloat()
                    )
                }

        val dataSet =
            LineDataSet(
                entries,
                "Spending"
            ).apply {

                color =
                    colorPrimary

                setCircleColor(
                    colorPrimary
                )

                lineWidth =
                    2.5f

                circleRadius =
                    4f

                setDrawCircleHole(
                    true
                )

                circleHoleColor =
                    MaterialColors.getColor(
                        this@AnalyticsActivity,
                        com.google.android.material.R.attr.colorSurface,
                        Color.WHITE
                    )

                valueTextSize =
                    9f

                valueTextColor =
                    colorOnSurface

                setDrawFilled(
                    true
                )

                fillDrawable =
                    ContextCompat.getDrawable(
                        this@AnalyticsActivity,
                        R.drawable.chart_gradient
                    )

                mode =
                    LineDataSet.Mode.LINEAR
            }

        binding.lineChartTrend.apply {

            xAxis.valueFormatter =
                IndexAxisValueFormatter(
                    labels
                )

            xAxis.granularity =
                1f

            xAxis.axisMinimum =
                0f

            xAxis.axisMaximum =
                (labels.size - 1)
                    .coerceAtLeast(0)
                    .toFloat()

            xAxis.setLabelCount(
                labels.size
                    .coerceAtMost(7)
                    .coerceAtLeast(1),
                false
            )

            xAxis.labelRotationAngle =
                if (labels.size > 5) {
                    -20f
                } else {
                    0f
                }

            xAxis.yOffset =
                10f

            data =
                LineData(
                    dataSet
                )

            notifyDataSetChanged()
            invalidate()
        }
    }

    // =========================================================
    // ESSENTIAL VS NON-ESSENTIAL
    // =========================================================

    private fun updateCategoryChart(
        ess: Float,
        nonEss: Float
    ) {

        if (
            ess <= 0f &&
            nonEss <= 0f
        ) {

            binding.pieChartCategories
                .clear()

            binding.pieChartCategories
                .invalidate()

            binding.tvTopCategory.text =
                "No spending data available."

            return
        }

        val entries =
            mutableListOf<PieEntry>()

        if (ess > 0f) {

            entries.add(
                PieEntry(
                    ess,
                    "Essential"
                )
            )
        }

        if (nonEss > 0f) {

            entries.add(
                PieEntry(
                    nonEss,
                    "Non-Essential"
                )
            )
        }

        val dataSet =
            PieDataSet(
                entries,
                ""
            ).apply {

                colors =
                    when {

                        ess > 0f &&
                                nonEss > 0f -> {

                            listOf(
                                colorSuccess,
                                colorWarning
                            )
                        }

                        ess > 0f -> {

                            listOf(
                                colorSuccess
                            )
                        }

                        else -> {

                            listOf(
                                colorWarning
                            )
                        }
                    }

                sliceSpace =
                    3f

                selectionShift =
                    5f
            }

        binding.pieChartCategories.apply {

            data =
                PieData(
                    dataSet
                ).apply {

                    setValueFormatter(
                        PercentFormatter(
                            binding.pieChartCategories
                        )
                    )

                    setValueTextSize(
                        11f
                    )

                    setValueTextColor(
                        Color.WHITE
                    )
                }

            notifyDataSetChanged()

            invalidate()
        }

        binding.tvTopCategory.text =
            when {

                ess > nonEss -> {

                    "Essential accounts for ${
                        String.format(
                            Locale.getDefault(),
                            "%.1f",
                            ess
                        )
                    }% of total expenses."
                }

                nonEss > ess -> {

                    "Non-Essential accounts for ${
                        String.format(
                            Locale.getDefault(),
                            "%.1f",
                            nonEss
                        )
                    }% of total expenses."
                }

                else -> {

                    "Essential and Non-Essential spending are equal."
                }
            }
    }

    // =========================================================
    // SUBCATEGORY CHARTS
    // =========================================================

    private fun updateSubcategoryCharts(
        essMap: Map<String, Double>,
        nonEssMap: Map<String, Double>
    ) {

        updateSubChart(
            binding.pieChartEssential,
            essMap,
            colorSuccess
        )

        updateSubChart(
            binding.pieChartNonEssential,
            nonEssMap,
            colorWarning
        )
    }

    private fun updateSubChart(
        chart: PieChart,
        map: Map<String, Double>,
        baseColor: Int
    ) {

        val validMap =
            map.filterValues {
                it > 0.0
            }

        if (
            validMap.isEmpty()
        ) {

            chart.clear()

            chart.invalidate()

            return
        }

        val entries =
            validMap.map {
                    entry ->

                PieEntry(
                    entry.value.toFloat(),
                    entry.key
                )
            }

        val dataSet =
            PieDataSet(
                entries,
                ""
            ).apply {

                colors =
                    generateColorPalette(
                        baseColor,
                        entries.size
                    )

                sliceSpace =
                    2f
            }

        chart.data =
            PieData(
                dataSet
            ).apply {

                /*
                 * The PieChart calculates the percentage
                 * from the raw subcategory values.
                 */
                setValueFormatter(
                    object : ValueFormatter() {

                        override fun getFormattedValue(
                            value: Float
                        ): String {

                            return if (value < 5f) {
                                ""
                            } else {
                                String.format(
                                    Locale.getDefault(),
                                    "%.1f%%",
                                    value
                                )
                            }
                        }
                    }
                )

                setValueTextSize(
                    8f
                )

                setValueTextColor(
                    colorOnSurface
                )
            }

        chart.notifyDataSetChanged()

        chart.invalidate()
    }

    // =========================================================
    // COLOR PALETTE
    // =========================================================

    private fun generateColorPalette(
        baseColor: Int,
        size: Int
    ): List<Int> {

        if (size <= 0) {
            return emptyList()
        }

        val colors =
            mutableListOf<Int>()

        for (
        i in 0 until size
        ) {

            val alpha =
                (
                        255 *
                                (
                                        1f -
                                                (
                                                        i.toFloat() /
                                                                size.toFloat()
                                                        ) *
                                                0.55f
                                        )
                        )
                    .toInt()
                    .coerceIn(
                        100,
                        255
                    )

            colors.add(
                Color.argb(
                    alpha,
                    Color.red(
                        baseColor
                    ),
                    Color.green(
                        baseColor
                    ),
                    Color.blue(
                        baseColor
                    )
                )
            )
        }

        return colors
    }

    // =========================================================
    // BUDGET HEALTH
    // =========================================================

    private fun updateBudgetAndRisk(
        data: AnalyticsViewModel.AnalyticsData
    ) {

        binding.tvRemainingAnalytics.text =
            String.format(
                Locale.getDefault(),
                "₱%,.0f",
                data.remainingAllowance
                    .coerceAtLeast(0.0)
            )

        /*
         * Keep the real percentage in AnalyticsData
         * for insights (e.g. 120% overspent),
         * but a ProgressIndicator should remain 0..100.
         */
        binding.progressUsed.progress =
            data.allowanceUsedPercent
                .coerceIn(
                    0,
                    100
                )

        binding.tvDailyLimit.text =
            String.format(
                Locale.getDefault(),
                "You can safely spend ₱%,.0f/day.",
                data.safeDailyLimit
                    .coerceAtLeast(0.0)
            )

        binding.tvDepletion.text =
            when (data.forecastDepletionDate) {
                "N/A" ->
                    "No depletion forecast available yet."

                "Not expected before next allowance" ->
                    "Your allowance is not expected to deplete before the next allowance."

                else ->
                    "Allowance may deplete by ${data.forecastDepletionDate}."
            }
    }

    // =========================================================
    // INSIGHTS
    // =========================================================

    private fun updateInsights(
        insights: List<String>
    ) {

        binding.layoutInsights
            .removeAllViews()

        if (insights.isEmpty()) {

            val textView =
                TextView(this).apply {

                    text =
                        "No financial insights available yet."

                    setTextColor(
                        colorOnSurface
                    )

                    alpha =
                        0.7f

                    textSize =
                        14f

                    setPadding(
                        0,
                        8,
                        0,
                        8
                    )
                }

            binding.layoutInsights
                .addView(
                    textView
                )

            return
        }

        insights.forEach {
                insight ->

            val view =
                LayoutInflater
                    .from(this)
                    .inflate(
                        R.layout.item_insight,
                        binding.layoutInsights,
                        false
                    )

            view.findViewById<TextView>(
                R.id.tvInsightText
            ).text =
                insight

            binding.layoutInsights
                .addView(
                    view
                )
        }
    }

    // =========================================================
    // DATE FORMATTER
    // =========================================================

    private fun formatDate(
        timestamp: Long
    ): String {

        if (timestamp <= 0L) {
            return "N/A"
        }

        return SimpleDateFormat(
            "MMM d, yyyy",
            Locale.getDefault()
        ).format(
            Date(timestamp)
        )
    }

    // =========================================================
    // COLOR HELPER
    // =========================================================

    private fun Int.adjustAlpha(
        factor: Float
    ): Int {

        val safeFactor =
            factor.coerceIn(
                0f,
                1f
            )

        val alpha =
            Math.round(
                Color.alpha(this) *
                        safeFactor
            )

        val red =
            Color.red(this)

        val green =
            Color.green(this)

        val blue =
            Color.blue(this)

        return Color.argb(
            alpha,
            red,
            green,
            blue
        )
    }



}
