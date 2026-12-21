package com.example.finora.data.remote

data class UnlinkAccountsRequest(
    val providerId: String,
    val studentId: String
)