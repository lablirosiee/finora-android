package com.example.finora.ui.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.R
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.databinding.ItemExpenseBinding
import com.example.finora.utils.ExpenseIconMapper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ExpenseAdapter(
    private val onDeleteClick: (ExpenseEntity) -> Unit,
    private val onEditClick: (ExpenseEntity) -> Unit,
    private var isReadOnly: Boolean = false,

    /*
     * Optional per-expense access rule.
     *
     * ExpenseActivity uses this to lock expenses that belong to
     * completed allowance cycles while keeping current-cycle
     * expenses editable.
     *
     * Other screens that do not provide a rule keep their existing
     * behavior.
     */
    private val canModifyExpense: ((ExpenseEntity) -> Boolean)? = null
) : ListAdapter<ExpenseEntity, ExpenseAdapter.ExpenseViewHolder>(
    ExpenseDiffCallback()
) {

    fun setReadOnly(
        readOnly: Boolean
    ) {
        isReadOnly =
            readOnly

        notifyDataSetChanged()
    }


    /*
     * Call this whenever the active allowance cycle changes.
     * This forces already-visible rows to re-evaluate whether
     * Edit/Delete should be available.
     */
    fun refreshAccessRules() {
        notifyDataSetChanged()
    }


    inner class ExpenseViewHolder(
        val binding: ItemExpenseBinding
    ) : RecyclerView.ViewHolder(
        binding.root
    )


    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): ExpenseViewHolder {

        val binding =
            ItemExpenseBinding.inflate(
                LayoutInflater.from(
                    parent.context
                ),
                parent,
                false
            )

        return ExpenseViewHolder(
            binding
        )
    }


    override fun onBindViewHolder(
        holder: ExpenseViewHolder,
        position: Int
    ) {

        val expense =
            getItem(
                position
            )

        holder.binding.tvProductName.text =
            expense.productName

        holder.binding.tvCategorySubcategory.text =
            "${expense.category} • ${expense.subcategory}"

        holder.binding.tvAmount.text =
            "-₱%.2f".format(
                expense.amount
            )

        holder.binding.tvDate.text =
            formatDate(
                expense.expenseDate
            )

        val syncIcon =
            if (expense.isSynced) {
                R.drawable.ic_cloud_done
            } else {
                R.drawable.ic_cloud_off
            }

        holder.binding.ivSyncStatus
            .setImageResource(
                syncIcon
            )

        holder.binding.ivCategoryIcon
            .setImageResource(
                ExpenseIconMapper.getExpenseIcon(
                    expense.category,
                    expense.subcategory
                )
            )

        /*
         * A row can be modified only when:
         *
         * 1. the whole adapter is not read-only, AND
         * 2. the optional cycle rule says this specific expense
         *    is still part of the active allowance cycle.
         *
         * Completed-cycle expenses therefore remain historical
         * records and cannot be edited or deleted.
         */
        val canModify =
            !isReadOnly &&
                    (
                            canModifyExpense
                                ?.invoke(
                                    expense
                                )
                                ?: true
                            )

        holder.binding.btnMore.visibility =
            if (canModify) {
                View.VISIBLE
            } else {
                View.GONE
            }

        holder.binding.btnMore
            .setOnClickListener(
                if (canModify) {

                    View.OnClickListener { view ->

                        val popup =
                            PopupMenu(
                                view.context,
                                view
                            )

                        popup.menuInflater
                            .inflate(
                                R.menu.expense_item_menu,
                                popup.menu
                            )

                        popup.setOnMenuItemClickListener { menuItem ->

                            when (menuItem.itemId) {

                                R.id.action_edit -> {

                                    onEditClick(
                                        expense
                                    )

                                    true
                                }

                                R.id.action_delete -> {

                                    onDeleteClick(
                                        expense
                                    )

                                    true
                                }

                                else ->
                                    false
                            }
                        }

                        popup.show()
                    }

                } else {

                    null
                }
            )

        /*
         * Tapping a historical expense must not silently enter
         * edit mode either.
         */
        holder.binding.root
            .setOnClickListener(
                if (canModify) {

                    View.OnClickListener {

                        onEditClick(
                            expense
                        )
                    }

                } else {

                    null
                }
            )

        holder.binding.root.isClickable =
            canModify
    }


    private fun formatDate(
        timestamp: Long
    ): String {

        val sdf =
            SimpleDateFormat(
                "MMM dd, yyyy",
                Locale.getDefault()
            )

        return sdf.format(
            Date(
                timestamp
            )
        )
    }


    fun getExpenseAt(
        position: Int
    ): ExpenseEntity {

        return getItem(
            position
        )
    }


    class ExpenseDiffCallback :
        DiffUtil.ItemCallback<ExpenseEntity>() {

        override fun areItemsTheSame(
            oldItem: ExpenseEntity,
            newItem: ExpenseEntity
        ): Boolean {

            return oldItem.expenseId ==
                    newItem.expenseId
        }


        override fun areContentsTheSame(
            oldItem: ExpenseEntity,
            newItem: ExpenseEntity
        ): Boolean {

            return oldItem ==
                    newItem
        }
    }
}
