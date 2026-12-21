package com.example.finora.data.remote

data class FcmSendRequest(
    val userId: String,
    val type: String,
    val title: String,
    val message: String,
    val notificationId: String = "",
    val studentId: String = ""
)