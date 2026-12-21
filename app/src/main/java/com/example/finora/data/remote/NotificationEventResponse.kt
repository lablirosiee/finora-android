package com.example.finora.data.remote

data class NotificationEventResponse(
    val success: Boolean,
    val notificationId: String? = null,
    val skipped: Boolean = false,
    val message: String = ""
)