package com.example.finora.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "forecasts")
data class ForecastEntity(
    @PrimaryKey val userId: String,
    val predictedRemainingAllowance: Double,
    val predictedDepletionDate: Long,
    val predictedDaysRemaining: Int,
    val riskLevel: String,
    val riskScore: Int = 0,
    val riskMessage: String = "",
    val confidence: Double,
    val forecastGeneratedAt: Long,
    val modelType: String,
    val forecastNext7Days: List<com.example.finora.data.model.ForecastPoint> = emptyList(),
    val forecastNext30Days: List<com.example.finora.data.model.ForecastPoint> = emptyList()
)
