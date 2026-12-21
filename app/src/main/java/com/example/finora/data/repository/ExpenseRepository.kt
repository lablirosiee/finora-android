
package com.example.finora.data.repository

import android.content.Context
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.room.withTransaction
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.local.ExpenseDao
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.data.model.Expense
import com.example.finora.data.remote.FirebaseAllowanceService
import com.example.finora.data.remote.FirebaseExpenseService
import com.example.finora.utils.NetworkUtils
import com.example.finora.worker.SyncScheduler
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

class ExpenseRepository(
    private val dao: ExpenseDao,
    private val firebaseService: FirebaseExpenseService,
    private val notificationRepository: NotificationRepository =
        NotificationRepository()
) {

    companion object {

        private const val TAG =
            "ExpenseRepository"
    }

    private val context: Context
        get() =
            FirebaseApp
                .getInstance()
                .applicationContext

    // =========================================================
    // EXPENSE OBSERVATION
    // =========================================================

    fun getExpensesByUser(
        userId: String
    ): LiveData<List<ExpenseEntity>> {

        return dao.getExpensesByUser(
            userId
        )
    }

    fun getRecentExpenses(
        userId: String
    ): LiveData<List<ExpenseEntity>> {

        return dao.getRecentExpenses(
            userId
        )
    }

    fun getTotalExpenses(
        userId: String
    ): LiveData<Double> {

        return dao.getTotalExpenses(
            userId
        )
    }

    fun getEssentialTotal(
        userId: String
    ): LiveData<Double> {

        return dao.getEssentialTotal(
            userId
        )
    }

    fun getNonEssentialTotal(
        userId: String
    ): LiveData<Double> {

        return dao.getNonEssentialTotal(
            userId
        )
    }

    // =========================================================
    // ALLOWANCE CYCLE HELPERS
    // =========================================================

    /**
     * Beginning of a calendar day.
     */
    private fun normalizeStartOfDay(
        timestamp: Long
    ): Long {

        return Calendar
            .getInstance()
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

    /**
     * End of a calendar day.
     */
    private fun normalizeEndOfDay(
        timestamp: Long
    ): Long {

        return Calendar
            .getInstance()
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

    private fun isExpenseInsideCycle(
        expenseDate: Long,
        cycleStartDate: Long,
        cycleEndDate: Long
    ): Boolean {

        val normalizedStart =
            normalizeStartOfDay(
                cycleStartDate
            )

        val normalizedEnd =
            normalizeEndOfDay(
                cycleEndDate
            )

        return expenseDate in
                normalizedStart..normalizedEnd
    }

    // =========================================================
    // AUTHORIZATION
    // =========================================================

    /**
     * Both Student and Provider may manage their own finances.
     *
     * The important security rule is simply:
     *
     * expense.userId == authenticated Firebase UID
     */
    private fun isCurrentUser(
        userId: String
    ): Boolean {

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        return (
                !currentUid.isNullOrBlank() &&
                        currentUid == userId
                )
    }

    // =========================================================
    // INACTIVITY EPISODE RESET
    // =========================================================

    /**
     * A newly recorded expense means the authenticated user has
     * become active again.
     *
     * The previous inactivity reminder belongs to the old period
     * of inactivity and must not block another future 3-day period.
     *
     * ReminderPreferencesManager is UID-scoped, so this resets only
     * the current Student or Provider account.
     */
    private fun resetInactivityAfterNewExpense(
        userId: String
    ) {

        if (!isCurrentUser(userId)) {

            Log.w(
                TAG,
                "Inactivity state not reset because UID does not match current session."
            )

            return
        }

        try {

            val prefs =
                ReminderPreferencesManager(
                    context
                )

            if (
                prefs.lastInactivityNotificationTime > 0L
            ) {

                prefs.clearInactivityNotificationCooldown()

                Log.d(
                    TAG,
                    "Previous inactivity episode cleared after new expense for UID=$userId"
                )

            } else {

                Log.d(
                    TAG,
                    "No previous inactivity cooldown to clear for UID=$userId"
                )
            }

        } catch (exception: Exception) {

            /*
             * Expense saving must never fail simply because local
             * reminder-preference cleanup failed.
             */
            Log.e(
                TAG,
                "Unable to reset inactivity reminder state.",
                exception
            )
        }
    }

    // =========================================================
    // SAVE EXPENSE
    // =========================================================

    suspend fun saveExpense(
        expense: ExpenseEntity
    ) = withContext(
        Dispatchers.IO
    ) {

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (
            currentUid == null ||
            expense.userId != currentUid
        ) {

            Log.e(
                TAG,
                "Unauthorized save attempt: user $currentUid " +
                        "tried to save for ${expense.userId}"
            )

            return@withContext
        }

        if (
            expense.userId.isBlank()
        ) {

            throw IllegalArgumentException(
                "Expense userId cannot be empty"
            )
        }

        if (
            expense.expenseId.isBlank()
        ) {

            throw IllegalArgumentException(
                "Expense expenseId cannot be empty"
            )
        }

        if (
            expense.amount <= 0.0
        ) {

            throw IllegalArgumentException(
                "Expense amount must be greater than zero"
            )
        }

        val db =
            AppDatabase.getDatabase(
                context
            )

        /*
         * Ensure an expired Weekly/Monthly allowance cycle is
         * rolled forward BEFORE this expense is evaluated.
         *
         * This makes expense saving safe even when the user opens
         * ExpenseActivity directly without visiting Home first.
         */
        val allowanceRepository =
            AllowanceRepository(
                db.allowanceDao(),
                FirebaseAllowanceService()
            )

        allowanceRepository.ensureCurrentCycle(
            expense.userId
        )

        val localExpense =
            expense.copy(
                isSynced = false,
                isUpdated = false,
                isDeleted = false
            )

        // -----------------------------------------------------
        // LOCAL SAVE + ALLOWANCE UPDATE
        // -----------------------------------------------------

        db.withTransaction {

            val allowance =
                db
                    .allowanceDao()
                    .getAllowanceOnce(
                        expense.userId
                    )

            if (
                allowance == null
            ) {

                Log.w(
                    TAG,
                    "Expense save blocked because no allowance " +
                            "is set for userId=${expense.userId}"
                )

                throw IllegalStateException(
                    "Please set your allowance first before adding an expense."
                )
            }

            /*
             * Insert expense only after allowance requirement
             * succeeds.
             */
            dao.insertExpense(
                localExpense
            )

            val isInsideCycle =
                isExpenseInsideCycle(
                    expenseDate =
                        expense.expenseDate,
                    cycleStartDate =
                        allowance.cycleStartDate,
                    cycleEndDate =
                        allowance.cycleEndDate
                )

            if (
                isInsideCycle
            ) {

                val updatedRemaining =
                    (
                            allowance.remainingAllowance -
                                    expense.amount
                            )
                        .coerceIn(
                            0.0,
                            allowance.allowanceAmount
                        )

                db
                    .allowanceDao()
                    .updateAllowance(
                        allowance.copy(
                            remainingAllowance =
                                updatedRemaining,
                            updatedAt =
                                System.currentTimeMillis(),
                            isSynced =
                                false
                        )
                    )

                Log.d(
                    TAG,
                    "Allowance deduction successful: " +
                            "${allowance.remainingAllowance} -> " +
                            updatedRemaining
                )

            } else {

                Log.d(
                    TAG,
                    "Expense ${expense.expenseId} is outside " +
                            "the active allowance cycle."
                )
            }
        }

        // =====================================================
        // NEW EXPENSE = USER ACTIVE AGAIN
        // =====================================================

        /*
         * This happens immediately after the Room transaction
         * succeeds.
         *
         * It does NOT require internet because inactivity reminders
         * are local WorkManager notifications.
         */
        resetInactivityAfterNewExpense(
            localExpense.userId
        )

        // =====================================================
        // OFFLINE
        // =====================================================

        if (
            !NetworkUtils
                .hasValidatedInternet(
                    context
                )
        ) {

            Log.d(
                TAG,
                "Expense saved locally and remains pending sync."
            )

            /*
             * Queue one network-constrained WorkManager job.
             *
             * While offline, Android keeps this work pending.
             * Once internet returns, SyncWorker runs automatically.
             */
            SyncScheduler.schedule(
                context = context,
                userId = localExpense.userId
            )

            /*
             * Do not call NotificationRepository here.
             *
             * Financial alert evaluation relies on the synchronized
             * Firestore expense/allowance state.
             *
             * syncExpenses() will evaluate alerts after this record
             * reaches Firebase.
             */
            return@withContext
        }

        // =====================================================
        // FIREBASE SYNC
        // =====================================================

        try {

            // -------------------------------------------------
            // Upload new expense
            // -------------------------------------------------

            firebaseService
                .uploadExpense(
                    mapToModel(
                        localExpense
                    )
                )

            // -------------------------------------------------
            // Mark expense synced locally
            // -------------------------------------------------

            dao.updateExpense(
                localExpense.copy(
                    isSynced = true,
                    isUpdated = false
                )
            )

            // -------------------------------------------------
            // Upload updated remaining allowance
            // -------------------------------------------------

            syncAllowanceToFirebase(
                userId =
                    expense.userId,
                db =
                    db
            )

            Log.d(
                TAG,
                "Expense successfully uploaded to Firebase."
            )

            // -------------------------------------------------
            // FINANCIAL ALERTS
            //
            // Run only AFTER Firestore contains the new expense
            // and latest allowance balance.
            // -------------------------------------------------

            try {

                notificationRepository
                    .triggerExpenseAlerts(
                        userId = localExpense.userId,
                        expenseId = localExpense.expenseId
                    )
                    .onFailure { exception ->

                        Log.e(
                            TAG,
                            "Financial alert evaluation failed after save.",
                            exception
                        )
                    }

            } catch (exception: Exception) {

                Log.e(
                    TAG,
                    "Failed to trigger expense alerts after synchronization.",
                    exception
                )
            }

        } catch (cancellation: CancellationException) {

            throw cancellation

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to upload expense. " +
                        "It will remain pending sync: " +
                        "${exception.message}",
                exception
            )

            SyncScheduler.schedule(
                context = context,
                userId = localExpense.userId
            )
        }
    }


    // =========================================================
    // SAVE RECEIPT EXPENSES AS ONE BATCH
    // =========================================================

    /**
     * Saves all reviewed OCR receipt items as individual ExpenseEntity
     * records while treating the receipt as one user operation.
     *
     * Local behavior:
     * - validates the whole batch first
     * - ensures the current allowance cycle once
     * - inserts every item inside one Room transaction
     * - deducts the combined in-cycle amount from the allowance once
     *
     * Online behavior:
     * - uploads each expense using its stable expenseId
     * - synchronizes the allowance only when every item upload succeeds
     * - triggers financial alerts only once after the whole receipt is synced
     *
     * If the device is offline or one remote upload fails, the local batch
     * remains saved and unsynced records are handled by syncExpenses().
     */
    suspend fun saveReceiptExpenses(
        expenses: List<ExpenseEntity>
    ) = withContext(
        Dispatchers.IO
    ) {

        if (expenses.isEmpty()) {
            throw IllegalArgumentException(
                "Receipt must contain at least one expense."
            )
        }

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (currentUid.isNullOrBlank()) {
            throw IllegalStateException(
                "User not logged in."
            )
        }

        val userIds =
            expenses
                .map {
                    it.userId.trim()
                }
                .distinct()

        if (
            userIds.size != 1 ||
            userIds.firstOrNull() != currentUid
        ) {

            Log.e(
                TAG,
                "Unauthorized receipt batch save attempt."
            )

            throw SecurityException(
                "Receipt expenses must belong to the authenticated user."
            )
        }

        expenses.forEach { expense ->

            if (expense.userId.isBlank()) {
                throw IllegalArgumentException(
                    "Expense userId cannot be empty."
                )
            }

            if (expense.expenseId.isBlank()) {
                throw IllegalArgumentException(
                    "Expense expenseId cannot be empty."
                )
            }

            if (
                expense.amount <= 0.0 ||
                !expense.amount.isFinite()
            ) {
                throw IllegalArgumentException(
                    "Every receipt expense must have an amount greater than zero."
                )
            }

            if (expense.productName.isBlank()) {
                throw IllegalArgumentException(
                    "Every receipt expense must have an expense name."
                )
            }

            if (expense.category.isBlank()) {
                throw IllegalArgumentException(
                    "Every receipt expense must have a category."
                )
            }

            if (expense.subcategory.isBlank()) {
                throw IllegalArgumentException(
                    "Every receipt expense must have a subcategory."
                )
            }

            if (expense.expenseDate <= 0L) {
                throw IllegalArgumentException(
                    "Every receipt expense must have a valid expense date."
                )
            }
        }

        val db =
            AppDatabase.getDatabase(
                context
            )

        val allowanceRepository =
            AllowanceRepository(
                db.allowanceDao(),
                FirebaseAllowanceService()
            )

        allowanceRepository.ensureCurrentCycle(
            currentUid
        )

        val localExpenses =
            expenses.map { expense ->
                expense.copy(
                    isSynced = false,
                    isUpdated = false,
                    isDeleted = false
                )
            }

        // -----------------------------------------------------
        // ATOMIC LOCAL SAVE + ONE ALLOWANCE DEDUCTION
        // -----------------------------------------------------

        db.withTransaction {

            val allowance =
                db
                    .allowanceDao()
                    .getAllowanceOnce(
                        currentUid
                    )
                    ?: throw IllegalStateException(
                        "Please set your allowance first before adding expenses."
                    )

            localExpenses.forEach { expense ->
                dao.insertExpense(
                    expense
                )
            }

            val inCycleTotal =
                localExpenses
                    .filter { expense ->
                        isExpenseInsideCycle(
                            expenseDate =
                                expense.expenseDate,
                            cycleStartDate =
                                allowance.cycleStartDate,
                            cycleEndDate =
                                allowance.cycleEndDate
                        )
                    }
                    .sumOf {
                        it.amount
                    }

            if (inCycleTotal > 0.0) {

                val updatedRemaining =
                    (
                            allowance.remainingAllowance -
                                    inCycleTotal
                            )
                        .coerceIn(
                            0.0,
                            allowance.allowanceAmount
                        )

                db
                    .allowanceDao()
                    .updateAllowance(
                        allowance.copy(
                            remainingAllowance =
                                updatedRemaining,
                            updatedAt =
                                System.currentTimeMillis(),
                            isSynced =
                                false
                        )
                    )

                Log.d(
                    TAG,
                    "Receipt batch allowance deduction successful: " +
                            "${allowance.remainingAllowance} -> " +
                            updatedRemaining +
                            " for ${localExpenses.size} item(s)."
                )
            }
        }

        /*
         * One newly recorded receipt means the user is active again.
         * Reset the inactivity episode only once for the whole batch.
         */
        resetInactivityAfterNewExpense(
            currentUid
        )

        // -----------------------------------------------------
        // OFFLINE
        // -----------------------------------------------------

        if (
            !NetworkUtils
                .hasValidatedInternet(
                    context
                )
        ) {

            Log.d(
                TAG,
                "Receipt batch saved locally. " +
                        "${localExpenses.size} expense(s) pending synchronization."
            )

            SyncScheduler.schedule(
                context = context,
                userId = currentUid
            )

            return@withContext
        }

        // -----------------------------------------------------
        // REMOTE UPLOAD
        // -----------------------------------------------------

        var allUploaded =
            true

        localExpenses.forEach { expense ->

            try {

                firebaseService
                    .uploadExpense(
                        mapToModel(
                            expense
                        )
                    )

                dao.updateExpense(
                    expense.copy(
                        isSynced = true,
                        isUpdated = false
                    )
                )

            } catch (cancellation: CancellationException) {

                throw cancellation

            } catch (exception: Exception) {

                allUploaded =
                    false

                Log.e(
                    TAG,
                    "Receipt item upload failed for ${expense.expenseId}. " +
                            "It remains pending sync: ${exception.message}",
                    exception
                )
            }
        }

        /*
         * Do not push the deducted allowance or evaluate alerts until
         * every receipt item is present in Firestore. This prevents the
         * cloud allowance from temporarily reflecting expenses that have
         * not all reached the cloud yet.
         */
        if (!allUploaded) {

            Log.w(
                TAG,
                "Receipt batch only partially synchronized. " +
                        "Allowance sync and alert evaluation deferred to syncExpenses()."
            )

            SyncScheduler.schedule(
                context = context,
                userId = currentUid
            )

            return@withContext
        }

        // -----------------------------------------------------
        // ONE ALLOWANCE SYNC
        // -----------------------------------------------------

        syncAllowanceToFirebase(
            userId =
                currentUid,
            db =
                db
        )

        // Evaluate each newly saved receipt item only after the entire
        // receipt and its updated allowance have been sent to Firestore.
        // Preserve per-expense IDs so repeated overspending events are
        // handled separately by the backend's duplicate controls.
        localExpenses.forEach { expense ->
            try {
                notificationRepository.triggerExpenseAlerts(
                    userId = currentUid,
                    expenseId = expense.expenseId
                ).onFailure { alertError ->
                    Log.e(TAG, "Receipt alert failed: ${expense.expenseId}", alertError)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (alertError: Exception) {
                Log.e(TAG, "Receipt alert failed: ${expense.expenseId}", alertError)
            }
        }

        Log.d(
            TAG,
            "Receipt batch saved successfully with ${localExpenses.size} item(s)."
        )
    }


    // =========================================================
    // UPDATE EXPENSE
    // =========================================================

    suspend fun updateExpense(
        expense: ExpenseEntity
    ) = withContext(
        Dispatchers.IO
    ) {

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (
            currentUid == null ||
            expense.userId != currentUid
        ) {

            Log.e(
                TAG,
                "Unauthorized update attempt: user $currentUid " +
                        "tried to update for ${expense.userId}"
            )

            return@withContext
        }

        if (
            expense.userId.isBlank()
        ) {

            throw IllegalArgumentException(
                "Expense userId cannot be empty"
            )
        }

        if (
            expense.expenseId.isBlank()
        ) {

            throw IllegalArgumentException(
                "Expense expenseId cannot be empty"
            )
        }

        if (
            expense.amount <= 0.0
        ) {

            throw IllegalArgumentException(
                "Expense amount must be greater than zero"
            )
        }

        val db =
            AppDatabase.getDatabase(
                context
            )

        /*
         * Make sure edits are evaluated against the CURRENT
         * allowance cycle.
         */
        val allowanceRepository =
            AllowanceRepository(
                db.allowanceDao(),
                FirebaseAllowanceService()
            )

        allowanceRepository.ensureCurrentCycle(
            expense.userId
        )

        val localExpense =
            expense.copy(
                isSynced = false,
                isUpdated = true,
                isDeleted = false
            )

        var updateApplied =
            false

        db.withTransaction {

            val oldExpense =
                dao.getExpenseByIdSync(
                    expenseId =
                        expense.expenseId,
                    userId =
                        expense.userId
                )

            if (
                oldExpense == null
            ) {

                Log.w(
                    TAG,
                    "Cannot update expense because local " +
                            "record was not found: ${expense.expenseId}"
                )

                return@withTransaction
            }

            dao.updateExpense(
                localExpense
            )

            updateApplied =
                true

            val allowance =
                db
                    .allowanceDao()
                    .getAllowanceOnce(
                        expense.userId
                    )

            if (
                allowance != null
            ) {

                val wasInCycle =
                    isExpenseInsideCycle(
                        expenseDate =
                            oldExpense.expenseDate,
                        cycleStartDate =
                            allowance.cycleStartDate,
                        cycleEndDate =
                            allowance.cycleEndDate
                    )

                val isInCycle =
                    isExpenseInsideCycle(
                        expenseDate =
                            expense.expenseDate,
                        cycleStartDate =
                            allowance.cycleStartDate,
                        cycleEndDate =
                            allowance.cycleEndDate
                    )

                val adjustment =
                    when {

                        wasInCycle &&
                                isInCycle -> {

                            expense.amount -
                                    oldExpense.amount
                        }

                        wasInCycle -> {

                            -oldExpense.amount
                        }

                        isInCycle -> {

                            expense.amount
                        }

                        else -> {

                            0.0
                        }
                    }

                if (
                    adjustment != 0.0
                ) {

                    val updatedRemaining =
                        (
                                allowance.remainingAllowance -
                                        adjustment
                                )
                            .coerceIn(
                                0.0,
                                allowance.allowanceAmount
                            )

                    db
                        .allowanceDao()
                        .updateAllowance(
                            allowance.copy(
                                remainingAllowance =
                                    updatedRemaining,
                                updatedAt =
                                    System.currentTimeMillis(),
                                isSynced =
                                    false
                            )
                        )
                }
            }
        }

        if (!updateApplied) {

            return@withContext
        }

        /*
         * Editing an existing expense does NOT automatically reset
         * inactivity.
         *
         * The inactivity rule is based on actual expense dates.
         * Only creation of a new expense ends the old inactivity
         * episode immediately.
         */

        // =====================================================
        // OFFLINE
        // =====================================================

        if (
            !NetworkUtils
                .hasValidatedInternet(
                    context
                )
        ) {

            Log.d(
                TAG,
                "Expense update saved locally and remains pending sync."
            )

            SyncScheduler.schedule(
                context = context,
                userId = localExpense.userId
            )

            return@withContext
        }

        // =====================================================
        // FIREBASE SYNC
        // =====================================================

        try {

            firebaseService
                .updateExpense(
                    mapToModel(
                        localExpense
                    )
                )

            dao.updateExpense(
                localExpense.copy(
                    isSynced = true,
                    isUpdated = false
                )
            )

            syncAllowanceToFirebase(
                userId =
                    expense.userId,
                db =
                    db
            )

            try {

                notificationRepository
                    .triggerExpenseAlerts(
                        localExpense.userId
                    )
                    .onFailure { exception ->

                        Log.e(
                            TAG,
                            "Financial alert evaluation failed after expense update.",
                            exception
                        )
                    }

            } catch (exception: Exception) {

                Log.e(
                    TAG,
                    "Failed to trigger alerts after update.",
                    exception
                )
            }

        } catch (cancellation: CancellationException) {

            throw cancellation

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to update expense. " +
                        "Background sync will retry: " +
                        "${exception.message}",
                exception
            )

            SyncScheduler.schedule(
                context = context,
                userId = localExpense.userId
            )
        }
    }

    // =========================================================
    // DELETE EXPENSE
    // =========================================================

    suspend fun deleteExpense(
        expense: ExpenseEntity
    ) = withContext(
        Dispatchers.IO
    ) {

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (
            currentUid == null ||
            expense.userId != currentUid
        ) {

            Log.e(
                TAG,
                "Unauthorized delete attempt: user $currentUid " +
                        "tried to delete for ${expense.userId}"
            )

            return@withContext
        }

        if (
            expense.userId.isBlank()
        ) {

            throw IllegalArgumentException(
                "Expense userId cannot be empty"
            )
        }

        if (
            expense.expenseId.isBlank()
        ) {

            throw IllegalArgumentException(
                "Expense expenseId cannot be empty"
            )
        }

        val db =
            AppDatabase.getDatabase(
                context
            )

        val localExpense =
            expense.copy(
                isDeleted = true,
                isSynced = false
            )

        // =====================================================
        // LOCAL DELETE + ALLOWANCE RECALCULATION
        // =====================================================

        db.withTransaction {

            /*
             * Find the allowance cycle that actually contains
             * this expense.
             */
            val affectedAllowance =
                db
                    .allowanceDao()
                    .getAllowanceForExpenseDate(
                        userId =
                            expense.userId,
                        expenseDate =
                            expense.expenseDate
                    )

            /*
             * Soft delete first.
             *
             * Queries which exclude deleted records immediately stop
             * counting this expense.
             */
            dao.updateExpense(
                localExpense
            )

            if (
                affectedAllowance != null
            ) {

                val cycleStart =
                    normalizeStartOfDay(
                        affectedAllowance
                            .cycleStartDate
                    )

                val cycleEnd =
                    normalizeEndOfDay(
                        affectedAllowance
                            .cycleEndDate
                    )

                val remainingCycleExpenses =
                    dao
                        .getExpensesForCycleSync(
                            userId =
                                expense.userId,
                            startDate =
                                cycleStart,
                            endDate =
                                cycleEnd
                        )

                val totalSpent =
                    remainingCycleExpenses
                        .sumOf {
                            it.amount
                        }

                val correctedRemaining =
                    (
                            affectedAllowance.allowanceAmount -
                                    totalSpent
                            )
                        .coerceIn(
                            0.0,
                            affectedAllowance
                                .allowanceAmount
                        )

                db
                    .allowanceDao()
                    .updateAllowance(
                        affectedAllowance.copy(
                            remainingAllowance =
                                correctedRemaining,
                            updatedAt =
                                System.currentTimeMillis(),
                            isSynced =
                                false
                        )
                    )

                Log.d(
                    TAG,
                    "Allowance cycle ${affectedAllowance.id} " +
                            "recalculated after deleting expense. " +
                            "Remaining=$correctedRemaining"
                )
            }
        }

        // =====================================================
        // OFFLINE
        // =====================================================

        if (
            !NetworkUtils
                .hasValidatedInternet(
                    context
                )
        ) {

            Log.d(
                TAG,
                "Expense soft-deleted locally and will be " +
                        "removed remotely during sync."
            )

            SyncScheduler.schedule(
                context = context,
                userId = localExpense.userId
            )

            return@withContext
        }

        // =====================================================
        // FIREBASE DELETE
        // =====================================================

        try {

            /*
             * Reconcile the local tombstone against the authenticated
             * user's current Firestore expense list before issuing a
             * delete.
             *
             * Why this matters:
             * Firestore can reject delete() on a document that is already
             * absent when the delete rule reads resource.data.userId. In
             * that case a stale Room tombstone could retry forever and
             * block safe logout even though the cloud record is already gone.
             *
             * The owner-scoped query is safe: it only returns expenses whose
             * userId matches the authenticated account.
             */
            val remoteExpenseStillExists =
                firebaseService
                    .getExpensesByUser(
                        expense.userId
                    )
                    .any { remote ->
                        remote.expenseId ==
                                expense.expenseId
                    }

            if (remoteExpenseStillExists) {

                firebaseService
                    .deleteExpense(
                        expense.expenseId,
                        expense.userId
                    )

            } else {

                Log.d(
                    TAG,
                    "Remote expense already absent. " +
                            "Clearing stale local tombstone: ${expense.expenseId}"
                )
            }

            /*
             * Remove the local tombstone when:
             * - Firestore confirms the delete, OR
             * - the authenticated user's remote expense list confirms that
             *   the document is already absent.
             */
            dao.hardDeleteExpense(
                expense.expenseId,
                expense.userId
            )

            syncAllowanceToFirebase(
                userId =
                    expense.userId,
                db =
                    db
            )

            try {

                notificationRepository
                    .triggerExpenseAlerts(
                        expense.userId
                    )
                    .onFailure { exception ->

                        Log.e(
                            TAG,
                            "Financial alert evaluation failed after expense deletion.",
                            exception
                        )
                    }

            } catch (exception: Exception) {

                Log.e(
                    TAG,
                    "Failed to trigger alerts after delete.",
                    exception
                )
            }

        } catch (cancellation: CancellationException) {

            throw cancellation

        } catch (exception: Exception) {

            /*
             * Keep the tombstone when remote reconciliation/deletion fails.
             * This preserves data safety during genuine network or permission
             * failures and lets WorkManager retry later.
             */
            Log.e(
                TAG,
                "Failed to reconcile/delete expense remotely. " +
                        "Background sync will retry: " +
                        "${exception.message}",
                exception
            )

            SyncScheduler.schedule(
                context = context,
                userId = localExpense.userId
            )
        }
    }

    // =========================================================
    // FETCH REMOTE EXPENSES
    // =========================================================

    suspend fun fetchExpensesFromRemote(
        userId: String
    ) = withContext(
        Dispatchers.IO
    ) {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {
            Log.e(
                "FINORA_EXPENSE_SYNC",
                "Remote expense fetch aborted because userId is blank."
            )

            throw IllegalArgumentException(
                "Cannot fetch expenses because userId is blank."
            )
        }

        val authenticatedUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?.trim()

        Log.e(
            "FINORA_EXPENSE_SYNC",
            "FETCH START: requestedUid=$normalizedUserId, authenticatedUid=$authenticatedUid"
        )

        if (
            authenticatedUid.isNullOrBlank() ||
            authenticatedUid != normalizedUserId
        ) {

            val message =
                "Remote expense fetch denied: authenticatedUid=$authenticatedUid, " +
                        "requestedUid=$normalizedUserId"

            Log.e(
                "FINORA_EXPENSE_SYNC",
                message
            )

            throw SecurityException(
                message
            )
        }

        try {

            val remoteExpenses =
                firebaseService
                    .getExpensesByUser(
                        normalizedUserId
                    )

            Log.e(
                "FINORA_EXPENSE_SYNC",
                "FIRESTORE RESULT: uid=$normalizedUserId, remoteExpenses=${remoteExpenses.size}"
            )

            remoteExpenses.forEachIndexed { index, remote ->

                Log.e(
                    "FINORA_EXPENSE_SYNC",
                    "REMOTE[$index]: " +
                            "id=${remote.expenseId}, " +
                            "userId=${remote.userId}, " +
                            "amount=${remote.amount}, " +
                            "category=${remote.category}, " +
                            "subcategory=${remote.subcategory}, " +
                            "expenseDate=${remote.expenseDate.toDate().time}, " +
                            "createdAt=${remote.createdAt.toDate().time}"
                )
            }

            val foreignRows =
                remoteExpenses.filter { remote ->
                    remote.userId.trim() != normalizedUserId
                }

            if (foreignRows.isNotEmpty()) {

                val message =
                    "Firestore returned ${foreignRows.size} expense row(s) " +
                            "whose userId does not match requested UID=$normalizedUserId"

                Log.e(
                    "FINORA_EXPENSE_SYNC",
                    message
                )

                throw SecurityException(
                    message
                )
            }

            val db =
                AppDatabase.getDatabase(
                    context
                )

            val allowanceRepository =
                AllowanceRepository(
                    db.allowanceDao(),
                    FirebaseAllowanceService()
                )

            allowanceRepository.ensureCurrentCycle(
                normalizedUserId
            )

            var insertedOrReplaced =
                0

            var preservedPendingLocal =
                0

            db.withTransaction {

                remoteExpenses.forEach { remote ->

                    val local =
                        dao.getExpenseByIdSync(
                            expenseId =
                                remote.expenseId,
                            userId =
                                normalizedUserId
                        )

                    /*
                     * If the same expense already exists in Firestore,
                     * a plain local isSynced=false flag is not enough to
                     * protect the local row. Older builds wrote synced=false
                     * into Firestore, which could create false pending states.
                     *
                     * Only a real local edit or deletion must win over the
                     * downloaded Firestore copy.
                     */
                    val hasPendingChanges =
                        local != null &&
                                (
                                        local.isUpdated ||
                                                local.isDeleted
                                        )

                    if (
                        local == null ||
                        !hasPendingChanges
                    ) {

                        dao.insertExpense(
                            mapToEntity(
                                remote
                            )
                        )

                        insertedOrReplaced++

                    } else {

                        preservedPendingLocal++
                    }
                }

                recalculateAllowanceLocally(
                    userId =
                        normalizedUserId,
                    db =
                        db
                )
            }

            val localAfterRestore =
                dao.getExpensesForUserSync(
                    normalizedUserId
                )

            Log.e(
                "FINORA_EXPENSE_SYNC",
                "FETCH COMPLETE: uid=$normalizedUserId, " +
                        "remote=${remoteExpenses.size}, " +
                        "insertedOrReplaced=$insertedOrReplaced, " +
                        "preservedPendingLocal=$preservedPendingLocal, " +
                        "localAfterRestore=${localAfterRestore.size}"
            )

        } catch (cancellation: CancellationException) {

            throw cancellation

        } catch (exception: Exception) {

            Log.e(
                "FINORA_EXPENSE_SYNC",
                "FETCH FAILED: uid=$normalizedUserId, " +
                        "type=${exception.javaClass.simpleName}, " +
                        "message=${exception.message}",
                exception
            )

            throw exception
        }
    }

    // =========================================================
    // SYNC EXPENSES
    // =========================================================

    suspend fun syncExpenses(
        userId: String,
        triggerAlerts: Boolean = true
    ) = withContext(
        Dispatchers.IO
    ) {

        if (
            userId.isBlank() ||
            !NetworkUtils
                .hasValidatedInternet(
                    context
                )
        ) {

            return@withContext
        }

        /*
         * Prevent background work started under one account from
         * synchronizing into another account after a logout/login.
         */
        if (
            !isCurrentUser(
                userId
            )
        ) {

            Log.w(
                TAG,
                "Expense sync skipped because UID does not match active session: $userId"
            )

            return@withContext
        }

        val db =
            AppDatabase.getDatabase(
                context
            )

        /*
         * Make sure all synchronization and allowance
         * recalculation work against the CURRENT cycle.
         */
        val allowanceRepository =
            AllowanceRepository(
                db.allowanceDao(),
                FirebaseAllowanceService()
            )

        allowanceRepository.ensureCurrentCycle(
            userId
        )

        /*
         * Track ordinary Firebase failures so WorkManager and the
         * safe-logout flow know that synchronization is incomplete.
         * Coroutine cancellation is never swallowed.
         */
        var syncFailed =
            false


        // -----------------------------------------------------
        // 1. NEW / UNSYNCED EXPENSES
        // -----------------------------------------------------

        val unsyncedExpenses =
            dao
                .getUnsyncedExpenses(
                    userId
                )
                .filter { expense ->

                    !expense.isDeleted &&
                            !expense.isUpdated
                }

        unsyncedExpenses
            .forEach { expense ->

                try {

                    firebaseService
                        .uploadExpense(
                            mapToModel(
                                expense
                            )
                        )

                    dao.updateExpense(
                        expense.copy(
                            isSynced =
                                true,
                            isUpdated =
                                false
                        )
                    )

                    // New expense ID is stable across offline retries.
                    // Evaluate now, even if later records fail syncing.
                    if (triggerAlerts) {
                        try {
                            notificationRepository.triggerExpenseAlerts(
                                userId = userId,
                                expenseId = expense.expenseId
                            ).onFailure { alertError ->
                                Log.e(TAG, "Sync expense alert failed: ${expense.expenseId}", alertError)
                            }
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (alertError: Exception) {
                            Log.e(TAG, "Sync expense alert failed: ${expense.expenseId}", alertError)
                        }
                    }

                } catch (cancellation: CancellationException) {

                    throw cancellation

                } catch (exception: Exception) {

                    syncFailed =
                        true

                    Log.e(
                        TAG,
                        "Sync upload failed for " +
                                "${expense.expenseId}: " +
                                "${exception.message}",
                        exception
                    )
                }
            }

        // -----------------------------------------------------
        // 2. UPDATED EXPENSES
        // -----------------------------------------------------

        val updatedExpenses =
            dao
                .getUpdatedExpenses(
                    userId
                )
                .filter { expense ->

                    expense.isUpdated &&
                            !expense.isDeleted
                }

        updatedExpenses
            .forEach { expense ->

                try {

                    firebaseService
                        .updateExpense(
                            mapToModel(
                                expense
                            )
                        )

                    dao.updateExpense(
                        expense.copy(
                            isSynced =
                                true,
                            isUpdated =
                                false
                        )
                    )

                } catch (cancellation: CancellationException) {

                    throw cancellation

                } catch (exception: Exception) {

                    syncFailed =
                        true

                    Log.e(
                        TAG,
                        "Sync update failed for " +
                                "${expense.expenseId}: " +
                                "${exception.message}",
                        exception
                    )
                }
            }

        // -----------------------------------------------------
        // 3. DELETED EXPENSES
        // -----------------------------------------------------

        val deletedExpenses =
            dao.getDeletedExpenses(
                userId
            )

        /*
         * Fetch the authenticated user's remote expense IDs once for the
         * whole deletion batch. This lets Finora distinguish a real pending
         * remote delete from a stale Room tombstone whose Firestore document
         * is already gone.
         *
         * If this owner-scoped query fails, no tombstone is discarded.
         */
        val remoteExpenseIdsForDeleteCheck =
            if (deletedExpenses.isNotEmpty()) {

                try {

                    firebaseService
                        .getExpensesByUser(
                            userId
                        )
                        .map { remote ->
                            remote.expenseId
                        }
                        .toSet()

                } catch (cancellation: CancellationException) {

                    throw cancellation

                } catch (exception: Exception) {

                    syncFailed =
                        true

                    Log.e(
                        TAG,
                        "Unable to reconcile deleted expenses before sync: " +
                                "${exception.message}",
                        exception
                    )

                    null
                }

            } else {

                emptySet()
            }

        if (remoteExpenseIdsForDeleteCheck != null) {

            deletedExpenses
                .forEach { expense ->

                    try {

                        if (
                            expense.expenseId in
                            remoteExpenseIdsForDeleteCheck
                        ) {

                            firebaseService
                                .deleteExpense(
                                    expense.expenseId,
                                    userId
                                )

                        } else {

                            Log.d(
                                TAG,
                                "Remote expense already absent during sync. " +
                                        "Clearing stale local tombstone: ${expense.expenseId}"
                            )
                        }

                        dao.hardDeleteExpense(
                            expense.expenseId,
                            userId
                        )

                    } catch (cancellation: CancellationException) {

                        throw cancellation

                    } catch (exception: Exception) {

                        syncFailed =
                            true

                        Log.e(
                            TAG,
                            "Sync delete failed for " +
                                    "${expense.expenseId}: " +
                                    "${exception.message}",
                            exception
                        )
                    }
                }
        }

        /*
         * Do not continue to allowance synchronization when any
         * expense mutation failed. Keep the local pending flags intact
         * and let WorkManager retry later.
         */
        if (syncFailed) {

            throw IllegalStateException(
                "One or more expense changes could not be synchronized."
            )
        }

        // -----------------------------------------------------
        // 4. RECALCULATE LOCAL ALLOWANCE
        // -----------------------------------------------------

        recalculateAllowanceLocally(
            userId =
                userId,
            db =
                db
        )

        // -----------------------------------------------------
        // 5. SYNC ALLOWANCE
        // -----------------------------------------------------

        syncAllowanceToFirebase(
            userId =
                userId,
            db =
                db
        )

        // -----------------------------------------------------
        // 6. FINANCIAL ALERTS
        //
        // Normal/background synchronization evaluates alerts.
        // Safe logout passes triggerAlerts=false because logout only
        // needs data durability; waiting for notification evaluation
        // can unnecessarily delay the user.
        // -----------------------------------------------------

        if (triggerAlerts) {

            try {

                notificationRepository
                    .triggerExpenseAlerts(
                        userId
                    )
                    .onFailure { exception ->

                        Log.e(
                            TAG,
                            "Financial alert evaluation failed after synchronization.",
                            exception
                        )
                    }

            } catch (exception: Exception) {

                Log.e(
                    TAG,
                    "Failed to trigger expense alerts after synchronization.",
                    exception
                )
            }
        }
    }

    // =========================================================
    // RECALCULATE ALLOWANCE
    // =========================================================

    private suspend fun recalculateAllowanceLocally(
        userId: String,
        db: AppDatabase
    ) {

        val allowance =
            db
                .allowanceDao()
                .getAllowanceOnce(
                    userId
                )
                ?: return

        val cycleStart =
            normalizeStartOfDay(
                allowance.cycleStartDate
            )

        val cycleEnd =
            normalizeEndOfDay(
                allowance.cycleEndDate
            )

        val cycleExpenses =
            dao
                .getExpensesForCycleSync(
                    userId =
                        userId,
                    startDate =
                        cycleStart,
                    endDate =
                        cycleEnd
                )

        val cycleTotal =
            cycleExpenses
                .sumOf {
                    it.amount
                }

        val updatedRemaining =
            (
                    allowance.allowanceAmount -
                            cycleTotal
                    )
                .coerceIn(
                    0.0,
                    allowance.allowanceAmount
                )

        db
            .allowanceDao()
            .updateAllowance(
                allowance.copy(
                    remainingAllowance =
                        updatedRemaining,
                    updatedAt =
                        System.currentTimeMillis(),
                    isSynced =
                        false
                )
            )
    }

    // =========================================================
    // SYNC ALLOWANCE TO FIREBASE
    // =========================================================

    private suspend fun syncAllowanceToFirebase(
        userId: String,
        db: AppDatabase
    ) {

        if (
            !isCurrentUser(
                userId
            )
        ) {

            Log.w(
                TAG,
                "Allowance sync skipped for unauthorized UID=$userId"
            )

            return
        }

        val allowance =
            db
                .allowanceDao()
                .getAllowanceOnce(
                    userId
                )
                ?: return

        try {

            FirebaseAllowanceService()
                .uploadAllowance(
                    allowance
                )

            db
                .allowanceDao()
                .updateAllowance(
                    allowance.copy(
                        isSynced =
                            true
                    )
                )

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to sync allowance: " +
                        "${exception.message}",
                exception
            )
        }
    }

    // =========================================================
    // MAPPING
    // =========================================================

    private fun mapToModel(
        entity: ExpenseEntity
    ): Expense {

        return Expense(
            expenseId =
                entity.expenseId,

            userId =
                entity.userId,

            productName =
                entity.productName,

            amount =
                entity.amount,

            category =
                entity.category,

            subcategory =
                entity.subcategory,

            note =
                entity.note,

            receiptImageUrl =
                entity.receiptImageUrl,

            riskLevel =
                entity.riskLevel,

            // A record being written to Firestore is synchronized remotely.
            // Do not persist the local pending flag in the cloud.
            synced =
                true,

            createdAt =
                Timestamp(
                    Date(
                        entity.createdAt
                    )
                ),

            expenseDate =
                Timestamp(
                    Date(
                        entity.expenseDate
                    )
                )
        )
    }

    private fun mapToEntity(
        model: Expense
    ): ExpenseEntity {

        return ExpenseEntity(
            expenseId =
                model.expenseId,

            userId =
                model.userId,

            productName =
                model.productName,

            amount =
                model.amount,

            category =
                model.category,

            subcategory =
                model.subcategory,

            note =
                model.note,

            receiptImageUrl =
                model.receiptImageUrl,

            riskLevel =
                model.riskLevel,

            // Anything restored from Firestore is already synchronized.
            // The cloud's legacy synced flag must not re-create a false
            // pending state in Room.
            isSynced =
                true,

            isUpdated =
                false,

            isDeleted =
                false,

            createdAt =
                model.createdAt
                    .toDate()
                    .time,

            expenseDate =
                model.expenseDate
                    .toDate()
                    .time
        )
    }
}

