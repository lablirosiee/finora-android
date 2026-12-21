package com.example.finora.utils

import android.content.Context
import com.example.finora.data.local.ExpenseEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Helper class to export expense data as CSV for future GRU model training.
 */
object TrainingDatasetExporter {

    fun exportToCsv(context: Context, expenses: List<ExpenseEntity>): File? {
        if (expenses.isEmpty()) return null

        val fileName = "expenses_dataset_${System.currentTimeMillis()}.csv"
        val file = File(context.cacheDir, fileName)

        return try {
            file.writer().use { writer ->
                // CSV Header
                writer.write("expenseId,userId,amount,category,date,dayOfWeek,isWeekend\n")

                val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                val dayFormat = SimpleDateFormat("EEEE", Locale.getDefault())

                expenses.sortedBy { it.expenseDate }.forEach { expense ->
                    val date = Date(expense.expenseDate)
                    val dateStr = dateFormat.format(date)
                    val dayOfWeek = dayFormat.format(date)
                    val isWeekend = if (dayOfWeek == "Saturday" || dayOfWeek == "Sunday") 1 else 0

                    writer.write("${expense.expenseId},${expense.userId},${expense.amount},${expense.category},$dateStr,$dayOfWeek,$isWeekend\n")
                }
            }
            file
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
