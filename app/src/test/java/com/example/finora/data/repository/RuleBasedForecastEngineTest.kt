package com.example.finora.data.repository

import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.ExpenseEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class RuleBasedForecastEngineTest {

    private val engine = RuleBasedForecastEngine()
    private val userId = "test_user"

    @Test
    fun `generateForecast with no expenses returns default LOW risk`() {
        val allowance = createMockAllowance(1000.0)
        val expenses = emptyList<ExpenseEntity>()
        val remaining = 1000.0

        val forecast = engine.generateForecast(userId, allowance, expenses, remaining)

        assertEquals("LOW", forecast.riskLevel)
        assertEquals(30, forecast.predictedDaysRemaining)
        assertEquals("Rule-Based", forecast.modelType)
    }

    @Test
    fun `generateForecast with heavy spending returns CRITICAL risk`() {
        val allowance = createMockAllowance(1000.0)
        // Spent 900 in 2 days -> 450/day. Remaining 100 -> < 1 day.
        val now = System.currentTimeMillis()
        val expenses = listOf(
            createMockExpense(450.0, now - (2 * 24 * 60 * 60 * 1000L)),
            createMockExpense(450.0, now - (1 * 24 * 60 * 60 * 1000L))
        )
        val remaining = 100.0

        val forecast = engine.generateForecast(userId, allowance, expenses, remaining)

        assertEquals("CRITICAL", forecast.riskLevel)
        assertTrue(forecast.predictedDaysRemaining < 7)
    }

    @Test
    fun `generateForecast with moderate spending returns MODERATE risk`() {
        val allowance = createMockAllowance(1000.0)
        // Spent 400 in 10 days -> 40/day. Remaining 600 -> 15 days.
        val now = System.currentTimeMillis()
        val expenses = mutableListOf<ExpenseEntity>()
        for (i in 1..10) {
            expenses.add(createMockExpense(40.0, now - (i * 24 * 60 * 60 * 1000L)))
        }
        val remaining = 600.0

        val forecast = engine.generateForecast(userId, allowance, expenses, remaining)

        assertEquals("MODERATE", forecast.riskLevel)
        assertTrue(forecast.predictedDaysRemaining in 14..30)
    }

    private fun createMockAllowance(amount: Double) = AllowanceEntity(
        userId = userId,
        allowanceAmount = amount,
        remainingAllowance = amount,
        allowanceCycle = "Monthly",
        cycleStartDate = System.currentTimeMillis() + 30 * 24 * 60 * 60 * 1000L
    )

    private fun createMockExpense(amount: Double, timestamp: Long) = ExpenseEntity(
        expenseId = "exp_${timestamp}",
        userId = userId,
        amount = amount,
        date = timestamp,
        expenseDate = timestamp
    )
}
