package com.example.finora.data.model

data class LinkedAccount(
    val providerId: String = "",
    val providerName: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val relationship: String = "",
    val linkedAt: Long = System.currentTimeMillis()
)
