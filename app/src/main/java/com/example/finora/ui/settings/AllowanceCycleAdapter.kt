package com.example.finora.ui.settings

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.R
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.databinding.ItemAllowanceHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class AllowanceCycleAdapter(
    private val onItemClick: (AllowanceEntity) -> Unit
) : ListAdapter<
        AllowanceEntity,
        AllowanceCycleAdapter.ViewHolder
        >(DiffCallback) {

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): ViewHolder {

        val binding =
            ItemAllowanceHistoryBinding.inflate(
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
        ItemAllowanceHistoryBinding
    ) : RecyclerView.ViewHolder(
        binding.root
    ) {

        fun bind(
            allowance: AllowanceEntity
        ) {

            val dateFormatter =
                SimpleDateFormat(
                    "MMM dd",
                    Locale.getDefault()
                )

            val yearFormatter =
                SimpleDateFormat(
                    "yyyy",
                    Locale.getDefault()
                )

            val startDate =
                dateFormatter.format(
                    Date(
                        allowance.cycleStartDate
                    )
                )

            val endDate =
                dateFormatter.format(
                    Date(
                        allowance.cycleEndDate
                    )
                )

            val year =
                yearFormatter.format(
                    Date(
                        allowance.cycleEndDate
                    )
                )

            val context =
                binding.root.context

            binding.tvCycleDates.text =
                context.getString(
                    R.string.cycle_format,
                    startDate,
                    endDate,
                    year
                )

            binding.tvCycleAmount.text =
                formatCurrency(
                    allowance.allowanceAmount
                )

            binding.tvCycleType.text =
                context.getString(
                    R.string.cycle_type_format,
                    allowance.allowanceCycle
                )

            /*
             * This value is the stored cycle snapshot.
             *
             * The Cycle Breakdown screen recalculates the final
             * spent/remaining values from the actual non-deleted
             * expenses belonging to this cycle, which is the
             * authoritative historical breakdown.
             */
            val storedRemaining =
                allowance.remainingAllowance
                    .coerceAtLeast(0.0)

            binding.tvRemainingAmount.text =
                context.getString(
                    R.string.remaining_format,
                    formatCurrency(
                        storedRemaining
                    )
                )

            val storedSpent =
                (
                        allowance.allowanceAmount -
                                storedRemaining
                        )
                    .coerceAtLeast(0.0)

            val progress =
                if (
                    allowance.allowanceAmount > 0.0
                ) {

                    (
                            storedSpent /
                                    allowance.allowanceAmount *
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
                progress

            binding.root
                .setOnClickListener {

                    onItemClick(
                        allowance
                    )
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

    companion object DiffCallback :
        DiffUtil.ItemCallback<AllowanceEntity>() {

        override fun areItemsTheSame(
            oldItem: AllowanceEntity,
            newItem: AllowanceEntity
        ): Boolean {

            /*
             * cycleId is stable across Room/Firebase restore.
             * Local Room IDs are not.
             */
            return when {

                oldItem.cycleId.isNotBlank() &&
                        newItem.cycleId.isNotBlank() ->

                    oldItem.cycleId ==
                            newItem.cycleId

                else ->

                    oldItem.userId ==
                            newItem.userId &&
                            oldItem.cycleStartDate ==
                            newItem.cycleStartDate &&
                            oldItem.cycleEndDate ==
                            newItem.cycleEndDate
            }
        }

        override fun areContentsTheSame(
            oldItem: AllowanceEntity,
            newItem: AllowanceEntity
        ): Boolean {

            return oldItem ==
                    newItem
        }
    }
}
