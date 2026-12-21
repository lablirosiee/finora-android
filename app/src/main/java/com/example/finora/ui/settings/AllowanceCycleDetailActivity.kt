package com.example.finora.ui.settings

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.LiveData
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.databinding.ActivityAllowanceCycleDetailBinding
import com.example.finora.ui.home.ExpenseAdapter
import com.google.firebase.auth.FirebaseAuth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AllowanceCycleDetailActivity :
    AppCompatActivity() {

    private lateinit var binding:
            ActivityAllowanceCycleDetailBinding

    private lateinit var adapter:
            ExpenseAdapter

    private val database by lazy {
        AppDatabase.getDatabase(this)
    }

    private val userId: String
        get() =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                .orEmpty()

    private var allowanceId: Int =
        0

    private var cycleId: String =
        ""

    private var observedExpensesSource:
            LiveData<List<ExpenseEntity>>? =
        null

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(
            savedInstanceState
        )

        binding =
            ActivityAllowanceCycleDetailBinding
                .inflate(
                    layoutInflater
                )

        setContentView(
            binding.root
        )

        allowanceId =
            intent.getIntExtra(
                "EXTRA_ALLOWANCE_ID",
                0
            )

        cycleId =
            intent.getStringExtra(
                "EXTRA_CYCLE_ID"
            )
                .orEmpty()
                .trim()

        setupToolbar()
        setupRecyclerView()
        observeAllowance()
    }

    private fun setupToolbar() {

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }
    }

    private fun setupRecyclerView() {

        /*
         * Completed allowance-cycle details are permanently
         * read-only.
         */
        adapter =
            ExpenseAdapter(

                onDeleteClick = {
                    // Historical cycle: intentionally disabled.
                },

                onEditClick = {
                    // Historical cycle: intentionally disabled.
                },

                isReadOnly =
                    true
            )

        binding.rvCycleExpenses.apply {

            layoutManager =
                LinearLayoutManager(
                    this@AllowanceCycleDetailActivity
                )

            adapter =
                this@AllowanceCycleDetailActivity.adapter
        }
    }

    private fun observeAllowance() {

        if (userId.isBlank()) {
            finish()
            return
        }

        /*
         * Prefer stable cycleId because Room IDs can change after
         * Firebase restore. Fall back to local ID only for legacy
         * records/screens that do not yet pass cycleId.
         */
        if (cycleId.isNotBlank()) {

            observeAllowanceByCycleId()

        } else if (allowanceId > 0) {

            observeAllowanceByLocalId()

        } else {

            finish()
        }
    }

    private fun observeAllowanceByCycleId() {

        database.allowanceDao()
            .getAllAllowances(
                userId
            )
            .observe(this) { allowances ->

                val allowance =
                    allowances
                        .orEmpty()
                        .firstOrNull {
                            it.cycleId ==
                                    cycleId
                        }

                if (allowance != null) {

                    renderAllowance(
                        allowance
                    )
                }
            }
    }

    private fun observeAllowanceByLocalId() {

        database.allowanceDao()
            .getAllowanceById(
                allowanceId =
                    allowanceId,
                userId =
                    userId
            )
            .observe(this) { allowance ->

                if (allowance != null) {

                    renderAllowance(
                        allowance
                    )
                }
            }
    }

    private fun renderAllowance(
        allowance: AllowanceEntity
    ) {

        val dateFormatter =
            SimpleDateFormat(
                "MMM dd, yyyy",
                Locale.getDefault()
            )

        val dateRange =
            "${
                dateFormatter.format(
                    Date(
                        allowance.cycleStartDate
                    )
                )
            } - ${
                dateFormatter.format(
                    Date(
                        allowance.cycleEndDate
                    )
                )
            }"

        binding.tvDetailCycleDates.text =
            dateRange

        binding.tvDetailAllocated.text =
            formatCurrency(
                allowance.allowanceAmount
            )

        /*
         * Do NOT trust allowance.remainingAllowance as the final
         * historical calculation here.
         *
         * We calculate the breakdown from the actual non-deleted
         * expenses whose expenseDate belongs to this exact cycle.
         */
        observeCycleExpenses(
            allowance =
                allowance
        )
    }

    private fun observeCycleExpenses(
        allowance: AllowanceEntity
    ) {

        observedExpensesSource
            ?.removeObservers(
                this
            )

        val source =
            database.expenseDao()
                .getExpensesByUser(
                    userId
                )

        observedExpensesSource =
            source

        source.observe(this) { expenses ->

            val cycleExpenses =
                expenses
                    .orEmpty()
                    .filter { expense ->

                        !expense.isDeleted &&
                                expense.expenseDate >=
                                allowance.cycleStartDate &&
                                expense.expenseDate <=
                                allowance.cycleEndDate
                    }
                    .sortedWith(
                        compareByDescending<ExpenseEntity> {
                            it.expenseDate
                        }.thenByDescending {
                            it.createdAt
                        }
                    )

            val spent =
                cycleExpenses
                    .sumOf {
                        it.amount
                    }
                    .coerceAtLeast(
                        0.0
                    )

            val remaining =
                (
                        allowance.allowanceAmount -
                                spent
                        )
                    .coerceAtLeast(
                        0.0
                    )

            binding.tvDetailSpent.text =
                formatCurrency(
                    spent
                )

            binding.tvDetailRemaining.text =
                formatCurrency(
                    remaining
                )

            adapter.submitList(
                cycleExpenses
            )

            binding.rvCycleExpenses.visibility =
                if (
                    cycleExpenses.isEmpty()
                ) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
        }
    }

    private fun formatCurrency(
        amount: Double
    ): String {

        return String.format(
            Locale.getDefault(),
            "₱%,.2f",
            amount
        )
    }
}
