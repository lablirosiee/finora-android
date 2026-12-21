package com.example.finora.ui.expense

import java.util.UUID

/**
 * Temporary editable model used only while reviewing items detected
 * from a scanned receipt.
 *
 * It is intentionally separate from ExpenseEntity because the user
 * may still edit or remove OCR-detected items before saving.
 */
data class OcrExpenseItem(
    val id: String = UUID.randomUUID().toString(),
    var productName: String,
    var amount: Double,
    var category: String = "",
    var subcategory: String = ""
)
