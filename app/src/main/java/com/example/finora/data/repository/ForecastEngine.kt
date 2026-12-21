package com.example.finora.data.repository

import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.model.Forecast
import com.example.finora.data.model.ForecastPoint
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

interface ForecastEngine {

    fun generateForecast(
        userId: String,
        allowance: AllowanceEntity,
        expenses: List<ExpenseEntity>,
        remainingAllowance: Double
    ): Forecast
}

class RuleBasedForecastEngine(
    private val riskEngine: RiskEngine = RiskEngine()
) : ForecastEngine {

    override fun generateForecast(
        userId: String,
        allowance: AllowanceEntity,
        expenses: List<ExpenseEntity>,
        remainingAllowance: Double
    ): Forecast {

        val now = System.currentTimeMillis()

        /*
         * ---------------------------------------------------------
         * 1. NORMALIZE CURRENT BALANCE
         * ---------------------------------------------------------
         *
         * Forecasting should never operate on a negative balance.
         *
         * Simulation may DISPLAY a negative hypothetical balance,
         * but the forecasting engine treats zero or below as
         * immediate depletion.
         */

        val safeRemainingAllowance =
            remainingAllowance.coerceAtLeast(0.0)

        /*
         * ---------------------------------------------------------
         * 2. VALID EXPENSE HISTORY
         * ---------------------------------------------------------
         *
         * Only expenses that:
         * - belong to this user
         * - are not deleted
         * - belong to the current allowance cycle
         * - have already occurred
         *
         * are allowed to affect the spending rate.
         */

        val validExpenses = expenses.filter { expense ->

            expense.userId == userId &&
                    !expense.isDeleted &&
                    expense.expenseDate in
                    allowance.cycleStartDate..allowance.cycleEndDate &&
                    expense.expenseDate <= now
        }

        /*
         * ---------------------------------------------------------
         * 3. CYCLE INFORMATION
         * ---------------------------------------------------------
         */

        val effectiveNow = now.coerceIn(
            allowance.cycleStartDate,
            allowance.cycleEndDate
        )

        val daysElapsed =
            calculateInclusiveDays(
                start = allowance.cycleStartDate,
                end = effectiveNow
            ).coerceAtLeast(1)

        val daysLeftInCycle =
            if (now >= allowance.cycleEndDate) {
                0
            } else {
                calculateInclusiveDays(
                    start = now,
                    end = allowance.cycleEndDate
                ).coerceAtLeast(1)
            }

        /*
         * ---------------------------------------------------------
         * 4. SPENDING RATE
         * ---------------------------------------------------------
         */

        val totalSpent =
            validExpenses.sumOf { expense ->
                expense.amount.coerceAtLeast(0.0)
            }

        val dailyAverage =
            if (totalSpent > 0.0) {
                totalSpent / daysElapsed.toDouble()
            } else {
                0.0
            }

        /*
         * ---------------------------------------------------------
         * 5. PREDICTED DAYS REMAINING
         * ---------------------------------------------------------
         *
         * CASE A:
         * Balance is already zero
         * → immediate depletion.
         *
         * CASE B:
         * There is spending history
         * → estimate how many days the remaining balance can
         *   support at the current daily spending rate.
         *
         * CASE C:
         * There is no spending history yet
         * → do NOT assume 30 days.
         *   Use the actual remaining allowance-cycle duration.
         */

        val predictedDaysRemaining = when {

            safeRemainingAllowance <= 0.0 -> {
                0
            }

            daysLeftInCycle <= 0 -> {
                0
            }

            dailyAverage > 0.0 -> {

                val estimatedDays =
                    (safeRemainingAllowance / dailyAverage)
                        .toInt()
                        .coerceAtLeast(0)

                /*
                 * The current rule-based forecast is scoped to the
                 * active allowance cycle.
                 *
                 * Therefore, it should not report a depletion date
                 * beyond the cycle end date.
                 */
                estimatedDays.coerceAtMost(daysLeftInCycle)
            }

            else -> {

                /*
                 * No spending history yet.
                 *
                 * We cannot estimate early depletion from spending
                 * behavior, so the safest rule-based assumption is
                 * that the balance can last through the current
                 * allowance cycle.
                 */
                daysLeftInCycle
            }
        }

        /*
         * ---------------------------------------------------------
         * 6. RISK ASSESSMENT
         * ---------------------------------------------------------
         */

        val riskAssessment =
            riskEngine.assessRisk(
                totalAllowance =
                    allowance.allowanceAmount.coerceAtLeast(0.0),

                remainingAllowance =
                    safeRemainingAllowance,

                daysRemainingInCycle =
                    daysLeftInCycle,

                predictedDaysRemaining =
                    predictedDaysRemaining
            )

        /*
         * ---------------------------------------------------------
         * 7. CONFIDENCE
         * ---------------------------------------------------------
         *
         * Rule-based confidence increases as more historical
         * spending days become available.
         *
         * This is NOT machine-learning confidence.
         * It only represents how much spending history is
         * available for the rule-based estimate.
         */

        val distinctSpendingDays =
            validExpenses
                .map { expense ->
                    dayKey(expense.expenseDate)
                }
                .distinct()
                .size

        val confidence = when {

            distinctSpendingDays >= 14 -> 0.95

            distinctSpendingDays >= 7 -> 0.85

            distinctSpendingDays >= 3 -> 0.70

            distinctSpendingDays >= 1 -> 0.60

            else -> 0.50
        }

        /*
         * ---------------------------------------------------------
         * 8. DEPLETION DATE
         * ---------------------------------------------------------
         */

        val predictedDepletionDate =
            calculateDepletionDate(
                now = now,
                daysRemaining = predictedDaysRemaining,
                cycleEndDate = allowance.cycleEndDate
            )

        /*
         * ---------------------------------------------------------
         * 9. FORECAST POINTS
         * ---------------------------------------------------------
         */

        val next7Days =
            forecastNextDays(
                requestedDays = 7,
                currentBalance = safeRemainingAllowance,
                dailyAverage = dailyAverage,
                cycleEndDate = allowance.cycleEndDate
            )

        val next30Days =
            forecastNextDays(
                requestedDays = 30,
                currentBalance = safeRemainingAllowance,
                dailyAverage = dailyAverage,
                cycleEndDate = allowance.cycleEndDate
            )

        /*
         * ---------------------------------------------------------
         * 10. FINAL FORECAST
         * ---------------------------------------------------------
         */

        return Forecast(
            userId = userId,

            predictedRemainingAllowance =
                safeRemainingAllowance,

            predictedDepletionDate =
                predictedDepletionDate,

            predictedDaysRemaining =
                predictedDaysRemaining,

            riskLevel =
                riskAssessment.level,

            riskScore =
                riskAssessment.score,

            riskMessage =
                riskAssessment.message,

            confidence =
                confidence,

            forecastGeneratedAt =
                now,

            modelType =
                "Rule-Based",

            forecastNext7Days =
                next7Days,

            forecastNext30Days =
                next30Days
        )
    }

    /**
     * Generates projected balance points.
     *
     * Forecast points stop at the end of the current
     * allowance cycle.
     */
    private fun forecastNextDays(
        requestedDays: Int,
        currentBalance: Double,
        dailyAverage: Double,
        cycleEndDate: Long
    ): List<ForecastPoint> {

        if (requestedDays <= 0) {
            return emptyList()
        }

        val points =
            mutableListOf<ForecastPoint>()

        var balance =
            currentBalance.coerceAtLeast(0.0)

        val calendar =
            Calendar.getInstance()

        for (day in 1..requestedDays) {

            calendar.add(
                Calendar.DAY_OF_YEAR,
                1
            )

            /*
             * Do not forecast beyond the current
             * allowance cycle.
             */
            if (calendar.timeInMillis > cycleEndDate) {
                break
            }

            balance =
                (balance - dailyAverage)
                    .coerceAtLeast(0.0)

            points.add(
                ForecastPoint(
                    day,
                    balance,
                    calendar.timeInMillis
                )
            )
        }

        return points
    }

    /**
     * Calculate the predicted depletion date.
     *
     * The returned date cannot exceed the current
     * allowance cycle end date.
     */
    private fun calculateDepletionDate(
        now: Long,
        daysRemaining: Int,
        cycleEndDate: Long
    ): Long {

        if (daysRemaining <= 0) {
            return now
        }

        val calendar =
            Calendar.getInstance().apply {
                timeInMillis = now

                add(
                    Calendar.DAY_OF_YEAR,
                    daysRemaining
                )
            }

        return calendar.timeInMillis
            .coerceAtMost(cycleEndDate)
    }

    /**
     * Calculate inclusive calendar-day duration.
     *
     * Example:
     * Monday → Monday = 1 day
     * Monday → Tuesday = 2 days
     */
    private fun calculateInclusiveDays(
        start: Long,
        end: Long
    ): Int {

        if (end < start) {
            return 0
        }

        val startOfDay =
            startOfDay(start)

        val endOfDay =
            startOfDay(end)

        val difference =
            endOfDay - startOfDay

        return (
                TimeUnit.MILLISECONDS
                    .toDays(difference) + 1L
                )
            .toInt()
            .coerceAtLeast(1)
    }

    /**
     * Normalize a timestamp to the start of its calendar day.
     */
    private fun startOfDay(
        timestamp: Long
    ): Long {

        return Calendar.getInstance().apply {

            timeInMillis = timestamp

            set(
                Calendar.HOUR_OF_DAY,
                0
            )

            set(
                Calendar.MINUTE,
                0
            )

            set(
                Calendar.SECOND,
                0
            )

            set(
                Calendar.MILLISECOND,
                0
            )

        }.timeInMillis
    }

    /**
     * Used to count distinct spending days.
     *
     * YEAR is included so the same day-of-year from
     * different years cannot be treated as one day.
     */
    private fun dayKey(
        timestamp: Long
    ): String {

        val calendar =
            Calendar.getInstance().apply {
                timeInMillis = timestamp
            }

        return buildString {

            append(
                calendar.get(Calendar.YEAR)
            )

            append("-")

            append(
                calendar.get(Calendar.DAY_OF_YEAR)
            )
        }
    }
}