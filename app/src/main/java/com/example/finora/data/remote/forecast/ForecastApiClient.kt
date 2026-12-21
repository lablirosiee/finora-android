package com.example.finora.data.remote.forecast

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object ForecastApiClient {

    private const val BASE_URL =
        "https://finora-backend-1.onrender.com/"

    private val loggingInterceptor =
        HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }

    private val client =
        OkHttpClient.Builder()

            // Time allowed to establish connection to Render.
            .connectTimeout(
                30,
                TimeUnit.SECONDS
            )

            // V8 forecasting may take longer when Render wakes up
            // and loads the TensorFlow/GRU models.
            .readTimeout(
                120,
                TimeUnit.SECONDS
            )

            .writeTimeout(
                30,
                TimeUnit.SECONDS
            )

            // Maximum duration of the complete HTTP call.
            .callTimeout(
                150,
                TimeUnit.SECONDS
            )

            .addInterceptor(
                loggingInterceptor
            )

            .build()

    val api: ForecastApiService by lazy {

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
                ForecastApiService::class.java
            )
    }
}