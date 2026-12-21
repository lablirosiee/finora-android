package com.example.finora.data.remote

import com.example.finora.data.local.AllowanceEntity
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.Date

class FirebaseAllowanceService {

    private val db =
        FirebaseFirestore.getInstance()

    private val allowanceCollection =
        db.collection("allowances")


    // =========================================================
    // UPLOAD CURRENT SNAPSHOT + CYCLE HISTORY
    // =========================================================

    suspend fun uploadAllowance(
        allowance: AllowanceEntity
    ) {

        validateAllowance(
            allowance
        )

        val normalizedAllowance =
            normalizeCycleId(
                allowance
            )

        val data =
            toFirestoreMap(
                normalizedAllowance
            )

        val currentReference =
            allowanceCollection
                .document(
                    normalizedAllowance.userId
                )

        val historyReference =
            currentReference
                .collection("cycles")
                .document(
                    normalizedAllowance.cycleId
                )

        /*
         * Keep the existing current snapshot for compatibility
         * with Home, Provider Monitoring, notifications, and the
         * backend.
         *
         * At the same time, upsert this exact cycle into history.
         */
        db.runBatch { batch ->

            batch.set(
                currentReference,
                data
            )

            batch.set(
                historyReference,
                data
            )
        }.await()
    }


    // =========================================================
    // HISTORY-ONLY UPLOAD
    //
    // Used to backfill old local Room cycles without changing the
    // current /allowances/{uid} snapshot.
    // =========================================================

    suspend fun uploadAllowanceHistory(
        allowance: AllowanceEntity
    ) {

        validateAllowance(
            allowance
        )

        val normalizedAllowance =
            normalizeCycleId(
                allowance
            )

        val historyReference =
            allowanceCollection
                .document(
                    normalizedAllowance.userId
                )
                .collection("cycles")
                .document(
                    normalizedAllowance.cycleId
                )

        historyReference
            .set(
                toFirestoreMap(
                    normalizedAllowance
                )
            )
            .await()
    }


    // =========================================================
    // CURRENT / LATEST SNAPSHOT
    // =========================================================

    suspend fun getAllowance(
        userId: String
    ): AllowanceEntity? {

        if (userId.isBlank()) {
            return null
        }

        val snapshot =
            allowanceCollection
                .document(userId)
                .get()
                .await()

        if (!snapshot.exists()) {
            return null
        }

        return snapshotToAllowance(
            requestedUserId = userId,
            snapshot = snapshot
        )
    }


    // =========================================================
    // COMPLETE CLOUD CYCLE HISTORY
    // =========================================================

    suspend fun getAllowanceHistory(
        userId: String
    ): List<AllowanceEntity> {

        if (userId.isBlank()) {
            return emptyList()
        }

        val snapshots =
            allowanceCollection
                .document(userId)
                .collection("cycles")
                .get()
                .await()

        return snapshots
            .documents
            .mapNotNull { snapshot ->

                snapshotToAllowance(
                    requestedUserId = userId,
                    snapshot = snapshot
                )
            }
            .sortedWith(
                compareBy<AllowanceEntity> {
                    it.cycleStartDate
                }.thenBy {
                    it.createdAt
                }
            )
    }


    // =========================================================
    // VALIDATION
    // =========================================================

    private fun validateAllowance(
        allowance: AllowanceEntity
    ) {

        require(
            allowance.userId.isNotBlank()
        ) {
            "Allowance userId cannot be empty."
        }

        require(
            allowance.cycleEndDate >
                    allowance.cycleStartDate
        ) {
            "Invalid allowance cycle: cycleEndDate must be after cycleStartDate."
        }

        require(
            allowance.allowanceAmount >= 0.0
        ) {
            "Allowance amount cannot be negative."
        }

        require(
            allowance.remainingAllowance >= 0.0
        ) {
            "Remaining allowance cannot be negative."
        }

        require(
            allowance.essentialBudget >= 0.0
        ) {
            "Essential budget cannot be negative."
        }

        require(
            allowance.nonEssentialBudget >= 0.0
        ) {
            "Non-Essential budget cannot be negative."
        }

        if (
            allowance.categoryAllocationConfigured
        ) {

            val allocationTotal =
                allowance.essentialBudget +
                        allowance.nonEssentialBudget

            require(
                kotlin.math.abs(
                    allocationTotal -
                            allowance.allowanceAmount
                ) <= 0.01
            ) {
                "Configured category budgets must equal total allowance."
            }
        }
    }


    // =========================================================
    // FIRESTORE SERIALIZATION
    // =========================================================

    private fun toFirestoreMap(
        allowance: AllowanceEntity
    ): Map<String, Any> {

        val normalizedSetBy =
            if (
                allowance.setBy.equals(
                    "Provider",
                    ignoreCase = true
                )
            ) {
                "Provider"
            } else {
                "Student"
            }

        val normalizedSetByUserId =
            allowance
                .setByUserId
                .trim()
                .ifBlank {
                    allowance.userId
                }

        return mapOf(
            "cycleId" to allowance.cycleId,
            "userId" to allowance.userId,
            "allowanceAmount" to allowance.allowanceAmount,
            "remainingAllowance" to allowance.remainingAllowance,
            "allowanceCycle" to allowance.allowanceCycle,
            "cycleStartDate" to allowance.cycleStartDate,
            "cycleEndDate" to allowance.cycleEndDate,

            "setBy" to normalizedSetBy,
            "setByUserId" to normalizedSetByUserId,
            "categoryAllocationConfigured" to
                    allowance.categoryAllocationConfigured,

            "essentialBudget" to allowance.essentialBudget,
            "nonEssentialBudget" to allowance.nonEssentialBudget,
            "allocationMethod" to allowance.allocationMethod,

            "createdAt" to Timestamp(
                Date(allowance.createdAt)
            ),
            "updatedAt" to Timestamp(
                Date(allowance.updatedAt)
            )
        )
    }


    // =========================================================
    // FIRESTORE DESERIALIZATION
    // =========================================================

    private fun snapshotToAllowance(
        requestedUserId: String,
        snapshot: DocumentSnapshot
    ): AllowanceEntity? {

        val data =
            snapshot.data
                ?: return null

        val storedUserId =
            data["userId"] as? String
                ?: return null

        if (
            storedUserId != requestedUserId
        ) {

            android.util.Log.e(
                "FirebaseAllowanceService",
                "Allowance UID mismatch: requested=$requestedUserId, stored=$storedUserId"
            )

            return null
        }

        val allowanceAmount =
            (data["allowanceAmount"] as? Number)
                ?.toDouble()
                ?: 0.0

        val remainingAllowance =
            (data["remainingAllowance"] as? Number)
                ?.toDouble()
                ?: allowanceAmount

        val allowanceCycle =
            data["allowanceCycle"] as? String
                ?: return null

        val cycleStartDate =
            (data["cycleStartDate"] as? Number)
                ?.toLong()
                ?: return null

        val cycleEndDate =
            (data["cycleEndDate"] as? Number)
                ?.toLong()
                ?: return null

        if (
            cycleEndDate <=
            cycleStartDate
        ) {

            android.util.Log.e(
                "FirebaseAllowanceService",
                "Invalid remote allowance cycle: start=$cycleStartDate, end=$cycleEndDate"
            )

            return null
        }

        val setBy =
            (data["setBy"] as? String)
                ?.takeIf {
                    it.isNotBlank()
                }
                ?: "Student"

        val setByUserId =
            (data["setByUserId"] as? String)
                ?.takeIf {
                    it.isNotBlank()
                }
                ?: storedUserId

        val essentialBudget =
            (data["essentialBudget"] as? Number)
                ?.toDouble()
                ?: 0.0

        val nonEssentialBudget =
            (data["nonEssentialBudget"] as? Number)
                ?.toDouble()
                ?: 0.0

        val allocationMethod =
            (data["allocationMethod"] as? String)
                ?.takeIf {
                    it.isNotBlank()
                }
                ?: "Amount"

        val storedConfigured =
            data["categoryAllocationConfigured"]
                    as? Boolean

        val categoryAllocationConfigured =
            storedConfigured
                ?: (
                        allowanceAmount > 0.0 &&
                                kotlin.math.abs(
                                    essentialBudget +
                                            nonEssentialBudget -
                                            allowanceAmount
                                ) <= 0.01
                        )

        val createdAt =
            (data["createdAt"] as? Timestamp)
                ?.toDate()
                ?.time
                ?: (data["createdAt"] as? Number)
                    ?.toLong()
                ?: cycleStartDate

        val updatedAt =
            (data["updatedAt"] as? Timestamp)
                ?.toDate()
                ?.time
                ?: (data["updatedAt"] as? Number)
                    ?.toLong()
                ?: createdAt

        val storedCycleId =
            (data["cycleId"] as? String)
                ?.trim()
                .orEmpty()

        /*
         * Backward compatibility for old Firebase allowance
         * snapshots created before cycleId existed.
         *
         * This matches MIGRATION_12_13 for old Room records.
         */
        val cycleId =
            storedCycleId.ifBlank {
                legacyCycleId(
                    userId = storedUserId,
                    cycleStartDate = cycleStartDate,
                    createdAt = createdAt
                )
            }

        return AllowanceEntity(
            cycleId = cycleId,
            userId = storedUserId,
            allowanceAmount = allowanceAmount,
            remainingAllowance = remainingAllowance,
            allowanceCycle = allowanceCycle,
            cycleStartDate = cycleStartDate,
            cycleEndDate = cycleEndDate,
            setBy = setBy,
            setByUserId = setByUserId,
            categoryAllocationConfigured =
                categoryAllocationConfigured,
            essentialBudget = essentialBudget,
            nonEssentialBudget = nonEssentialBudget,
            allocationMethod = allocationMethod,
            createdAt = createdAt,
            updatedAt = updatedAt,
            isSynced = true
        )
    }


    // =========================================================
    // CYCLE ID NORMALIZATION
    // =========================================================

    private fun normalizeCycleId(
        allowance: AllowanceEntity
    ): AllowanceEntity {

        if (
            allowance.cycleId.isNotBlank()
        ) {
            return allowance
        }

        return allowance.copy(
            cycleId =
                legacyCycleId(
                    userId = allowance.userId,
                    cycleStartDate =
                        allowance.cycleStartDate,
                    createdAt =
                        allowance.createdAt
                )
        )
    }


    private fun legacyCycleId(
        userId: String,
        cycleStartDate: Long,
        createdAt: Long
    ): String {

        return "legacy_${userId}_${cycleStartDate}_${createdAt}"
    }
}
