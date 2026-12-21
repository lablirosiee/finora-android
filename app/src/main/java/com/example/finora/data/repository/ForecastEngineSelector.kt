package com.example.finora.data.repository

import android.content.Context
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.model.Forecast
import java.util.Calendar

class ForecastEngineSelector(
    private val context: Context,
    private val riskEngine: RiskEngine = RiskEngine()
) : ForecastEngine {

    private val gruEngine: GRUForecastEngine by lazy {
        GRUForecastEngine(context, riskEngine)
    }
    
    private val ruleBasedEngine: RuleBasedForecastEngine by lazy {
        RuleBasedForecastEngine(riskEngine)
    }

    override fun generateForecast(
        userId: String,
        allowance: AllowanceEntity,
        expenses: List<ExpenseEntity>,
        remainingAllowance: Double
    ): Forecast {
        
        val distinctDays = expenses.map { 
            val cal = Calendar.getInstance()
            cal.timeInMillis = it.expenseDate
            cal.get(Calendar.DAY_OF_YEAR)
        }.distinct().size

        return if (distinctDays >= 7) {
            val gruResult = gruEngine.generateForecast(userId, allowance, expenses, remainingAllowance)
            
            if (gruResult.modelType == "GRU-NeuralNetwork" && gruResult.predictedDaysRemaining >= 0) {
                gruResult
            } else {
                ruleBasedEngine.generateForecast(userId, allowance, expenses, remainingAllowance)
            }
        } else {
            ruleBasedEngine.generateForecast(userId, allowance, expenses, remainingAllowance)
        }
    }
}
