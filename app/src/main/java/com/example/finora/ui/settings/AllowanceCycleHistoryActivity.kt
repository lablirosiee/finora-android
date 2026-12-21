package com.example.finora.ui.settings

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.remote.FirebaseAllowanceService
import com.example.finora.databinding.ActivityAllowanceCycleHistoryBinding
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AllowanceCycleHistoryActivity :
    AppCompatActivity() {

    companion object {
        private const val TAG =
            "ALLOWANCE_HISTORY"
    }

    private lateinit var binding:
            ActivityAllowanceCycleHistoryBinding

    private lateinit var adapter:
            AllowanceCycleAdapter

    private val database by lazy {
        AppDatabase.getDatabase(this)
    }

    private val firebaseService by lazy {
        FirebaseAllowanceService()
    }

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(savedInstanceState)

        binding =
            ActivityAllowanceCycleHistoryBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        setupToolbar()
        setupRecyclerView()
        loadAllowanceHistory()
    }

    override fun onResume() {
        super.onResume()

        /*
         * Re-read history whenever the screen becomes visible again.
         * This catches a cycle that may have just ended while the
         * user was on another screen.
         */
        loadAllowanceHistory()
    }

    private fun setupToolbar() {

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }
    }

    private fun setupRecyclerView() {

        adapter =
            AllowanceCycleAdapter { allowance ->

                val intent =
                    Intent(
                        this,
                        AllowanceCycleDetailActivity::class.java
                    ).apply {

                        putExtra(
                            "EXTRA_ALLOWANCE_ID",
                            allowance.id
                        )

                        putExtra(
                            "EXTRA_CYCLE_ID",
                            allowance.cycleId
                        )

                        putExtra(
                            "EXTRA_START_DATE",
                            allowance.cycleStartDate
                        )

                        putExtra(
                            "EXTRA_END_DATE",
                            allowance.cycleEndDate
                        )

                        putExtra(
                            "EXTRA_AMOUNT",
                            allowance.allowanceAmount
                        )

                        putExtra(
                            "EXTRA_REMAINING",
                            allowance.remainingAllowance
                        )

                        putExtra(
                            "EXTRA_ESSENTIAL_BUDGET",
                            allowance.essentialBudget
                        )

                        putExtra(
                            "EXTRA_NON_ESSENTIAL_BUDGET",
                            allowance.nonEssentialBudget
                        )

                        putExtra(
                            "EXTRA_ALLOWANCE_CYCLE",
                            allowance.allowanceCycle
                        )

                        putExtra(
                            "EXTRA_SET_BY",
                            allowance.setBy
                        )
                    }

                startActivity(
                    intent
                )
            }

        binding.rvAllowanceHistory.apply {

            layoutManager =
                LinearLayoutManager(
                    this@AllowanceCycleHistoryActivity
                )

            adapter =
                this@AllowanceCycleHistoryActivity.adapter
        }
    }

    private fun loadAllowanceHistory() {

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?.trim()

        if (uid.isNullOrBlank()) {

            showEmptyState(
                "Unable to load allowance history."
            )

            return
        }

        lifecycleScope.launch {

            try {

                val now =
                    System.currentTimeMillis()

                /*
                 * Load BOTH sources instead of depending only on Room:
                 *
                 * 1. Local Room history
                 * 2. Firestore /allowances/{uid}/cycles
                 * 3. Firestore /allowances/{uid} current/latest snapshot
                 *
                 * The current snapshot is included as a backward-compatible
                 * fallback because older Finora versions did not always save
                 * a separate /cycles document.
                 */
                val localCycles =
                    withContext(
                        Dispatchers.IO
                    ) {

                        database
                            .allowanceDao()
                            .getAllAllowancesOnce(
                                uid
                            )
                    }

                val remoteHistory =
                    try {

                        firebaseService
                            .getAllowanceHistory(
                                uid
                            )

                    } catch (exception: Exception) {

                        Log.e(
                            TAG,
                            "Unable to read Firestore cycle history.",
                            exception
                        )

                        emptyList()
                    }

                val remoteCurrent =
                    try {

                        firebaseService
                            .getAllowance(
                                uid
                            )

                    } catch (exception: Exception) {

                        Log.e(
                            TAG,
                            "Unable to read current Firestore allowance.",
                            exception
                        )

                        null
                    }

                /*
                 * Merge all available records by stable cycle identity.
                 *
                 * cycleId is preferred.
                 * Legacy rows fall back to user/start/end identity.
                 */
                val mergedCycles =
                    (
                            localCycles +
                                    remoteHistory +
                                    listOfNotNull(
                                        remoteCurrent
                                    )
                            )
                        .groupBy { allowance ->

                            allowance.cycleId
                                .trim()
                                .ifBlank {

                                    "${allowance.userId}_" +
                                            "${allowance.cycleStartDate}_" +
                                            "${allowance.cycleEndDate}"
                                }
                        }
                        .map { (_, versions) ->

                            /*
                             * Prefer the newest version of the same cycle.
                             */
                            versions.maxByOrNull {
                                it.updatedAt
                            } ?: versions.first()
                        }

                /*
                 * Allowance Cycle History = completed cycles only.
                 *
                 * An ACTIVE cycle belongs on Home and should not be
                 * represented as historical yet.
                 */
                val completedCycles =
                    mergedCycles
                        .filter { allowance ->

                            allowance.cycleStartDate > 0L &&
                                    allowance.cycleEndDate >
                                    allowance.cycleStartDate &&
                                    now >
                                    allowance.cycleEndDate
                        }
                        .sortedWith(
                            compareByDescending<AllowanceEntity> {
                                it.cycleEndDate
                            }.thenByDescending {
                                it.createdAt
                            }
                        )

                Log.d(
                    TAG,
                    "History loaded. " +
                            "local=${localCycles.size}, " +
                            "remoteHistory=${remoteHistory.size}, " +
                            "remoteCurrent=${if (remoteCurrent != null) 1 else 0}, " +
                            "merged=${mergedCycles.size}, " +
                            "completed=${completedCycles.size}"
                )

                /*
                 * Restore cloud cycles into Room as well so the Detail
                 * screen can resolve them by cycleId without depending
                 * on another repository hydration pass.
                 */
                withContext(
                    Dispatchers.IO
                ) {

                    mergedCycles
                        .forEach { remoteOrLocal ->

                            val existing =
                                database
                                    .allowanceDao()
                                    .getAllowanceByCycleIdOnce(
                                        userId = uid,
                                        cycleId =
                                            remoteOrLocal.cycleId
                                    )

                            if (
                                existing == null
                            ) {

                                database
                                    .allowanceDao()
                                    .insertAllowance(
                                        remoteOrLocal.copy(
                                            id = 0,
                                            isSynced = true
                                        )
                                    )

                            } else if (
                                remoteOrLocal.updatedAt >
                                existing.updatedAt
                            ) {

                                database
                                    .allowanceDao()
                                    .updateAllowance(
                                        remoteOrLocal.copy(
                                            id = existing.id,
                                            isSynced = true
                                        )
                                    )
                            }
                        }
                }

                adapter.submitList(
                    completedCycles
                )

                if (
                    completedCycles.isEmpty()
                ) {

                    /*
                     * Important distinction:
                     * An existing ACTIVE cycle is not history yet.
                     */
                    val hasActiveCycle =
                        mergedCycles.any { allowance ->

                            allowance.cycleStartDate > 0L &&
                                    allowance.cycleEndDate >
                                    allowance.cycleStartDate &&
                                    now in allowance.cycleStartDate..
                                    allowance.cycleEndDate
                        }

                    if (hasActiveCycle) {

                        showEmptyState(
                            "No completed allowance cycles yet. " +
                                    "Your current active cycle will appear here after it ends."
                        )

                    } else {

                        showEmptyState(
                            "No completed allowance cycles yet."
                        )
                    }

                } else {

                    showHistoryList()
                }

            } catch (exception: Exception) {

                Log.e(
                    TAG,
                    "Unable to load allowance history.",
                    exception
                )

                showEmptyState(
                    "Unable to load allowance history."
                )

                Toast.makeText(
                    this@AllowanceCycleHistoryActivity,
                    "Unable to load allowance history.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showHistoryList() {

        binding.layoutEmptyHistory.visibility =
            View.GONE

        binding.rvAllowanceHistory.visibility =
            View.VISIBLE
    }

    private fun showEmptyState(
        message: String
    ) {

        binding.rvAllowanceHistory.visibility =
            View.GONE

        binding.layoutEmptyHistory.visibility =
            View.VISIBLE

        binding.tvEmptyHistory.text =
            message
    }
}
