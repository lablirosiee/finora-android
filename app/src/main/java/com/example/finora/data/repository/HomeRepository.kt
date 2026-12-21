package com.example.finora.data.repository

import androidx.lifecycle.LiveData
import com.example.finora.data.local.ExpenseDao
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.model.Expense
import com.example.finora.data.model.User
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await

class HomeRepository(

    private val expenseDao: ExpenseDao,

    private val firestore: FirebaseFirestore =
        FirebaseFirestore.getInstance()

) {

    // =========================================================
    // ROOM — MAIN REACTIVE SOURCE
    // =========================================================

    fun getExpensesFlow(
        userId: String
    ): Flow<List<ExpenseEntity>> {

        return expenseDao.getExpensesFlow(
            userId
        )
    }

    fun getLocalExpenses(
        userId: String
    ): LiveData<List<ExpenseEntity>> {

        return expenseDao.getExpensesByUser(
            userId
        )
    }

    // =========================================================
    // FIRESTORE — BACKUP / DIRECT FETCH
    // =========================================================
    //
    // HomeViewModel currently uses Room as its main source.
    // This method is retained as a safe Firestore fallback/helper.
    //
    // IMPORTANT:
    // Firestore stores the transaction timestamp under "expenseDate",
    // not "date".
    // =========================================================

    suspend fun getExpenses(
        userId: String
    ): Result<List<ExpenseEntity>> {

        if (userId.isBlank()) {
            return Result.success(
                emptyList()
            )
        }

        return try {

            val querySnapshot =
                firestore
                    .collection("expenses")
                    .whereEqualTo(
                        "userId",
                        userId
                    )
                    .orderBy(
                        "expenseDate",
                        Query.Direction.DESCENDING
                    )
                    .limit(50)
                    .get()
                    .await()

            val firebaseExpenses =
                querySnapshot.toObjects(
                    Expense::class.java
                )

            val expenses =
                firebaseExpenses.mapNotNull { expense ->

                    /*
                     * Do not allow malformed cloud rows to become
                     * invalid Room records.
                     */
                    if (
                        expense.expenseId.isBlank() ||
                        expense.userId.isBlank() ||
                        expense.amount <= 0.0
                    ) {
                        null
                    } else {

                        val createdAtMillis =
                            expense.createdAt
                                .toDate()
                                .time

                        val expenseDateMillis =
                            expense.expenseDate
                                .toDate()
                                .time

                        ExpenseEntity(
                            expenseId =
                                expense.expenseId,

                            userId =
                                expense.userId,

                            productName =
                                expense.productName,

                            amount =
                                expense.amount,

                            category =
                                expense.category,

                            subcategory =
                                expense.subcategory,

                            note =
                                expense.note,

                            receiptImageUrl =
                                expense.receiptImageUrl,

                            riskLevel =
                                expense.riskLevel,

                            isSynced =
                                true,

                            isUpdated =
                                false,

                            isDeleted =
                                false,

                            createdAt =
                                createdAtMillis,

                            expenseDate =
                                expenseDateMillis
                        )
                    }
                }

            Result.success(
                expenses
            )

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // LOCAL CRUD
    // =========================================================

    suspend fun saveExpense(
        expense: ExpenseEntity
    ) {

        expenseDao.insertExpense(
            expense
        )
    }

    suspend fun deleteExpense(
        expense: ExpenseEntity
    ) {

        expenseDao.deleteExpense(
            expense
        )
    }

    suspend fun updateExpense(
        expense: ExpenseEntity
    ) {

        expenseDao.updateExpense(
            expense
        )
    }

    // =========================================================
    // LEGACY LINKED-STUDENT HELPER
    // =========================================================
    //
    // Provider linked-student loading is now handled primarily
    // by MonitoringRepository. This method is kept only for
    // compatibility with any remaining callers.
    // =========================================================

    suspend fun getLinkedStudents(
        providerId: String
    ): Result<List<User>> {

        if (providerId.isBlank()) {
            return Result.success(
                emptyList()
            )
        }

        return try {

            val querySnapshot =
                firestore
                    .collection("users")
                    .whereEqualTo(
                        "providerId",
                        providerId
                    )
                    .get()
                    .await()

            val students =
                querySnapshot.toObjects(
                    User::class.java
                )

            Result.success(
                students
            )

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }
}
