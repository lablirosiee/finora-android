package com.example.finora.data.remote.forecast


import retrofit2.http.Body
import retrofit2.http.POST


interface ForecastApiService {

    // ============================================================
    // REAL ALLOWANCE FORECAST
    //
    // Uses Finora V8 Two-Stage GRU.
    //
    // Request:
    // - Real transaction history only
    //
    // The ForecastRepository may save the returned forecast
    // to Room and Firestore as the user's real forecast.
    // ============================================================

    @POST("forecast")
    suspend fun getForecast(
        @Body request: ForecastRequest
    ): ForecastResponse


    // ============================================================
    // WHAT-IF SIMULATION FORECAST
    //
    // Uses the SAME Finora V8 Two-Stage GRU.
    //
    // Request:
    // - Real transaction history
    // - Planned expense amount
    // - Planned expense category
    //
    // The FastAPI backend creates the hypothetical transaction
    // from the planned expense and combines it with the real
    // history before running GRU inference.
    //
    // IMPORTANT:
    // The simulation result is display-only.
    //
    // It must NOT:
    // - create a real expense
    // - modify the real allowance
    // - overwrite the real forecast
    // - save the simulation to Room
    // - save the simulation to Firestore
    // ============================================================

    @POST("forecast/simulate")
    suspend fun simulateForecast(
        @Body request: SimulationRequest
    ): ForecastResponse
}