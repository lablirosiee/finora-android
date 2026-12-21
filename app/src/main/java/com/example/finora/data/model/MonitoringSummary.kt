package com.example.finora.data.model

data class MonitoringSummary(

    // ============================================================
    // STUDENT INFORMATION
    // ============================================================

    val studentName: String = "",


    // ============================================================
    // OVERALL ALLOWANCE
    // ============================================================

    val allowanceAmount: Double = 0.0,

    val remainingAllowance: Double = 0.0,

    val totalSpent: Double = 0.0,

    val allowanceUsedPercentage: Double = 0.0,

    val allowanceCycle: String = "",

    val cycleStartDate: Long = 0L,

    val cycleEndDate: Long = 0L,


    // ============================================================
    // ALLOWANCE ORIGIN
    // ============================================================

    /*
     * "Student" or "Provider"
     */
    val setBy: String = "Student",

    /*
     * UID of the account that created/assigned the allowance.
     */
    val setByUserId: String = "",

    /*
     * False when a Provider has assigned the total allowance
     * and the Student still needs to divide it between
     * Essential and Non-Essential.
     */
    val categoryAllocationConfigured: Boolean = true,


    // ============================================================
    // CATEGORY BUDGET ALLOCATION
    // ============================================================

    val essentialBudget: Double = 0.0,

    val nonEssentialBudget: Double = 0.0,


    // ============================================================
    // CATEGORY EXPENSE TOTALS
    // ============================================================

    val totalEssentialExpenses: Double = 0.0,

    val totalNonEssentialExpenses: Double = 0.0,


    // ============================================================
    // CATEGORY UTILIZATION
    // ============================================================

    val essentialUtilizationPercentage: Double = 0.0,

    val nonEssentialUtilizationPercentage: Double = 0.0,

    val essentialBudgetStatus: String = "Not Set",

    val nonEssentialBudgetStatus: String = "Not Set",


    // ============================================================
    // PROVIDER ESSENTIAL-EXPENSE VISIBILITY
    // ============================================================

    /*
     * Provider can inspect Essential spending details so the
     * monitoring feature can show what the Student purchased.
     *
     * There is deliberately NO equivalent Non-Essential detail
     * list. Non-Essential remains summary-only.
     */
    val essentialExpenseBreakdown:
    List<EssentialExpenseBreakdown> = emptyList(),


    // ============================================================
    // EXISTING SPENDING ANALYTICS
    // ============================================================

    val topSpendingArea: String = "",

    val spendingTrend: String = "",


    // ============================================================
    // FORECAST / RISK
    // ============================================================

    val riskLevel: String = "NOT AVAILABLE",

    val riskScore: Int = 0,

    val riskMessage: String = "",

    val predictedDepletionDate: Long = 0L,

    val predictedDaysRemaining: Int = -1,


    // ============================================================
    // ALERTS
    // ============================================================

    val alerts: List<String> = emptyList(),


    // ============================================================
    // SPENDING TRENDS
    // ============================================================

    val weeklyTrend: Map<String, Double> = emptyMap(),

    val monthlyTrend: Map<String, Double> = emptyMap(),

    val yearlyTrend: Map<String, Double> = emptyMap()
)


data class EssentialExpenseBreakdown(

    val expenseId: String = "",

    val productName: String = "",

    val subcategory: String = "",

    val amount: Double = 0.0,

    val note: String = "",

    val expenseDate: Long = 0L
)
