package com.example.finora.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "expenses",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["expenseDate"]),
        Index(value = ["userId", "expenseDate"])
    ]
)
data class ExpenseEntity(

    @PrimaryKey
    val expenseId: String = "",

    val userId: String = "",

    val productName: String = "",

    val amount: Double = 0.0,

    val category: String = "",

    val subcategory: String = "",

    val note: String = "",
    val date: Long = System.currentTimeMillis(),

    val receiptImageUrl: String = "",

    val riskLevel: String = "Low",

    val isSynced: Boolean = false,
    val isUpdated: Boolean = false,
    val isDeleted: Boolean = false,

    val createdAt: Long = System.currentTimeMillis(),

    val expenseDate: Long = System.currentTimeMillis()


)