package com.example.finora.data.model

data class CategorySuggestion(
    val category: String = "",
    val subcategory: String = "",
    val confidence: Double = 0.0,
    val source: String = "NO_MATCH"
)
