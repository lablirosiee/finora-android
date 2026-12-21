package com.example.finora.utils

object ExpenseAnalytics {

    fun calculateRiskLevel(
        totalBudget: Double,
        currentExpenses: Double
    ): String {

        val percentage = (currentExpenses / totalBudget) * 100

        return when {
            percentage >= 90 -> "High"
            percentage >= 70 -> "Moderate"
            else -> "Low"
        }
    }
}