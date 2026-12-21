package com.example.finora.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.IgnoreExtraProperties

@IgnoreExtraProperties
data class User(
    val uid: String = "",
    val name: String = "",
    val age: Int = 0,
    val role: String = "",
    val email: String = "",
    val allowance: Double = 0.0,
    val allowanceDate: Timestamp? = null,
    val allowanceCycle: String = "",
    val providerId: String? = null,
    val balance: Double = 0.0,
    val fcmToken: String? = null,
    val profileImageUrl: String? = null,
    var isSearchable: Boolean = true,
    val nameLowercase: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)