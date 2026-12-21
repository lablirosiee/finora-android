package com.example.finora.data.remote

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object ApiClient {

    // ============================================================
    // FINORA PRODUCTION BACKEND
    // ============================================================

    private const val BASE_URL =
        "https://finora-backend-1.onrender.com/"


    // ============================================================
    // HTTP LOGGING
    // ============================================================

    private val logger =
        HttpLoggingInterceptor().apply {

            level =
                HttpLoggingInterceptor.Level.BODY

            /*
             * Never expose the Firebase ID token in Logcat.
             */
            redactHeader(
                "Authorization"
            )
        }


    // ============================================================
    // FIREBASE AUTHENTICATION
    // ============================================================

    private val authInterceptor =
        FirebaseAuthInterceptor()


    // ============================================================
    // OKHTTP CLIENT
    // ============================================================

    private val client =
        OkHttpClient.Builder()

            .connectTimeout(
                30,
                TimeUnit.SECONDS
            )

            .readTimeout(
                60,
                TimeUnit.SECONDS
            )

            .writeTimeout(
                30,
                TimeUnit.SECONDS
            )

            /*
             * Adds:
             *
             * Authorization: Bearer <Firebase ID Token>
             *
             * to authenticated Finora backend requests.
             */
            .addInterceptor(
                authInterceptor
            )

            .addInterceptor(
                logger
            )

            .build()


    // ============================================================
    // RETROFIT API
    // ============================================================

    val api: ApiService by lazy {

        Retrofit.Builder()

            .baseUrl(
                BASE_URL
            )

            .client(
                client
            )

            .addConverterFactory(
                GsonConverterFactory.create()
            )

            .build()

            .create(
                ApiService::class.java
            )
    }
}