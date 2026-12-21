package com.example.finora.data.local

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ExpenseDao {

    // =========================
    // INSERT
    // =========================

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpense(expense: ExpenseEntity)


    // =========================
    // UPDATE
    // =========================

    @Update
    suspend fun updateExpense(expense: ExpenseEntity)


    // =========================
    // DELETE
    // =========================

    @Delete
    suspend fun deleteExpense(expense: ExpenseEntity)

    @Query("""
        DELETE FROM expenses
        WHERE userId = :userId
    """)
    suspend fun deleteAllExpenses(userId: String)


    // =========================
    // USER EXPENSES
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE userId = :userId
        AND isDeleted = 0
        ORDER BY expenseDate DESC
    """)
    fun getExpensesByUser(
        userId: String
    ): LiveData<List<ExpenseEntity>>


    // =========================
    // FLOW
    // FOR DASHBOARD LIVE UPDATES
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE userId = :userId
        AND isDeleted = 0
        ORDER BY expenseDate DESC
    """)
    fun getExpensesFlow(
        userId: String
    ): Flow<List<ExpenseEntity>>


    // =========================
    // RECENT EXPENSES
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE userId = :userId
        AND isDeleted = 0
        ORDER BY expenseDate DESC
        LIMIT 5
    """)
    fun getRecentExpenses(
        userId: String
    ): LiveData<List<ExpenseEntity>>


    // =========================
    // TOTAL SPENT
    // =========================

    @Query("""
        SELECT COALESCE(SUM(amount), 0)
        FROM expenses
        WHERE userId = :userId
        AND isDeleted = 0
    """)
    fun getTotalExpenses(
        userId: String
    ): LiveData<Double>


    // =========================
    // ESSENTIAL TOTAL
    // =========================

    @Query("""
        SELECT COALESCE(SUM(amount), 0)
        FROM expenses
        WHERE userId = :userId
        AND category = 'Essential' COLLATE NOCASE
        AND isDeleted = 0
    """)
    fun getEssentialTotal(
        userId: String
    ): LiveData<Double>


    // =========================
    // NON-ESSENTIAL TOTAL
    // =========================

    @Query("""
        SELECT COALESCE(SUM(amount), 0)
        FROM expenses
        WHERE userId = :userId
        AND category = 'Non-Essential' COLLATE NOCASE
        AND isDeleted = 0
    """)
    fun getNonEssentialTotal(
        userId: String
    ): LiveData<Double>


    // =========================
    // UNSYNCED EXPENSES
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE userId = :userId
        AND isSynced = 0
    """)
    suspend fun getUnsyncedExpenses(
        userId: String
    ): List<ExpenseEntity>


    // =========================
    // UPDATED EXPENSES
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE userId = :userId
        AND isUpdated = 1
    """)
    suspend fun getUpdatedExpenses(
        userId: String
    ): List<ExpenseEntity>


    // =========================
    // SOFT-DELETED EXPENSES
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE userId = :userId
        AND isDeleted = 1
    """)
    suspend fun getDeletedExpenses(
        userId: String
    ): List<ExpenseEntity>


    // =========================
    // HARD DELETE
    // =========================

    @Query("""
        DELETE FROM expenses
        WHERE expenseId = :expenseId
        AND userId = :userId
    """)
    suspend fun hardDeleteExpense(
        expenseId: String,
        userId: String
    )


    // =========================
    // GET ALL USER EXPENSES
    // INCLUDING SYNC STATES
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE userId = :userId
    """)
    suspend fun getExpensesForUserSync(
        userId: String
    ): List<ExpenseEntity>


    // =========================
    // GET EXPENSE BY ID
    // USER-SCOPED FOR SECURITY
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE expenseId = :expenseId
        AND userId = :userId
        LIMIT 1
    """)
    suspend fun getExpenseByIdSync(
        expenseId: String,
        userId: String
    ): ExpenseEntity?


    // =========================
    // TODAY EXPENSE COUNT
    // =========================

    @Query("""
        SELECT COUNT(*)
        FROM expenses
        WHERE userId = :userId
        AND expenseDate >= :startOfDay
        AND expenseDate <= :endOfDay
        AND isDeleted = 0
    """)
    suspend fun getTodayExpenseCount(
        userId: String,
        startOfDay: Long,
        endOfDay: Long
    ): Int


    // =========================
    // LAST EXPENSE DATE
    // =========================

    @Query("""
        SELECT MAX(expenseDate)
        FROM expenses
        WHERE userId = :userId
        AND isDeleted = 0
    """)
    suspend fun getLastExpenseDate(
        userId: String
    ): Long?


    // =========================
    // EXPENSES WITHIN
    // ALLOWANCE CYCLE
    // =========================

    @Query("""
        SELECT * FROM expenses
        WHERE userId = :userId
        AND expenseDate >= :startDate
        AND expenseDate <= :endDate
        AND isDeleted = 0
        ORDER BY expenseDate DESC
    """)
    suspend fun getExpensesForCycleSync(
        userId: String,
        startDate: Long,
        endDate: Long
    ): List<ExpenseEntity>


    // =========================
// ACTIVE USER EXPENSES
// FOR GRU FORECAST HISTORY
// =========================

    @Query("""
    SELECT * FROM expenses
    WHERE userId = :userId
    AND isDeleted = 0
    ORDER BY expenseDate ASC
""")
    suspend fun getActiveExpensesForUserSync(
        userId: String
    ): List<ExpenseEntity>
}