package com.example.finora.data.model

data class Recommendation(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val type: RecommendationType,
    val priority: Priority = Priority.LOW,
    val category: RecommendationCategory = RecommendationCategory.GENERAL
)

enum class RecommendationType {
    SPENDING_ADVICE,
    SAVINGS_ADVICE,
    OVERSPENDING_ALERT,
    BUDGET_SUGGESTION
}

enum class Priority {
    CRITICAL,
    HIGH,
    MODERATE,
    LOW
}

enum class RecommendationCategory {
    GENERAL,
    FOOD,
    TRANSPORTATION,
    SCHOOL,
    SAVINGS,
    LEISURE
}
