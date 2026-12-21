package com.example.finora.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ForecastDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertForecast(forecast: ForecastEntity)

    @Query("SELECT * FROM forecasts WHERE userId = :userId LIMIT 1")
    suspend fun getLatestForecast(userId: String): ForecastEntity?

    @Query("SELECT * FROM forecasts WHERE userId = :userId LIMIT 1")
    fun observeLatestForecast(userId: String): Flow<ForecastEntity?>

    @Query("DELETE FROM forecasts WHERE userId = :userId")
    suspend fun deleteForecast(userId: String)
}
