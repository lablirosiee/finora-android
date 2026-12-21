package com.example.finora.data.repository

import android.util.Log
import com.example.finora.data.model.CategorySuggestion
import com.example.finora.data.remote.ExpenseClassificationRequest
import com.example.finora.data.remote.RetrofitClient
import com.example.finora.utils.ExpenseCategoryClassifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ExpenseClassificationRepository {

    companion object {
        private const val TAG = "EXPENSE_AI"
    }


    // ============================================================
    // CLASSIFY EXPENSE
    // ============================================================

    suspend fun classifyExpense(
        productName: String,
        note: String,
        ocrText: String
    ): CategorySuggestion = withContext(Dispatchers.IO) {

        val cleanProductName =
            productName.trim()

        val cleanNote =
            note.trim()

        val cleanOcrText =
            ocrText.trim()


        // --------------------------------------------------------
        // EMPTY INPUT
        // --------------------------------------------------------

        if (
            cleanProductName.isBlank() &&
            cleanNote.isBlank() &&
            cleanOcrText.isBlank()
        ) {

            return@withContext CategorySuggestion()
        }


        // --------------------------------------------------------
        // PRIMARY:
        // TRAINED ML MODEL THROUGH FASTAPI
        // --------------------------------------------------------

        try {

            val response =
                RetrofitClient.apiService.classifyExpense(
                    ExpenseClassificationRequest(
                        productName = cleanProductName,
                        note = cleanNote,
                        ocrText = cleanOcrText
                    )
                )


            if (response.isSuccessful) {

                val body =
                    response.body()


                if (
                    body != null &&
                    body.category.isNotBlank() &&
                    body.subcategory.isNotBlank()
                ) {

                    Log.d(
                        TAG,
                        """
                        ML classification successful
                        Product: $cleanProductName
                        Category: ${body.category}
                        Subcategory: ${body.subcategory}
                        Confidence: ${body.confidence}
                        Source: ${body.source}
                        """.trimIndent()
                    )


                    return@withContext CategorySuggestion(
                        category = body.category,
                        subcategory = body.subcategory,
                        confidence = body.confidence,
                        source = body.source.ifBlank {
                            "ML"
                        }
                    )
                }


                Log.w(
                    TAG,
                    "ML API returned an empty or invalid classification. " +
                            "Using keyword fallback."
                )


            } else {

                Log.w(
                    TAG,
                    "ML API returned HTTP ${response.code()}. " +
                            "Using keyword fallback."
                )
            }


        } catch (cancellation: CancellationException) {

            /*
             * Cancellation is expected when:
             *
             * - the user continues typing,
             * - a newer classification request replaces the previous one,
             * - the Activity is stopped/destroyed.
             *
             * Never treat coroutine cancellation as an ML/API failure.
             * Re-throw it so structured concurrency works correctly.
             */
            throw cancellation


        } catch (exception: Exception) {

            /*
             * Genuine API/network/runtime failure.
             *
             * Finora remains usable because the local weighted-keyword
             * classifier is used below as a fallback.
             */
            Log.e(
                TAG,
                "ML classification failed. " +
                        "Using keyword fallback: ${exception.message}",
                exception
            )
        }


        // --------------------------------------------------------
        // FALLBACK:
        // LOCAL WEIGHTED KEYWORD CLASSIFIER
        // --------------------------------------------------------

        val fallback =
            ExpenseCategoryClassifier.classify(
                productName = cleanProductName,
                note = cleanNote,
                ocrText = cleanOcrText
            )


        Log.d(
            TAG,
            """
            Keyword fallback result
            Category: ${fallback.category}
            Subcategory: ${fallback.subcategory}
            Confidence: ${fallback.confidence}
            Source: ${fallback.source}
            """.trimIndent()
        )


        fallback
    }
}