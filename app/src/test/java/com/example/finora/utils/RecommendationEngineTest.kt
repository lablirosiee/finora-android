package com.example.finora.utils

import com.example.finora.data.local.ExpenseEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {

    @Test
    fun `generateBudgetAllocations with 5000 allowance and no expenses returns 50-30-20 distribution`() {
        val totalAllowance = 5000.0
        val expenses = emptyList<ExpenseEntity>()

        val allocations = RecommendationEngine.generateBudgetAllocations(expenses, totalAllowance)

        val totalPercentage = allocations.sumOf { it.percentage }
        val totalAmount = allocations.sumOf { it.amount }

        assertEquals(100.0, totalPercentage, 0.01)
        assertEquals(totalAllowance, totalAmount, 0.01)

        val essentialSum = allocations.filter { it.category == "Essential" }.sumOf { it.percentage }
        val nonEssentialSum = allocations.filter { it.category == "Non-Essential" }.sumOf { it.percentage }
        val savingsSum = allocations.filter { it.category == "Savings" }.sumOf { it.percentage }

        assertEquals(50.0, essentialSum, 0.01)
        assertEquals(30.0, nonEssentialSum, 0.01)
        assertEquals(20.0, savingsSum, 0.01)
    }

    @Test
    fun `generateBudgetAllocations with expenses maintains 50-30-20 category balance`() {
        val totalAllowance = 5000.0
        val expenses = listOf(
            ExpenseEntity(userId = "user1", productName = "Lunch", amount = 200.0, category = "Essential", subcategory = "Food", date = System.currentTimeMillis()),
            ExpenseEntity(userId = "user1", productName = "Jeep", amount = 50.0, category = "Essential", subcategory = "Transportation", date = System.currentTimeMillis()),
            ExpenseEntity(userId = "user1", productName = "Movie", amount = 300.0, category = "Non-Essential", subcategory = "Leisure", date = System.currentTimeMillis())
        )

        val allocations = RecommendationEngine.generateBudgetAllocations(expenses, totalAllowance)

        val totalPercentage = allocations.sumOf { it.percentage }
        assertEquals(100.0, totalPercentage, 0.01)

        val essentialSum = allocations.filter { it.category == "Essential" }.sumOf { it.percentage }
        val nonEssentialSum = allocations.filter { it.category == "Non-Essential" }.sumOf { it.percentage }
        val savingsSum = allocations.filter { it.category == "Savings" }.sumOf { it.percentage }

        assertEquals(50.0, essentialSum, 0.01)
        assertEquals(30.0, nonEssentialSum, 0.01)
        assertEquals(20.0, savingsSum, 0.01)
        
        // Verify subcategories from expenses are present
        assertTrue(allocations.any { it.subcategory == "Food" })
        assertTrue(allocations.any { it.subcategory == "Transportation" })
        assertTrue(allocations.any { it.subcategory == "Leisure" })
    }
}
