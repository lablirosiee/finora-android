package com.example.finora.data.remote.forecast

data class SimulationRequest(
    val recentHistory: List<HistoryEntryRequest>,
    val plannedExpenseAmount: Double,
    val category: String
)