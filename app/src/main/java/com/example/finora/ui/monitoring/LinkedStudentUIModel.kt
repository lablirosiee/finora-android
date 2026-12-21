package com.example.finora.ui.monitoring

import com.example.finora.data.model.LinkedAccount
import com.example.finora.data.model.MonitoringSummary

data class LinkedStudentUIModel(
    val account: LinkedAccount,
    val summary: MonitoringSummary? = null
)
