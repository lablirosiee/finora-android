package com.example.finora.data.model

data class LinkRequest(
    val requestId: String = "",
    val providerId: String = "",
    val providerName: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val relationship: String = "",
    val status: String = "Pending", // Pending, Approved, Declined, Expired
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + (7 * 24 * 60 * 60 * 1000), // 7 days
    val updatedAt: Long = System.currentTimeMillis()
)
