package com.example.finora.data.model

import com.google.firebase.firestore.PropertyName

data class Forecast(
    val userId: String = "",
    val predictedRemainingAllowance: Double = 0.0,
    val predictedDepletionDate: Long = 0,
    val predictedDaysRemaining: Int = 0,
    val riskLevel: String = "",
    val riskScore: Int = 0,
    val riskMessage: String = "",
    val confidence: Double = 0.0,
    val forecastGeneratedAt: Long = System.currentTimeMillis(),
    val modelType: String = "Rule-Based",
    val forecastNext7Days: List<ForecastPoint> = emptyList(),
    val forecastNext30Days: List<ForecastPoint> = emptyList()
)

data class ForecastPoint(
    val day: Int,
    val predictedBalance: Double,
    val date: Long
)
