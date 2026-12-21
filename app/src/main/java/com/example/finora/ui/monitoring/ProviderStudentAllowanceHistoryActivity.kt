package com.example.finora.ui.monitoring

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.finora.databinding.ActivityProviderStudentAllowanceHistoryBinding
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class ProviderStudentAllowanceHistoryActivity :
    AppCompatActivity() {

    companion object {

        const val EXTRA_STUDENT_ID =
            "EXTRA_STUDENT_ID"

        const val EXTRA_STUDENT_NAME =
            "EXTRA_STUDENT_NAME"
    }

    private lateinit var binding:
            ActivityProviderStudentAllowanceHistoryBinding

    private lateinit var adapter:
            ProviderStudentAllowanceHistoryAdapter

    private val firestore by lazy {
        FirebaseFirestore.getInstance()
    }

    private var studentId: String =
        ""

    private var studentName: String =
        ""

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(savedInstanceState)

        binding =
            ActivityProviderStudentAllowanceHistoryBinding
                .inflate(
                    layoutInflater
                )

        setContentView(
            binding.root
        )

        studentId =
            intent.getStringExtra(
                EXTRA_STUDENT_ID
            )
                .orEmpty()
                .trim()

        studentName =
            intent.getStringExtra(
                EXTRA_STUDENT_NAME
            )
                .orEmpty()
                .trim()

        if (studentId.isBlank()) {

            Toast.makeText(
                this,
                "Student account not found.",
                Toast.LENGTH_SHORT
            ).show()

            finish()

            return
        }

        setupToolbar()
        setupRecyclerView()
        loadHistory()
    }

    private fun setupToolbar() {

        binding.toolbar.title =
            if (studentName.isBlank()) {
                "Student Allowance History"
            } else {
                "$studentName's Allowance History"
            }

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }
    }

    private fun setupRecyclerView() {

        adapter =
            ProviderStudentAllowanceHistoryAdapter()

        binding.rvAllowanceHistory.apply {

            layoutManager =
                LinearLayoutManager(
                    this@ProviderStudentAllowanceHistoryActivity
                )

            adapter =
                this@ProviderStudentAllowanceHistoryActivity.adapter
        }
    }

    private fun loadHistory() {

        binding.progressBar.visibility =
            View.VISIBLE

        binding.layoutEmptyHistory.visibility =
            View.GONE

        binding.rvAllowanceHistory.visibility =
            View.GONE

        lifecycleScope.launch {

            try {

                validateProviderAccess()

                val now =
                    System.currentTimeMillis()

                val cycleSnapshots =
                    firestore
                        .collection(
                            "allowances"
                        )
                        .document(
                            studentId
                        )
                        .collection(
                            "cycles"
                        )
                        .get()
                        .await()
                        .documents

                val expenseSnapshots =
                    firestore
                        .collection(
                            "expenses"
                        )
                        .whereEqualTo(
                            "userId",
                            studentId
                        )
                        .get()
                        .await()
                        .documents

                val completedCycles =
                    cycleSnapshots
                        .mapNotNull {
                                snapshot ->

                            snapshotToCycle(
                                snapshot = snapshot,
                                expenseSnapshots = expenseSnapshots
                            )
                        }
                        .filter {
                            it.cycleEndDate < now
                        }
                        .distinctBy {
                            it.cycleId
                        }
                        .sortedWith(
                            compareByDescending<ProviderStudentAllowanceCycleUi> {
                                it.cycleEndDate
                            }.thenByDescending {
                                it.createdAt
                            }
                        )

                adapter.submitList(
                    completedCycles
                )

                if (completedCycles.isEmpty()) {

                    binding.layoutEmptyHistory.visibility =
                        View.VISIBLE

                    binding.rvAllowanceHistory.visibility =
                        View.GONE

                } else {

                    binding.layoutEmptyHistory.visibility =
                        View.GONE

                    binding.rvAllowanceHistory.visibility =
                        View.VISIBLE
                }

            } catch (exception: Exception) {

                android.util.Log.e(
                    "PROVIDER_STUDENT_HISTORY",
                    "Unable to load Student allowance history.",
                    exception
                )

                binding.layoutEmptyHistory.visibility =
                    View.VISIBLE

                binding.rvAllowanceHistory.visibility =
                    View.GONE

                binding.tvEmptyHistory.text =
                    exception.message
                        ?.takeIf {
                            it.isNotBlank()
                        }
                        ?: "Unable to load allowance history."

                Toast.makeText(
                    this@ProviderStudentAllowanceHistoryActivity,
                    "Unable to load Student allowance history.",
                    Toast.LENGTH_LONG
                ).show()

            } finally {

                binding.progressBar.visibility =
                    View.GONE
            }
        }
    }

    private suspend fun validateProviderAccess() {

        val providerId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                ?.trim()

        if (providerId.isNullOrBlank()) {

            throw SecurityException(
                "Unauthorized: No active Provider session."
            )
        }

        if (providerId == studentId) {

            throw SecurityException(
                "Student monitoring cannot be opened for your own account."
            )
        }

        val providerSnapshot =
            firestore
                .collection(
                    "users"
                )
                .document(
                    providerId
                )
                .get()
                .await()

        val providerRole =
            providerSnapshot
                .getString(
                    "role"
                )
                .orEmpty()

        if (
            !providerRole.equals(
                "Provider",
                ignoreCase = true
            )
        ) {

            throw SecurityException(
                "Only Provider accounts can view Student allowance history."
            )
        }

        /*
         * Same link identity used by Provider Monitoring Summary.
         * The Provider must remain linked before historical financial
         * information can be viewed.
         */
        val linkedAccountId =
            "${providerId}_${studentId}"

        val linkedSnapshot =
            firestore
                .collection(
                    "linked_accounts"
                )
                .document(
                    linkedAccountId
                )
                .get()
                .await()

        if (!linkedSnapshot.exists()) {

            throw SecurityException(
                "You are no longer linked to this Student."
            )
        }
    }

    private fun snapshotToCycle(
        snapshot: DocumentSnapshot,
        expenseSnapshots: List<DocumentSnapshot>
    ): ProviderStudentAllowanceCycleUi? {

        val cycleStartDate =
            snapshot.getLong(
                "cycleStartDate"
            )
                ?: return null

        val cycleEndDate =
            snapshot.getLong(
                "cycleEndDate"
            )
                ?: return null

        if (
            cycleStartDate <= 0L ||
            cycleEndDate <= cycleStartDate
        ) {
            return null
        }

        val allowanceAmount =
            snapshot.getDouble(
                "allowanceAmount"
            )
                ?.coerceAtLeast(
                    0.0
                )
                ?: 0.0

        val essentialBudget =
            snapshot.getDouble(
                "essentialBudget"
            )
                ?.coerceAtLeast(
                    0.0
                )
                ?: 0.0

        val nonEssentialBudget =
            snapshot.getDouble(
                "nonEssentialBudget"
            )
                ?.coerceAtLeast(
                    0.0
                )
                ?: 0.0

        val cycleExpenses =
            expenseSnapshots
                .filter {
                        expenseSnapshot ->

                    val isDeleted =
                        expenseSnapshot
                            .getBoolean(
                                "isDeleted"
                            )
                            ?: false

                    val expenseDate =
                        readMillis(
                            expenseSnapshot,
                            "expenseDate"
                        )

                    !isDeleted &&
                            expenseDate != null &&
                            expenseDate in
                            cycleStartDate..cycleEndDate
                }

        val essentialSpent =
            cycleExpenses
                .filter {
                    it.getString(
                        "category"
                    )
                        .orEmpty()
                        .equals(
                            "Essential",
                            ignoreCase = true
                        )
                }
                .sumOf {
                    it.getDouble(
                        "amount"
                    )
                        ?.coerceAtLeast(
                            0.0
                        )
                        ?: 0.0
                }

        val nonEssentialSpent =
            cycleExpenses
                .filter {
                    it.getString(
                        "category"
                    )
                        .orEmpty()
                        .equals(
                            "Non-Essential",
                            ignoreCase = true
                        )
                }
                .sumOf {
                    it.getDouble(
                        "amount"
                    )
                        ?.coerceAtLeast(
                            0.0
                        )
                        ?: 0.0
                }

        val totalSpent =
            (
                    essentialSpent +
                            nonEssentialSpent
                    )
                .coerceAtLeast(
                    0.0
                )

        val remaining =
            (
                    allowanceAmount -
                            totalSpent
                    )
                .coerceAtLeast(
                    0.0
                )

        val createdAt =
            readMillis(
                snapshot,
                "createdAt"
            )
                ?: cycleStartDate

        return ProviderStudentAllowanceCycleUi(
            cycleId =
                snapshot.getString(
                    "cycleId"
                )
                    ?.takeIf {
                        it.isNotBlank()
                    }
                    ?: snapshot.id,

            allowanceAmount =
                allowanceAmount,

            totalSpent =
                totalSpent,

            remainingAllowance =
                remaining,

            essentialBudget =
                essentialBudget,

            nonEssentialBudget =
                nonEssentialBudget,

            essentialSpent =
                essentialSpent,

            nonEssentialSpent =
                nonEssentialSpent,

            allowanceCycle =
                snapshot.getString(
                    "allowanceCycle"
                )
                    .orEmpty()
                    .ifBlank {
                        "Allowance"
                    },

            setBy =
                snapshot.getString(
                    "setBy"
                )
                    .orEmpty()
                    .ifBlank {
                        "Student"
                    },

            cycleStartDate =
                cycleStartDate,

            cycleEndDate =
                cycleEndDate,

            createdAt =
                createdAt
        )
    }

    private fun readMillis(
        snapshot: DocumentSnapshot,
        field: String
    ): Long? {

        val raw =
            snapshot.get(
                field
            )

        return when (raw) {

            is Timestamp ->
                raw.toDate().time

            is Number ->
                raw.toLong()

            else ->
                null
        }
    }
}


data class ProviderStudentAllowanceCycleUi(

    val cycleId: String,

    val allowanceAmount: Double,

    val totalSpent: Double,

    val remainingAllowance: Double,

    val essentialBudget: Double,

    val nonEssentialBudget: Double,

    val essentialSpent: Double,

    val nonEssentialSpent: Double,

    val allowanceCycle: String,

    val setBy: String,

    val cycleStartDate: Long,

    val cycleEndDate: Long,

    val createdAt: Long
)
