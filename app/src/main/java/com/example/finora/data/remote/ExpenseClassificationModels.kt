package com.example.finora.data.remote

// ============================================================
// REQUEST
// ============================================================

data class ExpenseClassificationRequest(
    val productName: String = "",
    val note: String = "",
    val ocrText: String = ""
)


// ============================================================
// RESPONSE
// ============================================================

data class ExpenseClassificationResponse(
    val category: String = "",
    val subcategory: String = "",
    val confidence: Double = 0.0,
    val source: String = "",
    val inputText: String = "",
    val alternatives: List<ExpensePredictionAlternative> = emptyList()
)


// ============================================================
// ALTERNATIVE PREDICTION
// ============================================================

data class ExpensePredictionAlternative(
    val category: String = "",
    val subcategory: String = "",
    val confidence: Double = 0.0
)