package com.example.finora.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.IgnoreExtraProperties

@IgnoreExtraProperties
data class Notification(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val message: String = "",
    val type: String = "",
    val studentId: String? = null,
    val createdAt: Timestamp = Timestamp.now(),
    val isRead: Boolean = false
)