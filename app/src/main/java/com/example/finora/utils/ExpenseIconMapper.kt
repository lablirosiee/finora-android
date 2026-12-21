package com.example.finora.utils

import com.example.finora.R

object ExpenseIconMapper {

    fun getExpenseIcon(category: String, subCategory: String): Int {
        return when (subCategory.lowercase()) {
            "food" -> R.drawable.ic_category_food
            "fast food" -> R.drawable.ic_fast_food
            "restaurant", "dining out" -> R.drawable.ic_restaurant
            "groceries" -> R.drawable.ic_grocery
            "transportation" -> R.drawable.ic_transportation
            "public transport", "bus" -> R.drawable.ic_bus
            "fuel" -> R.drawable.ic_fuel
            "school", "school supplies" -> R.drawable.ic_school_supplies
            "books" -> R.drawable.ic_book
            "printing" -> R.drawable.ic_print
            "tuition" -> R.drawable.ic_tuition
            "rent" -> R.drawable.ic_home
            "utilities", "electricity" -> R.drawable.ic_electricity
            "water" -> R.drawable.ic_water
            "internet", "wifi" -> R.drawable.ic_wifi
            "medical", "health" -> R.drawable.ic_medical
            "medicine" -> R.drawable.ic_medicine
            "snacks" -> R.drawable.ic_snacks
            "coffee" -> R.drawable.ic_coffee
            "milk tea", "milktea" -> R.drawable.ic_milktea
            "gaming" -> R.drawable.ic_gaming
            "mobile legends", "valorant", "game controller" -> R.drawable.ic_game_controller
            "entertainment", "movie" -> R.drawable.ic_movie
            "movies" -> R.drawable.ic_movie
            "streaming" -> R.drawable.ic_streaming
            "shopping" -> R.drawable.ic_shopping
            "clothing" -> R.drawable.ic_clothing
            "accessories" -> R.drawable.ic_accessories
            "night out", "nightlife" -> R.drawable.ic_nightlife
            "travel" -> R.drawable.ic_travel
            else -> {
                when (category.lowercase()) {
                    "essential" -> R.drawable.ic_essential
                    "non-essential" -> R.drawable.ic_nonessential
                    else -> R.drawable.ic_expense_default
                }
            }
        }
    }
}
