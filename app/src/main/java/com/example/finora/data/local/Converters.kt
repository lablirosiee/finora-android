package com.example.finora.data.local

import androidx.room.TypeConverter
import com.example.finora.data.model.ForecastPoint
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class Converters {
    @TypeConverter
    fun fromForecastPointList(value: List<ForecastPoint>?): String? {
        val gson = Gson()
        val type = object : TypeToken<List<ForecastPoint>>() {}.type
        return gson.toJson(value, type)
    }

    @TypeConverter
    fun toForecastPointList(value: String?): List<ForecastPoint>? {
        val gson = Gson()
        val type = object : TypeToken<List<ForecastPoint>>() {}.type
        return gson.fromJson(value, type)
    }
}
