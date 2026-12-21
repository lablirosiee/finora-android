package com.example.finora.data.repository

import android.content.Context
import android.util.Log
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.model.Forecast
import com.example.finora.data.model.ForecastPoint
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.Calendar

class GRUForecastEngine(
    private val context: Context,
    private val riskEngine: RiskEngine = RiskEngine()
) : ForecastEngine {

    private var interpreter: Interpreter? = null
    private var scaler: Map<String, Double>? = null
    private val gson = Gson()

    init {
        try {
            interpreter = Interpreter(loadModelFile())
            loadScaler()
        } catch (e: Exception) {
            Log.e("GRUForecastEngine", "Error initializing GRU model: ${e.message}")
        }
    }

    override fun generateForecast(
        userId: String,
        allowance: AllowanceEntity,
        expenses: List<ExpenseEntity>,
        remainingAllowance: Double
    ): Forecast {
        val tflite = interpreter ?: return fallback(userId, allowance, expenses, remainingAllowance)

        try {
            val inputFeature = preprocess(expenses)
            val output = Array(1) { FloatArray(1) }
            tflite.run(inputFeature, output)

            val predictedDays = denormalize(output[0][0])
            val depletionDate = calculateDepletionDate(predictedDays)
            
            val daysLeftInCycle = ((allowance.cycleEndDate - System.currentTimeMillis()) / (1000 * 60 * 60 * 24))
                .toInt().coerceAtLeast(1)

            val riskAssessment = riskEngine.assessRisk(
                totalAllowance = allowance.allowanceAmount,
                remainingAllowance = remainingAllowance,
                daysRemainingInCycle = daysLeftInCycle,
                predictedDaysRemaining = predictedDays
            )

            return Forecast(
                userId = userId,
                predictedRemainingAllowance = remainingAllowance,
                predictedDepletionDate = depletionDate,
                predictedDaysRemaining = predictedDays,
                riskLevel = riskAssessment.level,
                riskScore = riskAssessment.score,
                riskMessage = riskAssessment.message,
                confidence = 0.92,
                modelType = "GRU-NeuralNetwork",
                forecastNext7Days = generateForecastPoints(7, remainingAllowance, predictedDays),
                forecastNext30Days = generateForecastPoints(30, remainingAllowance, predictedDays)
            )

        } catch (e: Exception) {
            Log.e("GRUForecastEngine", "Inference failed: ${e.message}")
            return fallback(userId, allowance, expenses, remainingAllowance)
        }
    }

    private fun preprocess(expenses: List<ExpenseEntity>): Array<Array<FloatArray>> {
        val sequenceLength = 30
        val dailySpending = FloatArray(sequenceLength) { 0f }
        val calendar = Calendar.getInstance()
        val today = calendar.timeInMillis
        
        for (i in 0 until sequenceLength) {
            val targetDayStart = today - (sequenceLength - 1 - i) * (1000 * 60 * 60 * 24)
            val targetDayEnd = targetDayStart + (1000 * 60 * 60 * 24)
            
            val dayTotal = expenses.filter { it.expenseDate in targetDayStart until targetDayEnd }
                .sumOf { it.amount }.toFloat()
            
            val mean = scaler?.get("mean") ?: 0.0
            val std = scaler?.get("std") ?: 1.0
            dailySpending[i] = ((dayTotal - mean) / std).toFloat()
        }

        return arrayOf(dailySpending.map { floatArrayOf(it) }.toTypedArray())
    }

    private fun denormalize(prediction: Float): Int {
        val targetMean = scaler?.get("target_mean") ?: 0.0
        val targetStd = scaler?.get("target_std") ?: 1.0
        val denormalized = (prediction * targetStd) + targetMean
        return denormalized.toInt().coerceAtLeast(0)
    }

    private fun loadModelFile(): MappedByteBuffer {
        val fileDescriptor = context.assets.openFd("finora_gru_model.tflite")
        val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
        val fileChannel = inputStream.channel
        return fileChannel.map(FileChannel.MapMode.READ_ONLY, fileDescriptor.startOffset, fileDescriptor.declaredLength)
    }

    private fun loadScaler() {
        try {
            val jsonString = context.assets.open("scaler.json")
                .bufferedReader()
                .use { it.readText() }

            val type = object : TypeToken<Map<String, Double>>() {}.type
            val loadedScaler: Map<String, Double> = gson.fromJson(jsonString, type)

            scaler = loadedScaler

        } catch (e: Exception) {
            Log.e("GRUForecastEngine", "Failed to load scaler.json: ${e.message}")
            scaler = emptyMap()
        }
    }

    private fun calculateDepletionDate(daysRemaining: Int): Long {
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, daysRemaining)
        return calendar.timeInMillis
    }

    private fun generateForecastPoints(days: Int, balance: Double, predictedDays: Int): List<ForecastPoint> {
        val points = mutableListOf<ForecastPoint>()
        val dailyReduction = if (predictedDays > 0) balance / predictedDays else balance
        val calendar = Calendar.getInstance()

        for (i in 1..days) {
            val currentBalance = (balance - (dailyReduction * i)).coerceAtLeast(0.0)
            calendar.add(Calendar.DAY_OF_YEAR, 1)
            points.add(ForecastPoint(i, currentBalance, calendar.timeInMillis))
        }
        return points
    }

    private fun fallback(userId: String, allowance: AllowanceEntity, expenses: List<ExpenseEntity>, remainingAllowance: Double): Forecast {
        return RuleBasedForecastEngine(riskEngine).generateForecast(userId, allowance, expenses, remainingAllowance)
    }
}
