package com.example.finora.data.repository

import android.util.Log
import com.example.finora.data.model.LinkRequest
import com.example.finora.data.model.LinkedAccount
import com.example.finora.data.model.MonitoringSummary
import com.example.finora.data.model.EssentialExpenseBreakdown
import com.example.finora.data.model.User
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale
import java.util.UUID
import com.example.finora.data.remote.LinkNotificationRequest
import com.example.finora.data.remote.RetrofitClient
import com.example.finora.data.remote.UnlinkAccountsRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class MonitoringRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val notificationRepository: NotificationRepository =
        NotificationRepository()
) {


    companion object {
        private const val SEARCH_TAG = "SEARCH_DEBUG"
        private const val LINK_TAG = "LINK_REQUEST_DEBUG"
        private const val APPROVAL_TAG = "LINK_APPROVAL_DEBUG"
        private const val MONITORING_TAG = "MONITORING_SUMMARY"
        private const val UNLINK_TAG = "UNLINK_ACCOUNT_DEBUG"
    }

    // =========================================================
    // SEARCH STUDENTS
    // =========================================================

    suspend fun searchStudents(name: String): Result<List<User>> {

        val normalizedQuery = name
            .trim()
            .replace("\\s+".toRegex(), " ")
            .lowercase(Locale.ROOT)

        Log.d(
            SEARCH_TAG,
            "Repository: raw='$name', normalized='$normalizedQuery'"
        )

        if (normalizedQuery.length < 2) {
            return Result.success(emptyList())
        }

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid

        if (currentUid.isNullOrBlank()) {
            return Result.failure(
                Exception("Unauthorized: No active session.")
            )
        }

        return try {

            val snapshot = firestore
                .collection("users")
                .whereEqualTo("role", "Student")
                .whereEqualTo("isSearchable", true)
                .orderBy("nameLowercase")
                .startAt(normalizedQuery)
                .endAt(normalizedQuery + "\uf8ff")
                .get()
                .await()

            val students = snapshot
                .toObjects(User::class.java)
                .filter { student ->
                    student.uid.isNotBlank() &&
                            student.uid != currentUid &&
                            student.name.isNotBlank() &&
                            student.nameLowercase.isNotBlank() &&
                            student.role.equals(
                                "Student",
                                ignoreCase = true
                            ) &&
                            student.isSearchable
                }
                .distinctBy { it.uid }

            Log.d(
                SEARCH_TAG,
                "Repository: Returning ${students.size} student(s)."
            )

            Result.success(students)

        } catch (e: Exception) {

            Log.e(
                SEARCH_TAG,
                "Student search failed: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }

    // =========================================================
    // SEND LINK REQUEST
    // =========================================================

    suspend fun sendLinkRequest(
        request: LinkRequest
    ): Result<Unit> {

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        val requestedStudentId = request.studentId.trim()

        if (request.providerId != currentUid) {
            return Result.failure(
                Exception(
                    "Unauthorized: Provider ID does not match the logged-in account."
                )
            )
        }

        if (requestedStudentId.isBlank()) {
            return Result.failure(
                Exception("Invalid student account.")
            )
        }

        if (currentUid == requestedStudentId) {
            return Result.failure(
                Exception(
                    "You cannot send a link request to yourself."
                )
            )
        }

        return try {

            // -------------------------------------------------
            // LOAD PROVIDER
            // -------------------------------------------------

            val providerDocument = firestore
                .collection("users")
                .document(currentUid)
                .get()
                .await()

            if (!providerDocument.exists()) {
                return Result.failure(
                    Exception("Provider account not found.")
                )
            }

            val provider = providerDocument
                .toObject(User::class.java)
                ?: return Result.failure(
                    Exception("Unable to read provider account.")
                )

            if (
                !provider.role.equals(
                    "Provider",
                    ignoreCase = true
                )
            ) {
                return Result.failure(
                    Exception(
                        "Only providers can send link requests."
                    )
                )
            }

            // -------------------------------------------------
            // LOAD STUDENT
            // -------------------------------------------------

            val studentDocument = firestore
                .collection("users")
                .document(requestedStudentId)
                .get()
                .await()

            if (!studentDocument.exists()) {
                return Result.failure(
                    Exception("Student account not found.")
                )
            }

            val student = studentDocument
                .toObject(User::class.java)
                ?: return Result.failure(
                    Exception("Unable to read student account.")
                )

            if (
                !student.role.equals(
                    "Student",
                    ignoreCase = true
                )
            ) {
                return Result.failure(
                    Exception(
                        "The selected account is not a student."
                    )
                )
            }

            val studentUid = student.uid
                .trim()
                .ifBlank {
                    studentDocument.id
                }

            if (studentUid == currentUid) {
                return Result.failure(
                    Exception(
                        "You cannot send a link request to yourself."
                    )
                )
            }

            val relationship = request
                .relationship
                .trim()
                .ifBlank {
                    "Provider"
                }

            val now = System.currentTimeMillis()

            val expiresAt =
                now + (3L * 24L * 60L * 60L * 1000L)

            // -------------------------------------------------
            // CHECK EXISTING LINK
            // -------------------------------------------------

            val existingLinkSnapshot = firestore
                .collection("linked_accounts")
                .whereEqualTo(
                    "providerId",
                    currentUid
                )
                .whereEqualTo(
                    "studentId",
                    studentUid
                )
                .limit(1)
                .get()
                .await()

            if (!existingLinkSnapshot.isEmpty) {
                return Result.failure(
                    Exception(
                        "You are already linked to this student."
                    )
                )
            }

            // -------------------------------------------------
            // CHECK EXISTING PENDING REQUEST
            // -------------------------------------------------

            val pendingSnapshot = firestore
                .collection("link_requests")
                .whereEqualTo(
                    "providerId",
                    currentUid
                )
                .whereEqualTo(
                    "studentId",
                    studentUid
                )
                .whereEqualTo(
                    "status",
                    "Pending"
                )
                .get()
                .await()

            val activePendingExists =
                pendingSnapshot.documents.any { document ->

                    val requestExpiresAt =
                        document.getLong("expiresAt")
                            ?: 0L

                    requestExpiresAt > now
                }

            if (activePendingExists) {
                return Result.failure(
                    Exception(
                        "A pending request already exists for this student."
                    )
                )
            }

            // -------------------------------------------------
            // CREATE REQUEST
            // -------------------------------------------------

            val requestReference = firestore
                .collection("link_requests")
                .document()

            val finalRequest = LinkRequest(
                requestId = requestReference.id,
                providerId = currentUid,
                providerName = provider.name
                    .trim()
                    .ifBlank {
                        "Provider"
                    },
                studentId = studentUid,
                studentName = student.name
                    .trim()
                    .ifBlank {
                        "Student"
                    },
                relationship = relationship,
                status = "Pending",
                createdAt = now,
                expiresAt = expiresAt,
                updatedAt = now
            )

            Log.d(
                LINK_TAG,
                """
                Creating link request:
                authUid=$currentUid
                requestId=${finalRequest.requestId}
                providerId=${finalRequest.providerId}
                studentId=${finalRequest.studentId}
                relationship=${finalRequest.relationship}
                status=${finalRequest.status}
                """.trimIndent()
            )

            requestReference
                .set(finalRequest)
                .await()

            Log.d(
                LINK_TAG,
                "Link request saved successfully."
            )

            // -------------------------------------------------
            // LINK REQUEST NOTIFICATION
            //
            // Backend verifies requestId, authenticated Provider,
            // actual Student recipient, and request status.
            // Notification failure must NOT cancel the request.
            // -------------------------------------------------

            sendLinkNotificationSafely(
                requestId = finalRequest.requestId,
                eventType = "LINK_REQUEST",
                logTag = LINK_TAG
            )

            Result.success(Unit)

        } catch (e: Exception) {

            Log.e(
                LINK_TAG,
                "Failed to send link request: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }

    // =========================================================
    // STUDENT PENDING REQUESTS
    // =========================================================

    suspend fun getPendingRequestsForStudent(
        studentId: String
    ): Result<List<LinkRequest>> {

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        if (currentUid != studentId) {
            return Result.failure(
                Exception(
                    "Access denied: You can only view your own requests."
                )
            )
        }

        return try {

            val now = System.currentTimeMillis()

            val result = firestore
                .collection("link_requests")
                .whereEqualTo(
                    "studentId",
                    studentId
                )
                .whereEqualTo(
                    "status",
                    "Pending"
                )
                .whereGreaterThan(
                    "expiresAt",
                    now
                )
                .orderBy(
                    "expiresAt",
                    Query.Direction.DESCENDING
                )
                .orderBy(
                    "createdAt",
                    Query.Direction.DESCENDING
                )
                .get()
                .await()

            Result.success(
                result.toObjects(
                    LinkRequest::class.java
                )
            )

        } catch (e: Exception) {

            Log.e(
                LINK_TAG,
                "Error fetching student pending requests: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }

    // =========================================================
    // PROVIDER PENDING REQUESTS
    // =========================================================

    suspend fun getPendingRequestsForProvider(
        providerId: String
    ): Result<List<LinkRequest>> {

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        if (currentUid != providerId) {
            return Result.failure(
                Exception(
                    "Access denied: You can only view your own requests."
                )
            )
        }

        return try {

            val now = System.currentTimeMillis()

            val result = firestore
                .collection("link_requests")
                .whereEqualTo(
                    "providerId",
                    providerId
                )
                .whereEqualTo(
                    "status",
                    "Pending"
                )
                .whereGreaterThan(
                    "expiresAt",
                    now
                )
                .orderBy(
                    "expiresAt",
                    Query.Direction.DESCENDING
                )
                .orderBy(
                    "createdAt",
                    Query.Direction.DESCENDING
                )
                .get()
                .await()

            Result.success(
                result.toObjects(
                    LinkRequest::class.java
                )
            )

        } catch (e: Exception) {

            Log.e(
                LINK_TAG,
                "Error fetching provider pending requests: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }

    // =========================================================
    // UPDATE REQUEST STATUS
    // =========================================================

    suspend fun updateRequestStatus(
        requestId: String,
        status: String
    ): Result<Unit> {

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        if (requestId.isBlank()) {
            return Result.failure(
                Exception("Invalid request ID.")
            )
        }

        val finalStatus = when (
            status.trim().lowercase(Locale.ROOT)
        ) {

            "approved",
            "accepted" -> "Approved"

            "declined",
            "rejected" -> "Declined"

            "cancelled",
            "canceled" -> "Cancelled"

            "expired" -> "Expired"

            else -> {
                return Result.failure(
                    Exception("Invalid status: $status")
                )
            }
        }

        return try {

            val transactionResult =
                firestore.runTransaction { transaction ->

                    val now =
                        System.currentTimeMillis()

                    val requestRef = firestore
                        .collection("link_requests")
                        .document(requestId)

                    /*
                     * Transaction reads must happen before
                     * transaction writes.
                     */
                    val requestDoc =
                        transaction.get(requestRef)

                    if (!requestDoc.exists()) {
                        throw Exception(
                            "Link request not found."
                        )
                    }

                    val linkRequest = requestDoc
                        .toObject(LinkRequest::class.java)
                        ?: throw Exception(
                            "Unable to read link request."
                        )

                    if (
                        !linkRequest.status.equals(
                            "Pending",
                            ignoreCase = true
                        )
                    ) {
                        throw Exception(
                            "This request is already ${linkRequest.status}."
                        )
                    }

                    if (
                        linkRequest.providerId.isBlank() ||
                        linkRequest.studentId.isBlank()
                    ) {
                        throw Exception(
                            "Invalid link request data."
                        )
                    }

                    // -----------------------------------------
                    // AUTHORIZATION
                    // -----------------------------------------

                    when (finalStatus) {

                        "Approved",
                        "Declined" -> {

                            if (
                                currentUid !=
                                linkRequest.studentId
                            ) {
                                throw Exception(
                                    "Unauthorized: Only the requested student can approve or decline."
                                )
                            }
                        }

                        "Cancelled" -> {

                            if (
                                currentUid !=
                                linkRequest.providerId
                            ) {
                                throw Exception(
                                    "Unauthorized: Only the requesting provider can cancel."
                                )
                            }
                        }

                        "Expired" -> {

                            if (
                                currentUid !=
                                linkRequest.providerId &&
                                currentUid !=
                                linkRequest.studentId
                            ) {
                                throw Exception(
                                    "Unauthorized: You cannot expire this request."
                                )
                            }
                        }
                    }

                    val isExpired =
                        linkRequest.expiresAt > 0L &&
                                now >= linkRequest.expiresAt

                    if (
                        isExpired &&
                        finalStatus in listOf(
                            "Approved",
                            "Declined"
                        )
                    ) {

                        transaction.update(
                            requestRef,
                            mapOf(
                                "status" to "Expired",
                                "updatedAt" to now
                            )
                        )

                        return@runTransaction "EXPIRED_ACTION"
                    }

                    if (
                        finalStatus == "Expired" &&
                        !isExpired
                    ) {
                        throw Exception(
                            "This request has not reached its expiration time."
                        )
                    }

                    // -----------------------------------------
                    // UPDATE REQUEST
                    // -----------------------------------------

                    transaction.update(
                        requestRef,
                        mapOf(
                            "status" to finalStatus,
                            "updatedAt" to now
                        )
                    )

                    // -----------------------------------------
                    // APPROVED -> CREATE LINK
                    // -----------------------------------------

                    if (finalStatus == "Approved") {

                        /*
                         * IMPORTANT:
                         * Keep this exact document ID format:
                         *
                         * providerId_studentId
                         *
                         * Firestore rules depend on it.
                         */
                        val linkedAccountRef = firestore
                            .collection("linked_accounts")
                            .document(
                                "${linkRequest.providerId}_${linkRequest.studentId}"
                            )

                        val linkedAccount =
                            LinkedAccount(
                                providerId =
                                    linkRequest.providerId,
                                providerName =
                                    linkRequest.providerName.trim(),
                                studentId =
                                    linkRequest.studentId,
                                studentName =
                                    linkRequest.studentName.trim(),
                                relationship =
                                    linkRequest.relationship
                            )

                        transaction.set(
                            linkedAccountRef,
                            linkedAccount
                        )
                    }

                    "SUCCESS"
                }.await()

            if (
                transactionResult ==
                "EXPIRED_ACTION"
            ) {

                // The transaction already marked the request
                // Expired. Complete the notification delivery even
                // if the caller's UI coroutine is being cancelled.
                sendLinkNotificationSafely(
                    requestId = requestId,
                    eventType = "LINK_EXPIRED",
                    logTag = APPROVAL_TAG
                )

                Result.failure(
                    Exception(
                        "This request has expired and cannot be processed."
                    )
                )

            } else {

                Log.d(
                    APPROVAL_TAG,
                    "Request $requestId updated to $finalStatus."
                )

                // -----------------------------------------
                // BACKEND LINK NOTIFICATION
                // -----------------------------------------

                if (
                    finalStatus == "Approved" ||
                    finalStatus == "Declined" ||
                    finalStatus == "Expired"
                ) {

                    val eventType =
                        when (finalStatus) {

                            "Approved" ->
                                "LINK_APPROVED"

                            "Declined" ->
                                "LINK_DECLINED"

                            else ->
                                "LINK_EXPIRED"
                        }

                    sendLinkNotificationSafely(
                        requestId = requestId,
                        eventType = eventType,
                        logTag = APPROVAL_TAG
                    )
                }

                Result.success(Unit)
            }

        } catch (e: Exception) {

            Log.e(
                APPROVAL_TAG,
                "Failed to update request $requestId: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }

    // =========================================================
    // GET LINKED STUDENTS
    // =========================================================

    suspend fun getLinkedStudents(
        providerId: String
    ): Result<List<LinkedAccount>> {

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        if (currentUid != providerId) {
            return Result.failure(
                Exception(
                    "Access denied: You can only view your own linked accounts."
                )
            )
        }

        return try {

            val result = firestore
                .collection("linked_accounts")
                .whereEqualTo(
                    "providerId",
                    providerId
                )
                .get()
                .await()

            Result.success(
                result.toObjects(
                    LinkedAccount::class.java
                )
            )

        } catch (e: Exception) {

            Log.e(
                LINK_TAG,
                "Failed to load linked students: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }

    // =========================================================
    // GET LINKED PROVIDERS
    // =========================================================

    suspend fun getLinkedProviders(
        studentId: String
    ): Result<List<LinkedAccount>> {

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        if (currentUid != studentId) {
            return Result.failure(
                Exception(
                    "Access denied: You can only view your own linked accounts."
                )
            )
        }

        return try {

            val result = firestore
                .collection("linked_accounts")
                .whereEqualTo(
                    "studentId",
                    studentId
                )
                .get()
                .await()

            Result.success(
                result.toObjects(
                    LinkedAccount::class.java
                )
            )

        } catch (e: Exception) {

            Log.e(
                LINK_TAG,
                "Failed to load linked providers: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }

    // =========================================================
    // UNLINK ACCOUNT
    // =========================================================

    suspend fun unlinkAccount(
        providerId: String,
        studentId: String
    ): Result<Unit> {

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        if (
            providerId.isBlank() ||
            studentId.isBlank()
        ) {

            return Result.failure(
                Exception(
                    "Invalid provider or student ID."
                )
            )
        }

        if (
            currentUid != providerId &&
            currentUid != studentId
        ) {

            return Result.failure(
                Exception(
                    "Unauthorized: You cannot unlink these accounts."
                )
            )
        }

        return try {

            val response =
                RetrofitClient.apiService
                    .unlinkAccounts(
                        UnlinkAccountsRequest(
                            providerId = providerId,
                            studentId = studentId
                        )
                    )

            if (response.isSuccessful) {

                Log.d(
                    UNLINK_TAG,
                    "Successfully unlinked provider=$providerId " +
                            "student=$studentId"
                )

                Result.success(Unit)

            } else {

                val errorMessage =
                    response.errorBody()
                        ?.string()
                        ?.takeIf {
                            it.isNotBlank()
                        }
                        ?: "Failed to unlink accounts."

                Log.e(
                    UNLINK_TAG,
                    "Unlink failed. HTTP ${response.code()}: " +
                            errorMessage
                )

                Result.failure(
                    Exception(
                        errorMessage
                    )
                )
            }

        } catch (e: Exception) {

            Log.e(
                UNLINK_TAG,
                "Failed to unlink: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }

    // =========================================================
    // GET USER
    // =========================================================

    suspend fun getUserById(
        uid: String
    ): User? {

        return try {

            firestore
                .collection("users")
                .document(uid)
                .get()
                .await()
                .toObject(User::class.java)

        } catch (e: Exception) {

            Log.e(
                "MonitoringRepository",
                "Error fetching user $uid: ${e.message}",
                e
            )

            null
        }
    }

    // =========================================================
    // PROVIDER SET STUDENT ALLOWANCE
    // =========================================================

    /**
     * A linked Provider may assign the Student's TOTAL allowance
     * and allowance cycle.
     *
     * The Provider does NOT choose Essential / Non-Essential.
     * Those remain zero until the Student configures them.
     *
     * SECURITY:
     * - authenticated account must be a Provider
     * - Provider and Student must have an active linked_accounts
     *   document
     * - selected account must be a Student
     *
     * IMPORTANT:
     * This method creates a new Provider-assigned cycle only when
     * there is no active allowance cycle. It intentionally does not
     * overwrite an active Student/Provider allowance.
     */
    suspend fun setStudentAllowanceByProvider(
        studentId: String,
        amount: Double,
        cycle: String
    ): Result<Unit> {

        val providerId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?: return Result.failure(
                    Exception(
                        "Unauthorized: No active Provider session."
                    )
                )

        if (studentId.isBlank()) {
            return Result.failure(
                Exception("Invalid student account.")
            )
        }

        if (
            !amount.isFinite() ||
            amount <= 0.0
        ) {
            return Result.failure(
                Exception(
                    "Allowance amount must be greater than zero."
                )
            )
        }

        val normalizedCycle =
            when {

                cycle.equals(
                    "Weekly",
                    ignoreCase = true
                ) ->
                    "Weekly"

                cycle.equals(
                    "Monthly",
                    ignoreCase = true
                ) ->
                    "Monthly"

                else ->
                    return Result.failure(
                        Exception(
                            "Allowance cycle must be Weekly or Monthly."
                        )
                    )
            }

        return try {

            // -------------------------------------------------
            // VERIFY PROVIDER
            // -------------------------------------------------

            val provider =
                getUserById(
                    providerId
                )
                    ?: return Result.failure(
                        Exception(
                            "Provider account not found."
                        )
                    )

            if (
                !provider.role.equals(
                    "Provider",
                    ignoreCase = true
                )
            ) {
                return Result.failure(
                    Exception(
                        "Only Providers can assign a Student allowance."
                    )
                )
            }

            // -------------------------------------------------
            // VERIFY STUDENT
            // -------------------------------------------------

            val student =
                getUserById(
                    studentId
                )
                    ?: return Result.failure(
                        Exception(
                            "Student account not found."
                        )
                    )

            if (
                !student.role.equals(
                    "Student",
                    ignoreCase = true
                )
            ) {
                return Result.failure(
                    Exception(
                        "The selected account is not a Student."
                    )
                )
            }

            // -------------------------------------------------
            // VERIFY ACTIVE LINK
            // -------------------------------------------------

            val linkedAccountId =
                "${providerId}_$studentId"

            val linkedAccount =
                firestore
                    .collection(
                        "linked_accounts"
                    )
                    .document(
                        linkedAccountId
                    )
                    .get()
                    .await()

            if (!linkedAccount.exists()) {
                return Result.failure(
                    Exception(
                        "You must be linked to this Student before setting an allowance."
                    )
                )
            }

            // -------------------------------------------------
            // CHECK EXISTING ACTIVE CYCLE
            // -------------------------------------------------

            val allowanceRef =
                firestore
                    .collection(
                        "allowances"
                    )
                    .document(
                        studentId
                    )

            val existing =
                allowanceRef
                    .get()
                    .await()

            val now =
                System.currentTimeMillis()

            if (existing.exists()) {

                val existingStart =
                    existing.getLong(
                        "cycleStartDate"
                    ) ?: 0L

                val existingEnd =
                    existing.getLong(
                        "cycleEndDate"
                    ) ?: 0L

                val hasActiveCycle =
                    existingStart > 0L &&
                            existingEnd > existingStart &&
                            now in existingStart..existingEnd

                if (hasActiveCycle) {

                    return Result.failure(
                        Exception(
                            "This Student already has an active allowance cycle. " +
                                    "Wait for the current cycle to end before assigning a new one."
                        )
                    )
                }
            }

            // -------------------------------------------------
            // NEW CYCLE DATES
            // -------------------------------------------------

            val cycleStartDate =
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

            val cycleEndDate =
                Calendar
                    .getInstance()
                    .apply {

                        timeInMillis =
                            cycleStartDate

                        when (normalizedCycle) {

                            "Weekly" ->
                                add(
                                    Calendar.DAY_OF_YEAR,
                                    7
                                )

                            "Monthly" ->
                                add(
                                    Calendar.MONTH,
                                    1
                                )
                        }

                        add(
                            Calendar.MILLISECOND,
                            -1
                        )
                    }
                    .timeInMillis

            // -------------------------------------------------
            // PROVIDER-ASSIGNED ALLOWANCE
            // -------------------------------------------------
            //
            // Student will configure category allocation later.
            // -------------------------------------------------

            val cycleId =
                UUID.randomUUID()
                    .toString()

            val data =
                mapOf(

                    "cycleId" to
                            cycleId,

                    "userId" to
                            studentId,

                    "allowanceAmount" to
                            amount,

                    "remainingAllowance" to
                            amount,

                    "allowanceCycle" to
                            normalizedCycle,

                    "cycleStartDate" to
                            cycleStartDate,

                    "cycleEndDate" to
                            cycleEndDate,

                    "setBy" to
                            "Provider",

                    "setByUserId" to
                            providerId,

                    "categoryAllocationConfigured" to
                            false,

                    "essentialBudget" to
                            0.0,

                    "nonEssentialBudget" to
                            0.0,

                    "allocationMethod" to
                            "Amount",

                    "createdAt" to
                            Timestamp(
                                Date(now)
                            ),

                    "updatedAt" to
                            Timestamp(
                                Date(now)
                            )
                )

            /*
             * IMPORTANT:
             *
             * Do NOT let the Provider archive or rewrite the Student's
             * previous allowance snapshot here.
             *
             * A previous cycle may have been created by the Student or may
             * already contain Student-configured category budgets. Writing
             * that old snapshot from a Provider account can be rejected by
             * Firestore security rules because it is not a valid NEW
             * Provider-assigned allowance payload.
             *
             * Historical cycles are preserved by the allowance lifecycle
             * that originally created/updated them. This method is only
             * responsible for creating the NEW Provider-assigned cycle.
             */

            val newHistoryRef =
                allowanceRef
                    .collection(
                        "cycles"
                    )
                    .document(
                        cycleId
                    )

            firestore
                .runBatch { batch ->

                    batch.set(
                        allowanceRef,
                        data
                    )

                    batch.set(
                        newHistoryRef,
                        data
                    )
                }
                .await()

            Log.d(
                MONITORING_TAG,
                "Provider assigned NEW allowance cycle. " +
                        "providerId=$providerId, " +
                        "studentId=$studentId, " +
                        "cycleId=$cycleId, " +
                        "amount=$amount, " +
                        "cycle=$normalizedCycle"
            )

            notificationRepository
                .notifyProviderAllowanceSet(
                    studentId
                )
                .onFailure { notificationError ->

                    Log.e(
                        MONITORING_TAG,
                        "New allowance saved, but Student notification failed.",
                        notificationError
                    )
                }

            Result.success(Unit)

        } catch (e: Exception) {

            Log.e(
                MONITORING_TAG,
                "Failed to assign Student allowance: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }


    // =========================================================
    // PROVIDER ADD / TOP-UP ACTIVE STUDENT ALLOWANCE
    // =========================================================

    /**
     * Adds funds to an EXISTING ACTIVE allowance cycle.
     *
     * The cycle start/end dates do not change and no new cycle is
     * created. The added amount increases both:
     *
     * - allowanceAmount
     * - remainingAllowance
     *
     * The Student's existing Essential / Non-Essential budgets are
     * preserved. Only the newly added amount remains pending allocation.
     */
    suspend fun addStudentAllowanceByProvider(
        studentId: String,
        additionalAmount: Double
    ): Result<Unit> {

        val providerId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?: return Result.failure(
                    Exception(
                        "Unauthorized: No active Provider session."
                    )
                )

        if (studentId.isBlank()) {
            return Result.failure(
                Exception(
                    "Invalid student account."
                )
            )
        }

        if (
            !additionalAmount.isFinite() ||
            additionalAmount <= 0.0
        ) {
            return Result.failure(
                Exception(
                    "Additional allowance must be greater than zero."
                )
            )
        }

        return try {

            // -------------------------------------------------
            // VERIFY PROVIDER
            // -------------------------------------------------

            val provider =
                getUserById(
                    providerId
                )
                    ?: return Result.failure(
                        Exception(
                            "Provider account not found."
                        )
                    )

            if (
                !provider.role.equals(
                    "Provider",
                    ignoreCase = true
                )
            ) {
                return Result.failure(
                    Exception(
                        "Only Providers can add to a Student allowance."
                    )
                )
            }

            // -------------------------------------------------
            // VERIFY STUDENT
            // -------------------------------------------------

            val student =
                getUserById(
                    studentId
                )
                    ?: return Result.failure(
                        Exception(
                            "Student account not found."
                        )
                    )

            if (
                !student.role.equals(
                    "Student",
                    ignoreCase = true
                )
            ) {
                return Result.failure(
                    Exception(
                        "The selected account is not a Student."
                    )
                )
            }

            // -------------------------------------------------
            // VERIFY ACTIVE LINK
            // -------------------------------------------------

            val linkedAccountId =
                "${providerId}_$studentId"

            val linkedAccount =
                firestore
                    .collection(
                        "linked_accounts"
                    )
                    .document(
                        linkedAccountId
                    )
                    .get()
                    .await()

            if (!linkedAccount.exists()) {
                return Result.failure(
                    Exception(
                        "You must be linked to this Student before adding an allowance."
                    )
                )
            }

            val allowanceRef =
                firestore
                    .collection(
                        "allowances"
                    )
                    .document(
                        studentId
                    )

            val now =
                System.currentTimeMillis()

            /*
             * Transaction prevents two rapid top-ups from reading the
             * same old balance and accidentally overwriting each other.
             */
            firestore
                .runTransaction { transaction ->

                    val current =
                        transaction.get(
                            allowanceRef
                        )

                    if (!current.exists()) {
                        throw Exception(
                            "This Student has no active allowance cycle. Set a new allowance first."
                        )
                    }

                    val cycleStart =
                        current.getLong(
                            "cycleStartDate"
                        ) ?: 0L

                    val cycleEnd =
                        current.getLong(
                            "cycleEndDate"
                        ) ?: 0L

                    val hasActiveCycle =
                        cycleStart > 0L &&
                                cycleEnd > cycleStart &&
                                now in cycleStart..cycleEnd

                    if (!hasActiveCycle) {
                        throw Exception(
                            "The Student's previous allowance cycle has ended. Set a new allowance cycle instead."
                        )
                    }

                    val currentAmount =
                        current.getDouble(
                            "allowanceAmount"
                        )
                            ?: 0.0

                    val currentRemaining =
                        current.getDouble(
                            "remainingAllowance"
                        )
                            ?: currentAmount

                    val newAmount =
                        currentAmount +
                                additionalAmount

                    val newRemaining =
                        currentRemaining +
                                additionalAmount

                    val currentCycle =
                        current.getString(
                            "allowanceCycle"
                        )
                            ?.takeIf {
                                it.isNotBlank()
                            }
                            ?: throw Exception(
                                "The active allowance cycle is invalid."
                            )

                    val createdAtMillis =
                        current.getTimestamp(
                            "createdAt"
                        )
                            ?.toDate()
                            ?.time
                            ?: cycleStart

                    val cycleId =
                        current.getString(
                            "cycleId"
                        )
                            ?.trim()
                            ?.takeIf {
                                it.isNotBlank()
                            }
                            ?: "legacy_${studentId}_${cycleStart}_${createdAtMillis}"

                    /*
                     * Preserve the Student's existing category budgets.
                     *
                     * A Provider top-up adds NEW money to the same active
                     * cycle. The already allocated amount must not be erased.
                     *
                     * The difference:
                     *
                     *   newAmount - (essentialBudget + nonEssentialBudget)
                     *
                     * becomes the amount the Student still needs to allocate.
                     */
                    val currentEssentialBudget =
                        current.getDouble(
                            "essentialBudget"
                        )
                            ?.coerceAtLeast(
                                0.0
                            )
                            ?: 0.0

                    val currentNonEssentialBudget =
                        current.getDouble(
                            "nonEssentialBudget"
                        )
                            ?.coerceAtLeast(
                                0.0
                            )
                            ?: 0.0

                    val currentAllocationMethod =
                        current.getString(
                            "allocationMethod"
                        )
                            ?.takeIf {
                                it.isNotBlank()
                            }
                            ?: "Amount"

                    val updatedData =
                        mutableMapOf<String, Any>(
                            "cycleId" to
                                    cycleId,
                            "userId" to
                                    studentId,
                            "allowanceAmount" to
                                    newAmount,
                            "remainingAllowance" to
                                    newRemaining,
                            "allowanceCycle" to
                                    currentCycle,
                            "cycleStartDate" to
                                    cycleStart,
                            "cycleEndDate" to
                                    cycleEnd,
                            "setBy" to
                                    "Provider",
                            "setByUserId" to
                                    providerId,

                            /*
                             * False means there is now an unallocated
                             * Provider-added amount waiting for the Student.
                             */
                            "categoryAllocationConfigured" to
                                    false,

                            /*
                             * KEEP old category budgets.
                             * StudentHomeActivity will allocate only the
                             * newly added/unallocated difference.
                             */
                            "essentialBudget" to
                                    currentEssentialBudget,
                            "nonEssentialBudget" to
                                    currentNonEssentialBudget,
                            "allocationMethod" to
                                    currentAllocationMethod,

                            "createdAt" to
                                    Timestamp(
                                        Date(
                                            createdAtMillis
                                        )
                                    ),
                            "updatedAt" to
                                    Timestamp(
                                        Date(
                                            now
                                        )
                                    )
                        )

                    val historyRef =
                        allowanceRef
                            .collection(
                                "cycles"
                            )
                            .document(
                                cycleId
                            )

                    /*
                     * Same cycle: update both the current snapshot and its
                     * history document. Do NOT create another cycle.
                     */
                    transaction.set(
                        allowanceRef,
                        updatedData
                    )

                    transaction.set(
                        historyRef,
                        updatedData
                    )

                    Unit
                }
                .await()

            Log.d(
                MONITORING_TAG,
                "Provider added allowance. " +
                        "providerId=$providerId, " +
                        "studentId=$studentId, " +
                        "additionalAmount=$additionalAmount"
            )

            notificationRepository
                .notifyProviderAllowanceAdded(
                    studentId
                )
                .onFailure { notificationError ->

                    Log.e(
                        MONITORING_TAG,
                        "Allowance top-up saved, but Student notification failed.",
                        notificationError
                    )
                }

            Result.success(
                Unit
            )

        } catch (e: Exception) {

            Log.e(
                MONITORING_TAG,
                "Failed to add Student allowance: ${e.message}",
                e
            )

            Result.failure(
                e
            )
        }
    }


    // =========================================================
    // STUDENT MONITORING SUMMARY
    // =========================================================

    suspend fun getStudentMonitoringSummary(
        studentId: String
    ): Result<com.example.finora.data.model.MonitoringSummary> {

        val currentUid = FirebaseAuth
            .getInstance()
            .currentUser
            ?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        if (studentId.isBlank()) {
            return Result.failure(
                Exception("Invalid student ID.")
            )
        }

        if (currentUid == studentId) {
            return Result.failure(
                Exception(
                    "Providers cannot monitor their own account through Student Monitoring."
                )
            )
        }

        return try {

            // =====================================================
            // VALIDATE PROVIDER
            // =====================================================

            val currentUser =
                getUserById(currentUid)
                    ?: return Result.failure(
                        Exception(
                            "Unauthorized: Provider account not found."
                        )
                    )

            if (
                !currentUser.role.equals(
                    "Provider",
                    ignoreCase = true
                )
            ) {
                return Result.failure(
                    Exception(
                        "Unauthorized: Only providers can access student monitoring summaries."
                    )
                )
            }


            // =====================================================
            // VERIFY ACTIVE LINK
            // =====================================================

            val linkedAccountId =
                "${currentUid}_$studentId"

            val linkedAccountDocument =
                firestore
                    .collection("linked_accounts")
                    .document(linkedAccountId)
                    .get()
                    .await()

            if (!linkedAccountDocument.exists()) {
                return Result.failure(
                    Exception(
                        "Unauthorized: You are not linked to this student."
                    )
                )
            }


            // =====================================================
            // LOAD STUDENT
            // =====================================================

            val student =
                getUserById(studentId)
                    ?: return Result.failure(
                        Exception(
                            "Student account not found."
                        )
                    )

            if (
                !student.role.equals(
                    "Student",
                    ignoreCase = true
                )
            ) {
                return Result.failure(
                    Exception(
                        "The selected account is not a student."
                    )
                )
            }


            // =====================================================
            // CURRENT ALLOWANCE
            // =====================================================

            val allowanceSnapshot =
                firestore
                    .collection("allowances")
                    .document(studentId)
                    .get()
                    .await()

            val allowanceExists =
                allowanceSnapshot.exists()

            val allowanceAmount =
                if (allowanceExists) {
                    allowanceSnapshot
                        .getDouble("allowanceAmount")
                        ?: student.allowance
                } else {
                    student.allowance
                }.coerceAtLeast(0.0)


            // =====================================================
            // CATEGORY BUDGET ALLOCATION
            // =====================================================

            val essentialBudget =
                if (allowanceExists) {
                    allowanceSnapshot
                        .getDouble("essentialBudget")
                        ?: 0.0
                } else {
                    0.0
                }.coerceAtLeast(0.0)

            val nonEssentialBudget =
                if (allowanceExists) {
                    allowanceSnapshot
                        .getDouble("nonEssentialBudget")
                        ?: 0.0
                } else {
                    0.0
                }.coerceAtLeast(0.0)


            val allowanceCycle =
                if (allowanceExists) {
                    allowanceSnapshot
                        .getString("allowanceCycle")
                        .orEmpty()
                } else {
                    ""
                }


            val allowanceSetBy =
                if (allowanceExists) {
                    allowanceSnapshot
                        .getString("setBy")
                        ?.takeIf {
                            it.isNotBlank()
                        }
                        ?: "Student"
                } else {
                    "Student"
                }


            val allowanceSetByUserId =
                if (allowanceExists) {
                    allowanceSnapshot
                        .getString("setByUserId")
                        ?.takeIf {
                            it.isNotBlank()
                        }
                        ?: studentId
                } else {
                    studentId
                }


            val categoryAllocationConfigured =
                if (allowanceExists) {

                    allowanceSnapshot
                        .getBoolean(
                            "categoryAllocationConfigured"
                        )
                        ?: (
                                allowanceAmount > 0.0 &&
                                        kotlin.math.abs(
                                            essentialBudget +
                                                    nonEssentialBudget -
                                                    allowanceAmount
                                        ) <= 0.01
                                )

                } else {
                    false
                }


            // =====================================================
            // CURRENT ALLOWANCE CYCLE
            // =====================================================

            val cycleStart =
                if (allowanceExists) {
                    allowanceSnapshot
                        .getLong("cycleStartDate")
                        ?: 0L
                } else {
                    0L
                }

            val cycleEnd =
                if (allowanceExists) {
                    allowanceSnapshot
                        .getLong("cycleEndDate")
                        ?: 0L
                } else {
                    0L
                }

            val hasValidCycle =
                allowanceExists &&
                        cycleStart > 0L &&
                        cycleEnd > cycleStart


            // =====================================================
            // CURRENT CYCLE EXPENSES
            // =====================================================

            val cycleExpenses =
                if (hasValidCycle) {

                    val expensesSnapshot =
                        firestore
                            .collection("expenses")
                            .whereEqualTo(
                                "userId",
                                studentId
                            )
                            .whereGreaterThanOrEqualTo(
                                "expenseDate",
                                Timestamp(
                                    Date(cycleStart)
                                )
                            )
                            .whereLessThanOrEqualTo(
                                "expenseDate",
                                Timestamp(
                                    Date(cycleEnd)
                                )
                            )
                            .get()
                            .await()

                    expensesSnapshot.toObjects(
                        com.example.finora.data.model.Expense::class.java
                    )

                } else {
                    emptyList()
                }


            // =====================================================
            // CATEGORY TOTALS
            // =====================================================

            val totalEssential =
                cycleExpenses
                    .filter {
                        it.category.equals(
                            "Essential",
                            ignoreCase = true
                        )
                    }
                    .sumOf {
                        it.amount
                    }
                    .coerceAtLeast(0.0)

            val totalNonEssential =
                cycleExpenses
                    .filter {
                        it.category.equals(
                            "Non-Essential",
                            ignoreCase = true
                        ) ||
                                it.category.equals(
                                    "Non Essential",
                                    ignoreCase = true
                                ) ||
                                it.category.equals(
                                    "NonEssential",
                                    ignoreCase = true
                                )
                    }
                    .sumOf {
                        it.amount
                    }
                    .coerceAtLeast(0.0)

            val totalSpent =
                cycleExpenses
                    .sumOf {
                        it.amount
                    }
                    .coerceAtLeast(0.0)


            // =====================================================
            // ESSENTIAL PURCHASE BREAKDOWN
            // =====================================================
            //
            // Provider may inspect Essential purchases only.
            // Non-Essential remains summary-only.
            // =====================================================

            val essentialExpenseBreakdown =
                cycleExpenses
                    .filter {
                        it.category.equals(
                            "Essential",
                            ignoreCase = true
                        )
                    }
                    .sortedByDescending {
                        it.expenseDate
                            .toDate()
                            .time
                    }
                    .map { expense ->

                        EssentialExpenseBreakdown(

                            expenseId =
                                expense.expenseId,

                            productName =
                                expense.productName,

                            subcategory =
                                expense.subcategory,

                            amount =
                                expense.amount,

                            note =
                                expense.note,

                            expenseDate =
                                expense.expenseDate
                                    .toDate()
                                    .time
                        )
                    }


            // =====================================================
            // OVERALL ALLOWANCE UTILIZATION
            // =====================================================

            val remainingAllowance =
                (allowanceAmount - totalSpent)
                    .coerceAtLeast(0.0)

            val usedPercentage =
                if (allowanceAmount > 0.0) {
                    (totalSpent / allowanceAmount) * 100.0
                } else {
                    0.0
                }


            // =====================================================
            // CATEGORY UTILIZATION
            // =====================================================

            val essentialUtilizationPercentage =
                if (essentialBudget > 0.0) {
                    (totalEssential / essentialBudget) * 100.0
                } else {
                    0.0
                }

            val nonEssentialUtilizationPercentage =
                if (nonEssentialBudget > 0.0) {
                    (totalNonEssential / nonEssentialBudget) * 100.0
                } else {
                    0.0
                }


            // =====================================================
            // CATEGORY BUDGET STATUS
            //
            // < 80%   = Within Budget
            // 80-99%  = Approaching Limit
            // >= 100% = Budget Exceeded
            // =====================================================

            fun getBudgetStatus(
                budget: Double,
                utilization: Double
            ): String {

                if (budget <= 0.0) {
                    return "Not Set"
                }

                return when {
                    utilization >= 100.0 ->
                        "Budget Exceeded"

                    utilization >= 80.0 ->
                        "Approaching Limit"

                    else ->
                        "Within Budget"
                }
            }

            val essentialBudgetStatus =
                getBudgetStatus(
                    essentialBudget,
                    essentialUtilizationPercentage
                )

            val nonEssentialBudgetStatus =
                getBudgetStatus(
                    nonEssentialBudget,
                    nonEssentialUtilizationPercentage
                )


            // =====================================================
            // TOP SPENDING AREA
            // =====================================================

            val topSpendingArea =
                when {

                    totalEssential == 0.0 &&
                            totalNonEssential == 0.0 ->
                        "No Spending Data"

                    totalEssential >=
                            totalNonEssential ->
                        "Essential"

                    else ->
                        "Non-Essential"
                }


            // =====================================================
            // TREND EXPENSES
            // =====================================================

            val twelveMonthsAgo =
                Calendar.getInstance().apply {

                    add(
                        Calendar.MONTH,
                        -12
                    )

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

                }.time

            val chartExpensesSnapshot =
                firestore
                    .collection("expenses")
                    .whereEqualTo(
                        "userId",
                        studentId
                    )
                    .whereGreaterThanOrEqualTo(
                        "expenseDate",
                        Timestamp(
                            twelveMonthsAgo
                        )
                    )
                    .get()
                    .await()

            val chartExpenses =
                chartExpensesSnapshot
                    .toObjects(
                        com.example.finora.data.model.Expense::class.java
                    )

            val now =
                System.currentTimeMillis()

            val oneDayMs =
                24L * 60L * 60L * 1000L

            val oneWeekMs =
                7L * oneDayMs

            val twoWeeksMs =
                14L * oneDayMs

            val thisWeekSpending =
                chartExpenses
                    .filter { expense ->

                        val expenseTime =
                            expense
                                .expenseDate
                                .toDate()
                                .time

                        expenseTime >
                                now - oneWeekMs &&
                                expenseTime <= now
                    }
                    .sumOf {
                        it.amount
                    }

            val lastWeekSpending =
                chartExpenses
                    .filter { expense ->

                        val expenseTime =
                            expense
                                .expenseDate
                                .toDate()
                                .time

                        expenseTime >
                                now - twoWeeksMs &&
                                expenseTime <=
                                now - oneWeekMs
                    }
                    .sumOf {
                        it.amount
                    }

            val spendingTrend =
                when {

                    lastWeekSpending <= 0.0 &&
                            thisWeekSpending > 0.0 ->
                        "Spending Increased"

                    lastWeekSpending <= 0.0 ->
                        "Stable Spending"

                    thisWeekSpending >
                            lastWeekSpending * 1.10 ->
                        "Spending Increased"

                    thisWeekSpending <
                            lastWeekSpending * 0.90 ->
                        "Spending Decreased"

                    else ->
                        "Stable Spending"
                }

            val weeklyTrend =
                calculateTrend(
                    chartExpenses,
                    "Weekly"
                )

            val monthlyTrend =
                calculateTrend(
                    chartExpenses,
                    "Monthly"
                )

            val yearlyTrend =
                calculateTrend(
                    chartExpenses,
                    "Yearly"
                )


            // =====================================================
            // STUDENT V8 FORECAST
            // =====================================================
            //
            // Provider Monitoring must follow the SAME forecast
            // availability rules as the Student's own Home screen.
            //
            // A saved Firestore forecast by itself is NOT enough.
            // It may belong to an older allowance cycle and must not
            // be shown as the current Student financial-risk result.
            //
            // Current Finora minimum forecast history:
            // - active allowance cycle
            // - at least 5 transactions in the current cycle
            // - at least 3 distinct expense days in the current cycle
            // - saved forecast generated during the current cycle
            // =====================================================

            val requiredForecastTransactions =
                5

            val requiredForecastExpenseDays =
                3

            val currentCycleTransactionCount =
                cycleExpenses.size

            val expenseDayFormatter =
                SimpleDateFormat(
                    "yyyy-MM-dd",
                    Locale.getDefault()
                )

            val currentCycleExpenseDayCount =
                cycleExpenses
                    .map { expense ->

                        expenseDayFormatter.format(
                            expense.expenseDate
                                .toDate()
                        )
                    }
                    .distinct()
                    .size

            val hasActiveCycle =
                hasValidCycle &&
                        now >= cycleStart &&
                        now <= cycleEnd

            val meetsForecastHistoryCriteria =
                currentCycleTransactionCount >=
                        requiredForecastTransactions &&
                        currentCycleExpenseDayCount >=
                        requiredForecastExpenseDays

            val forecastSnapshot =
                firestore
                    .collection("forecasts")
                    .document(studentId)
                    .get()
                    .await()

            val savedForecastExists =
                forecastSnapshot.exists()

            val savedForecastGeneratedAt =
                if (savedForecastExists) {

                    forecastSnapshot
                        .getLong(
                            "forecastGeneratedAt"
                        )
                        ?: 0L

                } else {

                    0L
                }

            /*
             * A forecast from a previous allowance cycle must never
             * be displayed as the Student's current forecast.
             */
            val forecastBelongsToCurrentCycle =
                savedForecastExists &&
                        hasActiveCycle &&
                        savedForecastGeneratedAt >=
                        cycleStart &&
                        savedForecastGeneratedAt <=
                        now

            val hasForecast =
                hasActiveCycle &&
                        meetsForecastHistoryCriteria &&
                        forecastBelongsToCurrentCycle

            val predictedDepletionDate =
                if (hasForecast) {

                    forecastSnapshot
                        .getLong(
                            "predictedDepletionDate"
                        )
                        ?: 0L

                } else {

                    0L
                }

            val predictedDaysRemaining =
                if (hasForecast) {

                    forecastSnapshot
                        .getLong(
                            "predictedDaysRemaining"
                        )
                        ?.toInt()
                        ?: -1

                } else {

                    -1
                }

            val forecastRiskLevel =
                if (hasForecast) {

                    forecastSnapshot
                        .getString(
                            "riskLevel"
                        )
                        ?.trim()
                        ?.uppercase(
                            Locale.getDefault()
                        )
                        ?.ifBlank {
                            "NOT AVAILABLE"
                        }
                        ?: "NOT AVAILABLE"

                } else {

                    "NOT AVAILABLE"
                }

            val forecastRiskScore =
                if (hasForecast) {

                    forecastSnapshot
                        .getLong(
                            "riskScore"
                        )
                        ?.toInt()
                        ?: 0

                } else {

                    0
                }

            val forecastRiskMessage =
                when {

                    !hasActiveCycle ->

                        "Financial risk assessment is unavailable because " +
                                "the Student has no active allowance cycle."

                    !meetsForecastHistoryCriteria ->

                        "Finora is learning the Student's spending pattern.\n" +
                                "$currentCycleTransactionCount of " +
                                "$requiredForecastTransactions transactions recorded.\n" +
                                "$currentCycleExpenseDayCount of " +
                                "$requiredForecastExpenseDays expense days recorded."

                    !forecastBelongsToCurrentCycle ->

                        "The Student has enough spending history, but a current-cycle " +
                                "forecast is not available yet."

                    hasForecast ->

                        forecastSnapshot
                            .getString(
                                "riskMessage"
                            )
                            ?.trim()
                            ?.takeIf {
                                it.isNotBlank()
                            }
                            ?: if (
                                predictedDaysRemaining < 0
                            ) {

                                "The Student's allowance is not expected " +
                                        "to be depleted before the next allowance."

                            } else {

                                "Forecast information is available."
                            }

                    else ->

                        "Forecast is not yet available for this Student."
                }

            val forecastGeneratedAt =
                if (hasForecast) {
                    savedForecastGeneratedAt
                } else {
                    0L
                }

            val forecastModelType =
                if (hasForecast) {

                    forecastSnapshot
                        .getString(
                            "modelType"
                        )
                        ?.trim()
                        .orEmpty()

                } else {

                    ""
                }

            Log.d(
                MONITORING_TAG,
                """
            Student V8 forecast availability:
            studentId=$studentId
            activeCycle=$hasActiveCycle
            transactions=$currentCycleTransactionCount/$requiredForecastTransactions
            expenseDays=$currentCycleExpenseDayCount/$requiredForecastExpenseDays
            savedForecastExists=$savedForecastExists
            forecastBelongsToCurrentCycle=$forecastBelongsToCurrentCycle
            hasForecast=$hasForecast
            modelType=$forecastModelType
            generatedAt=$forecastGeneratedAt
            riskLevel=$forecastRiskLevel
            riskScore=$forecastRiskScore
            predictedDaysRemaining=$predictedDaysRemaining
            predictedDepletionDate=$predictedDepletionDate
            """.trimIndent()
            )


            // =====================================================
            // MONITORING ALERTS
            // =====================================================

            val alerts =
                mutableListOf<String>()

            when {

                !hasValidCycle -> {
                    alerts.add(
                        "No active allowance cycle is configured."
                    )
                }

                allowanceAmount <= 0.0 -> {
                    alerts.add(
                        "No allowance amount is currently configured."
                    )
                }

                remainingAllowance <= 0.0 ||
                        usedPercentage >= 100.0 -> {

                    alerts.add(
                        "Critical: The allowance has been depleted."
                    )
                }

                usedPercentage >= 95.0 -> {

                    alerts.add(
                        "Critical: Allowance is almost depleted. Immediate action is recommended."
                    )
                }

                usedPercentage >= 80.0 -> {

                    alerts.add(
                        "Allowance nearly depleted."
                    )
                }
            }


            // =====================================================
            // CATEGORY BUDGET MONITORING ALERTS
            // =====================================================

            if (
                essentialBudget > 0.0 &&
                totalEssential >= essentialBudget
            ) {

                val exceededBy =
                    (totalEssential - essentialBudget)
                        .coerceAtLeast(0.0)

                alerts.add(
                    if (exceededBy > 0.0) {
                        "Essential budget exceeded by ₱%.2f."
                            .format(exceededBy)
                    } else {
                        "Essential budget limit reached."
                    }
                )
            }

            if (
                nonEssentialBudget > 0.0 &&
                totalNonEssential >= nonEssentialBudget
            ) {

                val exceededBy =
                    (totalNonEssential - nonEssentialBudget)
                        .coerceAtLeast(0.0)

                alerts.add(
                    if (exceededBy > 0.0) {
                        "Non-Essential budget exceeded by ₱%.2f."
                            .format(exceededBy)
                    } else {
                        "Non-Essential budget limit reached."
                    }
                )
            }


            // =====================================================
            // DEBUG
            // =====================================================

            Log.d(
                MONITORING_TAG,
                """
            Provider budget monitoring:
            studentId=$studentId
            allowanceAmount=$allowanceAmount
            totalSpent=$totalSpent
            overallUtilization=$usedPercentage
            remainingAllowance=$remainingAllowance

            essentialBudget=$essentialBudget
            essentialSpent=$totalEssential
            essentialUtilization=$essentialUtilizationPercentage
            essentialStatus=$essentialBudgetStatus

            nonEssentialBudget=$nonEssentialBudget
            nonEssentialSpent=$totalNonEssential
            nonEssentialUtilization=$nonEssentialUtilizationPercentage
            nonEssentialStatus=$nonEssentialBudgetStatus
            """.trimIndent()
            )


            // =====================================================
            // RESULT
            // =====================================================

            Result.success(
                com.example.finora.data.model.MonitoringSummary(

                    studentName =
                        student.name,

                    allowanceAmount =
                        allowanceAmount,

                    remainingAllowance =
                        remainingAllowance,

                    totalSpent =
                        totalSpent,

                    allowanceUsedPercentage =
                        usedPercentage,

                    allowanceCycle =
                        allowanceCycle,

                    cycleStartDate =
                        cycleStart,

                    cycleEndDate =
                        cycleEnd,

                    setBy =
                        allowanceSetBy,

                    setByUserId =
                        allowanceSetByUserId,

                    categoryAllocationConfigured =
                        categoryAllocationConfigured,

                    essentialBudget =
                        essentialBudget,

                    nonEssentialBudget =
                        nonEssentialBudget,

                    totalEssentialExpenses =
                        totalEssential,

                    totalNonEssentialExpenses =
                        totalNonEssential,

                    essentialUtilizationPercentage =
                        essentialUtilizationPercentage,

                    nonEssentialUtilizationPercentage =
                        nonEssentialUtilizationPercentage,

                    essentialBudgetStatus =
                        essentialBudgetStatus,

                    nonEssentialBudgetStatus =
                        nonEssentialBudgetStatus,

                    essentialExpenseBreakdown =
                        essentialExpenseBreakdown,

                    topSpendingArea =
                        topSpendingArea,

                    spendingTrend =
                        spendingTrend,

                    riskLevel =
                        forecastRiskLevel,

                    riskScore =
                        forecastRiskScore,

                    riskMessage =
                        forecastRiskMessage,

                    predictedDepletionDate =
                        predictedDepletionDate,

                    predictedDaysRemaining =
                        predictedDaysRemaining,

                    alerts =
                        alerts,

                    weeklyTrend =
                        weeklyTrend,

                    monthlyTrend =
                        monthlyTrend,

                    yearlyTrend =
                        yearlyTrend
                )
            )

        } catch (e: Exception) {

            Log.e(
                MONITORING_TAG,
                "Failed to load monitoring summary for studentId=$studentId: ${e.message}",
                e
            )

            Result.failure(
                Exception(
                    "Failed to load student monitoring data: ${e.message}",
                    e
                )
            )
        }
    }

    // =========================================================
    // WEEKLY TREND
    // =========================================================

    suspend fun getWeeklySpendingTrend(
        studentId: String
    ): Result<Map<String, Double>> {

        return try {

            val startCal =
                Calendar.getInstance().apply {

                    firstDayOfWeek =
                        Calendar.MONDAY

                    set(
                        Calendar.DAY_OF_WEEK,
                        Calendar.MONDAY
                    )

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

            if (
                startCal.after(
                    Calendar.getInstance()
                )
            ) {
                startCal.add(
                    Calendar.WEEK_OF_YEAR,
                    -1
                )
            }

            val snapshot =
                firestore
                    .collection("expenses")
                    .whereEqualTo(
                        "userId",
                        studentId
                    )
                    .whereGreaterThanOrEqualTo(
                        "expenseDate",
                        Timestamp(
                            startCal.time
                        )
                    )
                    .get()
                    .await()

            val expenses =
                snapshot.toObjects(
                    com.example.finora.data.model.Expense::class.java
                )

            Result.success(
                calculateTrend(
                    expenses,
                    "Weekly"
                )
            )

        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // =========================================================
    // MONTHLY TREND
    // =========================================================

    suspend fun getMonthlySpendingTrend(
        studentId: String
    ): Result<Map<String, Double>> {

        return try {

            val startOfMonth =
                Calendar.getInstance().apply {

                    set(
                        Calendar.DAY_OF_MONTH,
                        1
                    )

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

            val snapshot =
                firestore
                    .collection("expenses")
                    .whereEqualTo(
                        "userId",
                        studentId
                    )
                    .whereGreaterThanOrEqualTo(
                        "expenseDate",
                        Timestamp(
                            startOfMonth.time
                        )
                    )
                    .get()
                    .await()

            val expenses =
                snapshot.toObjects(
                    com.example.finora.data.model.Expense::class.java
                )

            Result.success(
                calculateTrend(
                    expenses,
                    "Monthly"
                )
            )

        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // =========================================================
    // YEARLY TREND
    // =========================================================

    suspend fun getYearlySpendingTrend(
        studentId: String
    ): Result<Map<String, Double>> {

        return try {

            val startOfYear =
                Calendar.getInstance().apply {

                    set(
                        Calendar.MONTH,
                        Calendar.JANUARY
                    )

                    set(
                        Calendar.DAY_OF_MONTH,
                        1
                    )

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

            val snapshot =
                firestore
                    .collection("expenses")
                    .whereEqualTo(
                        "userId",
                        studentId
                    )
                    .whereGreaterThanOrEqualTo(
                        "expenseDate",
                        Timestamp(
                            startOfYear.time
                        )
                    )
                    .get()
                    .await()

            val expenses =
                snapshot.toObjects(
                    com.example.finora.data.model.Expense::class.java
                )

            Result.success(
                calculateTrend(
                    expenses,
                    "Yearly"
                )
            )

        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // =========================================================
    // CALCULATE TREND
    // =========================================================

    private fun calculateTrend(
        expenses: List<com.example.finora.data.model.Expense>,
        type: String
    ): Map<String, Double> {

        val trendMap =
            LinkedHashMap<String, Double>()

        val now =
            Calendar.getInstance()

        val startCal =
            Calendar.getInstance().apply {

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

        val endCal =
            Calendar.getInstance()

        val sdf =
            when (type) {

                "Weekly" -> {

                    startCal.firstDayOfWeek =
                        Calendar.MONDAY

                    startCal.set(
                        Calendar.DAY_OF_WEEK,
                        Calendar.MONDAY
                    )

                    if (
                        startCal.after(now)
                    ) {
                        startCal.add(
                            Calendar.WEEK_OF_YEAR,
                            -1
                        )
                    }

                    val format =
                        SimpleDateFormat(
                            "EEE",
                            Locale.getDefault()
                        )

                    val tempCal =
                        startCal.clone()
                                as Calendar

                    for (i in 0..6) {

                        trendMap[
                            format.format(
                                tempCal.time
                            )
                        ] = 0.0

                        tempCal.add(
                            Calendar.DAY_OF_YEAR,
                            1
                        )
                    }

                    endCal.time =
                        tempCal.time

                    format
                }

                "Monthly" -> {

                    startCal.set(
                        Calendar.DAY_OF_MONTH,
                        1
                    )

                    val format =
                        SimpleDateFormat(
                            "d",
                            Locale.getDefault()
                        )

                    val tempCal =
                        startCal.clone()
                                as Calendar

                    val maxDay =
                        tempCal.getActualMaximum(
                            Calendar.DAY_OF_MONTH
                        )

                    for (i in 1..maxDay) {

                        trendMap[
                            format.format(
                                tempCal.time
                            )
                        ] = 0.0

                        tempCal.add(
                            Calendar.DAY_OF_YEAR,
                            1
                        )
                    }

                    endCal.time =
                        tempCal.time

                    format
                }

                "Yearly" -> {

                    startCal.set(
                        Calendar.MONTH,
                        Calendar.JANUARY
                    )

                    startCal.set(
                        Calendar.DAY_OF_MONTH,
                        1
                    )

                    val format =
                        SimpleDateFormat(
                            "MMM",
                            Locale.getDefault()
                        )

                    val tempCal =
                        startCal.clone()
                                as Calendar

                    for (i in 0..11) {

                        trendMap[
                            format.format(
                                tempCal.time
                            )
                        ] = 0.0

                        tempCal.add(
                            Calendar.MONTH,
                            1
                        )
                    }

                    endCal.time =
                        tempCal.time

                    format
                }

                else -> {

                    startCal.add(
                        Calendar.DAY_OF_YEAR,
                        -6
                    )

                    val format =
                        SimpleDateFormat(
                            "MMM dd",
                            Locale.getDefault()
                        )

                    val tempCal =
                        startCal.clone()
                                as Calendar

                    for (i in 0..6) {

                        trendMap[
                            format.format(
                                tempCal.time
                            )
                        ] = 0.0

                        tempCal.add(
                            Calendar.DAY_OF_YEAR,
                            1
                        )
                    }

                    endCal.time =
                        Calendar.getInstance()
                            .time

                    format
                }
            }

        expenses.forEach { expense ->

            val date =
                expense
                    .expenseDate
                    .toDate()

            if (
                !date.before(
                    startCal.time
                ) &&
                date.before(
                    endCal.time
                )
            ) {

                val key =
                    sdf.format(date)

                if (
                    trendMap.containsKey(
                        key
                    )
                ) {

                    trendMap[key] =
                        (
                                trendMap[key]
                                    ?: 0.0
                                ) +
                                expense.amount
                }
            }
        }

        return trendMap
    }

    private suspend fun sendLinkNotificationSafely(
        requestId: String,
        eventType: String,
        logTag: String
    ): Boolean {

        return withContext(
            NonCancellable + Dispatchers.IO
        ) {

            try {

                val response =
                    RetrofitClient.apiService
                        .notifyLinkEvent(
                            LinkNotificationRequest(
                                requestId = requestId,
                                eventType = eventType
                            )
                        )

                if (response.isSuccessful) {

                    Log.d(
                        logTag,
                        "$eventType notification sent successfully."
                    )

                    true

                } else {

                    val errorBody =
                        response.errorBody()
                            ?.string()
                            .orEmpty()

                    Log.e(
                        logTag,
                        "$eventType notification failed. " +
                                "HTTP ${response.code()} " +
                                errorBody
                    )

                    false
                }

            } catch (e: Exception) {

                Log.e(
                    logTag,
                    "$eventType notification delivery failed: ${e.message}",
                    e
                )

                false
            }
        }
    }
}
