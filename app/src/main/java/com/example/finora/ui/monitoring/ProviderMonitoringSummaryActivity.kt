package com.example.finora.ui.monitoring

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.example.finora.R
import com.example.finora.data.model.MonitoringSummary
import com.example.finora.databinding.ActivityProviderMonitoringSummaryBinding
import com.example.finora.databinding.DialogProviderSetStudentAllowanceBinding
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter
import com.github.mikephil.charting.formatter.ValueFormatter
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ProviderMonitoringSummaryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProviderMonitoringSummaryBinding
    private lateinit var viewModel: ProviderMonitoringViewModel
    private lateinit var studentId: String

    private val currencyFormat: NumberFormat by lazy {
        NumberFormat.getCurrencyInstance(
            Locale("en", "PH")
        )
    }

    // ================================================================
    // ON CREATE
    // ================================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding =
            ActivityProviderMonitoringSummaryBinding.inflate(layoutInflater)

        setContentView(binding.root)

        // ------------------------------------------------------------
        // GET STUDENT ID
        // ------------------------------------------------------------

        studentId =
            intent.getStringExtra("STUDENT_ID")
                ?: run {

                    Toast.makeText(
                        this,
                        "Student ID not found",
                        Toast.LENGTH_SHORT
                    ).show()

                    finish()
                    return
                }

        // ------------------------------------------------------------
        // SETUP
        // ------------------------------------------------------------

        setupToolbar()
        setupViewModel()
        setupListeners()
        observeViewModel()
    }

    // ================================================================
    // TOOLBAR
    // ================================================================

    private fun setupToolbar() {

        setSupportActionBar(binding.toolbar)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
    }

    // ================================================================
    // VIEW MODEL
    // ================================================================

    private fun setupViewModel() {

        viewModel =
            ViewModelProvider(this)[ProviderMonitoringViewModel::class.java]

        viewModel.loadStudentSummary(studentId)
    }

    // ================================================================
    // LISTENERS
    // ================================================================

    private fun setupListeners() {

        // ------------------------------------------------------------
        // BACK
        // ------------------------------------------------------------

        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // ------------------------------------------------------------
        // SET STUDENT ALLOWANCE
        // ------------------------------------------------------------

        binding.btnSetStudentAllowance
            .setOnClickListener {

                showSetStudentAllowanceDialog()
            }

        // ------------------------------------------------------------
        // STUDENT ALLOWANCE HISTORY
        // ------------------------------------------------------------

        binding.btnStudentAllowanceHistory
            .setOnClickListener {

                val studentName =
                    viewModel.summary.value
                        ?.studentName
                        .orEmpty()

                val intent =
                    Intent(
                        this,
                        ProviderStudentAllowanceHistoryActivity::class.java
                    ).apply {

                        putExtra(
                            ProviderStudentAllowanceHistoryActivity.EXTRA_STUDENT_ID,
                            studentId
                        )

                        putExtra(
                            ProviderStudentAllowanceHistoryActivity.EXTRA_STUDENT_NAME,
                            studentName
                        )
                    }

                startActivity(
                    intent
                )
            }

        // ------------------------------------------------------------
        // UNLINK STUDENT
        // ------------------------------------------------------------

        binding.btnUnlinkStudent.setOnClickListener {

            AlertDialog.Builder(this)
                .setTitle("Unlink Student")
                .setMessage(
                    "Are you sure you want to unlink this student? " +
                            "You will no longer be able to monitor their spending."
                )
                .setPositiveButton("Unlink") { _, _ ->

                    viewModel.unlinkStudent(studentId)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // ------------------------------------------------------------
        // ESSENTIAL EXPENSE DETAILS
        // ------------------------------------------------------------

        binding.btnToggleEssentialPurchases
            .setOnClickListener {

                val summary =
                    viewModel.summary.value

                if (summary == null) {

                    Toast.makeText(
                        this,
                        "Student monitoring data is still loading.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@setOnClickListener
                }

                showEssentialExpenseDetailsBottomSheet(
                    summary
                )
            }


        // ------------------------------------------------------------
        // WEEKLY TREND
        // ------------------------------------------------------------

        binding.btnWeekly.setOnClickListener {

            viewModel.summary.value?.let { summary ->

                updateTrendChart(
                    summary.weeklyTrend
                )
            }
        }

        // ------------------------------------------------------------
        // MONTHLY TREND
        // ------------------------------------------------------------

        binding.btnMonthly.setOnClickListener {

            viewModel.summary.value?.let { summary ->

                updateTrendChart(
                    summary.monthlyTrend
                )
            }
        }

        // ------------------------------------------------------------
        // YEARLY TREND
        // ------------------------------------------------------------

        binding.btnYearly.setOnClickListener {

            viewModel.summary.value?.let { summary ->

                updateTrendChart(
                    summary.yearlyTrend
                )
            }
        }
    }

    // ================================================================
    // SET STUDENT ALLOWANCE
    // ================================================================

    private fun showSetStudentAllowanceDialog() {

        val currentSummary =
            viewModel.summary.value

        val now =
            System.currentTimeMillis()

        val hasActiveCycle =
            currentSummary != null &&
                    currentSummary.cycleStartDate > 0L &&
                    currentSummary.cycleEndDate >
                    currentSummary.cycleStartDate &&
                    now in currentSummary.cycleStartDate..
                    currentSummary.cycleEndDate

        /*
         * Two Provider allowance modes:
         *
         * ACTIVE CYCLE  -> add/top-up funds to the SAME cycle.
         * NO ACTIVE CYCLE -> create a completely NEW allowance cycle.
         *
         * A top-up never changes the current cycle dates.
         */
        val isTopUp =
            hasActiveCycle

        val dialogBinding =
            DialogProviderSetStudentAllowanceBinding.inflate(
                LayoutInflater.from(
                    this
                )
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

        dialogBinding.actvProviderCycle
            .setAdapter(
                ArrayAdapter(
                    this,
                    android.R.layout.simple_dropdown_item_1line,
                    arrayOf(
                        "Weekly",
                        "Monthly"
                    )
                )
            )

        val studentName =
            currentSummary
                ?.studentName
                ?.takeIf {
                    it.isNotBlank()
                }
                ?: "Student"

        if (isTopUp) {

            /*
             * TOP-UP MODE
             *
             * The amount field means ADDITIONAL allowance only.
             * The existing Weekly/Monthly cycle is locked.
             */
            dialogBinding
                .tvStudentAllowanceSubtitle
                .text =
                "Add funds to $studentName's current allowance. " +
                        "The active cycle will remain unchanged, and the Student " +
                        "will reconfigure the Essential and Non-Essential allocation."

            dialogBinding.actvProviderCycle
                .setText(
                    currentSummary
                        ?.allowanceCycle
                        .orEmpty(),
                    false
                )

            dialogBinding.actvProviderCycle.isEnabled =
                false

            dialogBinding.tilProviderCycle.isEnabled =
                false

            dialogBinding.tilProviderAmount.hint =
                "Additional Allowance"

            dialogBinding.btnProviderSave.text =
                "Add Allowance"

        } else {

            dialogBinding
                .tvStudentAllowanceSubtitle
                .text =
                "Set $studentName's total allowance and cycle. " +
                        "The Student will decide how to divide it " +
                        "between Essential and Non-Essential."

            dialogBinding.actvProviderCycle.isEnabled =
                true

            dialogBinding.tilProviderCycle.isEnabled =
                true

            dialogBinding.tilProviderAmount.hint =
                "Total Allowance"

            dialogBinding.btnProviderSave.text =
                "Set Allowance"
        }

        dialogBinding.btnProviderCancel
            .setOnClickListener {

                dialog.dismiss()
            }

        dialogBinding.btnProviderSave
            .setOnClickListener {

                dialogBinding.tilProviderAmount.error =
                    null

                dialogBinding.tilProviderCycle.error =
                    null

                val amount =
                    dialogBinding.etProviderAmount
                        .text
                        ?.toString()
                        ?.trim()
                        ?.toDoubleOrNull()

                val cycle =
                    dialogBinding.actvProviderCycle
                        .text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                if (
                    amount == null ||
                    !amount.isFinite() ||
                    amount <= 0.0
                ) {

                    dialogBinding.tilProviderAmount.error =
                        if (isTopUp) {
                            "Enter a valid additional amount"
                        } else {
                            "Enter a valid allowance amount"
                        }

                    return@setOnClickListener
                }

                /*
                 * Cycle validation is needed only when a new cycle
                 * is being created. In top-up mode the existing cycle
                 * is locked and preserved.
                 */
                if (
                    !isTopUp &&
                    cycle != "Weekly" &&
                    cycle != "Monthly"
                ) {

                    dialogBinding.tilProviderCycle.error =
                        "Select Weekly or Monthly"

                    return@setOnClickListener
                }

                if (isTopUp) {

                    val currentTotal =
                        currentSummary
                            ?.allowanceAmount
                            ?.coerceAtLeast(0.0)
                            ?: 0.0

                    val newTotal =
                        currentTotal + amount

                    AlertDialog.Builder(this)
                        .setTitle(
                            "Add Student Allowance?"
                        )
                        .setMessage(
                            "You are adding " +
                                    currencyFormat.format(amount) +
                                    " to the Student's current allowance. " +
                                    "The allowance total will become " +
                                    currencyFormat.format(newTotal) +
                                    ". The current cycle dates will stay unchanged."
                        )
                        .setNegativeButton(
                            "Cancel",
                            null
                        )
                        .setPositiveButton(
                            "Add Allowance"
                        ) { _, _ ->

                            viewModel
                                .addStudentAllowance(
                                    studentId = studentId,
                                    additionalAmount = amount
                                )

                            dialog.dismiss()
                        }
                        .show()

                } else {

                    AlertDialog.Builder(this)
                        .setTitle(
                            "Set Student Allowance?"
                        )
                        .setMessage(
                            "You are assigning " +
                                    currencyFormat.format(amount) +
                                    " as the Student's $cycle allowance. " +
                                    "The Student will configure the category allocation."
                        )
                        .setNegativeButton(
                            "Cancel",
                            null
                        )
                        .setPositiveButton(
                            "Set Allowance"
                        ) { _, _ ->

                            viewModel
                                .setStudentAllowance(
                                    studentId = studentId,
                                    amount = amount,
                                    cycle = cycle
                                )

                            dialog.dismiss()
                        }
                        .show()
                }
            }

        dialog.show()
    }


    // ================================================================
    // OBSERVE VIEW MODEL
    // ================================================================

    private fun observeViewModel() {

        // ------------------------------------------------------------
        // LOADING
        // ------------------------------------------------------------

        viewModel.loading.observe(this) { isLoading ->

            binding.progressBar.visibility =
                if (isLoading) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
        }

        // ------------------------------------------------------------
        // ERROR
        // ------------------------------------------------------------

        viewModel.error.observe(this) { errorMessage ->

            errorMessage?.let {

                Toast.makeText(
                    this,
                    it,
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        // ------------------------------------------------------------
        // TOAST
        // ------------------------------------------------------------

        viewModel.toastMessage.observe(this) { message ->

            message?.let {

                Toast.makeText(
                    this,
                    it,
                    Toast.LENGTH_SHORT
                ).show()

                if (
                    it.contains(
                        "unlinked",
                        ignoreCase = true
                    )
                ) {

                    finish()
                }
            }
        }

        // ------------------------------------------------------------
        // MONITORING SUMMARY
        // ------------------------------------------------------------

        viewModel.summary.observe(this) { summary ->

            summary?.let {

                updateSummaryUI(it)
            }
        }
    }

    // ================================================================
    // UPDATE SUMMARY UI
    // ================================================================

    private fun updateSummaryUI(
        summary: MonitoringSummary
    ) {

        // ------------------------------------------------------------
        // STUDENT INFORMATION
        // ------------------------------------------------------------

        binding.tvStudentName.text =
            summary.studentName.ifBlank {
                "Student"
            }

        binding.tvLinkStatus.text =
            "Connected"

        // ------------------------------------------------------------
        // ALLOWANCE / CURRENT CYCLE STATE
        // ------------------------------------------------------------

        val now =
            System.currentTimeMillis()

        val hasCycleRecord =
            summary.cycleStartDate > 0L &&
                    summary.cycleEndDate >
                    summary.cycleStartDate

        val hasActiveCycle =
            hasCycleRecord &&
                    now in summary.cycleStartDate..
                    summary.cycleEndDate

        val hasEndedCycle =
            hasCycleRecord &&
                    now > summary.cycleEndDate

        /*
         * IMPORTANT:
         *
         * Remaining allowance and utilization are CURRENT-CYCLE values.
         * Once the Student's allowance cycle has ended, the Provider
         * must not continue seeing the previous cycle's remaining balance
         * as if it were still active.
         *
         * Historical cycle information belongs in Allowance History.
         */
        binding.layoutCurrentAllowanceOverview.visibility =
            if (hasActiveCycle) {
                View.VISIBLE
            } else {
                View.GONE
            }

        if (hasActiveCycle) {

            binding.tvRemainingAllowance.text =
                currencyFormat.format(
                    summary.remainingAllowance
                )

            updateAllowanceUtilization(
                summary
            )

        } else {

            /*
             * Clear stale values as an extra safeguard even though
             * the entire current-cycle block is hidden.
             */
            binding.tvRemainingAllowance.text =
                "—"

            binding.tvAllowanceUsage.text =
                "No active allowance cycle"

            binding.tvAllowancePercentage.text =
                ""

            binding.progressAllowanceUtilization.progress =
                0
        }

        /*
         * Provider may add funds during an active cycle.
         * When the cycle ends, the same action creates the next cycle.
         */
        binding.btnSetStudentAllowance.isEnabled =
            true

        binding.btnSetStudentAllowance.text =
            if (hasActiveCycle) {
                "Add Allowance"
            } else {
                "Set Student Allowance"
            }

        binding.tvAllowanceOrigin.text =
            when {

                hasEndedCycle ->
                    "Previous allowance cycle ended."

                !hasCycleRecord ->
                    "No active allowance configured."

                summary.setBy.equals(
                    "Provider",
                    ignoreCase = true
                ) &&
                        !summary.categoryAllocationConfigured ->

                    "Provider-set allowance • Waiting for the Student to configure Essential / Non-Essential."

                summary.setBy.equals(
                    "Provider",
                    ignoreCase = true
                ) ->

                    "Provider-set allowance • Category allocation configured by the Student."

                else ->

                    "Student-set allowance."
            }

        updateCycleAvailabilityUI(
            summary = summary,
            hasCycleRecord = hasCycleRecord,
            hasActiveCycle = hasActiveCycle,
            hasEndedCycle = hasEndedCycle
        )

        // ------------------------------------------------------------
        // CATEGORY BUDGET UTILIZATION
        // ------------------------------------------------------------

        updateCategoryBudgetUtilization(summary)

        // ------------------------------------------------------------
        // EXPENSE BREAKDOWN
        // ------------------------------------------------------------

        binding.tvEssentialTotal.text =
            currencyFormat.format(
                summary.totalEssentialExpenses
            )

        binding.tvNonEssentialTotal.text =
            currencyFormat.format(
                summary.totalNonEssentialExpenses
            )

        val essentialExpenseCount =
            summary.essentialExpenseBreakdown.size

        binding.btnToggleEssentialPurchases.isEnabled =
            essentialExpenseCount > 0

        binding.btnToggleEssentialPurchases.text =
            when (essentialExpenseCount) {

                0 ->
                    "No Essential Expense Details"

                1 ->
                    "View 1 Essential Expense"

                else ->
                    "View $essentialExpenseCount Essential Expenses"
            }

        binding.tvTopSpendingArea.text =
            summary.topSpendingArea.ifBlank {
                "No Spending Data"
            }

        // ------------------------------------------------------------
        // SPENDING TREND STATUS
        // ------------------------------------------------------------

        binding.tvSpendingTrendStatus.text =
            summary.spendingTrend.ifBlank {
                "Stable Spending"
            }

        // ------------------------------------------------------------
        // MONITORING ALERTS
        // ------------------------------------------------------------

        updateMonitoringAlerts(summary)

        // ------------------------------------------------------------
        // TREND CHART
        // ------------------------------------------------------------

        setupSpendingTrendChart()

        updateTrendChart(
            summary.monthlyTrend
        )

        // ------------------------------------------------------------
        // GRU FORECAST / RISK
        // ------------------------------------------------------------

        if (hasActiveCycle) {
            updateRiskCard(summary)
        }
    }

    // ================================================================
    // CURRENT CYCLE AVAILABILITY
    // ================================================================

    private fun updateCycleAvailabilityUI(
        summary: MonitoringSummary,
        hasCycleRecord: Boolean,
        hasActiveCycle: Boolean,
        hasEndedCycle: Boolean
    ) {

        // Current-cycle financial sections are meaningful only while
        // the Student has an active allowance cycle.
        binding.cardBudgetSpending.visibility =
            if (hasActiveCycle) {
                View.VISIBLE
            } else {
                View.GONE
            }

        binding.layoutRiskCard.root.visibility =
            if (hasActiveCycle) {
                View.VISIBLE
            } else {
                View.GONE
            }

        binding.cardCycleEnded.visibility =
            if (!hasActiveCycle) {
                View.VISIBLE
            } else {
                View.GONE
            }

        when {

            hasEndedCycle -> {

                binding.tvCycleEndedTitle.text =
                    "Allowance Cycle Ended"

                binding.tvCycleEndedMessage.text =
                    "No active allowance cycle is currently available. " +
                            "A new allowance may be assigned for the next cycle."

                binding.tvPreviousCycleEnded.visibility =
                    View.VISIBLE

                binding.tvPreviousCycleEnded.text =
                    "Previous cycle ended: " +
                            SimpleDateFormat(
                                "MMM dd, yyyy",
                                Locale.getDefault()
                            ).format(
                                Date(summary.cycleEndDate)
                            )
            }

            !hasCycleRecord -> {

                binding.tvCycleEndedTitle.text =
                    "No Active Allowance"

                binding.tvCycleEndedMessage.text =
                    "This Student does not currently have an active allowance cycle."

                binding.tvPreviousCycleEnded.visibility =
                    View.GONE
            }

            else -> {

                /*
                 * Defensive case for a future-dated cycle.
                 * Do not show current-cycle risk or utilization until
                 * the cycle actually becomes active.
                 */
                binding.tvCycleEndedTitle.text =
                    "Allowance Cycle Not Active"

                binding.tvCycleEndedMessage.text =
                    "The Student's allowance cycle is not active yet."

                binding.tvPreviousCycleEnded.visibility =
                    View.GONE
            }
        }

        /*
         * Spending Trend intentionally remains visible.
         * It is historical spending information and is still useful
         * even when the current allowance cycle has ended.
         */
    }


    // ================================================================
    // ALLOWANCE UTILIZATION
    // ================================================================

    private fun updateAllowanceUtilization(
        summary: MonitoringSummary
    ) {

        val allowanceAmount =
            summary.allowanceAmount
                .coerceAtLeast(0.0)

        val totalSpent =
            summary.totalSpent
                .coerceAtLeast(0.0)

        val utilizationPercentage =
            summary.allowanceUsedPercentage
                .coerceAtLeast(0.0)

        // ------------------------------------------------------------
        // AMOUNT USED
        // ------------------------------------------------------------

        binding.tvAllowanceUsage.text =
            if (allowanceAmount > 0.0) {

                "${currencyFormat.format(totalSpent)} of " +
                        "${currencyFormat.format(allowanceAmount)} used"

            } else {

                "No allowance configured"
            }

        // ------------------------------------------------------------
        // PERCENTAGE
        // ------------------------------------------------------------

        binding.tvAllowancePercentage.text =
            String.format(
                Locale.getDefault(),
                "%.1f%% utilized",
                utilizationPercentage
            )

        // ------------------------------------------------------------
        // PROGRESS
        //
        // Text may exceed 100%, but the visual bar is capped at 100.
        // ------------------------------------------------------------

        binding.progressAllowanceUtilization.progress =
            utilizationPercentage
                .coerceIn(
                    0.0,
                    100.0
                )
                .toInt()

        // ------------------------------------------------------------
        // COLOR
        // ------------------------------------------------------------

        val utilizationColor =
            when {

                utilizationPercentage >= 100.0 ->
                    getColor(
                        R.color.error_red
                    )

                utilizationPercentage >= 80.0 ->
                    getColor(
                        R.color.warning_orange
                    )

                else ->
                    getColor(
                        R.color.success_green
                    )
            }

        binding.progressAllowanceUtilization.setIndicatorColor(
            utilizationColor
        )

        binding.tvAllowancePercentage.setTextColor(
            utilizationColor
        )
    }


    // ================================================================
    // CATEGORY BUDGET UTILIZATION
    // ================================================================

    private fun updateCategoryBudgetUtilization(
        summary: MonitoringSummary
    ) {

        updateCategoryBudgetRow(
            budget = summary.essentialBudget,
            spent = summary.totalEssentialExpenses,
            utilization = summary.essentialUtilizationPercentage,
            status = summary.essentialBudgetStatus,
            usageView = binding.tvEssentialBudgetUsage,
            percentageView = binding.tvEssentialBudgetPercentage,
            statusView = binding.tvEssentialBudgetStatus,
            progressView = binding.progressEssentialBudgetUtilization
        )

        updateCategoryBudgetRow(
            budget = summary.nonEssentialBudget,
            spent = summary.totalNonEssentialExpenses,
            utilization = summary.nonEssentialUtilizationPercentage,
            status = summary.nonEssentialBudgetStatus,
            usageView = binding.tvNonEssentialBudgetUsage,
            percentageView = binding.tvNonEssentialBudgetPercentage,
            statusView = binding.tvNonEssentialBudgetStatus,
            progressView = binding.progressNonEssentialBudgetUtilization
        )
    }


    private fun updateCategoryBudgetRow(
        budget: Double,
        spent: Double,
        utilization: Double,
        status: String,
        usageView: android.widget.TextView,
        percentageView: android.widget.TextView,
        statusView: android.widget.TextView,
        progressView: com.google.android.material.progressindicator.LinearProgressIndicator
    ) {

        val safeBudget =
            budget.coerceAtLeast(0.0)

        val safeSpent =
            spent.coerceAtLeast(0.0)

        val safeUtilization =
            utilization.coerceAtLeast(0.0)

        // ------------------------------------------------------------
        // NO CATEGORY BUDGET SET
        // ------------------------------------------------------------

        if (safeBudget <= 0.0) {

            usageView.text =
                "Budget not set"

            percentageView.text =
                "Set by the student"

            statusView.text =
                "Not Set"

            progressView.progress =
                0

            val neutralColor =
                MaterialColors.getColor(
                    this,
                    com.google.android.material.R.attr.colorOnSurface,
                    android.graphics.Color.GRAY
                )

            percentageView.setTextColor(
                neutralColor
            )

            statusView.setTextColor(
                neutralColor
            )

            progressView.setIndicatorColor(
                neutralColor
            )

            return
        }

        // ------------------------------------------------------------
        // AMOUNT USED
        // ------------------------------------------------------------

        usageView.text =
            "${currencyFormat.format(safeSpent)} of " +
                    "${currencyFormat.format(safeBudget)} used"

        // ------------------------------------------------------------
        // PERCENTAGE
        // ------------------------------------------------------------

        percentageView.text =
            String.format(
                Locale.getDefault(),
                "%.1f%% utilized",
                safeUtilization
            )

        // ------------------------------------------------------------
        // STATUS
        // ------------------------------------------------------------

        val finalStatus =
            status.ifBlank {

                when {

                    safeUtilization >= 100.0 ->
                        "Budget Exceeded"

                    safeUtilization >= 80.0 ->
                        "Approaching Limit"

                    else ->
                        "Within Budget"
                }
            }

        statusView.text =
            finalStatus

        // ------------------------------------------------------------
        // PROGRESS
        // ------------------------------------------------------------

        progressView.progress =
            safeUtilization
                .coerceIn(
                    0.0,
                    100.0
                )
                .toInt()

        // ------------------------------------------------------------
        // STATUS COLOR
        // ------------------------------------------------------------

        val statusColor =
            when (
                finalStatus.trim()
                    .lowercase(
                        Locale.getDefault()
                    )
            ) {

                "budget exceeded" ->
                    getColor(
                        R.color.error_red
                    )

                "approaching limit" ->
                    getColor(
                        R.color.warning_orange
                    )

                "within budget" ->
                    getColor(
                        R.color.success_green
                    )

                else ->
                    MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorOnSurface,
                        android.graphics.Color.GRAY
                    )
            }

        percentageView.setTextColor(
            statusColor
        )

        statusView.setTextColor(
            statusColor
        )

        progressView.setIndicatorColor(
            statusColor
        )
    }


    // ================================================================
    // ESSENTIAL EXPENSE DETAILS BOTTOM SHEET
    // ================================================================

    private fun showEssentialExpenseDetailsBottomSheet(
        summary: MonitoringSummary
    ) {

        val expenses =
            summary.essentialExpenseBreakdown

        if (expenses.isEmpty()) {

            Toast.makeText(
                this,
                "No Essential expenses are recorded for the current allowance cycle.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val contentView =
            layoutInflater.inflate(
                R.layout.dialog_essential_expense_details,
                null,
                false
            )

        val dialog =
            BottomSheetDialog(this).apply {

                setContentView(
                    contentView
                )
            }

        val tvSubtitle =
            contentView.findViewById<TextView>(
                R.id.tvEssentialExpenseDialogSubtitle
            )

        val tvSummary =
            contentView.findViewById<TextView>(
                R.id.tvEssentialExpenseDialogSummary
            )

        val expenseContainer =
            contentView.findViewById<LinearLayout>(
                R.id.layoutEssentialExpenseItems
            )

        val btnClose =
            contentView.findViewById<
                    com.google.android.material.button.MaterialButton
                    >(
                R.id.btnCloseEssentialExpenseDetails
            )

        val studentName =
            summary.studentName
                .ifBlank {
                    "Student"
                }

        val dateFormat =
            SimpleDateFormat(
                "MMM dd, yyyy",
                Locale.getDefault()
            )

        val cycleLabel =
            if (
                summary.cycleStartDate > 0L &&
                summary.cycleEndDate > 0L
            ) {

                "${dateFormat.format(Date(summary.cycleStartDate))} – " +
                        dateFormat.format(
                            Date(summary.cycleEndDate)
                        )

            } else {

                "Current allowance cycle"
            }

        tvSubtitle.text =
            "$studentName • $cycleLabel"

        val totalEssentialAmount =
            expenses.sumOf {
                it.amount
            }

        tvSummary.text =
            buildString {

                append(
                    if (expenses.size == 1) {
                        "1 recorded Essential expense"
                    } else {
                        "${expenses.size} recorded Essential expenses"
                    }
                )

                append(" • ")

                append(
                    currencyFormat.format(
                        totalEssentialAmount
                    )
                )
            }

        expenseContainer.removeAllViews()

        expenses.forEach { expense ->

            val itemView =
                layoutInflater.inflate(
                    R.layout.item_provider_essential_expense_detail,
                    expenseContainer,
                    false
                )

            val tvName =
                itemView.findViewById<TextView>(
                    R.id.tvEssentialExpenseName
                )

            val tvMeta =
                itemView.findViewById<TextView>(
                    R.id.tvEssentialExpenseMeta
                )

            val tvAmount =
                itemView.findViewById<TextView>(
                    R.id.tvEssentialExpenseAmount
                )

            val expenseName =
                expense.productName
                    .ifBlank {

                        expense.subcategory
                            .ifBlank {
                                "Essential Expense"
                            }
                    }

            val metaParts =
                mutableListOf<String>()

            if (
                expense.subcategory.isNotBlank() &&
                !expense.subcategory.equals(
                    expenseName,
                    ignoreCase = true
                )
            ) {

                metaParts.add(
                    expense.subcategory
                )
            }

            if (expense.expenseDate > 0L) {

                metaParts.add(
                    dateFormat.format(
                        Date(
                            expense.expenseDate
                        )
                    )
                )
            }

            tvName.text =
                expenseName

            tvMeta.text =
                if (metaParts.isNotEmpty()) {

                    metaParts.joinToString(
                        separator = " • "
                    )

                } else {

                    "Essential"
                }

            tvAmount.text =
                currencyFormat.format(
                    expense.amount
                )

            expenseContainer.addView(
                itemView
            )
        }

        btnClose.setOnClickListener {

            dialog.dismiss()
        }

        dialog.show()
    }


    // ================================================================
    // MONITORING ALERTS
    // ================================================================

    private fun updateMonitoringAlerts(
        summary: MonitoringSummary
    ) {

        if (summary.alerts.isEmpty()) {

            binding.cardMonitoringAlerts.visibility =
                View.GONE

            binding.tvMonitoringAlerts.text =
                ""

            return
        }

        binding.cardMonitoringAlerts.visibility =
            View.VISIBLE

        binding.tvMonitoringAlerts.text =
            summary.alerts
                .filter {
                    it.isNotBlank()
                }
                .joinToString(
                    separator = "\n\n"
                ) { alert ->

                    "• $alert"
                }
    }

    // ================================================================
    // FINANCIAL SUMMARY
    // ================================================================

    private fun generateFinancialSummary(
        summary: MonitoringSummary
    ): String {

        val riskText =
            when (
                summary.riskLevel.uppercase(
                    Locale.getDefault()
                )
            ) {

                "LOW" ->
                    getString(
                        R.string.summary_risk_low
                    )

                "MODERATE",
                "MEDIUM" ->
                    getString(
                        R.string.summary_risk_moderate
                    )

                "HIGH" ->
                    getString(
                        R.string.summary_risk_high
                    )

                "CRITICAL" ->
                    getString(
                        R.string.summary_risk_critical
                    )

                else ->
                    ""
            }

        val compositionText =
            when {

                summary.totalEssentialExpenses >
                        summary.totalNonEssentialExpenses ->

                    getString(
                        R.string.summary_composition_essential
                    )

                summary.totalNonEssentialExpenses >
                        summary.totalEssentialExpenses ->

                    getString(
                        R.string.summary_composition_non_essential
                    )

                else ->
                    ""
            }

        val trendText =
            when (
                summary.spendingTrend
                    .trim()
                    .lowercase(
                        Locale.getDefault()
                    )
            ) {

                "spending increased" ->
                    "Recent spending has increased compared with the previous period."

                "spending decreased" ->
                    "Recent spending has decreased compared with the previous period."

                "stable spending" ->
                    "Recent spending remains relatively stable."

                else ->
                    ""
            }

        return listOf(
            riskText,
            compositionText,
            trendText
        )
            .filter {
                it.isNotBlank()
            }
            .joinToString(" ")
            .trim()
    }

    // ================================================================
    // SETUP SPENDING TREND CHART
    // ================================================================

    private fun setupSpendingTrendChart() {

        val colorOnSurface =
            MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorOnSurface,
                android.graphics.Color.GRAY
            )

        binding.chartSpendingTrend.apply {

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
                "Spending trend will appear here"
            )

            // --------------------------------------------------------
            // X AXIS
            // --------------------------------------------------------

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
                    colorOnSurface.adjustAlpha(
                        0.2f
                    )

                setLabelCount(
                    5,
                    false
                )
            }

            // --------------------------------------------------------
            // LEFT Y AXIS
            // --------------------------------------------------------

            axisLeft.apply {

                setDrawGridLines(
                    true
                )

                gridColor =
                    colorOnSurface.adjustAlpha(
                        0.1f
                    )

                textColor =
                    colorOnSurface

                axisLineColor =
                    android.graphics.Color.TRANSPARENT

                axisMinimum =
                    0f

                valueFormatter =
                    object : ValueFormatter() {

                        override fun getFormattedValue(
                            value: Float
                        ): String {

                            return "₱${value.toInt()}"
                        }
                    }
            }

            // --------------------------------------------------------
            // RIGHT Y AXIS
            // --------------------------------------------------------

            axisRight.isEnabled =
                false

            legend.isEnabled =
                false
        }
    }

    // ================================================================
    // UPDATE TREND CHART
    // ================================================================

    private fun updateTrendChart(
        points: Map<String, Double>
    ) {

        if (points.isEmpty()) {

            binding.chartSpendingTrend.clear()

            binding.chartSpendingTrend.setNoDataText(
                "No spending data available"
            )

            binding.chartSpendingTrend.invalidate()

            return
        }

        val greenColor =
            android.graphics.Color.parseColor(
                "#2E7D32"
            )

        val entries =
            mutableListOf<Entry>()

        val labels =
            points.keys.toList()

        points.values.forEachIndexed {
                index,
                value ->

            entries.add(
                Entry(
                    index.toFloat(),
                    value.toFloat()
                )
            )
        }

        val dataSet =
            LineDataSet(
                entries,
                "Spending"
            ).apply {

                color =
                    greenColor

                setCircleColor(
                    greenColor
                )

                lineWidth =
                    3f

                circleRadius =
                    4f

                setDrawCircleHole(
                    true
                )

                circleHoleColor =
                    MaterialColors.getColor(
                        this@ProviderMonitoringSummaryActivity,
                        com.google.android.material.R.attr.colorSurface,
                        android.graphics.Color.WHITE
                    )

                setDrawValues(
                    false
                )

                setDrawFilled(
                    true
                )

                fillColor =
                    greenColor

                fillAlpha =
                    40

                mode =
                    LineDataSet.Mode.CUBIC_BEZIER

                setDrawHorizontalHighlightIndicator(
                    false
                )
            }

        binding.chartSpendingTrend.apply {

            xAxis.valueFormatter =
                IndexAxisValueFormatter(
                    labels
                )

            data =
                LineData(
                    dataSet
                )

            notifyDataSetChanged()

            animateY(
                1000
            )

            invalidate()
        }
    }

    // ================================================================
    // COLOR HELPER
    // ================================================================

    private fun Int.adjustAlpha(
        factor: Float
    ): Int {

        val alpha =
            Math.round(
                android.graphics.Color.alpha(this) *
                        factor
            )

        val red =
            android.graphics.Color.red(
                this
            )

        val green =
            android.graphics.Color.green(
                this
            )

        val blue =
            android.graphics.Color.blue(
                this
            )

        return android.graphics.Color.argb(
            alpha,
            red,
            green,
            blue
        )
    }

    // ================================================================
    // UPDATE RISK CARD
    // ================================================================

    private fun updateRiskCard(
        summary: MonitoringSummary
    ) {

        binding.layoutRiskCard.root.visibility =
            View.VISIBLE

        val riskLevelUpper =
            summary.riskLevel
                .trim()
                .uppercase(
                    Locale.getDefault()
                )

        // ------------------------------------------------------------
        // RISK LEVEL
        // ------------------------------------------------------------

        binding.layoutRiskCard.tvRiskLevel.text =
            when {

                riskLevelUpper.isBlank() ||
                        riskLevelUpper == "NOT AVAILABLE" ->

                    "Not Available"

                else ->
                    riskLevelUpper
            }

        // ------------------------------------------------------------
        // FORECAST AVAILABILITY
        // ------------------------------------------------------------

        val hasForecast =
            riskLevelUpper.isNotBlank() &&
                    riskLevelUpper != "NOT AVAILABLE"

        // ------------------------------------------------------------
        // RISK SCORE
        // ------------------------------------------------------------

        if (hasForecast) {

            binding.layoutRiskCard.tvRiskScore.text =
                "Score: ${summary.riskScore.coerceIn(0, 100)}/100"

            binding.layoutRiskCard.progressRiskScore.progress =
                summary.riskScore.coerceIn(
                    0,
                    100
                )

        } else {

            binding.layoutRiskCard.tvRiskScore.text =
                "Risk score unavailable"

            binding.layoutRiskCard.progressRiskScore.progress =
                0
        }

        binding.layoutRiskCard.tvRiskScore.visibility =
            View.VISIBLE

        binding.layoutRiskCard.progressRiskScore.visibility =
            View.VISIBLE

        // ------------------------------------------------------------
        // RISK MESSAGE
        // ------------------------------------------------------------

        binding.layoutRiskCard.tvRiskMessage.text =
            when {

                summary.riskMessage.isNotBlank() ->
                    summary.riskMessage

                !hasForecast ->
                    "No forecast is currently available."

                else ->
                    "Forecast information is available."
            }

        binding.layoutRiskCard.tvRiskMessage.visibility =
            View.VISIBLE

        // ============================================================
        // V8 DEPLETION RESULT
        // ============================================================
        //
        // predictedDaysRemaining:
        //
        // -1 = depletion is NOT expected before next allowance
        //  0 = depletion is predicted today
        // >0 = number of predicted days until depletion
        //
        // predictedDepletionDate:
        //
        // 0L = no depletion date
        // ============================================================

        when {

            // --------------------------------------------------------
            // NO DEPLETION EXPECTED
            // --------------------------------------------------------

            summary.predictedDaysRemaining < 0 &&
                    hasForecast -> {

                binding.layoutRiskCard.tvDepletionDate.text =
                    "Not expected before next allowance"

                binding.layoutRiskCard.tvDaysRemaining.text =
                    "No depletion expected"
            }

            // --------------------------------------------------------
            // VALID DEPLETION FORECAST
            // --------------------------------------------------------

            summary.predictedDaysRemaining >= 0 &&
                    summary.predictedDepletionDate > 0L -> {

                binding.layoutRiskCard.tvDepletionDate.text =
                    SimpleDateFormat(
                        "MMM dd, yyyy",
                        Locale.getDefault()
                    ).format(
                        Date(
                            summary.predictedDepletionDate
                        )
                    )

                binding.layoutRiskCard.tvDaysRemaining.text =
                    when (
                        summary.predictedDaysRemaining
                    ) {

                        0 ->
                            "Today"

                        1 ->
                            "1 Day"

                        else ->
                            "${summary.predictedDaysRemaining} Days"
                    }
            }

            // --------------------------------------------------------
            // FORECAST EXISTS BUT DATE IS NOT AVAILABLE
            // --------------------------------------------------------

            summary.predictedDaysRemaining >= 0 &&
                    hasForecast -> {

                binding.layoutRiskCard.tvDepletionDate.text =
                    "N/A"

                binding.layoutRiskCard.tvDaysRemaining.text =
                    when (
                        summary.predictedDaysRemaining
                    ) {

                        0 ->
                            "Today"

                        1 ->
                            "1 Day"

                        else ->
                            "${summary.predictedDaysRemaining} Days"
                    }
            }

            // --------------------------------------------------------
            // FORECAST NOT AVAILABLE
            // --------------------------------------------------------

            else -> {

                binding.layoutRiskCard.tvDepletionDate.text =
                    "Not Available"

                binding.layoutRiskCard.tvDaysRemaining.text =
                    "Waiting for enough spending history"
            }
        }

        // ============================================================
        // RISK COLOR
        // ============================================================

        val riskColor =
            when (riskLevelUpper) {

                "CRITICAL",
                "HIGH" ->
                    getColor(
                        R.color.error_red
                    )

                "MODERATE",
                "MEDIUM" ->
                    getColor(
                        R.color.warning_orange
                    )

                "LOW" ->
                    getColor(
                        R.color.success_green
                    )

                else ->
                    MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorOnSurface,
                        android.graphics.Color.GRAY
                    )
            }

        binding.layoutRiskCard.tvRiskLevel.setTextColor(
            riskColor
        )

        binding.layoutRiskCard.progressRiskScore.setIndicatorColor(
            riskColor
        )
    }
}
