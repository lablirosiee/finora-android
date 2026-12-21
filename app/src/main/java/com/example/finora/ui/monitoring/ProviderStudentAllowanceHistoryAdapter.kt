package com.example.finora.ui.monitoring

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.databinding.ItemProviderStudentAllowanceHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class ProviderStudentAllowanceHistoryAdapter :
    ListAdapter<
            ProviderStudentAllowanceCycleUi,
            ProviderStudentAllowanceHistoryAdapter.ViewHolder
            >(DiffCallback) {

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): ViewHolder {

        val binding =
            ItemProviderStudentAllowanceHistoryBinding.inflate(
                LayoutInflater.from(
                    parent.context
                ),
                parent,
                false
            )

        return ViewHolder(
            binding
        )
    }

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int
    ) {

        holder.bind(
            getItem(position)
        )
    }

    inner class ViewHolder(
        private val binding:
        ItemProviderStudentAllowanceHistoryBinding
    ) : RecyclerView.ViewHolder(
        binding.root
    ) {

        fun bind(
            cycle: ProviderStudentAllowanceCycleUi
        ) {

            val dateFormat =
                SimpleDateFormat(
                    "MMM dd",
                    Locale.getDefault()
                )

            val yearFormat =
                SimpleDateFormat(
                    "yyyy",
                    Locale.getDefault()
                )

            val start =
                dateFormat.format(
                    Date(
                        cycle.cycleStartDate
                    )
                )

            val end =
                dateFormat.format(
                    Date(
                        cycle.cycleEndDate
                    )
                )

            val year =
                yearFormat.format(
                    Date(
                        cycle.cycleEndDate
                    )
                )

            binding.tvCycleDates.text =
                "$start - $end, $year"

            binding.tvCycleType.text =
                "${cycle.allowanceCycle} • Set by ${cycle.setBy}"

            binding.tvAllowanceAmount.text =
                formatCurrency(
                    cycle.allowanceAmount
                )

            binding.tvSpent.text =
                formatCurrency(
                    cycle.totalSpent
                )

            binding.tvRemaining.text =
                formatCurrency(
                    cycle.remainingAllowance
                )

            binding.tvEssentialSummary.text =
                "Essential: ${
                    formatCurrency(
                        cycle.essentialSpent
                    )
                } of ${
                    formatCurrency(
                        cycle.essentialBudget
                    )
                }"

            binding.tvNonEssentialSummary.text =
                "Non-Essential: ${
                    formatCurrency(
                        cycle.nonEssentialSpent
                    )
                } of ${
                    formatCurrency(
                        cycle.nonEssentialBudget
                    )
                }"

            val utilization =
                if (
                    cycle.allowanceAmount > 0.0
                ) {

                    (
                            cycle.totalSpent /
                                    cycle.allowanceAmount *
                                    100.0
                            )
                        .roundToInt()
                        .coerceIn(
                            0,
                            100
                        )

                } else {

                    0
                }

            binding.progressSpent.progress =
                utilization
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

    companion object DiffCallback :
        DiffUtil.ItemCallback<
                ProviderStudentAllowanceCycleUi
                >() {

        override fun areItemsTheSame(
            oldItem: ProviderStudentAllowanceCycleUi,
            newItem: ProviderStudentAllowanceCycleUi
        ): Boolean {

            return oldItem.cycleId ==
                    newItem.cycleId
        }

        override fun areContentsTheSame(
            oldItem: ProviderStudentAllowanceCycleUi,
            newItem: ProviderStudentAllowanceCycleUi
        ): Boolean {

            return oldItem ==
                    newItem
        }
    }
}
