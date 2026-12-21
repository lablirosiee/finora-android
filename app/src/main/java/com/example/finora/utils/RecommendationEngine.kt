package com.example.finora.utils

import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.local.ForecastEntity
import com.example.finora.data.model.Priority
import com.example.finora.data.model.Recommendation
import com.example.finora.data.model.RecommendationCategory
import com.example.finora.data.model.RecommendationType
import java.util.*
import java.util.concurrent.TimeUnit

object RecommendationEngine {

    fun generateRecommendations(
        allowance: AllowanceEntity?,
        expenses: List<ExpenseEntity>,
        forecast: ForecastEntity?
    ): List<Recommendation> {
        val recommendations = mutableListOf<Recommendation>()

        if (allowance == null) return emptyList()

        val cycleExpenses = expenses.filter { it.expenseDate in allowance.cycleStartDate..allowance.cycleEndDate }
        val totalSpent = cycleExpenses.sumOf { it.amount }
        val totalAllowance = allowance.allowanceAmount
        val remaining = (totalAllowance - totalSpent).coerceAtLeast(0.0)

        val essentialSpent = cycleExpenses.filter { it.category.equals("Essential", ignoreCase = true) }.sumOf { it.amount }
        val nonEssentialSpent = cycleExpenses.filter { it.category.equals("Non-Essential", ignoreCase = true) }.sumOf { it.amount }

        val now = System.currentTimeMillis()
        val daysRemaining = TimeUnit.MILLISECONDS.toDays(allowance.cycleEndDate - now).coerceAtLeast(1).toInt()
        val daysPassed = TimeUnit.MILLISECONDS.toDays(now - allowance.cycleStartDate).coerceAtLeast(1).toInt()

        val avgDailySpend = if (daysPassed > 0) totalSpent / daysPassed else totalSpent

        // 1. Overspending Alerts (Highest Priority)
        recommendations.addAll(generateOverspendingAlerts(allowance, totalSpent, forecast))

        // 2. Spending Advice
        recommendations.addAll(generateSpendingAdvice(essentialSpent, nonEssentialSpent, avgDailySpend, cycleExpenses))

        // 3. Savings Advice
        recommendations.addAll(generateSavingsAdvice(remaining, totalAllowance, forecast, cycleExpenses))

        return recommendations.sortedBy { it.priority }
    }

    private fun generateOverspendingAlerts(
        allowance: AllowanceEntity,
        totalSpent: Double,
        forecast: ForecastEntity?
    ): List<Recommendation> {
        val alerts = mutableListOf<Recommendation>()
        val usedPercent = (totalSpent / allowance.allowanceAmount * 100).toInt()
        val riskLevel = forecast?.riskLevel ?: "LOW"

        if (riskLevel.equals("CRITICAL", ignoreCase = true)) {
            alerts.add(Recommendation(
                id = "alert_critical",
                title = "Overspending Alert",
                message = "Your allowance is at serious risk of depletion.",
                type = RecommendationType.OVERSPENDING_ALERT,
                priority = Priority.CRITICAL
            ))
        } else if (riskLevel.equals("HIGH", ignoreCase = true)) {
            alerts.add(Recommendation(
                id = "alert_high",
                title = "Overspending Alert",
                message = "You are approaching your spending limit.",
                type = RecommendationType.OVERSPENDING_ALERT,
                priority = Priority.HIGH
            ))
        }

        if (
            forecast != null &&
            forecast.predictedDaysRemaining >= 0 &&
            forecast.predictedDaysRemaining <
            TimeUnit.MILLISECONDS.toDays(
                allowance.cycleEndDate - System.currentTimeMillis()
            )
        ) {
            alerts.add(Recommendation(
                id = "alert_depletion",
                title = "Overspending Alert",
                message = "Your forecast indicates your allowance may run out before the next cycle.",
                type = RecommendationType.OVERSPENDING_ALERT,
                priority = Priority.HIGH
            ))
        }

        return alerts
    }

    private fun generateSpendingAdvice(
        essential: Double,
        nonEssential: Double,
        avgDaily: Double,
        expenses: List<ExpenseEntity>
    ): List<Recommendation> {
        val advice = mutableListOf<Recommendation>()

        // Trend Check (last 3 days)
        val now = System.currentTimeMillis()
        val threeDaysAgo = now - TimeUnit.DAYS.toMillis(3)
        val recentExpenses = expenses.filter { it.expenseDate >= threeDaysAgo }
        val recentAvg = if (recentExpenses.isNotEmpty()) recentExpenses.sumOf { it.amount } / 3 else 0.0

        if (recentAvg > avgDaily && avgDaily > 0) {
            advice.add(Recommendation(
                id = "advice_fast_spending",
                title = "Spending Advice",
                message = "You are spending faster than your usual rate.",
                type = RecommendationType.SPENDING_ADVICE,
                priority = Priority.MODERATE
            ))
        }

        if (nonEssential > essential && nonEssential > 0) {
            advice.add(Recommendation(
                id = "advice_non_essential",
                title = "Spending Advice",
                message = "Your non-essential expenses are currently higher than your essential expenses.",
                type = RecommendationType.SPENDING_ADVICE,
                priority = Priority.MODERATE
            ))
        }

        // Spending trend increasing for multiple days
        if (isTrendIncreasing(expenses)) {
            advice.add(Recommendation(
                id = "advice_trend_increasing",
                title = "Spending Advice",
                message = "Your spending has increased recently. Monitor your expenses carefully.",
                type = RecommendationType.SPENDING_ADVICE,
                priority = Priority.MODERATE
            ))
        }

        return advice
    }

    private fun isTrendIncreasing(expenses: List<ExpenseEntity>): Boolean {
        if (expenses.size < 3) return false
        val sorted = expenses.sortedByDescending { it.expenseDate }
        val day1 = getDayTotal(sorted, 0)
        val day2 = getDayTotal(sorted, 1)
        val day3 = getDayTotal(sorted, 2)
        return day1 > day2 && day2 > day3
    }

    private fun getDayTotal(expenses: List<ExpenseEntity>, daysAgo: Int): Double {
        val targetDate = Calendar.getInstance()
        targetDate.add(Calendar.DAY_OF_YEAR, -daysAgo)
        val targetDay = targetDate.get(Calendar.DAY_OF_YEAR)
        val targetYear = targetDate.get(Calendar.YEAR)

        val cal = Calendar.getInstance()
        return expenses.filter {
            cal.timeInMillis = it.expenseDate
            cal.get(Calendar.DAY_OF_YEAR) == targetDay && cal.get(Calendar.YEAR) == targetYear
        }.sumOf { it.amount }
    }

    private fun generateSavingsAdvice(
        remaining: Double,
        total: Double,
        forecast: ForecastEntity?,
        expenses: List<ExpenseEntity>
    ): List<Recommendation> {
        val advice = mutableListOf<Recommendation>()
        val remainingPercent = if (total > 0) (remaining / total * 100) else 0.0

        if (remainingPercent > 40) {
            advice.add(Recommendation(
                id = "savings_healthy",
                title = "Savings Advice",
                message = "You are on track to save money this cycle.",
                type = RecommendationType.SAVINGS_ADVICE,
                priority = Priority.LOW
            ))
        }

        if (forecast != null && forecast.predictedRemainingAllowance > 0) {
            advice.add(Recommendation(
                id = "savings_surplus",
                title = "Savings Advice",
                message = "You may have money left before the next cycle. Consider saving a portion.",
                type = RecommendationType.SAVINGS_ADVICE,
                priority = Priority.LOW
            ))
        }

        // Spending decreases check
        if (isTrendDecreasing(expenses)) {
            advice.add(Recommendation(
                id = "savings_improving",
                title = "Savings Advice",
                message = "Your recent spending habits are helping improve your savings potential.",
                type = RecommendationType.SAVINGS_ADVICE,
                priority = Priority.LOW
            ))
        }

        return advice
    }

    private fun isTrendDecreasing(expenses: List<ExpenseEntity>): Boolean {
        if (expenses.size < 3) return false
        val sorted = expenses.sortedByDescending { it.expenseDate }
        val day1 = getDayTotal(sorted, 0)
        val day2 = getDayTotal(sorted, 1)
        val day3 = getDayTotal(sorted, 2)
        return day1 < day2 && day2 < day3 && day2 > 0
    }

    private fun generateBudgetSuggestions(
        expenses: List<ExpenseEntity>,
        totalAllowance: Double
    ): List<Recommendation> {
        val suggestions = mutableListOf<Recommendation>()

        val allocations = generateBudgetAllocations(expenses, totalAllowance)
        val message = StringBuilder("Consider allocating your budget as follows:\n")
        allocations.forEach {
            message.append("• ${it.subcategory}: ${it.percentage.toInt()}% (₱${String.format(Locale.getDefault(), "%,.0f", it.amount)})\n")
        }

        suggestions.add(Recommendation(
            id = "budget_allocation_tip",
            title = "Budget Suggestion",
            message = message.toString().trim(),
            type = RecommendationType.BUDGET_SUGGESTION,
            priority = Priority.LOW
        ))

        return suggestions
    }

    fun generateBudgetAllocations(
        expenses: List<ExpenseEntity>,
        totalAllowance: Double
    ): List<com.example.finora.data.model.BudgetAllocation> {
        val allocations = mutableListOf<com.example.finora.data.model.BudgetAllocation>()

        // 50/30/20 Rule: 50% Essential, 30% Non-Essential, 20% Savings
        val essentialLimit = 0.50 * totalAllowance
        val nonEssentialLimit = 0.30 * totalAllowance
        val savingsLimit = 0.20 * totalAllowance

        if (expenses.isEmpty()) {
            // Default Hierarchical Allocation
            allocations.add(com.example.finora.data.model.BudgetAllocation("Essential", "Food", 25.0, totalAllowance * 0.25))
            allocations.add(com.example.finora.data.model.BudgetAllocation("Essential", "Transportation", 15.0, totalAllowance * 0.15))
            allocations.add(com.example.finora.data.model.BudgetAllocation("Essential", "School Supplies", 10.0, totalAllowance * 0.10))

            allocations.add(com.example.finora.data.model.BudgetAllocation("Non-Essential", "Leisure", 20.0, totalAllowance * 0.20))
            allocations.add(com.example.finora.data.model.BudgetAllocation("Non-Essential", "Social", 10.0, totalAllowance * 0.10))

            allocations.add(com.example.finora.data.model.BudgetAllocation("Savings", "Savings Goal", 20.0, totalAllowance * 0.20))

            return allocations
        }

        // Personalized Hierarchical Allocation based on history
        val totalSpent = expenses.sumOf { it.amount }
        if (totalSpent <= 0) return generateBudgetAllocations(emptyList(), totalAllowance)

        val categoryGroups = expenses.groupBy { it.category }

        // Process Essential (Target 50%)
        val essentialExpenses = categoryGroups["Essential"] ?: emptyList()
        val essentialSpent = essentialExpenses.sumOf { it.amount }
        val essentialSubgroups = essentialExpenses.groupBy { it.subcategory }
            .mapValues { it.value.sumOf { e -> e.amount } }
            .toList().sortedByDescending { it.second }

        var currentEssPercent = 0.0
        essentialSubgroups.take(3).forEach { (sub, amount) ->
            val subPercent = (amount / essentialSpent * 50.0).coerceIn(5.0, 25.0)
            allocations.add(com.example.finora.data.model.BudgetAllocation("Essential", sub, subPercent, totalAllowance * (subPercent / 100)))
            currentEssPercent += subPercent
        }
        if (currentEssPercent < 50.0) {
            val remaining = 50.0 - currentEssPercent
            allocations.add(com.example.finora.data.model.BudgetAllocation("Essential", "Other Essentials", remaining, totalAllowance * (remaining / 100)))
        }

        // Process Non-Essential (Target 30%)
        val nonEssentialExpenses = categoryGroups["Non-Essential"] ?: emptyList()
        val nonEssentialSpent = nonEssentialExpenses.sumOf { it.amount }
        val nonEssentialSubgroups = nonEssentialExpenses.groupBy { it.subcategory }
            .mapValues { it.value.sumOf { e -> e.amount } }
            .toList().sortedByDescending { it.second }

        var currentNonEssPercent = 0.0
        nonEssentialSubgroups.take(2).forEach { (sub, amount) ->
            val subPercent = (amount / nonEssentialSpent * 30.0).coerceIn(5.0, 20.0)
            allocations.add(com.example.finora.data.model.BudgetAllocation("Non-Essential", sub, subPercent, totalAllowance * (subPercent / 100)))
            currentNonEssPercent += subPercent
        }
        if (currentNonEssPercent < 30.0) {
            val remaining = 30.0 - currentNonEssPercent
            allocations.add(com.example.finora.data.model.BudgetAllocation("Non-Essential", "Other Leisure", remaining, totalAllowance * (remaining / 100)))
        }

        // Process Savings (Target 20%)
        allocations.add(com.example.finora.data.model.BudgetAllocation("Savings", "Savings & Buffer", 20.0, totalAllowance * 0.20))

        return allocations
    }
}