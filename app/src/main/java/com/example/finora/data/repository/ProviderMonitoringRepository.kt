package com.example.finora.data.repository

import com.example.finora.data.model.Expense
import com.example.finora.data.model.MonitoringSummary
import com.example.finora.data.model.Notification
import com.example.finora.data.model.User
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth

class ProviderMonitoringRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    suspend fun getStudentMonitoringSummary(studentId: String): Result<MonitoringSummary> {
        return try {
            val summarySnapshot = firestore.collection("monitoring_summaries")
                .document(studentId)
                .get()
                .await()
            
            val summary = summarySnapshot.toObject(MonitoringSummary::class.java)
                ?: return Result.failure(Exception("No summary data available for this student yet."))
            
            Result.success(summary)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun expireRequests(): Result<Int> {
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid
            ?: return Result.failure(
                Exception("Unauthorized: No active session.")
            )

        return try {
            val now = System.currentTimeMillis()

            /*
             * Firestore does not support this participant check as a simple OR
             * query here, so retrieve the current user's Provider and Student
             * requests separately.
             */
            val providerSnapshot = firestore.collection("link_requests")
                .whereEqualTo("providerId", currentUid)
                .whereEqualTo("status", "Pending")
                .whereLessThanOrEqualTo("expiresAt", now)
                .get()
                .await()

            val studentSnapshot = firestore.collection("link_requests")
                .whereEqualTo("studentId", currentUid)
                .whereEqualTo("status", "Pending")
                .whereLessThanOrEqualTo("expiresAt", now)
                .get()
                .await()

            /*
             * A request could theoretically appear in both queries only if the
             * provider and student IDs were the same. distinctBy also protects
             * against accidental duplicate processing.
             *
             */
            val expiredDocuments = (
                    providerSnapshot.documents +
                            studentSnapshot.documents
                    ).distinctBy { document -> document.id }

            var expiredCount = 0

            for (document in expiredDocuments) {
                val requestId = document.id

                val wasExpired = firestore.runTransaction { transaction ->
                    val requestRef = firestore.collection("link_requests")
                        .document(requestId)

                    // Re-read inside the transaction to prevent race conditions.
                    val latestDocument = transaction.get(requestRef)

                    if (!latestDocument.exists()) {
                        return@runTransaction false
                    }

                    val request = latestDocument.toObject(
                        com.example.finora.data.model.LinkRequest::class.java
                    ) ?: return@runTransaction false

                    val isParticipant =
                        request.providerId == currentUid ||
                                request.studentId == currentUid

                    val isStillPending =
                        request.status.equals(
                            "Pending",
                            ignoreCase = true
                        )

                    val isAlreadyExpired =
                        request.expiresAt > 0L &&
                                request.expiresAt <= now

                    if (
                        !isParticipant ||
                        !isStillPending ||
                        !isAlreadyExpired
                    ) {
                        return@runTransaction false
                    }

                    transaction.update(
                        requestRef,
                        mapOf(
                            "status" to "Expired",
                            "updatedAt" to now
                        )
                    )

                    val providerNotificationRef = firestore
                        .collection("notifications")
                        .document()

                    transaction.set(
                        providerNotificationRef,
                        Notification(
                            id = providerNotificationRef.id,
                            userId = request.providerId,
                            title = "Link Request Expired",
                            message =
                                "Your link request to ${request.studentName.trim()} has expired.",
                            type = "LINK_EXPIRED",
                            studentId = request.studentId,
                            createdAt = Timestamp.now(),
                            isRead = false
                        )
                    )

                    val studentNotificationRef = firestore
                        .collection("notifications")
                        .document()

                    transaction.set(
                        studentNotificationRef,
                        Notification(
                            id = studentNotificationRef.id,
                            userId = request.studentId,
                            title = "Link Request Expired",
                            message =
                                "A pending link request from ${request.providerName.trim()} has expired.",
                            type = "LINK_EXPIRED",
                            studentId = request.studentId,
                            createdAt = Timestamp.now(),
                            isRead = false
                        )
                    )

                    true
                }.await()

                if (wasExpired) {
                    expiredCount++

                    android.util.Log.d(
                        "LINK_EXPIRY_DEBUG",
                        "Expired requestId=$requestId for currentUid=$currentUid"
                    )
                }
            }

            android.util.Log.d(
                "LINK_EXPIRY_DEBUG",
                "Expiration completed. currentUid=$currentUid, expiredCount=$expiredCount"
            )

            Result.success(expiredCount)

        } catch (e: Exception) {
            android.util.Log.e(
                "LINK_EXPIRY_DEBUG",
                "Failed to expire requests for currentUid=$currentUid: ${e.message}",
                e
            )

            Result.failure(e)
        }
    }
    private suspend fun saveNotification(notification: Notification) {
        val docRef = firestore.collection("notifications").document()
        firestore.collection("notifications").document(docRef.id)
            .set(notification.copy(id = docRef.id))
            .await()
    }

}

