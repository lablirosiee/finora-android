package com.example.finora.data.repository

import android.util.Log
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.data.remote.ApiClient
import com.example.finora.data.remote.NotificationEventRequest
import com.example.finora.data.model.Expense
import com.example.finora.data.model.Notification
import com.example.finora.data.model.User
import com.example.finora.utils.NotificationHelper
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.Calendar
import java.util.Date

class NotificationRepository(
    private val firestore: FirebaseFirestore =
        FirebaseFirestore.getInstance(),
    private val auth: FirebaseAuth =
        FirebaseAuth.getInstance()
) {

    // ============================================================
    // SAVE NOTIFICATION
    // ============================================================

    suspend fun saveNotification(
        notification: Notification
    ): Result<Unit> {

        return try {

            val userId =
                notification.userId.trim()

            if (userId.isBlank()) {
                return Result.failure(
                    IllegalArgumentException(
                        "Notification user ID is required."
                    )
                )
            }

            val title =
                notification.title.trim()

            val message =
                notification.message.trim()

            val type =
                NotificationHelper.normalizeType(
                    notification.type
                )

            if (title.isBlank()) {
                return Result.failure(
                    IllegalArgumentException(
                        "Notification title is required."
                    )
                )
            }

            if (message.isBlank()) {
                return Result.failure(
                    IllegalArgumentException(
                        "Notification message is required."
                    )
                )
            }

            if (type.isBlank()) {
                return Result.failure(
                    IllegalArgumentException(
                        "Notification type is required."
                    )
                )
            }

            val documentReference =
                firestore
                    .collection(NOTIFICATIONS_COLLECTION)
                    .document()

            val finalNotification =
                notification.copy(
                    id = documentReference.id,
                    userId = userId,
                    title = title,
                    message = message,
                    type = type,
                    studentId =
                        notification.studentId
                            ?.trim()
                            ?.takeIf {
                                it.isNotBlank()
                            },
                    createdAt = Timestamp.now(),
                    isRead = false
                )

            documentReference
                .set(finalNotification)
                .await()

            Log.d(
                TAG,
                "Notification saved: " +
                        "id=${documentReference.id}, " +
                        "type=$type, " +
                        "userId=$userId"
            )

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to save notification.",
                exception
            )

            Result.failure(exception)
        }
    }

    // ============================================================
    // GET NOTIFICATIONS
    // ============================================================

    suspend fun getNotificationsForUser(
        userId: String
    ): Result<List<Notification>> {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "User ID is required."
                )
            )
        }

        val currentUid =
            auth.currentUser?.uid
                ?: return Result.failure(
                    IllegalStateException(
                        "Unauthorized: No active session."
                    )
                )

        if (currentUid != normalizedUserId) {

            return Result.failure(
                SecurityException(
                    "Unauthorized: You cannot access these notifications."
                )
            )
        }

        return try {

            val result =
                firestore
                    .collection(NOTIFICATIONS_COLLECTION)
                    .whereEqualTo(
                        FIELD_USER_ID,
                        normalizedUserId
                    )
                    .orderBy(
                        FIELD_CREATED_AT,
                        Query.Direction.DESCENDING
                    )
                    .limit(NOTIFICATION_LIMIT)
                    .get()
                    .await()

            val notifications =
                result.documents.mapNotNull { document ->

                    document
                        .toObject(
                            Notification::class.java
                        )
                        ?.copy(
                            id = document.id,
                            isRead =
                                document.getBoolean(
                                    FIELD_IS_READ
                                ) ?: false
                        )
                }

            Result.success(
                notifications
            )

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to retrieve notifications.",
                exception
            )

            Result.failure(exception)
        }
    }

    // ============================================================
    // MARK ONE AS READ
    // ============================================================

    suspend fun markAsRead(
        notificationId: String
    ): Result<Unit> {

        val normalizedNotificationId =
            notificationId.trim()

        if (normalizedNotificationId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "Notification ID is required."
                )
            )
        }

        val currentUid =
            auth.currentUser?.uid
                ?: return Result.failure(
                    IllegalStateException(
                        "Unauthorized: No active session."
                    )
                )

        return try {

            val notificationReference =
                firestore
                    .collection(NOTIFICATIONS_COLLECTION)
                    .document(
                        normalizedNotificationId
                    )

            val snapshot =
                notificationReference
                    .get()
                    .await()

            if (!snapshot.exists()) {

                return Result.failure(
                    IllegalStateException(
                        "Notification not found."
                    )
                )
            }

            val ownerId =
                snapshot
                    .getString(FIELD_USER_ID)
                    .orEmpty()

            if (ownerId != currentUid) {

                return Result.failure(
                    SecurityException(
                        "Unauthorized: You cannot update this notification."
                    )
                )
            }

            val alreadyRead =
                snapshot.getBoolean(
                    FIELD_IS_READ
                ) ?: false

            if (alreadyRead) {
                return Result.success(Unit)
            }

            notificationReference
                .update(
                    FIELD_IS_READ,
                    true
                )
                .await()

            Log.d(
                TAG,
                "Notification marked as read: $normalizedNotificationId"
            )

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to mark notification as read.",
                exception
            )

            Result.failure(exception)
        }
    }

    // ============================================================
    // MARK ALL AS READ
    // ============================================================

    suspend fun markAllAsRead(
        userId: String
    ): Result<Unit> {

        val normalizedUserId =
            userId.trim()

        val authorizationResult =
            validateCurrentUser(
                normalizedUserId
            )

        if (authorizationResult.isFailure) {

            return Result.failure(
                authorizationResult.exceptionOrNull()
                    ?: SecurityException(
                        "Unauthorized user."
                    )
            )
        }

        return try {

            val snapshot =
                firestore
                    .collection(NOTIFICATIONS_COLLECTION)
                    .whereEqualTo(
                        FIELD_USER_ID,
                        normalizedUserId
                    )
                    .whereEqualTo(
                        FIELD_IS_READ,
                        false
                    )
                    .get()
                    .await()

            if (snapshot.isEmpty) {

                Log.d(
                    TAG,
                    "No unread notifications for UID=$normalizedUserId"
                )

                return Result.success(Unit)
            }

            snapshot.documents
                .chunked(FIRESTORE_BATCH_LIMIT)
                .forEach { documents ->

                    val batch =
                        firestore.batch()

                    documents.forEach { document ->

                        batch.update(
                            document.reference,
                            FIELD_IS_READ,
                            true
                        )
                    }

                    batch
                        .commit()
                        .await()
                }

            Log.d(
                TAG,
                "Marked ${snapshot.size()} notifications as read."
            )

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to mark all notifications as read.",
                exception
            )

            Result.failure(exception)
        }
    }

    // ============================================================
    // CLEAR ALL
    // ============================================================

    suspend fun clearAllNotifications(
        userId: String
    ): Result<Unit> {

        val normalizedUserId =
            userId.trim()

        val authorizationResult =
            validateCurrentUser(
                normalizedUserId
            )

        if (authorizationResult.isFailure) {

            return Result.failure(
                authorizationResult.exceptionOrNull()
                    ?: SecurityException(
                        "Unauthorized user."
                    )
            )
        }

        return try {

            val snapshot =
                firestore
                    .collection(NOTIFICATIONS_COLLECTION)
                    .whereEqualTo(
                        FIELD_USER_ID,
                        normalizedUserId
                    )
                    .get()
                    .await()

            if (snapshot.isEmpty) {
                return Result.success(Unit)
            }

            snapshot.documents
                .chunked(FIRESTORE_BATCH_LIMIT)
                .forEach { documents ->

                    val batch =
                        firestore.batch()

                    documents.forEach { document ->

                        batch.delete(
                            document.reference
                        )
                    }

                    batch
                        .commit()
                        .await()
                }

            Log.d(
                TAG,
                "Cleared ${snapshot.size()} notifications for UID=$normalizedUserId"
            )

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to clear notifications.",
                exception
            )

            Result.failure(exception)
        }
    }

    // ============================================================
    // OWN EXPENSE / FINANCIAL ALERTS
    // ============================================================

    /**
     * Checks financial alerts for the CURRENT user's own finances.
     *
     * Both Student and Provider accounts are independent Finora
     * financial users.
     *
     * Own-account notification types:
     *
     * ALLOWANCE_LOW
     * UNUSUAL_SPENDING
     * FINANCIAL_RISK
     *
     * If the current user is a Student, linked Providers may
     * additionally receive STUDENT_* monitoring notifications.
     *
     * If the current user is a Provider, their own financial
     * activity must NOT be treated as activity from a linked Student.
     */
    suspend fun triggerExpenseAlerts(
        userId: String,
        prefs: ReminderPreferencesManager? = null,
        expenseId: String = ""
    ): Result<Unit> {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "User ID is required."
                )
            )
        }

        val authorizationResult =
            validateCurrentUser(
                normalizedUserId
            )

        if (authorizationResult.isFailure) {

            return Result.failure(
                authorizationResult.exceptionOrNull()
                    ?: SecurityException(
                        "Unauthorized user."
                    )
            )
        }

        if (
            prefs != null &&
            !prefs.masterNotificationsEnabled
        ) {

            Log.d(
                TAG,
                "Expense alerts skipped because master notifications are disabled."
            )

            return Result.success(Unit)
        }

        return try {

            // --------------------------------------------------------
            // CURRENT FINORA USER
            // --------------------------------------------------------

            val user =
                firestore
                    .collection(USERS_COLLECTION)
                    .document(normalizedUserId)
                    .get()
                    .await()
                    .toObject(User::class.java)
                    ?: return Result.failure(
                        IllegalStateException(
                            "User not found."
                        )
                    )

            val role =
                user.role
                    .trim()

            val isStudent =
                role.equals(
                    ROLE_STUDENT,
                    ignoreCase = true
                )

            val isProvider =
                role.equals(
                    ROLE_PROVIDER,
                    ignoreCase = true
                )

            Log.d(
                TAG,
                "Checking own financial alerts for " +
                        "UID=$normalizedUserId, role=$role"
            )

            if (!isStudent && !isProvider) {

                Log.w(
                    TAG,
                    "Financial alert check skipped because role is unsupported: $role"
                )

                return Result.success(Unit)
            }

            // --------------------------------------------------------
            // LINKED PROVIDERS
            //
            // Only Student accounts have Providers monitoring them.
            //
            // Provider's own expenses must never generate
            // STUDENT_* monitoring alerts.
            // --------------------------------------------------------

            val linkedProviders =
                if (isStudent) {

                    firestore
                        .collection(
                            LINKED_ACCOUNTS_COLLECTION
                        )
                        .whereEqualTo(
                            FIELD_STUDENT_ID,
                            normalizedUserId
                        )
                        .get()
                        .await()
                        .documents
                        .mapNotNull {
                            it.getString(
                                FIELD_PROVIDER_ID
                            )
                        }
                        .filter {
                            it.isNotBlank()
                        }
                        .distinct()

                } else {

                    emptyList()
                }

            Log.d(
                TAG,
                "Linked monitoring providers=${linkedProviders.size}"
            )

            // --------------------------------------------------------
            // ALLOWANCE
            // --------------------------------------------------------

            val allowanceSnapshot =
                firestore
                    .collection(ALLOWANCES_COLLECTION)
                    .document(normalizedUserId)
                    .get()
                    .await()

            if (!allowanceSnapshot.exists()) {

                Log.d(
                    TAG,
                    "Financial alert check skipped because no allowance exists."
                )

                return Result.success(Unit)
            }

            val cycleStart =
                allowanceSnapshot
                    .getLong(
                        FIELD_CYCLE_START_DATE
                    ) ?: 0L

            val cycleEnd =
                allowanceSnapshot
                    .getLong(
                        FIELD_CYCLE_END_DATE
                    ) ?: Long.MAX_VALUE

            val allowanceAmount =
                allowanceSnapshot
                    .getDouble(
                        FIELD_ALLOWANCE_AMOUNT
                    ) ?: user.allowance

            val remainingAllowance =
                allowanceSnapshot
                    .getDouble(
                        FIELD_REMAINING_ALLOWANCE
                    ) ?: allowanceAmount

            // --------------------------------------------------------
            // CURRENT CYCLE EXPENSES
            // --------------------------------------------------------

            val currentCycleSnapshot =
                firestore
                    .collection(EXPENSES_COLLECTION)
                    .whereEqualTo(
                        FIELD_USER_ID,
                        normalizedUserId
                    )
                    .whereGreaterThanOrEqualTo(
                        FIELD_EXPENSE_DATE,
                        Timestamp(
                            Date(cycleStart)
                        )
                    )
                    .whereLessThanOrEqualTo(
                        FIELD_EXPENSE_DATE,
                        Timestamp(
                            Date(cycleEnd)
                        )
                    )
                    .get()
                    .await()

            val currentCycleExpenses =
                currentCycleSnapshot
                    .toObjects(
                        Expense::class.java
                    )

            val normalizedExpenseId = expenseId.trim()

            // ========================================================
            // 1. LOW / DEPLETED ALLOWANCE
            // ========================================================

            val totalSpent =
                currentCycleExpenses
                    .sumOf {
                        it.amount
                    }

            val usedPercentage =
                if (allowanceAmount > 0.0) {

                    (
                            totalSpent /
                                    allowanceAmount
                            ) * 100.0

                } else {

                    0.0
                }

            val isDepleted =
                remainingAllowance <= 0.0

            val isLow =
                allowanceAmount > 0.0 &&
                        usedPercentage >=
                        LOW_ALLOWANCE_THRESHOLD_PERCENT

            Log.d(
                TAG,
                "Allowance alert check: " +
                        "UID=$normalizedUserId, " +
                        "amount=$allowanceAmount, " +
                        "remaining=$remainingAllowance, " +
                        "spent=$totalSpent, " +
                        "used=$usedPercentage"
            )

            if (
                (isDepleted || isLow) &&
                (
                        prefs == null ||
                                prefs.lowAllowanceAlertEnabled
                        )
            ) {

                createLowAllowanceAlerts(
                    account = user,
                    accountId = normalizedUserId,
                    linkedProviders = linkedProviders,
                    usedPercentage = usedPercentage,
                    isDepleted = isDepleted,
                    notifyLinkedProviders = isStudent
                )
            }

            // Separate over-allowance event for EACH new saved expense.
            // An expenseId is required; ordinary refreshes never create it.
            if (normalizedExpenseId.isNotBlank() &&
                allowanceAmount > 0.0 &&
                totalSpent > allowanceAmount &&
                (prefs == null || prefs.lowAllowanceAlertEnabled)
            ) {
                try {
                    triggerBackendFinancialEvent(
                        eventType = EVENT_ALLOWANCE_EXCEEDED,
                        expenseId = normalizedExpenseId
                    )
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Log.e(TAG, "Per-expense allowance alert failed; continuing other alerts.", exception)
                }
            }

            // ========================================================
// 2. UNUSUAL SPENDING
// ========================================================

            if (
                prefs == null ||
                prefs.financialRiskAlertEnabled
            ) {

                checkUnusualSpending(
                    account = user,
                    accountId = normalizedUserId,
                    linkedProviders = linkedProviders,
                    notifyLinkedProviders = isStudent,
                    expenseId = normalizedExpenseId
                )
            }

// ========================================================
// 3. CATEGORY BUDGET EXCEEDED
//
// IMPORTANT:
//
// Android does NOT decide whether Essential or
// Non-Essential is exceeded.
//
// It only tells the authenticated backend to evaluate the
// current user's category budgets.
//
// The backend:
// - reads the current allowance cycle
// - reads Essential / Non-Essential budgets
// - totals current-cycle expenses
// - handles duplicate protection
// - creates the owner's bell + push
// - forwards Student alerts to approved linked Providers
// ========================================================

            if (
                prefs == null ||
                prefs.financialRiskAlertEnabled
            ) {

                try {

                    triggerBackendFinancialEvent(
                        NotificationHelper.TYPE_BUDGET_EXCEEDED
                    )

                } catch (exception: Exception) {

                    /*
                     * A budget notification failure must never make an
                     * already-saved expense fail.
                     */

                    Log.e(
                        TAG,
                        "Category budget alert evaluation failed.",
                        exception
                    )
                }
            }

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "triggerExpenseAlerts failed for user=$normalizedUserId",
                exception
            )

            Result.failure(exception)
        }
    }

    // ============================================================
    // LOW ALLOWANCE ALERT
    // ============================================================

    private suspend fun createLowAllowanceAlerts(
        account: User,
        accountId: String,
        linkedProviders: List<String>,
        usedPercentage: Double,
        isDepleted: Boolean,
        notifyLinkedProviders: Boolean
    ) {

        /*
     * IMPORTANT:
     *
     * Financial notifications are no longer written directly
     * to Firestore from Android.
     *
     * The backend is the single source of truth:
     *
     * Android
     *   -> POST /notifications/event
     *   -> FastAPI creates the Firestore notification
     *   -> FastAPI sends the FCM push
     *
     * When the authenticated account is a Student, the backend
     * must also fan this event out to approved linked Providers.
     *
     * Keeping the unused context parameters here avoids changing
     * the existing call sites while the notification architecture
     * is moved to the backend.
     */

        Log.d(
            TAG,
            "Requesting backend low-allowance event. " +
                    "UID=$accountId, " +
                    "name=${account.name}, " +
                    "used=${usedPercentage.toInt()}%, " +
                    "depleted=$isDepleted, " +
                    "linkedProviders=${linkedProviders.size}, " +
                    "notifyLinkedProviders=$notifyLinkedProviders"
        )

        triggerBackendFinancialEvent(
            eventType = if (isDepleted) EVENT_ALLOWANCE_DEPLETED
            else EVENT_ALLOWANCE_LOW
        )
    }


    // ============================================================
    // GRU FINANCIAL RISK ALERT
    // ============================================================

    /**
     * Trigger the backend FINANCIAL_RISK notification only for a
     * freshly generated HIGH or CRITICAL forecast.
     *
     * The backend remains the single source of truth for:
     * - Firestore in-app notification creation
     * - duplicate protection
     * - FCM push delivery
     * - Student -> linked Provider fan-out
     */
    suspend fun triggerFinancialRiskAlert(
        userId: String,
        riskLevel: String,
        prefs: ReminderPreferencesManager? = null
    ): Result<Unit> {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "User ID is required."
                )
            )
        }

        val authorizationResult =
            validateCurrentUser(
                normalizedUserId
            )

        if (authorizationResult.isFailure) {

            return Result.failure(
                authorizationResult.exceptionOrNull()
                    ?: SecurityException(
                        "Unauthorized user."
                    )
            )
        }

        if (
            prefs != null &&
            !prefs.masterNotificationsEnabled
        ) {

            Log.d(
                TAG,
                "Financial-risk alert skipped because master notifications are disabled."
            )

            return Result.success(Unit)
        }

        if (
            prefs != null &&
            !prefs.financialRiskAlertEnabled
        ) {

            Log.d(
                TAG,
                "Financial-risk alert skipped because financial-risk alerts are disabled."
            )

            return Result.success(Unit)
        }

        val normalizedRisk =
            riskLevel
                .trim()
                .uppercase()

        if (
            normalizedRisk != "HIGH" &&
            normalizedRisk != "CRITICAL"
        ) {

            Log.d(
                TAG,
                "Financial-risk alert not required for risk=$normalizedRisk."
            )

            return Result.success(Unit)
        }

        return try {

            Log.d(
                TAG,
                "Requesting backend FINANCIAL_RISK event. " +
                        "UID=$normalizedUserId, risk=$normalizedRisk"
            )

            triggerBackendFinancialEvent(
                eventType =
                    EVENT_FINANCIAL_RISK
            )

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to trigger FINANCIAL_RISK notification. " +
                        "UID=$normalizedUserId, risk=$normalizedRisk",
                exception
            )

            Result.failure(exception)
        }
    }


    // ============================================================
    // UNUSUAL SPENDING
    // ============================================================

    private suspend fun checkUnusualSpending(
        account: User,
        accountId: String,
        linkedProviders: List<String>,
        notifyLinkedProviders: Boolean,
        expenseId: String = ""
    ) {

        val allExpensesSnapshot =
            firestore
                .collection(EXPENSES_COLLECTION)
                .whereEqualTo(
                    FIELD_USER_ID,
                    accountId
                )
                .get()
                .await()

        val allExpenses =
            allExpensesSnapshot
                .toObjects(
                    Expense::class.java
                )

        if (allExpenses.isEmpty()) {

            Log.d(
                TAG,
                "Unusual spending check skipped: no expenses."
            )

            return
        }

        val currentWeekStart =
            startOfCurrentWeek()

        val currentWeekEnd =
            endOfCurrentWeek()

        val thisWeekSpending =
            allExpenses
                .filter { expense ->

                    val expenseTime =
                        expense
                            .expenseDate
                            .toDate()
                            .time

                    expenseTime in
                            currentWeekStart..currentWeekEnd
                }
                .sumOf {
                    it.amount
                }

        if (thisWeekSpending <= 0.0) {
            return
        }

        val historicalExpenses =
            allExpenses.filter { expense ->

                expense
                    .expenseDate
                    .toDate()
                    .time < currentWeekStart
            }

        if (historicalExpenses.isEmpty()) {

            Log.d(
                TAG,
                "Unusual spending check skipped: no historical baseline."
            )

            return
        }

        val weeklyTotals =
            historicalExpenses
                .groupBy { expense ->

                    getWeekKey(
                        expense
                            .expenseDate
                            .toDate()
                            .time
                    )
                }
                .values
                .map { expenses ->

                    expenses.sumOf {
                        it.amount
                    }
                }

        if (weeklyTotals.isEmpty()) {
            return
        }

        val averageWeeklySpending =
            weeklyTotals.average()

        if (averageWeeklySpending <= 0.0) {
            return
        }

        val unusualThreshold =
            averageWeeklySpending *
                    UNUSUAL_SPENDING_MULTIPLIER

        Log.d(
            TAG,
            "Unusual spending check: " +
                    "UID=$accountId, " +
                    "currentWeek=$thisWeekSpending, " +
                    "historicalAverage=$averageWeeklySpending, " +
                    "threshold=$unusualThreshold"
        )

        if (
            thisWeekSpending <=
            unusualThreshold
        ) {

            return
        }

        // --------------------------------------------------------
        // BACKEND NOTIFICATION + FCM
        // --------------------------------------------------------

        /*
     * The unusual-spending condition is still evaluated here,
     * but notification creation and push delivery are owned by
     * the backend so Android does not create duplicate records.
     *
     * For Student accounts, the backend must also fan the event
     * out to approved linked Providers.
     */

        Log.d(
            TAG,
            "Requesting backend unusual-spending event. " +
                    "UID=$accountId, " +
                    "name=${account.name}, " +
                    "linkedProviders=${linkedProviders.size}, " +
                    "notifyLinkedProviders=$notifyLinkedProviders"
        )

        if (expenseId.isNotBlank()) {
            triggerBackendFinancialEvent(
                eventType = EVENT_UNUSUAL_SPENDING,
                expenseId = expenseId
            )
        } else {
            Log.d(TAG, "Skipped expense-scoped unusual alert: no new expenseId.")
        }
    }


    // ============================================================
    // FORECAST ALERT
    // ============================================================

    /**
     * Forecast notifications are OWN-account notifications.
     *
     * Both Students and Providers can receive them for their
     * respective financial activity.
     */
    suspend fun triggerForecastAlert(
        userId: String,
        message: String,
        prefs: ReminderPreferencesManager? = null
    ): Result<Unit> {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "User ID is required."
                )
            )
        }


        if (message.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "Forecast message is required."
                )
            )
        }


        val authorizationResult =
            validateCurrentUser(
                normalizedUserId
            )

        if (authorizationResult.isFailure) {

            return Result.failure(
                authorizationResult.exceptionOrNull()
                    ?: SecurityException(
                        "Unauthorized user."
                    )
            )
        }


        if (
            prefs != null &&
            (
                    !prefs.masterNotificationsEnabled ||
                            !prefs.forecastUpdateAlertEnabled
                    )
        ) {

            return Result.success(Unit)
        }


        return try {

            Log.d(
                TAG,
                "Requesting backend forecast-update event. " +
                        "UID=$normalizedUserId"
            )

            triggerBackendFinancialEvent(
                eventType =
                    EVENT_FORECAST_UPDATE
            )

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to trigger forecast alert.",
                exception
            )

            Result.failure(exception)
        }
    }


    // ============================================================
    // UNLINK ALERT
    // ============================================================

    suspend fun triggerUnlinkAlert(
        userId: String,
        otherUserName: String,
        prefs: ReminderPreferencesManager? = null
    ): Result<Unit> {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "User ID is required."
                )
            )
        }

        if (
            prefs != null &&
            (
                    !prefs.masterNotificationsEnabled ||
                            !prefs.unlinkAlertEnabled
                    )
        ) {

            return Result.success(Unit)
        }

        return saveNotification(
            Notification(
                userId = normalizedUserId,
                title = "Account Unlinked",
                message =
                    "${otherUserName.trim()} has unlinked their account from yours.",
                type =
                    NotificationHelper
                        .TYPE_ACCOUNT_UNLINKED,
                isRead = false
            )
        )
    }

    // ============================================================
    // LINK EXPIRED ALERT
    // ============================================================

    suspend fun triggerLinkExpiredAlert(
        userId: String,
        studentName: String
    ): Result<Unit> {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "User ID is required."
                )
            )
        }

        return try {

            val type =
                NotificationHelper
                    .TYPE_LINK_EXPIRED

            if (
                hasRecentAlert(
                    userId = normalizedUserId,
                    type = type
                )
            ) {

                return Result.success(Unit)
            }

            saveNotification(
                Notification(
                    userId = normalizedUserId,
                    title = "Link Expired",
                    message =
                        "Your link with ${studentName.trim()} has expired.",
                    type = type,
                    isRead = false
                )
            )

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to create link expiration alert.",
                exception
            )

            Result.failure(exception)
        }
    }

    // ============================================================
    // ALLOWANCE CYCLE ENDED
    // ============================================================

    suspend fun notifyAllowanceCycleEnded(): Result<Unit> {

        return try {

            triggerBackendFinancialEvent(
                eventType =
                    EVENT_ALLOWANCE_CYCLE_ENDED
            )

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to notify allowance-cycle expiration.",
                exception
            )

            Result.failure(exception)
        }
    }


    // ============================================================
    // PROVIDER -> STUDENT ALLOWANCE NOTIFICATIONS
    // ============================================================

    suspend fun notifyProviderAllowanceSet(
        studentId: String
    ): Result<Unit> {

        return notifyProviderAllowanceEvent(
            studentId = studentId,
            eventType = EVENT_PROVIDER_ALLOWANCE_SET
        )
    }


    suspend fun notifyProviderAllowanceAdded(
        studentId: String
    ): Result<Unit> {

        return notifyProviderAllowanceEvent(
            studentId = studentId,
            eventType = EVENT_PROVIDER_ALLOWANCE_ADDED
        )
    }


    private suspend fun notifyProviderAllowanceEvent(
        studentId: String,
        eventType: String
    ): Result<Unit> {

        val normalizedStudentId =
            studentId.trim()

        if (normalizedStudentId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "Student ID is required."
                )
            )
        }

        return try {

            triggerBackendFinancialEvent(
                eventType = eventType,
                studentId = normalizedStudentId
            )

            Result.success(Unit)

        } catch (exception: CancellationException) {

            throw exception

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to trigger Provider allowance notification. " +
                        "studentId=$normalizedStudentId eventType=$eventType",
                exception
            )

            Result.failure(exception)
        }
    }


    // ============================================================
    // BACKEND FINANCIAL NOTIFICATION EVENT
    // ============================================================

    private suspend fun triggerBackendFinancialEvent(
        eventType: String,
        studentId: String = "",
        expenseId: String = ""
    ) {

        val normalizedEventType =
            eventType
                .trim()
                .uppercase()

        if (normalizedEventType.isBlank()) {

            throw IllegalArgumentException(
                "Notification event type is required."
            )
        }


        val response =
            ApiClient
                .api
                .triggerNotificationEvent(
                    NotificationEventRequest(
                        eventType =
                            normalizedEventType,
                        studentId =
                            studentId.trim(),
                        expenseId =
                            expenseId.trim()
                    )
                )


        if (!response.isSuccessful) {

            val errorBody =
                try {
                    response
                        .errorBody()
                        ?.string()
                        ?.takeIf {
                            it.isNotBlank()
                        }
                } catch (_: Exception) {
                    null
                }


            throw IllegalStateException(
                errorBody
                    ?: "Notification request failed with HTTP ${response.code()}."
            )
        }


        val body =
            response.body()
                ?: throw IllegalStateException(
                    "Notification server returned an empty response."
                )


        if (!body.success) {

            throw IllegalStateException(
                body.message
                    .takeIf {
                        it.isNotBlank()
                    }
                    ?: "Notification request was not successful."
            )
        }


        Log.d(
            TAG,
            "Backend notification event completed. " +
                    "type=$normalizedEventType, " +
                    "notificationId=${body.notificationId}, " +
                    "skipped=${body.skipped}, " +
                    "message=${body.message}"
        )
    }


    // ============================================================
    // RECENT ALERT CHECK
    // ============================================================

    private suspend fun hasRecentAlert(
        userId: String,
        type: String,
        studentId: String? = null
    ): Boolean {

        val normalizedType =
            NotificationHelper.normalizeType(
                type
            )

        val todayStart =
            Calendar
                .getInstance()
                .apply {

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

        var query: Query =
            firestore
                .collection(NOTIFICATIONS_COLLECTION)
                .whereEqualTo(
                    FIELD_USER_ID,
                    userId
                )
                .whereEqualTo(
                    FIELD_TYPE,
                    normalizedType
                )
                .whereGreaterThanOrEqualTo(
                    FIELD_CREATED_AT,
                    Timestamp(
                        todayStart.time
                    )
                )

        if (!studentId.isNullOrBlank()) {

            query =
                query.whereEqualTo(
                    FIELD_STUDENT_ID,
                    studentId
                )
        }

        val result =
            query
                .limit(1)
                .get()
                .await()

        return !result.isEmpty
    }

    // ============================================================
    // AUTHORIZATION
    // ============================================================

    private fun validateCurrentUser(
        userId: String
    ): Result<Unit> {

        if (userId.isBlank()) {

            return Result.failure(
                IllegalArgumentException(
                    "User ID is required."
                )
            )
        }

        val currentUid =
            auth.currentUser?.uid
                ?: return Result.failure(
                    IllegalStateException(
                        "Unauthorized: No active session."
                    )
                )

        if (currentUid != userId) {

            return Result.failure(
                SecurityException(
                    "Unauthorized user."
                )
            )
        }

        return Result.success(Unit)
    }

    // ============================================================
    // DATE HELPERS
    // ============================================================

    private fun startOfCurrentWeek(): Long {

        val calendar =
            Calendar.getInstance()

        calendar.set(
            Calendar.DAY_OF_WEEK,
            calendar.firstDayOfWeek
        )

        calendar.set(
            Calendar.HOUR_OF_DAY,
            0
        )

        calendar.set(
            Calendar.MINUTE,
            0
        )

        calendar.set(
            Calendar.SECOND,
            0
        )

        calendar.set(
            Calendar.MILLISECOND,
            0
        )

        return calendar.timeInMillis
    }

    private fun endOfCurrentWeek(): Long {

        val calendar =
            Calendar.getInstance()

        calendar.set(
            Calendar.DAY_OF_WEEK,
            calendar.firstDayOfWeek
        )

        calendar.set(
            Calendar.HOUR_OF_DAY,
            0
        )

        calendar.set(
            Calendar.MINUTE,
            0
        )

        calendar.set(
            Calendar.SECOND,
            0
        )

        calendar.set(
            Calendar.MILLISECOND,
            0
        )

        calendar.add(
            Calendar.DAY_OF_YEAR,
            7
        )

        calendar.add(
            Calendar.MILLISECOND,
            -1
        )

        return calendar.timeInMillis
    }

    private fun getWeekKey(
        timestamp: Long
    ): String {

        val calendar =
            Calendar.getInstance().apply {

                timeInMillis =
                    timestamp
            }

        val weekYear =
            if (
                android.os.Build.VERSION.SDK_INT >=
                android.os.Build.VERSION_CODES.N
            ) {

                calendar.weekYear

            } else {

                calendar.get(
                    Calendar.YEAR
                )
            }

        val week =
            calendar.get(
                Calendar.WEEK_OF_YEAR
            )

        return "$weekYear-$week"
    }

    // ============================================================
    // CONSTANTS
    // ============================================================

    companion object {

        private const val TAG =
            "NotificationRepository"

        // Collections

        private const val NOTIFICATIONS_COLLECTION =
            "notifications"

        private const val USERS_COLLECTION =
            "users"

        private const val LINKED_ACCOUNTS_COLLECTION =
            "linked_accounts"

        private const val ALLOWANCES_COLLECTION =
            "allowances"

        private const val EXPENSES_COLLECTION =
            "expenses"

        // Common fields

        private const val FIELD_USER_ID =
            "userId"

        private const val FIELD_TYPE =
            "type"

        private const val FIELD_IS_READ =
            "read"

        private const val FIELD_CREATED_AT =
            "createdAt"

        private const val FIELD_STUDENT_ID =
            "studentId"

        private const val FIELD_PROVIDER_ID =
            "providerId"

        // Allowance fields

        private const val FIELD_CYCLE_START_DATE =
            "cycleStartDate"

        private const val FIELD_CYCLE_END_DATE =
            "cycleEndDate"

        private const val FIELD_ALLOWANCE_AMOUNT =
            "allowanceAmount"

        private const val FIELD_REMAINING_ALLOWANCE =
            "remainingAllowance"

        // Expense fields

        private const val FIELD_EXPENSE_DATE =
            "expenseDate"

        // Roles

        private const val ROLE_STUDENT =
            "Student"

        private const val ROLE_PROVIDER =
            "Provider"

        // Limits

        private const val NOTIFICATION_LIMIT =
            50L

        private const val FIRESTORE_BATCH_LIMIT =
            450

        // Backend notification events

        private const val EVENT_ALLOWANCE_LOW =
            "ALLOWANCE_LOW"

        private const val EVENT_ALLOWANCE_DEPLETED =
            "ALLOWANCE_DEPLETED"

        private const val EVENT_ALLOWANCE_EXCEEDED =
            "ALLOWANCE_EXCEEDED"

        private const val EVENT_UNUSUAL_SPENDING =
            "UNUSUAL_SPENDING"

        private const val EVENT_FINANCIAL_RISK =
            "FINANCIAL_RISK"

        private const val EVENT_FORECAST_UPDATE =
            "FORECAST_UPDATE"

        private const val EVENT_ALLOWANCE_CYCLE_ENDED =
            "ALLOWANCE_CYCLE_ENDED"

        private const val EVENT_PROVIDER_ALLOWANCE_SET =
            "PROVIDER_ALLOWANCE_SET"

        private const val EVENT_PROVIDER_ALLOWANCE_ADDED =
            "PROVIDER_ALLOWANCE_ADDED"

        // Alert thresholds

        private const val LOW_ALLOWANCE_THRESHOLD_PERCENT =
            80.0

        private const val UNUSUAL_SPENDING_MULTIPLIER =
            1.5
    }
}
