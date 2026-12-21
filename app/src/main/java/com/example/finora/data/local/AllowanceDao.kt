package com.example.finora.data.local

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface AllowanceDao {

    // =========================================================
    // INSERT
    // =========================================================

    @Insert(
        onConflict = OnConflictStrategy.REPLACE
    )
    suspend fun insertAllowance(
        allowance: AllowanceEntity
    ): Long


    // =========================================================
    // UPDATE
    // =========================================================

    @Update
    suspend fun updateAllowance(
        allowance: AllowanceEntity
    )


    // =========================================================
    // CURRENT / LATEST ALLOWANCE
    //
    // cycleStartDate can be identical for multiple records
    // created on the same day, so id DESC is the tie-breaker.
    // =========================================================

    @Query(
        """
        SELECT * FROM allowances
        WHERE userId = :userId
        ORDER BY cycleStartDate DESC, id DESC
        LIMIT 1
        """
    )
    fun getAllowance(
        userId: String
    ): LiveData<AllowanceEntity?>


    @Query(
        """
        SELECT * FROM allowances
        WHERE userId = :userId
        ORDER BY cycleStartDate DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun getAllowanceOnce(
        userId: String
    ): AllowanceEntity?


    // =========================================================
    // ALLOWANCE HISTORY
    // =========================================================

    @Query(
        """
        SELECT * FROM allowances
        WHERE userId = :userId
        ORDER BY cycleStartDate DESC, id DESC
        """
    )
    fun getAllAllowances(
        userId: String
    ): LiveData<List<AllowanceEntity>>


    @Query(
        """
        SELECT * FROM allowances
        WHERE userId = :userId
        ORDER BY cycleStartDate ASC, id ASC
        """
    )
    suspend fun getAllAllowancesOnce(
        userId: String
    ): List<AllowanceEntity>


    // =========================================================
    // GET SPECIFIC ALLOWANCE CYCLE
    // =========================================================

    @Query(
        """
        SELECT * FROM allowances
        WHERE id = :allowanceId
        AND userId = :userId
        LIMIT 1
        """
    )
    fun getAllowanceById(
        allowanceId: Int,
        userId: String
    ): LiveData<AllowanceEntity?>


    @Query(
        """
        SELECT * FROM allowances
        WHERE id = :allowanceId
        AND userId = :userId
        LIMIT 1
        """
    )
    suspend fun getAllowanceByIdOnce(
        allowanceId: Int,
        userId: String
    ): AllowanceEntity?


    // =========================================================
    // GET BY STABLE CLOUD CYCLE ID
    // =========================================================

    @Query(
        """
        SELECT * FROM allowances
        WHERE userId = :userId
        AND cycleId = :cycleId
        LIMIT 1
        """
    )
    suspend fun getAllowanceByCycleIdOnce(
        userId: String,
        cycleId: String
    ): AllowanceEntity?


    // =========================================================
    // FIND CYCLE THAT CONTAINS AN EXPENSE DATE
    // =========================================================

    @Query(
        """
        SELECT * FROM allowances
        WHERE userId = :userId
        AND :expenseDate BETWEEN cycleStartDate AND cycleEndDate
        ORDER BY cycleStartDate DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun getAllowanceForExpenseDate(
        userId: String,
        expenseDate: Long
    ): AllowanceEntity?


    // =========================================================
    // UNSYNCED ALLOWANCES
    // =========================================================

    @Query(
        """
        SELECT * FROM allowances
        WHERE isSynced = 0
        """
    )
    suspend fun getUnsyncedAllowances():
            List<AllowanceEntity>


    // =========================================================
    // DELETE USER ALLOWANCES
    //
    // CAUTION:
    // This deletes ALL local allowance-cycle history for the user.
    // Do not call this merely because a cycle expired.
    // =========================================================

    @Query(
        """
        DELETE FROM allowances
        WHERE userId = :userId
        """
    )
    suspend fun deleteAllowance(
        userId: String
    )
}
