package com.example.finora.data.remote

import com.example.finora.data.model.Expense
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.util.Date

/**
 * Preserves all five public methods from the original service.
 * Uses expenseId as the document ID for notification idempotency.
 */
class FirebaseExpenseService {

    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()
    private val expenseCollection = db.collection("expenses")

    private fun requireOwner(userId: String) {
        val normalized = userId.trim()
        val currentUid = auth.currentUser?.uid?.trim()
        if (normalized.isBlank() || currentUid.isNullOrBlank() || currentUid != normalized) {
            throw SecurityException("You can only access your own expenses.")
        }
    }

    private fun validateExpense(expense: Expense) {
        if (expense.expenseId.isBlank() || expense.expenseId.contains('/')) {
            throw IllegalArgumentException("A valid expense ID is required.")
        }
        if (expense.userId.isBlank()) {
            throw IllegalArgumentException("Expense userId cannot be empty.")
        }
        requireOwner(expense.userId)
    }

    // =========================================================
    // UPLOAD EXPENSE
    // =========================================================
    suspend fun uploadExpense(expense: Expense) {
        validateExpense(expense)
        // Stable ID: repeated syncs target the same expense document.
        expenseCollection.document(expense.expenseId)
            .set(expense)
            .await()
    }

    // =========================================================
    // UPDATE EXPENSE
    // =========================================================
    suspend fun updateExpense(expense: Expense) {
        validateExpense(expense)
        val document = expenseCollection.document(expense.expenseId)
        // Preserve the existing owner check for remote records.
        val snapshot = document.get().await()
        if (snapshot.exists()) {
            val ownerId = snapshot.getString("userId")
            if (ownerId != expense.userId) {
                throw SecurityException("Cannot update another user's expense.")
            }
        }
        document.set(expense, SetOptions.merge()).await()
    }

    // =========================================================
    // DELETE EXPENSE
    // =========================================================
    suspend fun deleteExpense(expenseId: String, userId: String) {
        if (expenseId.isBlank() || expenseId.contains('/')) {
            throw IllegalArgumentException("A valid expense ID is required for deletion.")
        }
        requireOwner(userId)
        // No preliminary get: avoids permission errors on stale tombstones.
        // Firestore Security Rules remain authoritative for ownership.
        expenseCollection.document(expenseId).delete().await()
    }

    // =========================================================
    // GET ALL EXPENSES FOR USER
    // =========================================================
    suspend fun getExpensesByUser(userId: String): List<Expense> {
        if (userId.isBlank()) return emptyList()
        // Keep read behavior compatible with existing linked-student views.
        // Firestore Security Rules enforce which records may be read.
        return expenseCollection.whereEqualTo("userId", userId)
            .get().await().toObjects(Expense::class.java)
    }

    // =========================================================
    // GET EXPENSES AFTER TIMESTAMP
    // =========================================================
    suspend fun getExpensesAfter(userId: String, timestamp: Long): List<Expense> {
        if (userId.isBlank()) return emptyList()
        // Keep read behavior compatible with existing linked-student views.
        // Firestore Security Rules enforce which records may be read.
        return expenseCollection.whereEqualTo("userId", userId)
            .whereGreaterThan("expenseDate", Timestamp(Date(timestamp)))
            .get().await().toObjects(Expense::class.java)
    }
}
