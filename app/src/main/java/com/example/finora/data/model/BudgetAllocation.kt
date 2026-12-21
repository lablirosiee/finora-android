package com.example.finora.data.model

data class BudgetAllocation(
    val category: String,
    val subcategory: String,
    var percentage: Double,
    var amount: Double
)
