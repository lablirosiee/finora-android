package com.example.finora.ui.home

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.remote.FirebaseAllowanceService
import com.example.finora.data.remote.FirebaseExpenseService
import com.example.finora.data.repository.AllowanceRepository
import com.example.finora.data.repository.AuthRepository
import com.example.finora.data.repository.ExpenseRepository
import kotlinx.coroutines.launch
import java.util.Calendar

class AllowanceViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val repository:
            AllowanceRepository

    private val expenseRepository:
            ExpenseRepository

    private val authRepository:
            AuthRepository =
        AuthRepository()


    // =========================================================
    // INITIALIZATION
    // =========================================================

    init {

        val database =
            AppDatabase.getDatabase(
                application
            )

        val allowanceDao =
            database.allowanceDao()

        val expenseDao =
            database.expenseDao()

        val firebaseAllowanceService =
            FirebaseAllowanceService()

        val firebaseExpenseService =
            FirebaseExpenseService()

        repository =
            AllowanceRepository(
                allowanceDao,
                firebaseAllowanceService
            )

        expenseRepository =
            ExpenseRepository(
                expenseDao,
                firebaseExpenseService
            )
    }


    // =========================================================
    // GET CURRENT ALLOWANCE
    // =========================================================

    fun getAllowance(
        userId: String
    ): LiveData<AllowanceEntity?> {

        return repository.getAllowance(
            userId
        )
    }


    // =========================================================
    // SAVE NEW ALLOWANCE CYCLE
    // =========================================================

    fun saveAllowanceWithPlans(

        userId: String,

        amount: Double,

        cycle: String,

        endDate: Long,

        essentialBudget: Double,

        nonEssentialBudget: Double,

        allocationMethod: String

    ) {

        viewModelScope.launch {

            Log.d(
                "ALLOWANCE_DEBUG",
                "Saving allowance for $userId"
            )


            // =================================================
            // BASIC VALIDATION
            // =================================================

            if (
                userId.isBlank()
            ) {

                Log.e(
                    "ALLOWANCE_DEBUG",
                    "Cannot save allowance: userId is empty."
                )

                return@launch
            }


            if (
                amount <= 0.0
            ) {

                Log.e(
                    "ALLOWANCE_DEBUG",
                    "Cannot save allowance: amount must be greater than zero."
                )

                return@launch
            }


            if (
                essentialBudget < 0.0 ||
                nonEssentialBudget < 0.0
            ) {

                Log.e(
                    "ALLOWANCE_DEBUG",
                    "Category budgets cannot be negative."
                )

                return@launch
            }


            // =================================================
            // CATEGORY ALLOCATION VALIDATION
            // =================================================

            val totalCategoryBudget =
                essentialBudget +
                        nonEssentialBudget


            /*
             * Small tolerance is used for decimal values.
             *
             * Example:
             * floating-point calculations involving percentages
             * may result in values such as 1999.999999 instead
             * of exactly 2000.
             */

            val difference =
                kotlin.math.abs(
                    totalCategoryBudget -
                            amount
                )


            if (
                difference > 0.01
            ) {

                Log.e(
                    "ALLOWANCE_DEBUG",
                    "Category allocation does not match total allowance. " +
                            "Allowance=$amount, " +
                            "Essential=$essentialBudget, " +
                            "NonEssential=$nonEssentialBudget"
                )

                return@launch
            }


            // =================================================
            // ALLOCATION METHOD
            // =================================================

            val normalizedAllocationMethod =
                when {

                    allocationMethod.equals(
                        "Percentage",
                        ignoreCase = true
                    ) -> {
                        "Percentage"
                    }

                    else -> {
                        "Amount"
                    }
                }


            // =================================================
            // NORMALIZE DATES
            // =================================================

            val now =
                System.currentTimeMillis()


            val normalizedStartDate =
                Calendar
                    .getInstance()
                    .apply {

                        timeInMillis =
                            now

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


            val normalizedEndDate =
                Calendar
                    .getInstance()
                    .apply {

                        timeInMillis =
                            endDate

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


            // =================================================
            // CREATE ALLOWANCE
            // =================================================

            val allowance =
                AllowanceEntity(

                    userId =
                        userId,

                    allowanceAmount =
                        amount,

                    remainingAllowance =
                        amount,

                    allowanceCycle =
                        cycle,

                    cycleStartDate =
                        normalizedStartDate,

                    cycleEndDate =
                        normalizedEndDate,

                    essentialBudget =
                        essentialBudget,

                    nonEssentialBudget =
                        nonEssentialBudget,

                    allocationMethod =
                        normalizedAllocationMethod,

                    updatedAt =
                        now,

                    createdAt =
                        now,

                    isSynced =
                        false
                )


            // =================================================
            // SAVE
            // =================================================

            val allowanceId =
                repository.saveAllowance(
                    allowance
                )


            Log.d(
                "ALLOWANCE_DEBUG",
                "Allowance saved with ID: $allowanceId"
            )


            // =================================================
            // UPDATE USER SUMMARY
            // =================================================

            /*
             * Keep the existing user-level allowance fields
             * because other parts of Finora may still depend
             * on them.
             */

            authRepository
                .updateUserAllowance(
                    userId,
                    amount,
                    cycle,
                    normalizedEndDate
                )


            Log.d(
                "ALLOWANCE_DEBUG",
                "User allowance updated."
            )
        }
    }


    // =========================================================
    // UPDATE ALLOWANCE
    // =========================================================

    fun updateAllowance(
        allowance: AllowanceEntity
    ) {

        viewModelScope.launch {

            repository.updateAllowance(
                allowance
            )
        }
    }


    // =========================================================
    // SYNC UNSYNCED ALLOWANCES
    // =========================================================

    fun syncUnsyncedAllowances() {

        viewModelScope.launch {

            repository
                .syncUnsyncedAllowances()
        }
    }


    // =========================================================
    // FETCH / RESTORE
    // =========================================================

    fun fetchAndRestoreAllowance(
        userId: String
    ) {

        viewModelScope.launch {

            repository
                .fetchAndRestoreAllowance(
                    userId
                )
        }
    }
}