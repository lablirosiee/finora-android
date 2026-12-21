package com.example.finora.ui.monitoring

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.R
import com.example.finora.data.model.LinkedAccount
import com.example.finora.databinding.ItemLinkedStudentBinding
import com.google.android.material.color.MaterialColors
import java.util.Locale

class LinkedStudentAdapter(
    private val onViewSummary: (LinkedAccount) -> Unit
) : ListAdapter<
        LinkedStudentUIModel,
        LinkedStudentAdapter.ViewHolder
        >(DiffCallback) {

    inner class ViewHolder(
        private val binding: ItemLinkedStudentBinding
    ) : RecyclerView.ViewHolder(
        binding.root
    ) {

        fun bind(
            uiModel: LinkedStudentUIModel
        ) {

            val account =
                uiModel.account

            val summary =
                uiModel.summary

            binding.tvName.text =
                account.studentName

            binding.tvRelationship.text =
                account.relationship

            binding.tvProfileInitial.text =
                if (
                    account.studentName.isNotEmpty()
                ) {
                    account.studentName[0]
                        .uppercaseChar()
                        .toString()
                } else {
                    "S"
                }

            binding.btnViewSummary
                .setOnClickListener {

                    onViewSummary(
                        account
                    )
                }

            // ---------------------------------------------------------
            // NO SUMMARY YET
            // ---------------------------------------------------------

            if (summary == null) {

                binding.tvRemainingLabel.text =
                    "Remaining Allowance"

                binding.tvRemainingAllowance.text =
                    "Loading..."

                binding.tvRiskLabel.text =
                    "Risk Level"

                binding.tvRiskLevel.text =
                    "—"

                applyNeutralRiskColor()

                return
            }

            val now =
                System.currentTimeMillis()

            val hasCycleRecord =
                summary.cycleStartDate > 0L &&
                        summary.cycleEndDate >
                        summary.cycleStartDate

            val hasActiveCycle =
                hasCycleRecord &&
                        now in
                        summary.cycleStartDate..
                        summary.cycleEndDate

            val hasEndedCycle =
                hasCycleRecord &&
                        now >
                        summary.cycleEndDate

            // ---------------------------------------------------------
            // ACTIVE ALLOWANCE CYCLE
            // ---------------------------------------------------------

            if (hasActiveCycle) {

                binding.tvRemainingLabel.text =
                    "Remaining Allowance"

                binding.tvRemainingAllowance.text =
                    String.format(
                        Locale.getDefault(),
                        "₱%,.2f",
                        summary.remainingAllowance
                            .coerceAtLeast(
                                0.0
                            )
                    )

                binding.tvRiskLabel.text =
                    "Risk Level"

                val riskLevelUpper =
                    summary.riskLevel
                        .trim()
                        .uppercase(
                            Locale.getDefault()
                        )

                val displayRisk =
                    when (riskLevelUpper) {

                        "MEDIUM" ->
                            "MODERATE"

                        "",
                        "NOT AVAILABLE",
                        "N/A" ->
                            "Not Available"

                        else ->
                            riskLevelUpper
                    }

                binding.tvRiskLevel.text =
                    displayRisk

                applyRiskColor(
                    riskLevelUpper
                )

                return
            }

            // ---------------------------------------------------------
            // ENDED / NO ACTIVE CYCLE
            // ---------------------------------------------------------
            //
            // Remaining allowance is a CURRENT-CYCLE value.
            // Never show the previous cycle's stored balance here.
            // Historical values belong in Allowance History.
            // ---------------------------------------------------------

            binding.tvRemainingLabel.text =
                "Remaining Allowance"

            binding.tvRemainingAllowance.text =
                "—"

            binding.tvRiskLabel.text =
                "Cycle Status"

            binding.tvRiskLevel.text =
                when {

                    hasEndedCycle ->
                        "Cycle Ended"

                    !hasCycleRecord ->
                        "No Active Cycle"

                    else ->
                        "Not Active"
                }

            applyNeutralRiskColor()
        }

        private fun applyRiskColor(
            riskLevelUpper: String
        ) {

            val context =
                binding.root.context

            val color =
                when (riskLevelUpper) {

                    "CRITICAL",
                    "HIGH" ->
                        ContextCompat.getColor(
                            context,
                            R.color.error_red
                        )

                    "MODERATE",
                    "MEDIUM" ->
                        ContextCompat.getColor(
                            context,
                            R.color.warning_orange
                        )

                    "LOW" ->
                        ContextCompat.getColor(
                            context,
                            R.color.success_green
                        )

                    else ->
                        MaterialColors.getColor(
                            binding.root,
                            com.google.android.material.R.attr.colorOnSurface
                        )
                }

            binding.tvRiskLevel
                .setTextColor(
                    color
                )
        }

        private fun applyNeutralRiskColor() {

            val color =
                MaterialColors.getColor(
                    binding.root,
                    com.google.android.material.R.attr.colorOnSurface
                )

            binding.tvRiskLevel
                .setTextColor(
                    color
                )
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): ViewHolder {

        return ViewHolder(
            ItemLinkedStudentBinding.inflate(
                LayoutInflater.from(
                    parent.context
                ),
                parent,
                false
            )
        )
    }

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int
    ) {

        holder.bind(
            getItem(
                position
            )
        )
    }

    object DiffCallback :
        DiffUtil.ItemCallback<
                LinkedStudentUIModel
                >() {

        override fun areItemsTheSame(
            oldItem: LinkedStudentUIModel,
            newItem: LinkedStudentUIModel
        ): Boolean {

            return oldItem.account.studentId ==
                    newItem.account.studentId
        }

        override fun areContentsTheSame(
            oldItem: LinkedStudentUIModel,
            newItem: LinkedStudentUIModel
        ): Boolean {

            return oldItem ==
                    newItem
        }
    }
}
