package com.example.finora.data.repository

import android.util.Log
import androidx.lifecycle.LiveData
import com.example.finora.data.local.AllowanceDao
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.remote.FirebaseAllowanceService
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


class AllowanceRepository(
    private val allowanceDao: AllowanceDao,
    private val firebaseService: FirebaseAllowanceService
) {

    companion object {
        private const val TAG = "AllowanceRepository"
    }


    // =========================================================
    // ALLOWANCE CYCLE STATE
    // =========================================================

    sealed class AllowanceCycleState {

        object NoAllowance :
            AllowanceCycleState()

        data class Active(
            val allowance: AllowanceEntity
        ) : AllowanceCycleState()

        data class Expired(
            val allowance: AllowanceEntity
        ) : AllowanceCycleState()
    }


    // =========================================================
    // GET CURRENT / LATEST ALLOWANCE
    // =========================================================

    fun getAllowance(
        userId: String
    ): LiveData<AllowanceEntity?> {

        return allowanceDao.getAllowance(
            userId
        )
    }


    suspend fun getAllowanceOnce(
        userId: String
    ): AllowanceEntity? =
        withContext(Dispatchers.IO) {

            allowanceDao.getAllowanceOnce(
                userId
            )
        }


    // =========================================================
    // SAVE NEW ALLOWANCE CYCLE
    // =========================================================

    suspend fun saveAllowance(
        allowance: AllowanceEntity
    ): Int = withContext(Dispatchers.IO) {

        val localAllowance =
            allowance.copy(
                isSynced = false,
                updatedAt =
                    System.currentTimeMillis()
            )

        val id =
            allowanceDao
                .insertAllowance(
                    localAllowance
                )
                .toInt()

        val savedAllowance =
            localAllowance.copy(
                id = id
            )

        syncAllowanceToFirebase(
            savedAllowance
        )

        id
    }


    // =========================================================
    // UPDATE ACTIVE ALLOWANCE / ADDITIONAL ALLOWANCE
    // =========================================================

    suspend fun updateAllowance(
        allowance: AllowanceEntity
    ) = withContext(Dispatchers.IO) {

        val localAllowance =
            allowance.copy(
                isSynced = false,
                updatedAt =
                    System.currentTimeMillis()
            )

        allowanceDao.updateAllowance(
            localAllowance
        )

        syncAllowanceToFirebase(
            localAllowance
        )
    }


    // =========================================================
    // STUDENT CATEGORY ALLOCATION
    // =========================================================

    suspend fun configureCategoryAllocation(
        userId: String,
        essentialBudget: Double,
        nonEssentialBudget: Double,
        allocationMethod: String
    ): Boolean =
        withContext(Dispatchers.IO) {

            if (userId.isBlank()) {
                return@withContext false
            }

            val currentUid =
                FirebaseAuth
                    .getInstance()
                    .currentUser
                    ?.uid

            if (
                currentUid.isNullOrBlank() ||
                currentUid != userId
            ) {

                Log.e(
                    TAG,
                    "Category allocation denied. " +
                            "authUid=$currentUid userId=$userId"
                )

                return@withContext false
            }

            if (
                essentialBudget < 0.0 ||
                nonEssentialBudget < 0.0
            ) {
                return@withContext false
            }

            val allowance =
                allowanceDao
                    .getAllowanceOnce(
                        userId
                    )
                    ?: return@withContext false

            val now =
                System.currentTimeMillis()

            val isActive =
                now >= allowance.cycleStartDate &&
                        now <= allowance.cycleEndDate

            if (!isActive) {

                Log.e(
                    TAG,
                    "Category allocation denied: allowance cycle is not active."
                )

                return@withContext false
            }

            val allocationTotal =
                essentialBudget +
                        nonEssentialBudget

            if (
                kotlin.math.abs(
                    allocationTotal -
                            allowance.allowanceAmount
                ) > 0.01
            ) {

                Log.e(
                    TAG,
                    "Category allocation denied: " +
                            "Essential + Non-Essential must equal total allowance."
                )

                return@withContext false
            }

            val normalizedMethod =
                if (
                    allocationMethod.equals(
                        "Percentage",
                        ignoreCase = true
                    )
                ) {
                    "Percentage"
                } else {
                    "Amount"
                }

            val updated =
                allowance.copy(
                    allowanceAmount =
                        allowance.allowanceAmount,
                    remainingAllowance =
                        allowance.remainingAllowance,
                    allowanceCycle =
                        allowance.allowanceCycle,
                    cycleStartDate =
                        allowance.cycleStartDate,
                    cycleEndDate =
                        allowance.cycleEndDate,
                    setBy =
                        allowance.setBy,
                    setByUserId =
                        allowance.setByUserId,
                    essentialBudget =
                        essentialBudget,
                    nonEssentialBudget =
                        nonEssentialBudget,
                    allocationMethod =
                        normalizedMethod,
                    categoryAllocationConfigured =
                        true,
                    isSynced =
                        false,
                    updatedAt =
                        System.currentTimeMillis()
                )

            allowanceDao
                .updateAllowance(
                    updated
                )

            syncAllowanceToFirebase(
                updated
            )

            Log.d(
                TAG,
                "Student category allocation configured. " +
                        "userId=$userId, " +
                        "setBy=${updated.setBy}, " +
                        "essential=${updated.essentialBudget}, " +
                        "nonEssential=${updated.nonEssentialBudget}, " +
                        "total=${updated.allowanceAmount}"
            )

            true
        }


    // =========================================================
    // CHECK CURRENT ALLOWANCE CYCLE
    // =========================================================

    /**
     * Returns an explicit state for the latest allowance cycle.
     *
     * IMPORTANT:
     *
     * Expired cycles are NEVER deleted, reset, rolled forward,
     * or overwritten here.
     *
     * This allows:
     *
     * - Student Home to distinguish ACTIVE / EXPIRED / NONE
     * - the Set Allowance flow to open fresh after expiry
     * - the notification pipeline to send one expiration event
     * - Allowance Cycle History to preserve the old cycle
     */
    suspend fun getAllowanceCycleState(
        userId: String
    ): AllowanceCycleState =
        withContext(Dispatchers.IO) {

            // -------------------------------------------------
            // VALIDATE USER ID
            // -------------------------------------------------

            if (userId.isBlank()) {

                Log.w(
                    TAG,
                    "Cycle-state check skipped: userId is blank."
                )

                return@withContext AllowanceCycleState.NoAllowance
            }


            // -------------------------------------------------
            // VERIFY AUTHENTICATED USER
            // -------------------------------------------------

            val currentUid =
                FirebaseAuth
                    .getInstance()
                    .currentUser
                    ?.uid

            if (
                currentUid.isNullOrBlank() ||
                currentUid != userId
            ) {

                Log.e(
                    TAG,
                    "Cycle-state check denied. " +
                            "authUid=$currentUid " +
                            "userId=$userId"
                )

                return@withContext AllowanceCycleState.NoAllowance
            }


            // -------------------------------------------------
            // GET LATEST ALLOWANCE
            // -------------------------------------------------

            val latestAllowance =
                allowanceDao
                    .getAllowanceOnce(
                        userId
                    )

            if (latestAllowance == null) {

                Log.d(
                    TAG,
                    "No allowance exists for userId=$userId"
                )

                return@withContext AllowanceCycleState.NoAllowance
            }


            // -------------------------------------------------
            // CLASSIFY CYCLE
            // -------------------------------------------------

            val now =
                System.currentTimeMillis()

            val isActive =
                now >= latestAllowance.cycleStartDate &&
                        now <= latestAllowance.cycleEndDate

            if (isActive) {

                Log.d(
                    TAG,
                    "Allowance cycle ACTIVE. " +
                            "userId=$userId, " +
                            "allowanceId=${latestAllowance.id}, " +
                            "cycle=${latestAllowance.allowanceCycle}, " +
                            "start=${latestAllowance.cycleStartDate}, " +
                            "end=${latestAllowance.cycleEndDate}"
                )

                return@withContext AllowanceCycleState.Active(
                    latestAllowance
                )
            }


            /*
             * EXPIRED
             *
             * DO NOT mutate the allowance.
             *
             * In particular:
             *
             * - do not set remainingAllowance to zero in storage
             * - do not clear Essential / Non-Essential budgets
             * - do not move cycleStartDate / cycleEndDate
             * - do not create the next cycle automatically
             * - do not delete the record
             *
             * Home may DISPLAY zero / Not Set for the current-cycle
             * cards, while this original record stays intact for
             * history and audit purposes.
             */
            Log.d(
                TAG,
                "Allowance cycle EXPIRED. " +
                        "Historical record preserved. " +
                        "userId=$userId, " +
                        "allowanceId=${latestAllowance.id}, " +
                        "cycle=${latestAllowance.allowanceCycle}, " +
                        "remaining=${latestAllowance.remainingAllowance}, " +
                        "start=${latestAllowance.cycleStartDate}, " +
                        "end=${latestAllowance.cycleEndDate}"
            )

            AllowanceCycleState.Expired(
                latestAllowance
            )
        }


    /**
     * Backwards-compatible helper for existing callers.
     *
     * ACTIVE  -> returns the allowance
     * EXPIRED -> returns null
     * NONE    -> returns null
     *
     * No historical record is deleted or modified.
     */
    suspend fun ensureCurrentCycle(
        userId: String
    ): AllowanceEntity? {

        return when (
            val state =
                getAllowanceCycleState(
                    userId
                )
        ) {

            is AllowanceCycleState.Active ->
                state.allowance

            is AllowanceCycleState.Expired ->
                null

            AllowanceCycleState.NoAllowance ->
                null
        }
    }


    // =========================================================
    // FIREBASE SYNC
    // =========================================================

    private suspend fun syncAllowanceToFirebase(
        allowance: AllowanceEntity
    ) {

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (
            currentUid.isNullOrBlank()
        ) {

            Log.e(
                TAG,
                "Allowance sync skipped: " +
                        "no authenticated user."
            )

            return
        }


        if (
            currentUid !=
            allowance.userId
        ) {

            Log.e(
                TAG,
                "Allowance sync denied: " +
                        "authUid=$currentUid, " +
                        "allowanceUserId=${allowance.userId}"
            )

            return
        }


        try {

            firebaseService
                .uploadAllowance(
                    allowance
                )

            allowanceDao
                .updateAllowance(
                    allowance.copy(
                        isSynced = true
                    )
                )

            Log.d(
                TAG,
                "Allowance synced successfully " +
                        "for ${allowance.userId}"
            )

        } catch (
            e: Exception
        ) {

            Log.e(
                TAG,
                "Allowance sync failed for " +
                        "${allowance.userId}: ${e.message}",
                e
            )

            /*
             * Keep isSynced = false.
             *
             * syncUnsyncedAllowances() can retry later.
             */
        }
    }


    // =========================================================
    // RETRY UNSYNCED ALLOWANCES
    // =========================================================

    suspend fun syncUnsyncedAllowances() =
        withContext(Dispatchers.IO) {

            val currentUid =
                FirebaseAuth
                    .getInstance()
                    .currentUser
                    ?.uid
                    ?: return@withContext


            val unsyncedAllowances =
                allowanceDao
                    .getUnsyncedAllowances()


            unsyncedAllowances
                .forEach { allowance ->

                    if (
                        allowance.userId ==
                        currentUid
                    ) {

                        syncAllowanceToFirebase(
                            allowance
                        )
                    }
                }
        }


    // =========================================================
    // REFRESH CURRENT ALLOWANCE SNAPSHOT ONLY
    // =========================================================

    /**
     * Refreshes only /allowances/{userId}, which is the authoritative
     * current allowance snapshot used by Student Home.
     *
     * This method intentionally does NOT read allowance history.
     * Real-time Provider top-ups must not be delayed or replaced by an
     * older history copy of the same cycle.
     */
    suspend fun refreshCurrentAllowanceFromRemote(
        userId: String
    ) = withContext(Dispatchers.IO) {

        if (userId.isBlank()) {
            return@withContext
        }

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (
            currentUid.isNullOrBlank() ||
            currentUid != userId
        ) {

            Log.e(
                TAG,
                "Current allowance refresh denied. " +
                        "authUid=$currentUid userId=$userId"
            )

            return@withContext
        }

        try {

            val remote =
                firebaseService
                    .getAllowance(
                        userId
                    )
                    ?: return@withContext

            val local =
                allowanceDao
                    .getAllowanceByCycleIdOnce(
                        userId = userId,
                        cycleId = remote.cycleId
                    )

            val providerManaged =
                remote.setBy.equals(
                    "Provider",
                    ignoreCase = true
                )

            /*
             * Provider top-ups must enter Room even when a local expense
             * recalculation temporarily made the allowance unsynced.
             *
             * However, if the Student has just saved a newer local category
             * allocation for the SAME total amount, do not replace that newer
             * unsynced Student change with an older remote snapshot.
             */
            val providerStateChanged =
                local == null ||
                        kotlin.math.abs(
                            remote.allowanceAmount -
                                    (local?.allowanceAmount ?: 0.0)
                        ) > 0.01 ||
                        remote.cycleId !=
                        local?.cycleId ||
                        remote.updatedAt >
                        (local?.updatedAt ?: Long.MIN_VALUE)

            val shouldApply =
                when {

                    local == null ->
                        true

                    providerManaged ->
                        providerStateChanged

                    else ->
                        remote.updatedAt > local.updatedAt &&
                                local.isSynced
                }

            if (!shouldApply) {

                Log.d(
                    TAG,
                    "Current allowance snapshot already up to date. " +
                            "userId=$userId, " +
                            "cycleId=${remote.cycleId}, " +
                            "remoteAmount=${remote.allowanceAmount}, " +
                            "localAmount=${local?.allowanceAmount}, " +
                            "localSynced=${local?.isSynced}"
                )

                return@withContext
            }

            /*
             * When Provider changed the total/cycle, the Firestore current
             * snapshot is authoritative, including remainingAllowance.
             *
             * This keeps Provider Monitoring and Student Home aligned.
             */
            val toSave =
                remote.copy(
                    id =
                        local?.id ?: 0,
                    isSynced =
                        true
                )

            allowanceDao
                .insertAllowance(
                    toSave
                )

            Log.d(
                TAG,
                "CURRENT PROVIDER ALLOWANCE APPLIED: " +
                        "userId=$userId, " +
                        "cycleId=${toSave.cycleId}, " +
                        "amount=${toSave.allowanceAmount}, " +
                        "remaining=${toSave.remainingAllowance}, " +
                        "essential=${toSave.essentialBudget}, " +
                        "nonEssential=${toSave.nonEssentialBudget}, " +
                        "configured=${toSave.categoryAllocationConfigured}"
            )

        } catch (e: Exception) {

            Log.e(
                TAG,
                "Failed to refresh current allowance snapshot for " +
                        "$userId: ${e.message}",
                e
            )

            throw e
        }
    }


    // =========================================================
    // FETCH / RESTORE ALLOWANCE + COMPLETE CYCLE HISTORY
    // =========================================================

    /**
     * Restores every cloud-backed allowance cycle available for
     * the authenticated user.
     *
     * Backward compatibility:
     *
     * - /allowances/{uid} remains the current/latest snapshot.
     * - /allowances/{uid}/cycles/{cycleId} stores cycle history.
     * - legacy current snapshots are also restored even when the
     *   cycles subcollection did not exist yet.
     *
     * Expired cycles remain expired. Nothing is auto-renewed.
     */
    suspend fun fetchAndRestoreAllowance(
        userId: String
    ) = withContext(Dispatchers.IO) {

        if (userId.isBlank()) {

            Log.w(
                TAG,
                "Allowance restore skipped: userId is blank."
            )

            return@withContext
        }


        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid


        if (
            currentUid.isNullOrBlank() ||
            currentUid != userId
        ) {

            Log.e(
                TAG,
                "Allowance restore denied. " +
                        "authUid=$currentUid " +
                        "userId=$userId"
            )

            return@withContext
        }


        try {

            val remoteCurrent =
                firebaseService
                    .getAllowance(
                        userId
                    )

            val remoteHistory =
                firebaseService
                    .getAllowanceHistory(
                        userId
                    )


            /*
             * Include the current snapshot as a fallback for old
             * accounts whose /cycles subcollection does not exist
             * yet.
             */
            val remoteCycles =
                (
                        remoteHistory +
                                listOfNotNull(
                                    remoteCurrent
                                )
                        )
                    .distinctBy {
                        it.cycleId
                    }
                    .sortedWith(
                        compareBy<AllowanceEntity> {
                            it.cycleStartDate
                        }.thenBy {
                            it.createdAt
                        }
                    )


            // -----------------------------------------------------
            // RESTORE EACH CLOUD CYCLE INTO ROOM
            // -----------------------------------------------------

            remoteCycles
                .forEach { remoteAllowance ->

                    val local =
                        allowanceDao
                            .getAllowanceByCycleIdOnce(
                                userId = userId,
                                cycleId =
                                    remoteAllowance.cycleId
                            )

                    /*
                     * Never overwrite an unsynced local edit.
                     *
                     * Otherwise:
                     * - missing local cycle -> restore it
                     * - newer remote cycle -> update matching row
                     */
                    if (
                        local == null ||
                        (
                                remoteAllowance.updatedAt >
                                        local.updatedAt &&
                                        local.isSynced
                                )
                    ) {

                        allowanceDao
                            .insertAllowance(
                                remoteAllowance.copy(
                                    id =
                                        local?.id
                                            ?: 0,
                                    isSynced =
                                        true
                                )
                            )

                        Log.d(
                            TAG,
                            "Allowance history cycle restored. " +
                                    "userId=$userId, " +
                                    "cycleId=${remoteAllowance.cycleId}, " +
                                    "cycle=${remoteAllowance.allowanceCycle}, " +
                                    "start=${remoteAllowance.cycleStartDate}, " +
                                    "end=${remoteAllowance.cycleEndDate}"
                        )
                    }
                }


            // -----------------------------------------------------
            // BACKFILL OLD LOCAL HISTORY TO FIREBASE
            // -----------------------------------------------------
            //
            // Any old testing cycle that still exists in Room is
            // copied into:
            //
            // allowances/{uid}/cycles/{cycleId}
            //
            // IMPORTANT:
            // uploadAllowanceHistory() does NOT replace the current
            // /allowances/{uid} snapshot.
            // -----------------------------------------------------

            val localHistory =
                allowanceDao
                    .getAllAllowancesOnce(
                        userId
                    )

            localHistory
                .forEach { localAllowance ->

                    try {

                        firebaseService
                            .uploadAllowanceHistory(
                                localAllowance
                            )

                    } catch (e: Exception) {

                        Log.e(
                            TAG,
                            "Failed to backfill allowance history. " +
                                    "cycleId=${localAllowance.cycleId}",
                            e
                        )
                    }
                }


            Log.d(
                TAG,
                "Allowance history restore/sync complete. " +
                        "userId=$userId, " +
                        "remoteCycles=${remoteCycles.size}, " +
                        "localCycles=${localHistory.size}"
            )


        } catch (
            e: Exception
        ) {

            Log.e(
                TAG,
                "Failed to restore allowance history for " +
                        "$userId: ${e.message}",
                e
            )
        }


        /*
         * DO NOT call ensureCurrentCycle() here.
         *
         * Expired restored cycles must remain expired and remain
         * available in Allowance Cycle History.
         */
    }


    // =========================================================
    // DELETE ALLOWANCE
    // =========================================================

    suspend fun deleteAllowance(
        userId: String
    ) = withContext(Dispatchers.IO) {

        allowanceDao.deleteAllowance(
            userId
        )
    }


    // =========================================================
    // ALLOWANCE CYCLE HISTORY
    // =========================================================

    fun getAllAllowances(
        userId: String
    ): LiveData<List<AllowanceEntity>> {

        return allowanceDao
            .getAllAllowances(
                userId
            )
    }
}
