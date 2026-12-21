package com.example.finora.utils

import com.example.finora.data.model.CategorySuggestion
import java.util.Locale

/**
 * Expense categorization using weighted keyword classification.
 *
 * Priority:
 * Product Name > Note > OCR Text
 *
 * The returned category and subcategory always match
 * the categories supported by the Expense UI.
 */
object ExpenseCategoryClassifier {

    fun classify(
        productName: String,
        note: String,
        ocrText: String
    ): CategorySuggestion {

        val normalizedProduct = normalize(productName)
        val normalizedNote = normalize(note)
        val normalizedOcr = normalize(ocrText)

        if (
            normalizedProduct.isBlank() &&
            normalizedNote.isBlank() &&
            normalizedOcr.isBlank()
        ) {
            return CategorySuggestion()
        }

        var bestRule: ClassificationRule? = null
        var bestScore = 0

        rules.forEach { rule ->

            var score = 0

            rule.keywords.forEach { keyword ->

                val normalizedKeyword = normalize(keyword)

                if (containsPhrase(normalizedProduct, normalizedKeyword)) {
                    score += 5
                }

                if (containsPhrase(normalizedNote, normalizedKeyword)) {
                    score += 3
                }

                if (containsPhrase(normalizedOcr, normalizedKeyword)) {
                    score += 2
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestRule = rule
            }
        }

        val rule = bestRule
            ?: return CategorySuggestion()

        if (bestScore == 0) {
            return CategorySuggestion()
        }

        val confidence = when {
            bestScore >= 12 -> 0.98
            bestScore >= 9 -> 0.95
            bestScore >= 7 -> 0.90
            bestScore >= 5 -> 0.85
            bestScore >= 3 -> 0.75
            else -> 0.60
        }

        return CategorySuggestion(
            category = rule.category,
            subcategory = rule.subcategory,
            confidence = confidence,
            source = "KEYWORD_RULE"
        )
    }

    private fun normalize(
        text: String
    ): String {

        return text
            .trim()
            .lowercase(Locale.ROOT)
            .replace("[^a-z0-9 ]".toRegex(), " ")
            .replace("\\s+".toRegex(), " ")
    }

    /**
     * Matches both single-word and multi-word keywords
     * without accidental partial-word matching.
     */
    private fun containsPhrase(
        text: String,
        keyword: String
    ): Boolean {

        if (text.isBlank() || keyword.isBlank()) {
            return false
        }

        val regex =
            Regex(
                "(^|\\s)${Regex.escape(keyword)}(\\s|$)"
            )

        return regex.containsMatchIn(text)
    }

    private data class ClassificationRule(
        val category: String,
        val subcategory: String,
        val keywords: List<String>
    )

    private val rules = listOf(

        // =====================================================
        // ESSENTIAL
        // =====================================================

        ClassificationRule(
            category = "Essential",
            subcategory = "Food",
            keywords = listOf(
                "grocery",
                "groceries",
                "supermarket",
                "market",
                "rice",
                "vegetable",
                "vegetables",
                "meat",
                "fish",
                "egg",
                "eggs",
                "bread",
                "food",
                "meal",
                "ulam",
                "canteen",
                "karenderia"
            )
        ),

        ClassificationRule(
            category = "Essential",
            subcategory = "Rent",
            keywords = listOf(
                "rent",
                "boarding",
                "boarding house",
                "dorm",
                "dormitory",
                "apartment",
                "house rent",
                "lease"
            )
        ),

        ClassificationRule(
            category = "Essential",
            subcategory = "Electricity",
            keywords = listOf(
                "electricity",
                "electric",
                "power",
                "power bill",
                "electric bill",
                "light bill",
                "meralco"
            )
        ),

        ClassificationRule(
            category = "Essential",
            subcategory = "Transportation",
            keywords = listOf(
                "fare",
                "transport",
                "transportation",
                "jeep",
                "jeepney",
                "bus",
                "tricycle",
                "pedicab",
                "taxi",
                "grab",
                "angkas",
                "joyride",
                "moveit",
                "gas",
                "fuel",
                "diesel",
                "gasoline",
                "commute",
                "mrt",
                "lrt"
            )
        ),

        ClassificationRule(
            category = "Essential",
            subcategory = "School",
            keywords = listOf(
                "school",
                "tuition",
                "education",
                "pen",
                "pencil",
                "paper",
                "bond paper",
                "notebook",
                "folder",
                "book",
                "eraser",
                "marker",
                "highlighter",
                "yellow pad",
                "printing",
                "print",
                "photocopy",
                "xerox",
                "laminate",
                "project",
                "prototype",
                "arduino",
                "capstone",
                "thesis",
                "school supplies"
            )
        ),

        ClassificationRule(
            category = "Essential",
            subcategory = "Medicine",
            keywords = listOf(
                "medicine",
                "medication",
                "pharmacy",
                "drugstore",
                "clinic",
                "hospital",
                "medical",
                "vitamin",
                "vitamins",
                "tablet",
                "capsule",
                "watsons",
                "mercury drug"
            )
        ),

        ClassificationRule(
            category = "Essential",
            subcategory = "Bills",
            keywords = listOf(
                "bill",
                "bills",
                "internet",
                "wifi",
                "mobile data",
                "data",
                "telecom",
                "pldt",
                "globe",
                "smart",
                "dito",
                "converge"
            )
        ),

        // =====================================================
        // NON-ESSENTIAL
        // =====================================================

        ClassificationRule(
            category = "Non-Essential",
            subcategory = "Entertainment",
            keywords = listOf(
                "cinema",
                "movie",
                "movies",
                "theatre",
                "theater",
                "concert",
                "karaoke",
                "amusement",
                "entertainment",
                "party",
                "club",
                "bar"
            )
        ),

        ClassificationRule(
            category = "Non-Essential",
            subcategory = "Shopping",
            keywords = listOf(
                "shopping",
                "mall",
                "clothing",
                "clothes",
                "fashion",
                "shoes",
                "nike",
                "adidas",
                "uniqlo",
                "shopee",
                "lazada"
            )
        ),

        ClassificationRule(
            category = "Non-Essential",
            subcategory = "Gaming",
            keywords = listOf(
                "game",
                "gaming",
                "steam",
                "playstation",
                "xbox",
                "nintendo",
                "valorant",
                "genshin",
                "robux",
                "ml",
                "mlbb",
                "mobile legends",
                "codm",
                "topup",
                "top up",
                "diamond",
                "diamonds",
                "skin"
            )
        ),

        ClassificationRule(
            category = "Non-Essential",
            subcategory = "Dining Out",
            keywords = listOf(
                "restaurant",
                "cafe",
                "coffee",
                "starbucks",
                "jollibee",
                "mcdo",
                "mcdonald",
                "mcdonalds",
                "kfc",
                "pizza",
                "burger",
                "bistro",
                "dining",
                "fastfood",
                "fast food",
                "milk tea",
                "milktea"
            )
        ),

        ClassificationRule(
            category = "Non-Essential",
            subcategory = "Travel",
            keywords = listOf(
                "travel",
                "vacation",
                "trip",
                "hotel",
                "resort",
                "beach",
                "flight",
                "airfare",
                "airline",
                "tour",
                "airbnb",
                "booking"
            )
        ),

        ClassificationRule(
            category = "Non-Essential",
            subcategory = "Subscriptions",
            keywords = listOf(
                "subscription",
                "netflix",
                "spotify",
                "youtube premium",
                "disney",
                "disney plus",
                "apple music",
                "premium"
            )
        ),

        ClassificationRule(
            category = "Non-Essential",
            subcategory = "Lifestyle",
            keywords = listOf(
                "salon",
                "spa",
                "beauty",
                "cosmetics",
                "makeup",
                "skincare",
                "accessories",
                "coffee",
                "snack",
                "snacks",
                "chips",
                "candy",
                "softdrinks",
                "soft drinks",
                "dessert",
                "ice cream"
            )
        )
    )
}