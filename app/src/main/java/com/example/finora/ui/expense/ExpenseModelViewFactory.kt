package com.example.finora.ui.expense

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.remote.FirebaseExpenseService
import com.example.finora.data.repository.ExpenseRepository
import com.example.finora.data.repository.NotificationRepository

class ExpenseViewModelFactory(
    private val application: Application
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        modelClass: Class<T>
    ): T {

        if (modelClass.isAssignableFrom(ExpenseViewModel::class.java)) {

            val dao = AppDatabase
                .getDatabase(application)
                .expenseDao()

            val firebaseService = FirebaseExpenseService()

            val repository = ExpenseRepository(
                dao = dao,
                firebaseService = firebaseService,
                notificationRepository = NotificationRepository()
            )

            return ExpenseViewModel(repository) as T
        }

        throw IllegalArgumentException(
            "Unknown ViewModel class"
        )
    }
}