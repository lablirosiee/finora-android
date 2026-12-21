package com.example.finora.ui.expense

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.finora.databinding.ItemOcrExpenseBinding
import java.util.Locale

class OcrExpenseItemAdapter(
    private val onItemChanged: (List<OcrExpenseItem>) -> Unit
) : RecyclerView.Adapter<OcrExpenseItemAdapter.OcrExpenseViewHolder>() {

    private val items =
        mutableListOf<OcrExpenseItem>()

    private val categories =
        listOf(
            "Essential",
            "Non-Essential"
        )

    private val essentialSubcategories =
        listOf(
            "Food",
            "Rent",
            "Electricity",
            "Transportation",
            "School",
            "Medicine",
            "Bills",
            "Others"
        )

    private val nonEssentialSubcategories =
        listOf(
            "Entertainment",
            "Shopping",
            "Gaming",
            "Dining Out",
            "Travel",
            "Subscriptions",
            "Lifestyle",
            "Others"
        )

    fun submitItems(
        newItems: List<OcrExpenseItem>
    ) {

        items.clear()

        items.addAll(
            newItems.map {
                it.copy()
            }
        )

        notifyDataSetChanged()

        dispatchItemsChanged()
    }

    fun addItem(
        item: OcrExpenseItem =
            OcrExpenseItem(
                productName = "",
                amount = 0.0
            )
    ) {

        items.add(
            item
        )

        notifyItemInserted(
            items.lastIndex
        )

        dispatchItemsChanged()
    }

    fun getItems(): List<OcrExpenseItem> {

        return items.map {
            it.copy()
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): OcrExpenseViewHolder {

        val binding =
            ItemOcrExpenseBinding.inflate(
                LayoutInflater.from(
                    parent.context
                ),
                parent,
                false
            )

        return OcrExpenseViewHolder(
            binding
        )
    }

    override fun onBindViewHolder(
        holder: OcrExpenseViewHolder,
        position: Int
    ) {

        holder.bind(
            items[position]
        )
    }

    override fun getItemCount(): Int =
        items.size

    inner class OcrExpenseViewHolder(
        private val binding: ItemOcrExpenseBinding
    ) : RecyclerView.ViewHolder(
        binding.root
    ) {

        private var nameWatcher: TextWatcher? =
            null

        private var amountWatcher: TextWatcher? =
            null

        fun bind(
            item: OcrExpenseItem
        ) {

            nameWatcher?.let {
                binding.etOcrItemName
                    .removeTextChangedListener(it)
            }

            amountWatcher?.let {
                binding.etOcrItemAmount
                    .removeTextChangedListener(it)
            }

            binding.etOcrItemName
                .setText(
                    item.productName
                )

            binding.etOcrItemAmount
                .setText(
                    if (item.amount > 0.0) {
                        String.format(
                            Locale.US,
                            "%.2f",
                            item.amount
                        )
                    } else {
                        ""
                    }
                )

            setupCategoryDropdown(
                item
            )

            setupSubcategoryDropdown(
                item
            )

            binding.actvOcrItemCategory
                .setText(
                    item.category,
                    false
                )

            binding.actvOcrItemSubcategory
                .setText(
                    item.subcategory,
                    false
                )

            nameWatcher =
                object : TextWatcher {

                    override fun beforeTextChanged(
                        s: CharSequence?,
                        start: Int,
                        count: Int,
                        after: Int
                    ) = Unit

                    override fun onTextChanged(
                        s: CharSequence?,
                        start: Int,
                        before: Int,
                        count: Int
                    ) {

                        val position =
                            adapterPosition

                        if (
                            position == RecyclerView.NO_POSITION
                        ) {
                            return
                        }

                        items[position].productName =
                            s
                                ?.toString()
                                ?.trim()
                                .orEmpty()

                        dispatchItemsChanged()
                    }

                    override fun afterTextChanged(
                        s: Editable?
                    ) = Unit
                }

            binding.etOcrItemName
                .addTextChangedListener(
                    nameWatcher
                )

            amountWatcher =
                object : TextWatcher {

                    override fun beforeTextChanged(
                        s: CharSequence?,
                        start: Int,
                        count: Int,
                        after: Int
                    ) = Unit

                    override fun onTextChanged(
                        s: CharSequence?,
                        start: Int,
                        before: Int,
                        count: Int
                    ) {

                        val position =
                            adapterPosition

                        if (
                            position == RecyclerView.NO_POSITION
                        ) {
                            return
                        }

                        val amount =
                            s
                                ?.toString()
                                ?.trim()
                                ?.toDoubleOrNull()
                                ?: 0.0

                        items[position].amount =
                            amount

                        dispatchItemsChanged()
                    }

                    override fun afterTextChanged(
                        s: Editable?
                    ) = Unit
                }

            binding.etOcrItemAmount
                .addTextChangedListener(
                    amountWatcher
                )

            binding.btnRemoveOcrItem
                .setOnClickListener {

                    val position =
                        adapterPosition

                    if (
                        position == RecyclerView.NO_POSITION
                    ) {
                        return@setOnClickListener
                    }

                    items.removeAt(
                        position
                    )

                    notifyItemRemoved(
                        position
                    )

                    notifyItemRangeChanged(
                        position,
                        items.size - position
                    )

                    dispatchItemsChanged()
                }
        }

        private fun setupCategoryDropdown(
            item: OcrExpenseItem
        ) {

            val adapter =
                ArrayAdapter(
                    binding.root.context,
                    android.R.layout.simple_dropdown_item_1line,
                    categories
                )

            binding.actvOcrItemCategory
                .setAdapter(
                    adapter
                )

            binding.actvOcrItemCategory
                .setOnItemClickListener {
                        _, _, position, _ ->

                    val adapterPosition =
                        adapterPosition

                    if (
                        adapterPosition == RecyclerView.NO_POSITION
                    ) {
                        return@setOnItemClickListener
                    }

                    val selectedCategory =
                        categories[position]

                    item.category =
                        selectedCategory

                    items[adapterPosition].category =
                        selectedCategory

                    /*
                     * A category change can make the current subcategory
                     * invalid, so clear it and rebuild the dropdown.
                     */
                    item.subcategory =
                        ""

                    items[adapterPosition].subcategory =
                        ""

                    binding.actvOcrItemSubcategory
                        .setText(
                            "",
                            false
                        )

                    setupSubcategoryDropdown(
                        item
                    )

                    dispatchItemsChanged()
                }
        }

        private fun setupSubcategoryDropdown(
            item: OcrExpenseItem
        ) {

            val subcategories =
                when (
                    item.category
                ) {

                    "Essential" ->
                        essentialSubcategories

                    "Non-Essential" ->
                        nonEssentialSubcategories

                    else ->
                        emptyList()
                }

            val adapter =
                ArrayAdapter(
                    binding.root.context,
                    android.R.layout.simple_dropdown_item_1line,
                    subcategories
                )

            binding.actvOcrItemSubcategory
                .setAdapter(
                    adapter
                )

            binding.actvOcrItemSubcategory
                .setOnItemClickListener {
                        _, _, position, _ ->

                    val adapterPosition =
                        adapterPosition

                    if (
                        adapterPosition == RecyclerView.NO_POSITION
                    ) {
                        return@setOnItemClickListener
                    }

                    val selectedSubcategory =
                        subcategories[position]

                    item.subcategory =
                        selectedSubcategory

                    items[adapterPosition].subcategory =
                        selectedSubcategory

                    dispatchItemsChanged()
                }
        }
    }

    private fun dispatchItemsChanged() {

        onItemChanged(
            getItems()
        )
    }
}
