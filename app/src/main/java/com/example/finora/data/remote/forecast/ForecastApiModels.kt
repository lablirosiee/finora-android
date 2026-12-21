package com.example.finora.data.remote.forecast


// ============================================================
// Transaction History Entry
// ============================================================

data class HistoryEntryRequest(
    val date: String,
    val transactionAmount: Double,
    val remainingAllowance: Double,
    val essentialExpense: Double,
    val nonEssentialExpense: Double,
    val daysSincePreviousExpense: Int,
    val daysUntilNextAllowance: Int,
    val allowanceAmount: Double,
    val percentageAllowanceUsed: Double
)


// ============================================================
// Forecast Request
// ============================================================

data class ForecastRequest(
    val recentHistory: List<HistoryEntryRequest>

)





// ============================================================
// Forecast Response
// ============================================================

data class ForecastResponse(
    val depletion_expected_before_next_allowance: Boolean,
    val predicted_days_until_depletion: Int?,
    val estimated_depletion_date: String?,
    val next_allowance_date: String,
    val risk_level: String
)