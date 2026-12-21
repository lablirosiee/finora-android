package com.example.finora.data.remote

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import okhttp3.Interceptor
import okhttp3.Response

class FirebaseAuthInterceptor : Interceptor {

    override fun intercept(
        chain: Interceptor.Chain
    ): Response {

        val originalRequest =
            chain.request()

        val currentUser =
            FirebaseAuth
                .getInstance()
                .currentUser

        if (currentUser == null) {
            return chain.proceed(
                originalRequest
            )
        }

        return try {

            val idToken =
                runBlocking {
                    currentUser
                        .getIdToken(false)
                        .await()
                        .token
                }

            if (idToken.isNullOrBlank()) {

                chain.proceed(
                    originalRequest
                )

            } else {

                val authenticatedRequest =
                    originalRequest
                        .newBuilder()
                        .header(
                            "Authorization",
                            "Bearer $idToken"
                        )
                        .build()

                chain.proceed(
                    authenticatedRequest
                )
            }

        } catch (e: Exception) {

            chain.proceed(
                originalRequest
            )
        }
    }
}