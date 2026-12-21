package com.example.finora.data.repository

import com.example.finora.data.model.Forecast
import kotlin.math.abs

class ForecastValidator {

    fun validate(
        gruForecast: Forecast,
        baselineForecast: Forecast
    ): Forecast {
        
        val gruDays = gruForecast.predictedDaysRemaining
        val baseDays = baselineForecast.predictedDaysRemaining

        if (baseDays > 0 && gruDays > baseDays * 3) {
            return baselineForecast
        }

        if (gruDays == 0 && baseDays > 14) {
            return baselineForecast
        }

        if (abs(gruDays - baseDays) > 60) {
            return baselineForecast
        }

        if (gruDays < 0) {
            return baselineForecast
        }

        return gruForecast
    }
}
