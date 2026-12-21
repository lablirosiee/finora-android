
package com.example.finora.data.remote

data class NotificationEventRequest(
    val eventType: String,
    val studentId: String = "",
    val expenseId: String = ""
)
