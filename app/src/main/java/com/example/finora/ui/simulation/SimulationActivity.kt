package com.example.finora.ui.simulation

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.finora.R
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.remote.FirebaseAllowanceService
import com.example.finora.data.repository.AllowanceRepository
import com.example.finora.data.repository.ForecastRepository
import com.example.finora.databinding.ActivitySimulationBinding
import com.example.finora.ui.home.HomeViewModel
import com.example.finora.utils.NavigationHelper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter
import com.github.mikephil.charting.formatter.ValueFormatter
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class SimulationActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySimulationBinding

    private val homeViewModel: HomeViewModel by viewModels()

    private lateinit var allowanceRepository: AllowanceRepository
    private lateinit var forecastRepository: ForecastRepository

    /*
     * Prevent the same LiveData emission from rebuilding the
     * BottomNavigationView again and again.
     */
    private var configuredNavigationRole: String? =
        null


    // =========================================================
    // ACTIVITY
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(savedInstanceState)

        binding =
            ActivitySimulationBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        initializeRepositories()
        setupToolbar()
        setupListeners()
        setupBottomNavigation()
        setupObservers()
        setupDepletionProjectionChart()
        prepareSimulationScreen()
        loadUserData()
    }


    override fun onResume() {

        super.onResume()

        NavigationHelper.refreshCurrentSelection(
            this,
            binding.bottomNavigation
        )
    }


    // =========================================================
    // REPOSITORIES
    // =========================================================

    private fun initializeRepositories() {

        val database =
            AppDatabase.getDatabase(
                this
            )

        allowanceRepository =
            AllowanceRepository(
                database.allowanceDao(),
                FirebaseAllowanceService()
            )

        forecastRepository =
            ForecastRepository(
                context = applicationContext,
                forecastDao = database.forecastDao(),
                expenseDao = database.expenseDao(),
                allowanceDao = database.allowanceDao(),
                firestore = FirebaseFirestore.getInstance(),
                auth = FirebaseAuth.getInstance()
            )
    }


    // =========================================================
    // TOOLBAR
    // =========================================================

    private fun setupToolbar() {

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }
    }


    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        // =====================================================
        // EXPENSE TYPE TOGGLE
        // =====================================================

        updateExpenseTypeToggleColors(
            binding.toggleExpenseType.checkedButtonId
        )

        binding.toggleExpenseType
            .addOnButtonCheckedListener {
                    _,
                    checkedId,
                    isChecked ->

                if (isChecked) {

                    updateExpenseTypeToggleColors(
                        checkedId
                    )
                }
            }


        // =====================================================
        // RUN SIMULATION
        // =====================================================

        binding.btnRunSimulation
            .setOnClickListener {

                validateAndRunSimulation()
            }
    }


    // =========================================================
    // EXPENSE TYPE TOGGLE COLORS
    // =========================================================

    private fun updateExpenseTypeToggleColors(
        checkedId: Int
    ) {

        val selectedBackground =
            ContextCompat.getColor(
                this,
                R.color.expense_type_selected
            )

        val unselectedBackground =
            ContextCompat.getColor(
                this,
                R.color.expense_type_unselected
            )

        val selectedText =
            ContextCompat.getColor(
                this,
                R.color.expense_type_text_selected
            )

        val unselectedText =
            ContextCompat.getColor(
                this,
                R.color.expense_type_text_unselected
            )

        val strokeColor =
            ContextCompat.getColor(
                this,
                R.color.expense_type_stroke
            )


        // -----------------------------------------------------
        // ESSENTIAL SELECTED
        // -----------------------------------------------------

        if (
            checkedId == R.id.btnTypeEssential
        ) {

            binding.btnTypeEssential.backgroundTintList =
                ColorStateList.valueOf(
                    selectedBackground
                )

            binding.btnTypeEssential.setTextColor(
                selectedText
            )

            binding.btnTypeNonEssential.backgroundTintList =
                ColorStateList.valueOf(
                    unselectedBackground
                )

            binding.btnTypeNonEssential.setTextColor(
                unselectedText
            )
        }


        // -----------------------------------------------------
        // NON-ESSENTIAL SELECTED
        // -----------------------------------------------------

        else if (
            checkedId == R.id.btnTypeNonEssential
        ) {

            binding.btnTypeNonEssential.backgroundTintList =
                ColorStateList.valueOf(
                    selectedBackground
                )

            binding.btnTypeNonEssential.setTextColor(
                selectedText
            )

            binding.btnTypeEssential.backgroundTintList =
                ColorStateList.valueOf(
                    unselectedBackground
                )

            binding.btnTypeEssential.setTextColor(
                unselectedText
            )
        }


        // -----------------------------------------------------
        // BLUE OUTLINE
        // -----------------------------------------------------

        binding.btnTypeEssential.strokeColor =
            ColorStateList.valueOf(
                strokeColor
            )

        binding.btnTypeNonEssential.strokeColor =
            ColorStateList.valueOf(
                strokeColor
            )
    }


    // =========================================================
    // INITIAL UI
    // =========================================================

    private fun prepareSimulationScreen() {

        binding.layoutSimulationInputs.visibility =
            View.VISIBLE

        hideSimulationResults()
    }


    // =========================================================
    // VALIDATION
    // =========================================================

    private fun validateAndRunSimulation() {

        binding.tilPlannedExpense.error =
            null

        val amountText =
            binding.etPlannedExpense
                .text
                ?.toString()
                ?.trim()
                .orEmpty()

        if (amountText.isBlank()) {

            binding.tilPlannedExpense.error =
                "Planned expense amount is required"

            return
        }

        val plannedAmount =
            amountText.toDoubleOrNull()

        if (
            plannedAmount == null ||
            !plannedAmount.isFinite()
        ) {

            binding.tilPlannedExpense.error =
                "Please enter a valid amount"

            return
        }

        if (plannedAmount <= 0.0) {

            binding.tilPlannedExpense.error =
                "Amount must be greater than zero"

            return
        }

        binding.tilPlannedExpense.error =
            null

        val hypotheticalCategory =
            when (
                binding.toggleExpenseType.checkedButtonId
            ) {

                R.id.btnTypeEssential ->
                    "Essential"

                R.id.btnTypeNonEssential ->
                    "Non-Essential"

                else -> {

                    Toast.makeText(
                        this,
                        "Please select an expense type.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return
                }
            }

        runSimulation(
            plannedExpenseAmount = plannedAmount,
            hypotheticalCategory = hypotheticalCategory
        )
    }


    // =========================================================
    // RUN SIMULATION
    // =========================================================

    /*
     * What-If Simulation does NOT:
     *
     * - create an expense
     * - modify the user's allowance
     * - update Firestore
     * - modify Analytics
     * - modify Provider Monitoring
     *
     * It only reads current financial information and calculates
     * a hypothetical result.
     */

    private fun runSimulation(
        plannedExpenseAmount: Double,
        hypotheticalCategory: String
    ) {

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (uid.isNullOrBlank()) {

            Toast.makeText(
                this,
                "Unable to identify the current user.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        binding.btnRunSimulation.isEnabled =
            false

        lifecycleScope.launch {

            try {

                // =================================================
                // 1. CURRENT REAL ALLOWANCE
                // =================================================

                val allowance =
                    allowanceRepository
                        .getAllowanceOnce(
                            uid
                        )

                if (allowance == null) {

                    hideSimulationResults()

                    Toast.makeText(
                        this@SimulationActivity,
                        "Please set up your allowance before running a simulation.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@launch
                }

                /*
                 * What-If Simulation belongs only to the CURRENT
                 * active allowance cycle.
                 *
                 * An expired allowance row may still exist in Room
                 * for history, but it must never be used for a new
                 * simulation.
                 */
                val now =
                    System.currentTimeMillis()

                val hasActiveAllowanceCycle =
                    now >= allowance.cycleStartDate &&
                            now <= allowance.cycleEndDate &&
                            allowance.allowanceAmount > 0.0

                if (!hasActiveAllowanceCycle) {

                    hideSimulationResults()

                    Toast.makeText(
                        this@SimulationActivity,
                        "Your allowance cycle has ended. Set a new allowance before running a What-If Simulation.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@launch
                }

                /*
                 * This is the user's real current balance.
                 *
                 * The hypothetical transaction is NOT saved and the
                 * real allowance is NOT modified.
                 */

                val currentRemaining =
                    allowance
                        .remainingAllowance
                        .coerceAtLeast(
                            0.0
                        )


                // =================================================
                // 2. DISPLAY-ONLY HYPOTHETICAL BALANCE
                // =================================================

                val projectedBalance =
                    currentRemaining -
                            plannedExpenseAmount


                // =================================================
                // 3. SAME GRU FORECAST USED BY REAL FORECAST
                // =================================================

                val result =
                    forecastRepository
                        .simulateForecast(
                            userId = uid,
                            hypotheticalAmount =
                                plannedExpenseAmount,
                            hypotheticalCategory =
                                hypotheticalCategory
                        )

                val forecast =
                    result.getOrElse { error ->

                        /*
                         * A newly-created allowance cycle starts with
                         * fresh forecasting/simulation history.
                         *
                         * Previous-cycle transactions do not count.
                         */
                        if (
                            error is ForecastRepository
                            .InsufficientHistoryException
                        ) {

                            hideSimulationResults()

                            Toast.makeText(
                                this@SimulationActivity,
                                "Finora is learning your spending pattern. " +
                                        "${error.availableTransactions} of 5 transactions recorded " +
                                        "across ${error.availableExpenseDays} of 3 expense days. " +
                                        "Complete both requirements before running a What-If Simulation.",
                                Toast.LENGTH_LONG
                            ).show()

                            return@launch
                        }

                        throw error
                    }


                // =================================================
                // 4. DISPLAY RESULT ONLY
                // =================================================

                updateSimulationUI(
                    plannedExpense =
                        plannedExpenseAmount,
                    currentRemaining =
                        currentRemaining,
                    projectedBalance =
                        projectedBalance,
                    predictedDepletionDate =
                        forecast.predictedDepletionDate,
                    predictedDaysRemaining =
                        forecast.predictedDaysRemaining,
                    riskLevel =
                        forecast.riskLevel,
                    riskScore =
                        forecast.riskScore,
                    recommendation =
                        forecast.riskMessage
                )

            } catch (
                exception: Exception
            ) {

                hideSimulationResults()

                Toast.makeText(
                    this@SimulationActivity,
                    exception.message
                        ?: "Unable to run simulation.",
                    Toast.LENGTH_LONG
                ).show()

            } finally {

                binding.btnRunSimulation.isEnabled =
                    true
            }
        }
    }


    // =========================================================
    // SIMULATION RESULT UI
    // =========================================================

    private fun updateSimulationUI(
        plannedExpense: Double,
        currentRemaining: Double,
        projectedBalance: Double,
        predictedDepletionDate: Long,
        predictedDaysRemaining: Int,
        riskLevel: String,
        riskScore: Int,
        recommendation: String
    ) {

        // =====================================================
        // MAIN RESULT CARD
        // =====================================================

        binding.cardSimulationResult.visibility =
            View.VISIBLE

        binding.tvPlannedExpenseResult.text =
            formatCurrency(
                plannedExpense
            )

        binding.tvCurrentRemaining.text =
            formatCurrency(
                currentRemaining
            )

        binding.tvProjBalance.text =
            formatCurrency(
                projectedBalance
            )


        // =====================================================
        // RISK LEVEL
        // =====================================================

        val normalizedRisk =
            riskLevel
                .trim()
                .uppercase(
                    Locale.ROOT
                )

        binding.tvProjRisk.text =
            normalizedRisk

        val riskColor =
            when (
                normalizedRisk
            ) {

                "CRITICAL",
                "HIGH" ->
                    R.color.error_red

                "MODERATE" ->
                    R.color.warning_orange

                else ->
                    R.color.success_green
            }

        binding.tvProjRisk
            .setTextColor(
                ContextCompat.getColor(
                    this,
                    riskColor
                )
            )


        // =====================================================
        // DEPLETION DATE
        // =====================================================

        val dateFormatter =
            SimpleDateFormat(
                "MMMM dd, yyyy",
                Locale.getDefault()
            )

        binding.tvProjDepletion.text =
            when {

                predictedDaysRemaining < 0 ->
                    "Not expected before next allowance"

                predictedDepletionDate > 0L ->
                    dateFormatter.format(
                        Date(
                            predictedDepletionDate
                        )
                    )

                else ->
                    "N/A"
            }


        // =====================================================
        // DAYS REMAINING
        // =====================================================

        binding.tvProjDays.text =
            when {

                predictedDaysRemaining < 0 ->
                    "No depletion expected"

                predictedDaysRemaining == 0 ->
                    "Today"

                predictedDaysRemaining == 1 ->
                    "1 Day"

                else ->
                    getString(
                        R.string.days_left_format,
                        predictedDaysRemaining
                    )
            }


        // =====================================================
        // RISK SCORE
        // =====================================================

        val safeScore =
            riskScore
                .coerceIn(
                    0,
                    100
                )

        binding.progressProjScore.progress =
            safeScore

        binding.tvProjScore.text =
            getString(
                R.string.score_format,
                safeScore
            )


        // =====================================================
        // RECOMMENDATION
        // =====================================================

        binding.tvProjRecommendation.text =
            if (
                recommendation.isBlank()
            ) {

                "No recommendation available."

            } else {

                recommendation
            }


        // =====================================================
        // COMPARISON
        // =====================================================

        updateComparisonCard(
            currentRemaining =
                currentRemaining,
            projectedBalance =
                projectedBalance,
            plannedExpense =
                plannedExpense
        )

        updateDepletionProjectionChart(
            currentRemaining =
                currentRemaining,
            projectedBalance =
                projectedBalance,
            predictedDaysRemaining =
                predictedDaysRemaining,
            predictedDepletionDate =
                predictedDepletionDate
        )

        /*
         * Move focus toward the result card after the
         * simulation finishes.
         */

        binding.cardSimulationResult
            .post {

                binding.cardSimulationResult
                    .parent
                    ?.requestChildFocus(
                        binding.cardSimulationResult,
                        binding.cardSimulationResult
                    )
            }
    }


    // =========================================================
    // PROJECTED ALLOWANCE DEPLETION CHART
    // =========================================================

    /**
     * Option A visualization:
     *
     * The GRU remains responsible for the depletion endpoint
     * (predicted days/date). Finora then draws an estimated
     * day-by-day line from the post-planned-expense balance to
     * that endpoint.
     *
     * IMPORTANT:
     * Intermediate points are visualization estimates. They are
     * not separate daily GRU predictions.
     */
    private fun setupDepletionProjectionChart() {

        val colorOnSurface =
            MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorOnSurface,
                android.graphics.Color.GRAY
            )

        binding.chartDepletionProjection.apply {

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
                "Run a simulation to view the projected allowance depletion."
            )

            setNoDataTextColor(
                colorOnSurface
            )

            xAxis.apply {

                position =
                    XAxis.XAxisPosition.BOTTOM

                setDrawGridLines(
                    false
                )

                granularity =
                    1f

                textColor =
                    colorOnSurface

                axisLineColor =
                    colorOnSurface

                setAvoidFirstLastClipping(
                    true
                )
            }

            axisLeft.apply {

                axisMinimum =
                    0f

                setDrawGridLines(
                    true
                )

                textColor =
                    colorOnSurface

                gridColor =
                    colorOnSurface

                gridLineWidth =
                    0.4f

                valueFormatter =
                    object : ValueFormatter() {

                        override fun getFormattedValue(
                            value: Float
                        ): String {

                            return "₱${value.toInt()}"
                        }
                    }
            }

            axisRight.isEnabled =
                false

            legend.isEnabled =
                false

            extraBottomOffset =
                8f
        }
    }


    private fun updateDepletionProjectionChart(
        currentRemaining: Double,
        projectedBalance: Double,
        predictedDaysRemaining: Int,
        predictedDepletionDate: Long
    ) {

        binding.cardDepletionProjection.visibility =
            View.VISIBLE

        val safeCurrent =
            currentRemaining
                .coerceAtLeast(
                    0.0
                )

        val safeProjected =
            projectedBalance
                .coerceAtLeast(
                    0.0
                )

        val labels =
            mutableListOf<String>()

        val entries =
            mutableListOf<Entry>()


        // -----------------------------------------------------
        // CURRENT BALANCE
        // -----------------------------------------------------

        labels.add(
            "Now"
        )

        entries.add(
            Entry(
                0f,
                safeCurrent.toFloat()
            )
        )


        // -----------------------------------------------------
        // IMMEDIATE EFFECT OF PLANNED EXPENSE
        // -----------------------------------------------------

        labels.add(
            "After Plan"
        )

        entries.add(
            Entry(
                1f,
                safeProjected.toFloat()
            )
        )


        // -----------------------------------------------------
        // DEPLETION PATH
        // -----------------------------------------------------

        when {

            safeProjected <= 0.0 -> {

                binding.tvDepletionChartNote.text =
                    "The planned expense would immediately deplete the current remaining allowance."
            }


            predictedDaysRemaining < 0 -> {

                binding.tvDepletionChartNote.text =
                    "No depletion is expected before the next allowance. The graph shows the immediate effect of the planned expense only."
            }


            predictedDaysRemaining == 0 -> {

                /*
                 * The projected balance may still contain a tiny
                 * positive value because of rounding/model output.
                 * Make the visual endpoint explicit.
                 */
                labels.add(
                    "Depleted"
                )

                entries.add(
                    Entry(
                        2f,
                        0f
                    )
                )

                binding.tvDepletionChartNote.text =
                    "The forecast indicates that the allowance may be depleted today."
            }


            else -> {

                val totalDays =
                    predictedDaysRemaining

                for (
                day in 1..totalDays
                ) {

                    val progress =
                        day.toDouble() /
                                totalDays.toDouble()

                    val estimatedBalance =
                        (
                                safeProjected *
                                        (1.0 - progress)
                                )
                            .coerceAtLeast(
                                0.0
                            )

                    labels.add(
                        if (
                            day == totalDays
                        ) {
                            "Depleted"
                        } else {
                            "Day $day"
                        }
                    )

                    entries.add(
                        Entry(
                            (day + 1).toFloat(),
                            estimatedBalance.toFloat()
                        )
                    )
                }


                val depletionDateText =
                    if (
                        predictedDepletionDate > 0L
                    ) {

                        SimpleDateFormat(
                            "MMM dd, yyyy",
                            Locale.getDefault()
                        ).format(
                            Date(
                                predictedDepletionDate
                            )
                        )

                    } else {

                        "the predicted depletion day"
                    }


                binding.tvDepletionChartNote.text =
                    "Projected depletion: $depletionDateText. " +
                            "Intermediate daily points are estimated for visualization using the GRU-predicted depletion endpoint."
            }
        }


        // -----------------------------------------------------
        // DATA SET
        // -----------------------------------------------------

        val lineColor =
            MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorPrimary,
                ContextCompat.getColor(
                    this,
                    R.color.success_green
                )
            )

        val surfaceColor =
            MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorSurface,
                android.graphics.Color.WHITE
            )

        val colorOnSurface =
            MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorOnSurface,
                android.graphics.Color.DKGRAY
            )


        val dataSet =
            LineDataSet(
                entries,
                "Projected Remaining Allowance"
            ).apply {

                color =
                    lineColor

                setCircleColor(
                    lineColor
                )

                circleHoleColor =
                    surfaceColor

                lineWidth =
                    3f

                circleRadius =
                    4.5f

                circleHoleRadius =
                    2f

                setDrawCircleHole(
                    true
                )

                setDrawValues(
                    false
                )

                setDrawFilled(
                    true
                )

                fillColor =
                    lineColor

                fillAlpha =
                    32

                /*
                 * A linear line is intentional. A curved line could
                 * visually imply intermediate predictions that the
                 * GRU did not actually produce.
                 */
                mode =
                    LineDataSet.Mode.LINEAR

                highLightColor =
                    lineColor

                setDrawHorizontalHighlightIndicator(
                    false
                )
            }


        binding.chartDepletionProjection.apply {

            xAxis.valueFormatter =
                IndexAxisValueFormatter(
                    labels
                )

            xAxis.labelCount =
                labels
                    .size
                    .coerceAtMost(
                        6
                    )

            xAxis.textColor =
                colorOnSurface

            axisLeft.textColor =
                colorOnSurface

            axisLeft.axisMaximum =
                (
                        maxOf(
                            safeCurrent,
                            safeProjected,
                            1.0
                        ) * 1.1
                        )
                    .toFloat()

            data =
                LineData(
                    dataSet
                )

            notifyDataSetChanged()

            invalidate()

            animateX(
                700
            )
        }
    }


    // =========================================================
    // COMPARISON CARD
    // =========================================================

    private fun updateComparisonCard(
        currentRemaining: Double,
        projectedBalance: Double,
        plannedExpense: Double
    ) {

        binding.cardSimulationComparison.visibility =
            View.VISIBLE

        binding.tvCompareCurrentBalance.text =
            formatCurrency(
                currentRemaining
            )

        binding.tvCompareProjectedBalance.text =
            formatCurrency(
                projectedBalance
            )

        /*
         * Difference equals the impact of the hypothetical
         * planned expense.
         */

        binding.tvCompareDifference.text =
            "Difference:\n-${formatCurrency(abs(plannedExpense))}"

        /*
         * Progress represents how much of the current balance
         * would remain after the hypothetical expense.
         */

        val comparisonProgress =
            if (
                currentRemaining > 0.0
            ) {

                (
                        (
                                projectedBalance
                                    .coerceAtLeast(
                                        0.0
                                    ) /
                                        currentRemaining
                                ) * 100.0
                        )
                    .toInt()
                    .coerceIn(
                        0,
                        100
                    )

            } else {

                0
            }

        binding.progressComparison.progress =
            comparisonProgress
    }


    // =========================================================
    // HIDE RESULTS
    // =========================================================

    private fun hideSimulationResults() {

        binding.cardSimulationResult.visibility =
            View.GONE

        binding.cardSimulationComparison.visibility =
            View.GONE

        binding.cardDepletionProjection.visibility =
            View.GONE

        binding.chartDepletionProjection.clear()

        binding.chartDepletionProjection.invalidate()

        binding.progressProjScore.progress =
            0

        binding.progressComparison.progress =
            0

        binding.tvProjScore.text =
            ""
    }


    // =========================================================
    // CURRENCY FORMAT
    // =========================================================

    private fun formatCurrency(
        amount: Double
    ): String {

        return if (
            amount < 0.0
        ) {

            String.format(
                Locale.getDefault(),
                "-₱%,.2f",
                abs(amount)
            )

        } else {

            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                amount
            )
        }
    }


    // =========================================================
    // BOTTOM NAVIGATION
    // =========================================================

    /*
     * Simulation is available to both Students and Providers.
     *
     * It always simulates the authenticated user's OWN
     * allowance and expenses.
     *
     * Provider monitoring remains a separate read-only feature.
     */

    private fun setupBottomNavigation() {

        homeViewModel.user
            .observe(this) { user ->

                if (user == null) {
                    return@observe
                }

                val navigationRole =
                    if (
                        user.role.equals(
                            "Provider",
                            ignoreCase = true
                        )
                    ) {
                        "Provider"
                    } else {
                        "Student"
                    }


                /*
                 * The user LiveData may emit more than once while the
                 * screen is open. Rebuilding the menu on every emission
                 * causes unnecessary redraws/flicker.
                 */
                if (
                    configuredNavigationRole ==
                    navigationRole
                ) {

                    return@observe
                }


                configuredNavigationRole =
                    navigationRole


                if (
                    navigationRole ==
                    "Provider"
                ) {

                    NavigationHelper
                        .setupProviderNavigation(
                            this,
                            binding.bottomNavigation
                        )

                } else {

                    NavigationHelper
                        .setupStudentNavigation(
                            this,
                            binding.bottomNavigation
                        )
                }

                /*
                 * Do NOT set selectedItemId here.
                 *
                 * NavigationHelper already selects nav_simulation before
                 * attaching its listener. Setting it again here could
                 * trigger an unnecessary selection/reselection event.
                 */
            }
    }


    // =========================================================
    // OBSERVERS
    // =========================================================

    /*
     * When actual allowance or expense information changes,
     * any previous hypothetical result becomes outdated.
     */

    private fun setupObservers() {

        homeViewModel.expenses
            .observe(this) {

                hideSimulationResults()
            }

        homeViewModel.allowance
            .observe(this) {

                hideSimulationResults()
            }
    }


    // =========================================================
    // USER DATA
    // =========================================================

    private fun loadUserData() {

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (uid.isNullOrBlank()) {

            Toast.makeText(
                this,
                "Unable to identify the current user.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        homeViewModel
            .loadInitialData(
                uid
            )
    }
}
