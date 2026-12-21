package com.example.finora.data.repository

import android.content.Context
import android.util.Log
import com.example.finora.data.local.AllowanceDao
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.ExpenseDao
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.local.ForecastDao
import com.example.finora.data.local.ForecastEntity
import com.example.finora.data.model.Forecast
import com.example.finora.data.model.ForecastPoint
import com.example.finora.data.remote.forecast.ForecastApiClient
import com.example.finora.data.remote.forecast.ForecastRequest
import com.example.finora.data.remote.forecast.HistoryEntryRequest
import com.example.finora.data.remote.forecast.SimulationRequest
import com.example.finora.utils.NetworkUtils
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import com.google.gson.Gson



class ForecastRepository(
    private val context: Context,
    private val forecastDao: ForecastDao,
    private val expenseDao: ExpenseDao,
    private val allowanceDao: AllowanceDao,
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth
) {

    companion object {

        private const val TAG =
            "ForecastRepository"

        private const val MIN_TRANSACTIONS =
            5

        private const val MIN_DISTINCT_EXPENSE_DAYS =
            3

        private const val MAX_SEQUENCE_LENGTH =
            10

        /*
         * Fallback used only when the backend does not provide an actual
         * depletion-day estimate. A prediction after the next allowance is
         * still preserved and displayed as a valid longer-term projection.
         */
        private const val NO_DEPLETION_PREDICTION =
            -1

        private val PH_TIME_ZONE: TimeZone =
            TimeZone.getTimeZone(
                "Asia/Manila"
            )
    }


    // =========================================================
    // EXCEPTIONS
    // =========================================================

    class OfflineException :
        Exception(
            "Forecasting requires an internet connection. " +
                    "Showing your last saved forecast."
        )


    class InsufficientHistoryException(
        val availableTransactions: Int,
        val availableExpenseDays: Int
    ) : Exception(
        "Finora needs at least 5 expense transactions " +
                "recorded across at least 3 different expense days " +
                "before a forecast can be generated. " +
                "Available: $availableTransactions transaction(s) " +
                "across $availableExpenseDays expense day(s)."
    )


    // =========================================================
    // OBSERVE FORECAST
    // =========================================================

    fun observeLatestForecast(
        userId: String
    ): Flow<ForecastEntity?> {

        return forecastDao
            .observeLatestForecast(
                userId
            )
            .map { forecast ->

                if (forecast == null) {
                    return@map null
                }

                val allowance =
                    allowanceDao
                        .getAllowanceOnce(
                            userId
                        )
                        ?: return@map null

                if (
                    !isAllowanceActive(
                        allowance
                    )
                ) {
                    return@map null
                }

                if (
                    !isForecastForAllowanceCycle(
                        forecast = forecast,
                        allowance = allowance
                    )
                ) {
                    return@map null
                }

                forecast
            }
    }


    // =========================================================
    // GENERATE FORECAST
    // =========================================================

    suspend fun generateAndSaveForecast(
        userId: String
    ): Result<Forecast> {

        if (userId.isBlank()) {

            return Result.failure(
                Exception(
                    "Invalid user."
                )
            )
        }


        /*
         * Security:
         *
         * Forecast generation uses only the currently authenticated
         * user's own financial records.
         */
        val authenticatedUserId =
            auth.currentUser?.uid

        if (
            authenticatedUserId == null ||
            authenticatedUserId != userId
        ) {

            return Result.failure(
                Exception(
                    "Unable to generate forecast for this user."
                )
            )
        }


        return try {

            // =====================================================
            // CURRENT ALLOWANCE
            // =====================================================

            val currentAllowance =
                allowanceDao
                    .getAllowanceOnce(
                        userId
                    )

            if (currentAllowance == null) {

                clearSavedForecast(
                    userId
                )

                return Result.failure(
                    Exception(
                        "No allowance found. " +
                                "Please set up your allowance first."
                    )
                )
            }

            if (
                !isAllowanceActive(
                    currentAllowance
                )
            ) {

                clearSavedForecast(
                    userId
                )

                return Result.failure(
                    Exception(
                        "No active allowance found. " +
                                "Please set a new allowance cycle first."
                    )
                )
            }


            // =====================================================
            // ALL ACTIVE EXPENSES
            // =====================================================

            val allExpenses =
                expenseDao
                    .getActiveExpensesForUserSync(
                        userId
                    )
                    .filter {
                        !it.isDeleted
                    }
                    .sortedBy {
                        it.expenseDate
                    }


            // =====================================================
            // CURRENT ALLOWANCE CYCLE EXPENSES
            // =====================================================

            val cycleStart =
                startOfDay(
                    currentAllowance
                        .cycleStartDate
                )

            val cycleEnd =
                endOfDay(
                    currentAllowance
                        .cycleEndDate
                )


            val currentCycleExpenses =
                allExpenses
                    .filter {
                        it.expenseDate in
                                cycleStart..cycleEnd
                    }
                    .sortedBy {
                        it.expenseDate
                    }


            // =====================================================
            // V9 ELIGIBILITY
            // =====================================================

            val availableTransactions =
                currentCycleExpenses.size

            val availableExpenseDays =
                currentCycleExpenses
                    .map {
                        startOfDay(
                            it.expenseDate
                        )
                    }
                    .distinct()
                    .size


            if (
                availableTransactions <
                MIN_TRANSACTIONS ||
                availableExpenseDays <
                MIN_DISTINCT_EXPENSE_DAYS
            ) {

                /*
                 * A new allowance cycle starts with fresh eligibility.
                 * Remove the previous cycle's persisted forecast so it
                 * cannot be reused by Home or Analytics.
                 */
                clearSavedForecast(
                    userId
                )

                return Result.failure(
                    InsufficientHistoryException(
                        availableTransactions =
                            availableTransactions,

                        availableExpenseDays =
                            availableExpenseDays
                    )
                )
            }


            /*
             * Eligibility is local, so check it BEFORE internet.
             * This ensures a fresh cycle correctly reports 0/5, 1/5,
             * etc. instead of showing an old forecast just because
             * the device is offline.
             */
            if (
                !NetworkUtils.isInternetAvailable(
                    context
                )
            ) {

                return Result.failure(
                    OfflineException()
                )
            }


            // =====================================================
            // CURRENT REMAINING ALLOWANCE
            // =====================================================

            val currentRemainingAllowance =
                calculateRemainingAllowance(
                    allowance =
                        currentAllowance,

                    expenses =
                        currentCycleExpenses,

                    upToDate =
                        System.currentTimeMillis()
                )


            // =====================================================
            // BUILD V9 TRANSACTION HISTORY
            // =====================================================

            val history =
                buildTransactionHistory(
                    allowance =
                        currentAllowance,

                    expenses =
                        currentCycleExpenses,

                    maxTransactions =
                        MAX_SEQUENCE_LENGTH,

                    preserveMinimumExpenseDays =
                        true
                )


            /*
             * IMPORTANT:
             *
             * The backend validates the ACTUAL GRU sequence that Android
             * sends. buildTransactionHistory() keeps only the latest
             * MAX_SEQUENCE_LENGTH transactions, so the full allowance cycle
             * can have 3+ expense days while the latest 10 transactions have
             * fewer than 3 distinct days.
             *
             * Validate the exact selected request sequence here. If it is not
             * eligible, do not call /forecast and do not generate HTTP 400.
             */
            val historyExpenseDays =
                history
                    .map {
                        it.date
                    }
                    .distinct()
                    .size

            if (
                history.size <
                MIN_TRANSACTIONS ||
                historyExpenseDays <
                MIN_DISTINCT_EXPENSE_DAYS
            ) {

                clearSavedForecast(
                    userId
                )

                Log.d(
                    TAG,
                    "Forecast request skipped locally: " +
                            "${history.size} selected transaction(s) across " +
                            "$historyExpenseDays distinct expense day(s)."
                )

                return Result.failure(
                    InsufficientHistoryException(
                        availableTransactions =
                            history.size,

                        availableExpenseDays =
                            historyExpenseDays
                    )
                )
            }


            // =====================================================
// V9 FORECAST REQUEST
// =====================================================

            val request =
                ForecastRequest(
                    recentHistory = history
                )


// =====================================================
// TEMPORARY REAL FORECAST REQUEST DIAGNOSTIC
// =====================================================

            Log.e(
                "FORECAST_REAL",
                "REQUEST = ${Gson().toJson(request)}"
            )

            Log.d(
                TAG,
                "Sending V9 forecast request with " +
                        "${history.size} transaction(s) across " +
                        "$historyExpenseDays expense day(s)."
            )


// =====================================================
// ANDROID -> RENDER -> V9 GRU
// =====================================================

            val response =
                ForecastApiClient
                    .api
                    .getForecast(
                        request
                    )


// =====================================================
// TEMPORARY REAL FORECAST RESPONSE DIAGNOSTIC
// =====================================================

            Log.e(
                "FORECAST_REAL",
                "RESPONSE = ${Gson().toJson(response)}"
            )

            // =====================================================
            // RESPONSE
            // =====================================================

            val depletionExpected =
                response
                    .depletion_expected_before_next_allowance


            /*
             * Preserve the backend's actual depletion projection even when
             * depletion is expected AFTER the next allowance date.
             *
             * depletionExpected only answers whether depletion happens before
             * the next allowance. It must not discard a valid longer-term
             * prediction returned by the model.
             */
            val predictedDays =
                response
                    .predicted_days_until_depletion
                    ?.coerceAtLeast(
                        0
                    )
                    ?: NO_DEPLETION_PREDICTION


            val depletionDateMillis =
                response
                    .estimated_depletion_date
                    ?.takeIf {
                        it.isNotBlank()
                    }
                    ?.let {
                        parseBackendDate(
                            it
                        )
                    }
                    ?: 0L


            val riskLevel =
                response
                    .risk_level
                    .uppercase(
                        Locale.getDefault()
                    )


            // =====================================================
            // DISPLAY PROJECTIONS
            // =====================================================

            /*
             * These points are only visualization support.
             *
             * They are NOT additional machine-learning predictions.
             */
            val forecastNext7Days =
                generateBalanceProjection(
                    remainingAllowance =
                        currentRemainingAllowance,

                    riskLevel =
                        riskLevel,

                    predictedDays =
                        predictedDays,

                    days =
                        7
                )


            val forecastNext30Days =
                generateBalanceProjection(
                    remainingAllowance =
                        currentRemainingAllowance,

                    riskLevel =
                        riskLevel,

                    predictedDays =
                        predictedDays,

                    days =
                        30
                )


            val riskScore =
                calculateRiskScore(
                    riskLevel
                )


            val riskMessage =
                calculateRiskMessage(
                    riskLevel =
                        riskLevel,

                    predictedDays =
                        predictedDays
                )


            /*
             * Backend V9 intentionally does not expose a confidence
             * percentage because classifier probability should not
             * be presented as forecast confidence.
             */
            val confidence =
                0.0


            val forecast =
                Forecast(
                    userId =
                        userId,

                    predictedRemainingAllowance =
                        currentRemainingAllowance,

                    predictedDepletionDate =
                        depletionDateMillis,

                    predictedDaysRemaining =
                        predictedDays,

                    riskLevel =
                        riskLevel,

                    riskScore =
                        riskScore,

                    riskMessage =
                        riskMessage,

                    confidence =
                        confidence,

                    forecastGeneratedAt =
                        System.currentTimeMillis(),

                    modelType =
                        "V9_TWO_STAGE_GRU",

                    forecastNext7Days =
                        forecastNext7Days,

                    forecastNext30Days =
                        forecastNext30Days
                )


            // =====================================================
            // SAVE TO ROOM
            // =====================================================

            val entity =
                ForecastEntity(
                    userId =
                        forecast.userId,

                    predictedRemainingAllowance =
                        forecast.predictedRemainingAllowance,

                    predictedDepletionDate =
                        forecast.predictedDepletionDate,

                    predictedDaysRemaining =
                        forecast.predictedDaysRemaining,

                    riskLevel =
                        forecast.riskLevel,

                    riskScore =
                        forecast.riskScore,

                    riskMessage =
                        forecast.riskMessage,

                    confidence =
                        forecast.confidence,

                    forecastGeneratedAt =
                        forecast.forecastGeneratedAt,

                    modelType =
                        forecast.modelType,

                    forecastNext7Days =
                        forecast.forecastNext7Days,

                    forecastNext30Days =
                        forecast.forecastNext30Days
                )


            forecastDao
                .insertForecast(
                    entity
                )


            // =====================================================
            // SAVE TO FIRESTORE
            // =====================================================

            try {

                firestore
                    .collection(
                        "forecasts"
                    )
                    .document(
                        userId
                    )
                    .set(
                        forecast
                    )
                    .await()

            } catch (
                e: Exception
            ) {

                /*
                 * The forecast has already been generated and saved
                 * locally, so Firestore synchronization failure should
                 * not invalidate the forecast.
                 */
                Log.e(
                    TAG,
                    "Forecast generated but Firestore sync failed: " +
                            e.message,
                    e
                )
            }


            Log.d(
                TAG,
                "V9 forecast successful. " +
                        "DepletionExpected=$depletionExpected, " +
                        "Days=$predictedDays, " +
                        "Risk=$riskLevel, " +
                        "DepletionDate=" +
                        response.estimated_depletion_date +
                        ", NextAllowance=" +
                        response.next_allowance_date
            )


            Result.success(
                forecast
            )

        } catch (
            e: Exception
        ) {

            Log.e(
                TAG,
                "Error generating V9 forecast: ${e.message}",
                e
            )

            Result.failure(
                e
            )
        }
    }




    // =========================================================
// WHAT-IF SIMULATION USING V9 TWO-STAGE GRU
// =========================================================

    suspend fun simulateForecast(
        userId: String,
        hypotheticalAmount: Double,
        hypotheticalCategory: String
    ): Result<Forecast> {

        // -----------------------------------------------------
        // BASIC VALIDATION
        // -----------------------------------------------------

        if (userId.isBlank()) {
            return Result.failure(
                Exception("Invalid user.")
            )
        }

        if (
            hypotheticalAmount <= 0.0 ||
            !hypotheticalAmount.isFinite()
        ) {
            return Result.failure(
                IllegalArgumentException(
                    "Planned expense amount must be greater than zero."
                )
            )
        }

        val normalizedCategory =
            hypotheticalCategory
                .trim()
                .lowercase(Locale.getDefault())
                .replace("-", " ")
                .replace(Regex("\\s+"), " ")

        val validCategory =
            normalizedCategory == "essential" ||
                    normalizedCategory == "non essential" ||
                    normalizedCategory == "nonessential"

        if (!validCategory) {
            return Result.failure(
                IllegalArgumentException(
                    "Expense type must be Essential or Non-Essential."
                )
            )
        }

        val apiCategory =
            if (normalizedCategory == "essential") {
                "Essential"
            } else {
                "Non-Essential"
            }

        // -----------------------------------------------------
        // SECURITY
        //
        // Simulation may only use the currently authenticated
        // user's own financial history.
        // -----------------------------------------------------

        val authenticatedUserId =
            auth.currentUser?.uid

        if (
            authenticatedUserId == null ||
            authenticatedUserId != userId
        ) {
            return Result.failure(
                Exception(
                    "Unable to simulate forecast for this user."
                )
            )
        }

        // -----------------------------------------------------
        // INTERNET
        // -----------------------------------------------------

        if (
            !NetworkUtils.isInternetAvailable(
                context
            )
        ) {
            return Result.failure(
                OfflineException()
            )
        }

        return try {

            // =================================================
            // 1. CURRENT ALLOWANCE
            // =================================================

            val currentAllowance =
                allowanceDao
                    .getAllowanceOnce(
                        userId
                    )
                    ?: return Result.failure(
                        Exception(
                            "No allowance found. " +
                                    "Please set up your allowance first."
                        )
                    )

            // =================================================
            // 2. CURRENT ACTIVE ALLOWANCE CYCLE
            // =================================================

            val cycleStart =
                startOfDay(
                    currentAllowance.cycleStartDate
                )

            val cycleEnd =
                endOfDay(
                    currentAllowance.cycleEndDate
                )

            val simulationTimestamp =
                System.currentTimeMillis()

            if (
                simulationTimestamp < cycleStart ||
                simulationTimestamp > cycleEnd
            ) {
                return Result.failure(
                    IllegalStateException(
                        "The current allowance cycle is not active. " +
                                "Please update your allowance before " +
                                "running a simulation."
                    )
                )
            }

            // =================================================
            // 3. REAL CURRENT-CYCLE EXPENSES
            // =================================================

            val currentCycleExpenses =
                expenseDao
                    .getActiveExpensesForUserSync(
                        userId
                    )
                    .filter {
                        !it.isDeleted &&
                                it.expenseDate in cycleStart..cycleEnd
                    }
                    .sortedBy {
                        it.expenseDate
                    }

            // =================================================
            // 4. V9 ELIGIBILITY
            //
            // Simulation still requires enough REAL spending
            // history for the trained GRU.
            // =================================================

            val availableTransactions =
                currentCycleExpenses.size

            val availableExpenseDays =
                currentCycleExpenses
                    .map {
                        startOfDay(
                            it.expenseDate
                        )
                    }
                    .distinct()
                    .size

            if (
                availableTransactions < MIN_TRANSACTIONS ||
                availableExpenseDays < MIN_DISTINCT_EXPENSE_DAYS
            ) {
                return Result.failure(
                    InsufficientHistoryException(
                        availableTransactions =
                            availableTransactions,

                        availableExpenseDays =
                            availableExpenseDays
                    )
                )
            }

            // =================================================
            // 5. CURRENT REAL BALANCE
            // =================================================

            val currentRemainingAllowance =
                calculateRemainingAllowance(
                    allowance =
                        currentAllowance,

                    expenses =
                        currentCycleExpenses,

                    upToDate =
                        simulationTimestamp
                )

            // =================================================
            // 6. DISPLAY-ONLY HYPOTHETICAL BALANCE
            //
            // Backend will independently create the actual
            // hypothetical GRU transaction.
            //
            // This local calculation is only used to build the
            // Forecast object displayed by SimulationActivity.
            // =================================================

            val hypotheticalRemainingAllowance =
                (
                        currentRemainingAllowance -
                                hypotheticalAmount
                        )
                    .coerceAtLeast(
                        0.0
                    )

            // =================================================
            // 7. BUILD REAL V9 HISTORY
            //
            // IMPORTANT:
            //
            // Do NOT append the hypothetical transaction here.
            //
            // FastAPI /forecast/simulate is responsible for
            // constructing that hypothetical transaction.
            // =================================================

            val realHistory =
                buildTransactionHistory(
                    allowance =
                        currentAllowance,

                    expenses =
                        currentCycleExpenses,

                    maxTransactions =
                        MAX_SEQUENCE_LENGTH - 1,

                    preserveMinimumExpenseDays =
                        true
                )

            /*
             * Validate the exact real-history sequence that will be sent to
             * /forecast/simulate. The complete allowance cycle may satisfy
             * the 3-day requirement while the latest MAX_SEQUENCE_LENGTH
             * transactions do not.
             */
            val realHistoryExpenseDays =
                realHistory
                    .map {
                        it.date
                    }
                    .distinct()
                    .size

            if (
                realHistory.size < MIN_TRANSACTIONS ||
                realHistoryExpenseDays < MIN_DISTINCT_EXPENSE_DAYS
            ) {

                Log.d(
                    TAG,
                    "Simulation request skipped locally: " +
                            "${realHistory.size} selected transaction(s) across " +
                            "$realHistoryExpenseDays distinct expense day(s)."
                )

                return Result.failure(
                    InsufficientHistoryException(
                        availableTransactions =
                            realHistory.size,

                        availableExpenseDays =
                            realHistoryExpenseDays
                    )
                )
            }

            // =================================================
            // 8. SIMULATION REQUEST
            //
            // Android sends:
            //
            // - REAL history
            // - planned expense amount
            // - selected category
            //
            // Backend creates the hypothetical final row.
            // =================================================

            val request =
                SimulationRequest(
                    recentHistory =
                        realHistory,

                    plannedExpenseAmount =
                        hypotheticalAmount,

                    category =
                        apiCategory
                )

            Log.d(
                TAG,
                "Sending V9 What-If simulation. " +
                        "RealHistory=${realHistory.size}, " +
                        "RealExpenseDays=$realHistoryExpenseDays, " +
                        "ReservedHypotheticalSlot=1, " +
                        "PlannedAmount=$hypotheticalAmount, " +
                        "Category=$apiCategory"
            )

            // =================================================
            // 9. ANDROID -> FASTAPI -> SAME V9 GRU
            // =================================================

            val response =
                ForecastApiClient
                    .api
                    .simulateForecast(
                        request
                    )

            // =================================================
            // 10. RESPONSE
            // =================================================

            val depletionExpected =
                response
                    .depletion_expected_before_next_allowance

            /*
             * Preserve the model's actual simulation projection even when
             * the depletion date falls after the next allowance date.
             */
            val predictedDays =
                response
                    .predicted_days_until_depletion
                    ?.coerceAtLeast(
                        0
                    )
                    ?: NO_DEPLETION_PREDICTION

            val depletionDateMillis =
                response
                    .estimated_depletion_date
                    ?.takeIf {
                        it.isNotBlank()
                    }
                    ?.let {
                        parseBackendDate(
                            it
                        )
                    }
                    ?: 0L

            val riskLevel =
                response
                    .risk_level
                    .uppercase(
                        Locale.getDefault()
                    )

            // =================================================
            // 11. UI SUPPORT VALUES
            // =================================================

            val riskScore =
                calculateRiskScore(
                    riskLevel
                )

            val riskMessage =
                calculateRiskMessage(
                    riskLevel =
                        riskLevel,

                    predictedDays =
                        predictedDays
                )

            // =================================================
            // 12. DISPLAY-ONLY PROJECTIONS
            // =================================================

            val forecastNext7Days =
                generateBalanceProjection(
                    remainingAllowance =
                        hypotheticalRemainingAllowance,

                    riskLevel =
                        riskLevel,

                    predictedDays =
                        predictedDays,

                    days =
                        7
                )

            val forecastNext30Days =
                generateBalanceProjection(
                    remainingAllowance =
                        hypotheticalRemainingAllowance,

                    riskLevel =
                        riskLevel,

                    predictedDays =
                        predictedDays,

                    days =
                        30
                )

            // =================================================
            // 13. DISPLAY-ONLY FORECAST OBJECT
            // =================================================

            val simulationForecast =
                Forecast(
                    userId =
                        userId,

                    predictedRemainingAllowance =
                        hypotheticalRemainingAllowance,

                    predictedDepletionDate =
                        depletionDateMillis,

                    predictedDaysRemaining =
                        predictedDays,

                    riskLevel =
                        riskLevel,

                    riskScore =
                        riskScore,

                    riskMessage =
                        riskMessage,

                    confidence =
                        0.0,

                    forecastGeneratedAt =
                        System.currentTimeMillis(),

                    modelType =
                        "V9_TWO_STAGE_GRU_SIMULATION",

                    forecastNext7Days =
                        forecastNext7Days,

                    forecastNext30Days =
                        forecastNext30Days
                )

            /*
             * IMPORTANT:
             *
             * Simulation is intentionally NOT persisted.
             *
             * Do NOT:
             *
             * - insert into ForecastDao
             * - write to Firestore
             * - modify AllowanceEntity
             * - create ExpenseEntity
             *
             * This result exists only for the What-If screen.
             */

            Log.d(
                TAG,
                "V9 What-If simulation successful. " +
                        "DepletionExpected=$depletionExpected, " +
                        "Days=$predictedDays, " +
                        "Risk=$riskLevel, " +
                        "DepletionDate=" +
                        response.estimated_depletion_date +
                        ", NextAllowance=" +
                        response.next_allowance_date
            )

            Result.success(
                simulationForecast
            )

        } catch (
            e: Exception
        ) {

            Log.e(
                TAG,
                "Error generating V9 What-If simulation: " +
                        e.message,
                e
            )

            Result.failure(
                e
            )
        }
    }
    // =========================================================
    // BUILD V9 TRANSACTION HISTORY
    // =========================================================

    private fun buildTransactionHistory(
        allowance: AllowanceEntity,
        expenses: List<ExpenseEntity>,
        maxTransactions: Int = MAX_SEQUENCE_LENGTH,
        preserveMinimumExpenseDays: Boolean = false
    ): List<HistoryEntryRequest> {

        if (
            expenses.isEmpty()
        ) {

            return emptyList()
        }


        val sortedExpenses =
            expenses
                .filter {
                    !it.isDeleted
                }
                .sortedBy {
                    it.expenseDate
                }


        val safeMaxTransactions =
            maxTransactions
                .coerceIn(
                    MIN_TRANSACTIONS,
                    MAX_SEQUENCE_LENGTH
                )


        /*
         * Normal forecast keeps up to MAX_SEQUENCE_LENGTH real rows while
         * preserving the minimum distinct expense days.
         *
         * What-If reserves one slot for the hypothetical row that FastAPI
         * appends and uses the same distinct-day preservation strategy.
         */
        val selectedExpenses =
            if (
                preserveMinimumExpenseDays
            ) {

                selectRecentExpensesPreservingDays(
                    sortedExpenses = sortedExpenses,
                    maxTransactions = safeMaxTransactions,
                    minimumDistinctDays = MIN_DISTINCT_EXPENSE_DAYS
                )

            } else {

                sortedExpenses
                    .takeLast(
                        safeMaxTransactions
                    )
            }


        val result =
            mutableListOf<
                    HistoryEntryRequest
                    >()


        selectedExpenses
            .forEach {
                    expense ->


                // =================================================
                // PREVIOUS TRANSACTION
                // =================================================

                /*
                 * We search the complete current-cycle expense list,
                 * not only the selected last 10 transactions.
                 *
                 * This lets the first item in the 5–10 transaction
                 * sequence still receive the correct number of days
                 * since the actual previous expense.
                 */
                val currentIndex =
                    sortedExpenses
                        .indexOf(
                            expense
                        )


                val previousExpense =
                    if (
                        currentIndex > 0
                    ) {

                        sortedExpenses[
                            currentIndex - 1
                        ]

                    } else {

                        null
                    }


                val daysSincePreviousExpense =
                    calculateDaysBetweenTransactions(
                        previousTimestamp =
                            previousExpense
                                ?.expenseDate,

                        currentTimestamp =
                            expense.expenseDate
                    )


                // =================================================
                // TRANSACTION TYPE
                // =================================================

                val essentialExpense =
                    if (
                        expense.category.equals(
                            "Essential",
                            ignoreCase = true
                        )
                    ) {

                        expense.amount

                    } else {

                        0.0
                    }


                val nonEssentialExpense =
                    if (
                        expense.category.equals(
                            "Non-Essential",
                            ignoreCase = true
                        ) ||
                        expense.category.equals(
                            "Non Essential",
                            ignoreCase = true
                        ) ||
                        expense.category.equals(
                            "Nonessential",
                            ignoreCase = true
                        )
                    ) {

                        expense.amount

                    } else {

                        0.0
                    }


                // =================================================
                // REMAINING ALLOWANCE AFTER TRANSACTION
                // =================================================

                val remainingAllowance =
                    calculateRemainingAllowance(
                        allowance =
                            allowance,

                        expenses =
                            sortedExpenses,

                        upToDate =
                            expense.expenseDate
                    )


                // =================================================
                // DAYS UNTIL NEXT ALLOWANCE
                // =================================================

                val daysUntilNextAllowance =
                    calculateDaysUntilNextAllowance(
                        currentDay =
                            expense.expenseDate,

                        cycleEndDate =
                            allowance.cycleEndDate
                    )


                // =================================================
                // PERCENTAGE OF ALLOWANCE USED
                // =================================================

                val percentageAllowanceUsed =
                    calculatePercentageAllowanceUsed(
                        allowanceAmount =
                            allowance.allowanceAmount,

                        remainingAllowance =
                            remainingAllowance
                    )


                // =================================================
                // REQUEST ENTRY
                // =================================================

                result.add(
                    HistoryEntryRequest(
                        date =
                            formatBackendDate(
                                expense.expenseDate
                            ),

                        transactionAmount =
                            expense.amount,

                        remainingAllowance =
                            remainingAllowance,

                        essentialExpense =
                            essentialExpense,

                        nonEssentialExpense =
                            nonEssentialExpense,

                        daysSincePreviousExpense =
                            daysSincePreviousExpense,

                        daysUntilNextAllowance =
                            daysUntilNextAllowance,

                        allowanceAmount =
                            allowance.allowanceAmount,

                        percentageAllowanceUsed =
                            percentageAllowanceUsed
                    )
                )
            }


        return result
    }


    // =========================================================
    // SIMULATION SEQUENCE SELECTION
    // =========================================================

    /**
     * Selects recent real transactions while preserving enough distinct
     * expense days for V9 eligibility.
     *
     * Normal forecast uses up to 10 real rows.
     * What-If uses up to 9 real rows because FastAPI appends one
     * hypothetical row, keeping the final sequence at 10 rows maximum.
     */
    private fun selectRecentExpensesPreservingDays(
        sortedExpenses: List<ExpenseEntity>,
        maxTransactions: Int,
        minimumDistinctDays: Int
    ): List<ExpenseEntity> {

        if (
            sortedExpenses.size <= maxTransactions
        ) {

            return sortedExpenses
        }


        fun expenseDay(
            expense: ExpenseEntity
        ): Long {

            return startOfDay(
                expense.expenseDate
            )
        }


        val distinctDaysDescending =
            sortedExpenses
                .asReversed()
                .map {
                    expenseDay(it)
                }
                .distinct()


        if (
            distinctDaysDescending.size < minimumDistinctDays
        ) {

            return sortedExpenses
                .takeLast(
                    maxTransactions
                )
        }


        val requiredDays =
            distinctDaysDescending
                .take(
                    minimumDistinctDays
                )
                .toSet()


        val selected =
            requiredDays
                .mapNotNull { requiredDay ->

                    sortedExpenses
                        .asReversed()
                        .firstOrNull { expense ->

                            expenseDay(expense) == requiredDay
                        }
                }
                .toMutableList()


        sortedExpenses
            .asReversed()
            .forEach { expense ->

                if (
                    selected.size < maxTransactions &&
                    expense !in selected
                ) {

                    selected.add(
                        expense
                    )
                }
            }


        return selected
            .sortedBy {
                it.expenseDate
            }
    }


    // =========================================================
    // REMAINING ALLOWANCE
    // =========================================================

    private fun calculateRemainingAllowance(
        allowance: AllowanceEntity,
        expenses: List<ExpenseEntity>,
        upToDate: Long
    ): Double {

        val cycleStart =
            startOfDay(
                allowance
                    .cycleStartDate
            )


        val effectiveEnd =
            minOf(
                upToDate,

                endOfDay(
                    allowance
                        .cycleEndDate
                )
            )


        val spentUntilThatTime =
            expenses
                .filter {
                    !it.isDeleted &&
                            it.expenseDate >=
                            cycleStart &&
                            it.expenseDate <=
                            effectiveEnd
                }
                .sumOf {
                    it.amount
                }


        return (
                allowance.allowanceAmount -
                        spentUntilThatTime
                )
            .coerceAtLeast(
                0.0
            )
    }


    // =========================================================
    // PERCENTAGE ALLOWANCE USED
    // =========================================================

    private fun calculatePercentageAllowanceUsed(
        allowanceAmount: Double,
        remainingAllowance: Double
    ): Double {

        if (
            allowanceAmount <= 0.0
        ) {

            return 0.0
        }


        val amountUsed =
            (
                    allowanceAmount -
                            remainingAllowance
                    )
                .coerceAtLeast(
                    0.0
                )


        return (
                amountUsed /
                        allowanceAmount
                ) * 100.0
    }


    // =========================================================
    // DAYS SINCE PREVIOUS EXPENSE
    // =========================================================

    private fun calculateDaysBetweenTransactions(
        previousTimestamp: Long?,
        currentTimestamp: Long
    ): Int {

        if (
            previousTimestamp == null
        ) {

            return 0
        }


        val previousDay =
            startOfDay(
                previousTimestamp
            )

        val currentDay =
            startOfDay(
                currentTimestamp
            )


        if (
            currentDay <= previousDay
        ) {

            return 0
        }


        return TimeUnit
            .MILLISECONDS
            .toDays(
                currentDay -
                        previousDay
            )
            .toInt()
            .coerceAtLeast(
                0
            )
    }


    // =========================================================
    // DAYS UNTIL NEXT ALLOWANCE
    // =========================================================

    private fun calculateDaysUntilNextAllowance(
        currentDay: Long,
        cycleEndDate: Long
    ): Int {

        val current =
            startOfDay(
                currentDay
            )


        val end =
            startOfDay(
                cycleEndDate
            )


        if (
            current >= end
        ) {

            return 0
        }


        return TimeUnit
            .MILLISECONDS
            .toDays(
                end -
                        current
            )
            .toInt()
            .coerceAtLeast(
                0
            )
    }


    // =========================================================
    // BALANCE PROJECTION FOR EXISTING ANALYTICS UI
    // =========================================================

    private fun generateBalanceProjection(
        remainingAllowance: Double,
        riskLevel: String,
        predictedDays: Int,
        days: Int
    ): List<ForecastPoint> {

        if (
            days <= 0
        ) {

            return emptyList()
        }


        if (
            remainingAllowance <= 0.0
        ) {

            return (
                    1..days
                    )
                .map {
                        day ->

                    ForecastPoint(
                        day =
                            day,

                        predictedBalance =
                            0.0,

                        date =
                            addDaysFromToday(
                                day
                            )
                    )
                }
        }


        /*
         * The backend's cycle-aware risk level is the display source of truth.
         *
         * LOW means predicted depletion is after the next allowance boundary,
         * so the current allowance cycle is expected to survive. Keep a neutral
         * flat projection instead of drawing a false current-cycle depletion.
         *
         * CRITICAL / HIGH / MODERATE mean depletion falls on or before the
         * next allowance boundary, so the predicted-day horizon can be used
         * for the display-only balance projection.
         */
        if (
            riskLevel.equals(
                "LOW",
                ignoreCase = true
            ) ||
            predictedDays < 0
        ) {

            return (
                    1..days
                    )
                .map {
                        day ->

                    ForecastPoint(
                        day =
                            day,

                        predictedBalance =
                            remainingAllowance,

                        date =
                            addDaysFromToday(
                                day
                            )
                    )
                }
        }


        val depletionWindow =
            predictedDays
                .coerceAtLeast(
                    1
                )


        /*
         * Explainable visualization derived from V9's depletion-day
         * estimate.
         *
         * This is NOT another machine-learning prediction.
         */
        val estimatedDailyDecrease =
            remainingAllowance /
                    depletionWindow
                        .toDouble()


        return (
                1..days
                )
            .map {
                    day ->

                val balance =
                    (
                            remainingAllowance -
                                    (
                                            estimatedDailyDecrease *
                                                    day
                                            )
                            )
                        .coerceAtLeast(
                            0.0
                        )


                ForecastPoint(
                    day =
                        day,

                    predictedBalance =
                        balance,

                    date =
                        addDaysFromToday(
                            day
                        )
                )
            }
    }


    // =========================================================
    // RISK DISPLAY SUPPORT
    // =========================================================

    /*
     * The Forecast model keeps the legacy field name "riskScore",
     * while the UI presents this value as FINANCIAL HEALTH SCORE.
     *
     * Higher health score = healthier financial condition:
     * LOW      -> 100
     * MODERATE -> 75
     * HIGH     -> 50
     * CRITICAL -> 25
     * UNKNOWN  -> 0
     *
     * Only this mapping is changed. Existing forecasting, simulation,
     * persistence, synchronization, and helper functions are preserved.
     */
    private fun calculateRiskScore(
        riskLevel: String
    ): Int {

        return when (
            riskLevel.uppercase(
                Locale.getDefault()
            )
        ) {

            "LOW" ->
                100

            "MODERATE" ->
                75

            "HIGH" ->
                50

            "CRITICAL" ->
                25

            else ->
                0
        }
    }


    private fun calculateRiskMessage(
        riskLevel: String,
        predictedDays: Int
    ): String {

        return when (
            riskLevel.uppercase(
                Locale.getDefault()
            )
        ) {

            "CRITICAL" ->
                if (
                    predictedDays >= 0
                ) {
                    "Your allowance may be depleted in about " +
                            "$predictedDays day(s). Reduce spending immediately."
                } else {
                    "Your allowance is at critical risk of depletion. " +
                            "Reduce spending immediately."
                }

            "HIGH" ->
                if (
                    predictedDays >= 0
                ) {
                    "Your allowance may be depleted in about " +
                            "$predictedDays day(s). Consider limiting " +
                            "non-essential expenses."
                } else {
                    "Your allowance may run out soon. " +
                            "Consider limiting non-essential expenses."
                }

            "MODERATE" ->
                if (
                    predictedDays >= 0
                ) {
                    "Your allowance may be depleted in about " +
                            "$predictedDays day(s). Monitor your spending " +
                            "and stay within your daily budget."
                } else {
                    "Your allowance needs careful monitoring. " +
                            "Stay within your daily budget."
                }

            "LOW" ->
                "Your allowance is expected to remain sufficient " +
                        "until your next allowance."

            else ->
                "Forecast risk is temporarily unavailable."
        }
    }


    // =========================================================
    // BACKEND DATE FORMAT
    // =========================================================

    private fun formatBackendDate(
        timestamp: Long
    ): String {

        val formatter =
            SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.US
            ).apply {

                timeZone =
                    PH_TIME_ZONE
            }


        return formatter.format(
            Date(
                timestamp
            )
        )
    }


    // =========================================================
    // PARSE FASTAPI DATE
    // =========================================================

    private fun parseBackendDate(
        dateString: String
    ): Long {

        val formatter =
            SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.US
            ).apply {

                timeZone =
                    PH_TIME_ZONE

                isLenient =
                    false
            }


        return formatter
            .parse(
                dateString
            )
            ?.time
            ?: throw IllegalArgumentException(
                "Invalid depletion date received from server."
            )
    }


    // =========================================================
    // CURRENT-CYCLE FORECAST SAFETY
    // =========================================================

    private fun isAllowanceActive(
        allowance: AllowanceEntity
    ): Boolean {

        val now =
            System.currentTimeMillis()

        return now >= allowance.cycleStartDate &&
                now <= allowance.cycleEndDate &&
                allowance.allowanceAmount > 0.0
    }


    private fun isForecastForAllowanceCycle(
        forecast: ForecastEntity,
        allowance: AllowanceEntity
    ): Boolean {

        val cycleIdentityStart =
            maxOf(
                allowance.cycleStartDate,
                allowance.createdAt
            )

        return forecast.forecastGeneratedAt >=
                cycleIdentityStart &&
                forecast.forecastGeneratedAt <=
                allowance.cycleEndDate
    }


    /**
     * forecasts has one row per user, so an old cycle's prediction is
     * not historical data here; it is stale current-state cache.
     *
     * Clear both Room and Firestore whenever the current cycle is not
     * forecast-eligible. The next valid forecast will repopulate both.
     */
    private suspend fun clearSavedForecast(
        userId: String
    ) {

        forecastDao
            .deleteForecast(
                userId
            )

        try {

            if (
                NetworkUtils.isInternetAvailable(
                    context
                )
            ) {

                firestore
                    .collection(
                        "forecasts"
                    )
                    .document(
                        userId
                    )
                    .delete()
                    .await()
            }

        } catch (
            e: Exception
        ) {

            Log.w(
                TAG,
                "Unable to delete stale cloud forecast: ${e.message}"
            )
        }
    }


    // =========================================================
    // DATE HELPERS
    // =========================================================

    private fun startOfDay(
        timestamp: Long
    ): Long {

        return Calendar
            .getInstance(
                PH_TIME_ZONE
            )
            .apply {

                timeInMillis =
                    timestamp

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
            }
            .timeInMillis
    }


    private fun endOfDay(
        timestamp: Long
    ): Long {

        return Calendar
            .getInstance(
                PH_TIME_ZONE
            )
            .apply {

                timeInMillis =
                    timestamp

                set(
                    Calendar.HOUR_OF_DAY,
                    23
                )

                set(
                    Calendar.MINUTE,
                    59
                )

                set(
                    Calendar.SECOND,
                    59
                )

                set(
                    Calendar.MILLISECOND,
                    999
                )
            }
            .timeInMillis
    }


    private fun addDaysFromToday(
        days: Int
    ): Long {

        return Calendar
            .getInstance(
                PH_TIME_ZONE
            )
            .apply {

                timeInMillis =
                    startOfDay(
                        System.currentTimeMillis()
                    )

                add(
                    Calendar.DAY_OF_YEAR,
                    days
                )
            }
            .timeInMillis
    }


    // =========================================================
    // FIRESTORE -> ROOM
    // =========================================================

    suspend fun syncForecastFromFirestore(
        userId: String
    ) {

        try {

            val currentAllowance =
                allowanceDao
                    .getAllowanceOnce(
                        userId
                    )

            /*
             * Do not restore any cloud forecast when there is no
             * currently active allowance cycle.
             */
            if (
                currentAllowance == null ||
                !isAllowanceActive(
                    currentAllowance
                )
            ) {

                forecastDao
                    .deleteForecast(
                        userId
                    )

                return
            }

            val snapshot =
                firestore
                    .collection(
                        "forecasts"
                    )
                    .document(
                        userId
                    )
                    .get()
                    .await()


            val remote =
                snapshot
                    .toObject(
                        Forecast::class.java
                    )


            if (
                remote != null
            ) {

                /*
                 * Firestore stores only the latest forecast per user.
                 * If that forecast was generated before the current
                 * allowance cycle was created, it belongs to the
                 * previous cycle and must not be restored.
                 */
                val cycleIdentityStart =
                    maxOf(
                        currentAllowance.cycleStartDate,
                        currentAllowance.createdAt
                    )

                val belongsToCurrentCycle =
                    remote.forecastGeneratedAt >=
                            cycleIdentityStart &&
                            remote.forecastGeneratedAt <=
                            currentAllowance.cycleEndDate

                if (!belongsToCurrentCycle) {

                    Log.d(
                        TAG,
                        "Skipping stale Firestore forecast from a previous allowance cycle."
                    )

                    forecastDao
                        .deleteForecast(
                            userId
                        )

                    return
                }

                val local =
                    forecastDao
                        .getLatestForecast(
                            userId
                        )


                if (
                    local == null ||
                    remote.forecastGeneratedAt >
                    local.forecastGeneratedAt
                ) {

                    val entity =
                        ForecastEntity(
                            userId =
                                remote.userId,

                            predictedRemainingAllowance =
                                remote.predictedRemainingAllowance,

                            predictedDepletionDate =
                                remote.predictedDepletionDate,

                            predictedDaysRemaining =
                                remote.predictedDaysRemaining,

                            riskLevel =
                                remote.riskLevel,

                            riskScore =
                                remote.riskScore,

                            riskMessage =
                                remote.riskMessage,

                            confidence =
                                remote.confidence,

                            forecastGeneratedAt =
                                remote.forecastGeneratedAt,

                            modelType =
                                remote.modelType,

                            forecastNext7Days =
                                remote.forecastNext7Days,

                            forecastNext30Days =
                                remote.forecastNext30Days
                        )


                    forecastDao
                        .insertForecast(
                            entity
                        )
                }
            }

        } catch (
            e: Exception
        ) {

            Log.e(
                TAG,
                "Error syncing forecast from Firestore: ${e.message}",
                e
            )
        }
    }


    // =========================================================
    // TRAINING / DATASET SUPPORT
    // =========================================================

    suspend fun getTrainingDataset(
        userId: String
    ): List<Map<String, Any>> {

        val allowances =
            allowanceDao
                .getAllAllowancesOnce(
                    userId
                )


        val expenses =
            expenseDao
                .getActiveExpensesForUserSync(
                    userId
                )


        return expenses.map {
                expense ->

            val allowance =
                allowances
                    .filter {

                        expense.expenseDate >=
                                startOfDay(
                                    it.cycleStartDate
                                ) &&

                                expense.expenseDate <=
                                endOfDay(
                                    it.cycleEndDate
                                )
                    }
                    .maxByOrNull {
                        it.cycleStartDate
                    }


            mapOf(
                "date" to
                        expense.expenseDate,

                "amount" to
                        expense.amount,

                "category" to
                        expense.category,

                "allowance" to
                        (
                                allowance
                                    ?.allowanceAmount
                                    ?: 0.0
                                )
            )
        }
    }
}
