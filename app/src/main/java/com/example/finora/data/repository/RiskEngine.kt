package com.example.finora.data.repository

import kotlin.math.roundToInt

data class RiskAssessment(
    val level: String,
    val score: Int,
    val message: String
)

class RiskEngine {

    fun assessRisk(
        totalAllowance: Double,
        remainingAllowance: Double,
        daysRemainingInCycle: Int,
        predictedDaysRemaining: Int
    ): RiskAssessment {

        /*
         * ---------------------------------------------------------
         * 1. NORMALIZE INPUTS
         * ---------------------------------------------------------
         */

        val safeTotalAllowance =
            totalAllowance.coerceAtLeast(0.0)

        val safeRemainingAllowance =
            remainingAllowance.coerceAtLeast(0.0)

        val safeDaysRemainingInCycle =
            daysRemainingInCycle.coerceAtLeast(0)

        val safePredictedDaysRemaining =
            predictedDaysRemaining.coerceAtLeast(0)

        /*
         * ---------------------------------------------------------
         * 2. HANDLE INVALID / EMPTY ALLOWANCE
         * ---------------------------------------------------------
         *
         * A zero allowance cannot have a healthy remaining balance.
         */

        if (safeTotalAllowance <= 0.0) {
            return RiskAssessment(
                level = "CRITICAL",
                score = 0,
                message = "Critical Alert. No available allowance remains for this cycle."
            )
        }

        /*
         * ---------------------------------------------------------
         * 3. HANDLE DEPLETED BALANCE
         * ---------------------------------------------------------
         */

        if (safeRemainingAllowance <= 0.0) {
            return RiskAssessment(
                level = "CRITICAL",
                score = 0,
                message = "Critical Alert. Your allowance has been depleted. Immediate spending adjustments are recommended."
            )
        }

        /*
         * ---------------------------------------------------------
         * 4. REMAINING ALLOWANCE PERCENTAGE
         * ---------------------------------------------------------
         */

        val remainingPercent =
            (
                    safeRemainingAllowance /
                            safeTotalAllowance
                    ) * 100.0

        val normalizedRemainingPercent =
            remainingPercent.coerceIn(
                0.0,
                100.0
            )

        /*
         * ---------------------------------------------------------
         * 5. FORECAST COVERAGE
         * ---------------------------------------------------------
         *
         * coverage = how much of the remaining allowance cycle
         * the current balance is expected to support.
         *
         * Example:
         *
         * Cycle has 10 days left
         * Forecast says balance lasts 4 days
         *
         * coverage = 4 / 10 = 40%
         *
         * If predictedDaysRemaining == daysRemainingInCycle,
         * the allowance is expected to last through the cycle.
         */

        val coverageRatio =
            if (safeDaysRemainingInCycle > 0) {

                (
                        safePredictedDaysRemaining.toDouble() /
                                safeDaysRemainingInCycle.toDouble()
                        )
                    .coerceIn(
                        0.0,
                        1.0
                    )

            } else {

                /*
                 * The cycle has already ended.
                 *
                 * Do not penalize the user for forecast duration
                 * once there are no cycle days remaining.
                 */
                1.0
            }

        /*
         * ---------------------------------------------------------
         * 6. DETERMINE RISK LEVEL
         * ---------------------------------------------------------
         *
         * We evaluate BOTH:
         *
         * A. How much allowance remains
         * B. Whether that balance is expected to last through
         *    the remainder of the cycle
         *
         * This removes the overlapping conditions from the
         * previous implementation.
         */

        val riskLevel = when {

            /*
             * CRITICAL
             *
             * - Less than 10% of allowance remains
             * OR
             * - Forecast covers at most 25% of the remaining cycle
             */

            normalizedRemainingPercent < 10.0 ||
                    coverageRatio <= 0.25 -> {

                "CRITICAL"
            }

            /*
             * HIGH
             *
             * - Less than 25% remains
             * OR
             * - Forecast covers less than 60% of the remaining cycle
             */

            normalizedRemainingPercent < 25.0 ||
                    coverageRatio < 0.60 -> {

                "HIGH"
            }

            /*
             * MODERATE
             *
             * - Less than 50% remains
             * OR
             * - Forecast predicts depletion before cycle end
             */

            normalizedRemainingPercent < 50.0 ||
                    coverageRatio < 1.0 -> {

                "MODERATE"
            }

            /*
             * LOW
             *
             * At least 50% remains AND the allowance is
             * expected to last through the current cycle.
             */

            else -> {

                "LOW"
            }
        }

        /*
         * ---------------------------------------------------------
         * 7. CALCULATE FINANCIAL HEALTH SCORE
         * ---------------------------------------------------------
         *
         * IMPORTANT:
         *
         * Higher score = healthier financial condition.
         *
         *  0 - 39  → CRITICAL
         * 40 - 69  → HIGH
         * 70 - 89  → MODERATE
         * 90 -100  → LOW
         *
         * The exact score is calculated inside the range belonging
         * to the already-determined risk level.
         *
         * This guarantees that the displayed level and score can
         * never contradict each other.
         */

        val score =
            calculateScore(
                level = riskLevel,
                remainingPercent =
                    normalizedRemainingPercent,
                coverageRatio =
                    coverageRatio
            )

        /*
         * ---------------------------------------------------------
         * 8. RECOMMENDATION MESSAGE
         * ---------------------------------------------------------
         */

        val message =
            when (riskLevel) {

                "CRITICAL" -> {
                    "Critical Alert. Your allowance is at serious risk of depletion. Immediate spending adjustments are recommended."
                }

                "HIGH" -> {
                    "Warning. Your allowance is being depleted quickly. Reduce unnecessary expenses to help your remaining balance last longer."
                }

                "MODERATE" -> {
                    "Monitor your spending. Consider reducing non-essential expenses to keep your allowance on track for the rest of the cycle."
                }

                else -> {
                    "Your allowance is currently healthy and is expected to last throughout the remaining cycle. Continue maintaining your spending habits."
                }
            }

        return RiskAssessment(
            level = riskLevel,
            score = score,
            message = message
        )
    }

    /**
     * Calculates a financial-health score while ensuring
     * that the score remains inside the range belonging
     * to the selected risk level.
     */
    private fun calculateScore(
        level: String,
        remainingPercent: Double,
        coverageRatio: Double
    ): Int {

        /*
         * Balance health:
         * 0% remaining   → 0
         * 100% remaining → 100
         */

        val balanceHealth =
            remainingPercent
                .coerceIn(
                    0.0,
                    100.0
                )

        /*
         * Forecast health:
         * Covers 0% of cycle   → 0
         * Covers 100% of cycle → 100
         */

        val forecastHealth =
            (
                    coverageRatio
                        .coerceIn(
                            0.0,
                            1.0
                        ) * 100.0
                    )

        /*
         * Give slightly more importance to whether the
         * allowance will actually last through the cycle.
         */

        val combinedHealth =
            (
                    balanceHealth * 0.40 +
                            forecastHealth * 0.60
                    )
                .roundToInt()
                .coerceIn(
                    0,
                    100
                )

        /*
         * Keep score consistent with the risk category.
         */

        return when (level) {

            "CRITICAL" ->
                combinedHealth.coerceIn(
                    0,
                    39
                )

            "HIGH" ->
                combinedHealth.coerceIn(
                    40,
                    69
                )

            "MODERATE" ->
                combinedHealth.coerceIn(
                    70,
                    89
                )

            else ->
                combinedHealth.coerceIn(
                    90,
                    100
                )
        }
    }
}