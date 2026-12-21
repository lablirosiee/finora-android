package com.example.finora.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName


@IgnoreExtraProperties
data class Expense(
    val expenseId: String = "",
    val userId: String = "",
    val productName: String = "",
    val amount: Double = 0.0,
    val category: String = "",
    val subcategory: String = "",
    val note: String = "",
    val receiptImageUrl: String = "",
    val riskLevel: String = "Low",
    @get:PropertyName("synced")
    val synced: Boolean = false,
    val createdAt: Timestamp = Timestamp.now(),
    val expenseDate: Timestamp = Timestamp.now()
)