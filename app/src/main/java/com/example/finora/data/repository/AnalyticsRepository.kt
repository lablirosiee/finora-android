package com.example.finora.data.repository

import androidx.lifecycle.LiveData
import com.example.finora.data.local.AllowanceDao
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.ExpenseDao
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.remote.FirebaseExpenseService
import kotlinx.coroutines.flow.Flow

class AnalyticsRepository(
    private val expenseDao: ExpenseDao,
    private val allowanceDao: AllowanceDao,
    private val firebaseExpenseService: FirebaseExpenseService =
        FirebaseExpenseService()
) {

    fun getExpensesFlow(
        userId: String
    ): Flow<List<ExpenseEntity>> {
        return expenseDao.getExpensesFlow(userId)
    }

    fun getAllowance(
        userId: String
    ): LiveData<AllowanceEntity?> {
        return allowanceDao.getAllowance(userId)
    }

    /**
     * Refreshes the user's complete expense history
     * from Firestore into Room.
     *
     * Analytics continues observing Room, so once
     * synchronization finishes, charts update automatically.
     */
    suspend fun refreshExpenseHistory(
        userId: String
    ) {
        if (userId.isBlank()) return

        val remoteExpenses =
            firebaseExpenseService
                .getExpensesByUser(userId)

        remoteExpenses.forEach { remote ->

            val existing =
                expenseDao.getExpenseByIdSync(
                    expenseId = remote.expenseId,
                    userId = userId
                )

            val hasPendingLocalChanges =
                existing != null &&
                        (
                                !existing.isSynced ||
                                        existing.isUpdated ||
                                        existing.isDeleted
                                )

            if (
                existing == null ||
                !hasPendingLocalChanges
            ) {

                expenseDao.insertExpense(
                    ExpenseEntity(
                        expenseId = remote.expenseId,
                        userId = remote.userId,
                        productName = remote.productName,
                        amount = remote.amount,
                        category = remote.category,
                        subcategory = remote.subcategory,
                        note = remote.note,
                        receiptImageUrl =
                            remote.receiptImageUrl,
                        riskLevel = remote.riskLevel,
                        isSynced = true,
                        isUpdated = false,
                        isDeleted = false,
                        createdAt =
                            remote.createdAt
                                .toDate()
                                .time,
                        expenseDate =
                            remote.expenseDate
                                .toDate()
                                .time
                    )
                )
            }
        }
    }
}