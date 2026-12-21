package com.example.finora.data.remote

data class LinkNotificationResponse(
    val success: Boolean,
    val notificationId: String?,
    val skipped: Boolean,
    val message: String
)