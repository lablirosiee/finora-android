package com.example.finora.utils

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs


data class ParsedReceiptItem(
    val name: String,
    val price: Double
)


data class ParsedReceipt(
    val merchant: String,
    val total: Double?,
    val dateMillis: Long?,
    val items: List<ParsedReceiptItem>
)


data class ReceiptValidationResult(
    val isValid: Boolean,
    val score: Int,
    val readableLineCount: Int,
    val monetaryValueCount: Int,
    val receiptKeywordHits: Int,
    val reason: String
)


object ReceiptParser {

    private const val MAX_REASONABLE_RECEIPT_AMOUNT =
        1_000_000.0


    /*
     * Receipt validation intentionally checks for evidence that an
     * image is a transaction document instead of trying to detect
     * every possible non-receipt object/person.
     */
    private val receiptValidationKeywords =
        listOf(
            "RECEIPT",
            "OFFICIAL RECEIPT",
            "SALES INVOICE",
            "SERVICE INVOICE",
            "INVOICE",
            "TOTAL",
            "GRAND TOTAL",
            "SUBTOTAL",
            "SUB-TOTAL",
            "SUB TOTAL",
            "AMOUNT DUE",
            "AMOUNT PAYABLE",
            "BALANCE DUE",
            "CASH",
            "CHANGE",
            "TENDER",
            "TENDERED",
            "PAYMENT",
            "VAT",
            "TAX",
            "CASHIER",
            "TRANSACTION",
            "QTY",
            "QUANTITY"
        )


    // =========================================================
    // MONEY PATTERNS
    // =========================================================

    /*
     * Standard decimal money.
     *
     * Examples:
     *
     * 95.00
     * 95,00
     * 1,250.00
     * ₱95.00
     * P 95.00
     * PHP 95.00
     */
    private val moneyRegex =
        Regex(
            """(?<!\d)(?:PHP|P|₱)?\s*(\d{1,7}(?:,\d{3})*)\s*([.,])\s*(\d{2})(?!\d)""",
            RegexOption.IGNORE_CASE
        )


    /*
     * Decimal amount specifically at the end of a line.
     */
    private val trailingMoneyRegex =
        Regex(
            """(?:PHP|P|₱)?\s*(\d{1,7}(?:,\d{3})*)\s*([.,])\s*(\d{2})\s*$""",
            RegexOption.IGNORE_CASE
        )


    /*
     * Whole-number money.
     *
     * Useful for school receipts and manually filled invoices.
     *
     * Examples:
     *
     * 1000
     * 1,000
     * ₱1000
     * ₱ 1,000
     * P1000
     * PHP 1000
     */
    private val wholeMoneyRegex =
        Regex(
            """(?<![\d./:-])(?:PHP|P|₱)?\s*(\d{1,7}(?:,\d{3})*)(?![\d./:-])""",
            RegexOption.IGNORE_CASE
        )


    /*
     * Whole-number amount specifically at the end of a line.
     */
    private val trailingWholeMoneyRegex =
        Regex(
            """(?:PHP|P|₱)?\s*(\d{1,7}(?:,\d{3})*)\s*$""",
            RegexOption.IGNORE_CASE
        )


    // =========================================================
    // TOTAL KEYWORDS
    // =========================================================

    private val totalPriority =
        listOf(
            "GRAND TOTAL",

            "TOTAL PAYMENT",
            "TOTAL PAYMENTS",

            "AMOUNT PAYABLE",
            "AMOUNT DUE",

            "TOTAL DUE",
            "BALANCE DUE",

            "NET TOTAL",
            "TOTAL AMOUNT",
            "TOTAL SALES",

            "TOTAL PAY",
            "PAYABLE",

            "AMOUNT",

            "TOTAL"
        )


    private val strongTotalWords =
        setOf(
            "GRAND TOTAL",

            "TOTAL PAYMENT",
            "TOTAL PAYMENTS",

            "AMOUNT PAYABLE",
            "AMOUNT DUE",

            "TOTAL DUE",
            "BALANCE DUE",

            "NET TOTAL",
            "TOTAL AMOUNT",
            "TOTAL SALES"
        )


    /*
     * These normally describe payment metadata or intermediate values,
     * not the final amount we want to record.
     */
    private val nonFinalTotalWords =
        listOf(
            "SUBTOTAL",
            "SUB-TOTAL",
            "SUB TOTAL",

            "VAT",
            "V.A.T",
            "TAX",

            "CHANGE",

            "CASH",

            "TENDERED",
            "TENDER",

            "DISCOUNT",
            "DISC",
            "LESS",

            "SERVICE CHARGE",

            "VATABLE",
            "VAT EXEMPT",
            "ZERO RATED",

            "AMOUNT PAID",
            "PAID",

            "ROUNDING"
        )


    // =========================================================
    // MERCHANT / ITEM NOISE
    // =========================================================

    private val merchantNoiseWords =
        listOf(
            "RECEIPT",
            "OFFICIAL RECEIPT",
            "SALES INVOICE",
            "SERVICE INVOICE",
            "INVOICE",

            "OR NO",
            "OR#",
            "SI NO",

            "TIN",
            "VAT",

            "CASHIER",
            "CUSTOMER",

            "DATE",
            "TIME",

            "TEL",
            "PHONE",
            "MOBILE",

            "WWW",
            "HTTP",

            "THANK YOU",
            "THANKS",
            "PLEASE COME AGAIN",

            "TRANSACTION",
            "TERMINAL",
            "POS",
            "ORDER"
        )


    private val itemNoiseWords =
        listOf(
            "TOTAL",

            "SUBTOTAL",
            "SUB-TOTAL",
            "SUB TOTAL",

            "VAT",
            "V.A.T",
            "TAX",

            "CHANGE",

            "CASH",

            "TENDERED",
            "TENDER",

            "DISCOUNT",

            "AMOUNT DUE",
            "BALANCE",

            "PAYMENT",

            "CARD",
            "GCASH",
            "MAYA",
            "CREDIT",
            "DEBIT",

            "SERVICE CHARGE",

            "VATABLE",
            "VAT EXEMPT",
            "ZERO RATED",

            "AMOUNT PAID",

            "ROUNDING",

            "RECEIPT",
            "INVOICE",

            "TRANSACTION",
            "CASHIER"
        )


    private val quantityOnlyRegex =
        Regex(
            """^\s*\d+(?:\.\d+)?\s*(?:PCS?|PC|EA|KG|G|ML|L|X)?\s*$""",
            RegexOption.IGNORE_CASE
        )


    // =========================================================
    // MAIN PARSER
    // =========================================================

    fun parse(
        rawText: String
    ): ParsedReceipt {

        val lines =
            rawText
                .lineSequence()
                .map {
                    normalizeSpaces(it)
                }
                .filter {
                    it.isNotBlank()
                }
                .toList()


        val detectedTotal =
            detectTotal(
                lines
            )


        val items =
            detectItems(
                lines = lines,
                detectedTotal = detectedTotal
            )


        /*
         * If TOTAL was not reliably recognized but valid line-item
         * prices were extracted, use their sum as fallback.
         */
        val resolvedTotal =
            detectedTotal
                ?: items
                    .sumOf {
                        it.price
                    }
                    .takeIf {
                        items.isNotEmpty() &&
                                it.isFinite() &&
                                it > 0.0
                    }


        return ParsedReceipt(
            merchant =
                detectMerchant(
                    lines
                ),

            total =
                resolvedTotal,

            dateMillis =
                detectDate(
                    rawText
                ),

            items =
                items
        )
    }


    // =========================================================
    // RECEIPT VALIDATION
    // =========================================================

    /**
     * Rejects OCR text that does not sufficiently resemble a real
     * receipt/invoice.
     *
     * This prevents random photos, people, posters, labels, objects,
     * and screenshots with incidental text from being accepted as
     * receipt scans.
     *
     * The validator is deliberately evidence-based rather than
     * requiring one exact receipt format, because legitimate receipts
     * vary widely.
     */
    fun validateReceipt(
        rawText: String,
        parsedReceipt: ParsedReceipt = parse(rawText)
    ): ReceiptValidationResult {

        val lines =
            rawText
                .lineSequence()
                .map {
                    normalizeSpaces(it)
                }
                .filter {
                    it.isNotBlank()
                }
                .toList()

        if (lines.size < 3) {

            return ReceiptValidationResult(
                isValid = false,
                score = 0,
                readableLineCount = lines.size,
                monetaryValueCount = 0,
                receiptKeywordHits = 0,
                reason =
                    "Not enough receipt-like text was detected."
            )
        }

        val upperLines =
            lines.map {
                normalizeForKeywordMatching(it)
            }

        val keywordHits =
            receiptValidationKeywords
                .count { keyword ->

                    upperLines.any { line ->
                        line.contains(keyword)
                    }
                }

        val monetaryValues =
            lines
                .flatMap {
                    extractAmounts(it)
                }
                .filter {
                    isReasonableAmount(it)
                }

        val monetaryValueCount =
            monetaryValues.size

        val hasCurrencyMarker =
            lines.any { line ->

                val upper =
                    line.uppercase(
                        Locale.ROOT
                    )

                line.contains("₱") ||
                        Regex(
                            """\bPHP\b""",
                            RegexOption.IGNORE_CASE
                        ).containsMatchIn(line) ||
                        Regex(
                            """\bP\s*\d""",
                            RegexOption.IGNORE_CASE
                        ).containsMatchIn(line)
            }

        val hasReceiptDocumentWord =
            upperLines.any { line ->

                line.contains("RECEIPT") ||
                        line.contains("INVOICE")
            }

        val hasTotalWord =
            upperLines.any { line ->

                totalPriority.any { keyword ->
                    line.contains(keyword)
                } ||
                        line.contains("SUBTOTAL") ||
                        line.contains("SUB TOTAL") ||
                        line.contains("SUB-TOTAL")
            }

        val hasPaymentWord =
            upperLines.any { line ->

                line.contains("CASH") ||
                        line.contains("CHANGE") ||
                        line.contains("TENDER") ||
                        line.contains("PAYMENT") ||
                        line.contains("GCASH") ||
                        line.contains("MAYA") ||
                        line.contains("CREDIT") ||
                        line.contains("DEBIT")
            }

        var score =
            0

        if (lines.size >= 4) {
            score += 1
        }

        if (lines.size >= 7) {
            score += 1
        }

        score +=
            when {
                monetaryValueCount >= 4 -> 4
                monetaryValueCount >= 2 -> 3
                monetaryValueCount == 1 -> 1
                else -> 0
            }

        if (parsedReceipt.total != null) {
            score += 3
        }

        score +=
            when {
                parsedReceipt.items.size >= 2 -> 3
                parsedReceipt.items.size == 1 -> 2
                else -> 0
            }

        if (parsedReceipt.dateMillis != null) {
            score += 1
        }

        if (parsedReceipt.merchant.isNotBlank()) {
            score += 1
        }

        if (keywordHits >= 3) {
            score += 3
        } else if (keywordHits >= 1) {
            score += 2
        }

        if (hasReceiptDocumentWord) {
            score += 2
        }

        if (hasTotalWord) {
            score += 2
        }

        if (hasPaymentWord) {
            score += 1
        }

        if (hasCurrencyMarker) {
            score += 1
        }

        /*
         * Require BOTH:
         *
         * 1. Monetary/transaction evidence.
         * 2. Receipt-like structure.
         *
         * This avoids accepting a random photo merely because ML Kit
         * detected a number or a few words.
         */
        val hasMonetaryEvidence =
            monetaryValueCount >= 2 ||
                    parsedReceipt.total != null

        val hasTransactionStructure =
            hasReceiptDocumentWord ||
                    hasTotalWord ||
                    hasPaymentWord ||
                    parsedReceipt.items.isNotEmpty()

        val isValid =
            hasMonetaryEvidence &&
                    hasTransactionStructure &&
                    score >= 7

        val reason =
            if (isValid) {

                "Receipt-like transaction structure detected."

            } else {

                when {

                    !hasMonetaryEvidence ->
                        "No reliable monetary transaction pattern was detected."

                    !hasTransactionStructure ->
                        "The detected text does not contain enough receipt structure."

                    else ->
                        "The image does not provide enough evidence of a valid receipt."
                }
            }

        return ReceiptValidationResult(
            isValid = isValid,
            score = score,
            readableLineCount = lines.size,
            monetaryValueCount = monetaryValueCount,
            receiptKeywordHits = keywordHits,
            reason = reason
        )
    }


    // =========================================================
    // MERCHANT
    // =========================================================

    private fun detectMerchant(
        lines: List<String>
    ): String {

        if (lines.isEmpty()) {
            return ""
        }


        return lines
            .take(12)
            .mapIndexedNotNull {
                    index,
                    rawLine ->

                val line =
                    cleanMerchantLine(
                        rawLine
                    )

                if (line.isBlank()) {
                    return@mapIndexedNotNull null
                }


                val upper =
                    line.uppercase(
                        Locale.ROOT
                    )


                val letterCount =
                    line.count {
                        it.isLetter()
                    }


                val digitCount =
                    line.count {
                        it.isDigit()
                    }


                if (
                    line.length !in 2..70 ||
                    letterCount < 2 ||
                    moneyRegex.containsMatchIn(line) ||
                    looksLikeDateOrTime(line) ||
                    line.contains("@") ||
                    upper.startsWith("HTTP") ||
                    upper.startsWith("WWW") ||
                    merchantNoiseWords.any {
                        upper == it ||
                                upper.startsWith("$it ") ||
                                upper.contains("$it:")
                    }
                ) {

                    return@mapIndexedNotNull null
                }


                var score =
                    100 - index * 5


                if (digitCount == 0) {
                    score += 10
                }


                if (line.length in 3..50) {
                    score += 8
                }


                if (
                    line == line.uppercase(
                        Locale.ROOT
                    )
                ) {
                    score += 5
                }


                if (
                    upper.contains("INC") ||
                    upper.contains("CORP") ||
                    upper.contains("STORE") ||
                    upper.contains("MART") ||
                    upper.contains("CAFE") ||
                    upper.contains("RESTAURANT") ||
                    upper.contains("PHARMACY") ||
                    upper.contains("COLLEGE") ||
                    upper.contains("UNIVERSITY") ||
                    upper.contains("SCHOOL")
                ) {
                    score += 8
                }


                score to line
            }
            .maxByOrNull {
                it.first
            }
            ?.second
            .orEmpty()
    }


    private fun cleanMerchantLine(
        value: String
    ): String {

        return value
            .replace(
                Regex(
                    """[^A-Za-z0-9 '().,&/#-]"""
                ),
                ""
            )
            .replace(
                Regex(
                    """\s+"""
                ),
                " "
            )
            .trim()
    }


    // =========================================================
    // TOTAL DETECTION
    // =========================================================

    private data class TotalCandidate(
        val amount: Double,
        val score: Int,
        val lineIndex: Int
    )


    private fun detectTotal(
        lines: List<String>
    ): Double? {

        if (lines.isEmpty()) {
            return null
        }


        val candidates =
            mutableListOf<TotalCandidate>()


        // =====================================================
        // PASS 1
        // Detect amounts printed on same line.
        // =====================================================

        lines.forEachIndexed {
                index,
                line ->

            if (
                isLikelyIdentifierLine(
                    line
                )
            ) {
                return@forEachIndexed
            }


            val upper =
                normalizeForKeywordMatching(
                    line
                )


            val amounts =
                extractAmounts(
                    line
                )


            if (amounts.isEmpty()) {
                return@forEachIndexed
            }


            val linePositionBonus =
                (
                        (
                                index.toDouble() /
                                        lines.lastIndex
                                            .coerceAtLeast(1)
                                ) *
                                20.0
                        )
                    .toInt()


            amounts.forEach { amount ->

                if (
                    !isReasonableAmount(
                        amount
                    )
                ) {
                    return@forEach
                }


                var score =
                    linePositionBonus


                val matchingPriority =
                    totalPriority
                        .indexOfFirst {
                            upper.contains(it)
                        }


                if (matchingPriority >= 0) {

                    score +=
                        140 -
                                matchingPriority * 6
                }


                if (
                    strongTotalWords.any {
                        upper.contains(it)
                    }
                ) {
                    score += 45
                }


                if (
                    upper == "TOTAL" ||
                    upper.startsWith("TOTAL ") ||
                    upper.startsWith("TOTAL:")
                ) {
                    score += 35
                }


                /*
                 * Currency symbols strengthen confidence.
                 */
                if (
                    line.contains("₱") ||
                    upper.contains("PHP")
                ) {
                    score += 15
                }


                /*
                 * CASH, CHANGE, SUBTOTAL, VAT etc. should usually
                 * not become the final transaction amount.
                 */
                if (
                    nonFinalTotalWords.any {
                        upper.contains(it)
                    }
                ) {
                    score -= 180
                }


                /*
                 * Plain amount without a total label.
                 */
                if (
                    totalPriority.none {
                        upper.contains(it)
                    }
                ) {
                    score -= 30
                }


                candidates +=
                    TotalCandidate(
                        amount = amount,
                        score = score,
                        lineIndex = index
                    )
            }
        }


        // =====================================================
        // PASS 2
        // TOTAL label and amount on following line(s).
        //
        // Examples:
        //
        // TOTAL DUE
        // 1000
        //
        // GRAND TOTAL
        // ₱
        // 1,250
        // =====================================================

        lines.forEachIndexed {
                index,
                line ->

            val upper =
                normalizeForKeywordMatching(
                    line
                )


            if (
                totalPriority.none {
                    upper.contains(it)
                } ||
                nonFinalTotalWords.any {
                    upper.contains(it)
                }
            ) {
                return@forEachIndexed
            }


            val keywordPriority =
                totalPriority
                    .indexOfFirst {
                        upper.contains(it)
                    }
                    .takeIf {
                        it >= 0
                    }
                    ?: totalPriority.size


            /*
             * Same line.
             */
            extractAmounts(
                line
            )
                .filter {
                    isReasonableAmount(it)
                }
                .forEach { amount ->

                    candidates +=
                        TotalCandidate(
                            amount = amount,
                            score =
                                210 -
                                        keywordPriority * 5,
                            lineIndex =
                                index
                        )
                }


            /*
             * Look up to three lines below the label.
             */
            for (
            offset in 1..3
            ) {

                val nearbyLine =
                    lines.getOrNull(
                        index + offset
                    )
                        ?: continue


                if (
                    isLikelyIdentifierLine(
                        nearbyLine
                    )
                ) {
                    continue
                }


                /*
                 * Don't jump into another unrelated labeled
                 * payment field too aggressively.
                 */
                val nearbyUpper =
                    normalizeForKeywordMatching(
                        nearbyLine
                    )


                if (
                    offset > 1 &&
                    nonFinalTotalWords.any {
                        nearbyUpper.contains(it)
                    }
                ) {
                    continue
                }


                extractAmounts(
                    nearbyLine
                )
                    .filter {
                        isReasonableAmount(it)
                    }
                    .forEach { amount ->

                        candidates +=
                            TotalCandidate(
                                amount = amount,
                                score =
                                    195 -
                                            keywordPriority * 5 -
                                            offset * 10,
                                lineIndex =
                                    index + offset
                            )
                    }
            }
        }


        // =====================================================
        // BEST SCORED CANDIDATE
        // =====================================================

        val best =
            candidates
                .maxWithOrNull(
                    compareBy<TotalCandidate> {
                        it.score
                    }
                        .thenBy {
                            it.lineIndex
                        }
                )


        if (
            best != null &&
            best.score >= 40
        ) {

            return best.amount
        }


        // =====================================================
        // FALLBACK
        //
        // Search lower half from bottom upward.
        // =====================================================

        lines
            .drop(
                lines.size / 2
            )
            .asReversed()
            .forEach { line ->

                val upper =
                    normalizeForKeywordMatching(
                        line
                    )


                if (
                    isLikelyIdentifierLine(
                        line
                    ) ||
                    nonFinalTotalWords.any {
                        upper.contains(it)
                    }
                ) {

                    return@forEach
                }


                extractLastAmount(
                    line
                )
                    ?.takeIf {
                        isReasonableAmount(it)
                    }
                    ?.let {
                        return it
                    }
            }


        return candidates
            .filter {
                it.score > -100
            }
            .maxByOrNull {
                it.score
            }
            ?.amount
    }


    // =========================================================
    // ITEM DETECTION
    // =========================================================

    private fun detectItems(
        lines: List<String>,
        detectedTotal: Double?
    ): List<ParsedReceiptItem> {

        val result =
            mutableListOf<ParsedReceiptItem>()


        var index = 0


        while (
            index < lines.size
        ) {

            val line =
                lines[index]


            val upper =
                normalizeForKeywordMatching(
                    line
                )


            if (
                shouldIgnoreItemLine(
                    line = line,
                    upper = upper
                )
            ) {

                index++
                continue
            }


            // =================================================
            // ITEM + DECIMAL PRICE ON SAME LINE
            // =================================================

            val trailingAmount =
                trailingMoneyRegex
                    .find(
                        line
                    )


            if (
                trailingAmount != null
            ) {

                val price =
                    parseAmount(
                        trailingAmount.value
                    )


                if (
                    price != null &&
                    isReasonableAmount(price) &&
                    !isLikelyReceiptTotal(
                        line = line,
                        amount = price,
                        detectedTotal = detectedTotal
                    )
                ) {

                    val name =
                        cleanItemName(
                            line.substring(
                                0,
                                trailingAmount
                                    .range
                                    .first
                            )
                        )


                    if (
                        isUsefulItemName(
                            name
                        )
                    ) {

                        result +=
                            ParsedReceiptItem(
                                name =
                                    name.take(80),

                                price =
                                    price
                            )
                    }
                }


                index++
                continue
            }


            // =================================================
            // ITEM + WHOLE-NUMBER PRICE ON SAME LINE
            // =================================================

            val trailingWhole =
                trailingWholeMoneyRegex
                    .find(
                        line
                    )


            if (
                trailingWhole != null &&
                line.any {
                    it.isLetter()
                } &&
                !isLikelyIdentifierLine(
                    line
                )
            ) {

                val rawAmount =
                    trailingWhole
                        .groupValues
                        .getOrNull(1)
                        ?.replace(
                            ",",
                            ""
                        )


                val price =
                    rawAmount
                        ?.toDoubleOrNull()


                if (
                    price != null &&
                    isReasonableAmount(price) &&
                    !isLikelyReceiptTotal(
                        line = line,
                        amount = price,
                        detectedTotal = detectedTotal
                    )
                ) {

                    val name =
                        cleanItemName(
                            line.substring(
                                0,
                                trailingWhole
                                    .range
                                    .first
                            )
                        )


                    if (
                        isUsefulItemName(
                            name
                        )
                    ) {

                        result +=
                            ParsedReceiptItem(
                                name =
                                    name.take(80),

                                price =
                                    price
                            )
                    }
                }


                index++
                continue
            }


            // =================================================
            // TWO-LINE ITEM FORMAT
            //
            // Chickenjoy with Rice
            // 95.00
            //
            // Notebook
            // 50
            // =================================================

            val nextLine =
                lines.getOrNull(
                    index + 1
                )


            if (
                nextLine != null &&
                isUsefulItemName(
                    cleanItemName(
                        line
                    )
                )
            ) {

                val nextAmounts =
                    extractAmounts(
                        nextLine
                    )


                if (
                    nextAmounts.size == 1 &&
                    isMostlyAmountLine(
                        nextLine
                    )
                ) {

                    val price =
                        nextAmounts.first()


                    if (
                        isReasonableAmount(price) &&
                        !isLikelyReceiptTotal(
                            line =
                                nextLine,

                            amount =
                                price,

                            detectedTotal =
                                detectedTotal
                        )
                    ) {

                        result +=
                            ParsedReceiptItem(
                                name =
                                    cleanItemName(
                                        line
                                    )
                                        .take(80),

                                price =
                                    price
                            )


                        index += 2
                        continue
                    }
                }
            }


            index++
        }


        return result
            .filter {
                it.name.isNotBlank() &&
                        it.price > 0.0
            }
            .distinctBy {
                "${it.name.lowercase(Locale.ROOT)}|${
                    "%.2f".format(
                        Locale.US,
                        it.price
                    )
                }"
            }
            .take(30)
    }


    private fun shouldIgnoreItemLine(
        line: String,
        upper: String
    ): Boolean {

        if (
            line.isBlank() ||
            looksLikeDateOrTime(line) ||
            quantityOnlyRegex.matches(line) ||
            itemNoiseWords.any {
                upper.contains(it)
            }
        ) {

            return true
        }


        if (
            isLikelyIdentifierLine(
                line
            )
        ) {

            return true
        }


        if (
            upper.contains("TEL") ||
            upper.contains("PHONE") ||
            upper.contains("ADDRESS") ||
            upper.contains("TABLE") ||
            upper.contains("ORDER #")
        ) {

            return true
        }


        return false
    }


    private fun isLikelyReceiptTotal(
        line: String,
        amount: Double,
        detectedTotal: Double?
    ): Boolean {

        val upper =
            normalizeForKeywordMatching(
                line
            )


        if (
            totalPriority.any {
                upper.contains(it)
            } ||
            nonFinalTotalWords.any {
                upper.contains(it)
            }
        ) {

            return true
        }


        return detectedTotal != null &&
                abs(
                    amount -
                            detectedTotal
                ) <= 0.005 &&
                isMostlyAmountLine(
                    line
                )
    }


    private fun cleanItemName(
        rawName: String
    ): String {

        var name =
            rawName
                .trim()
                .replace(
                    Regex(
                        """^[-*•·]+\s*"""
                    ),
                    ""
                )
                .replace(
                    Regex(
                        """^\s*\d+(?:\.\d+)?\s*[xX@]\s*"""
                    ),
                    ""
                )
                .replace(
                    Regex(
                        """^\s*[xX]\s*\d+(?:\.\d+)?\s*"""
                    ),
                    ""
                )
                .replace(
                    Regex(
                        """\s{2,}"""
                    ),
                    " "
                )
                .trim()


        name =
            name
                .replace(
                    Regex(
                        """\s+\d+(?:\.\d+)?\s*[xX]\s*$"""
                    ),
                    ""
                )
                .trim()


        return name
    }


    private fun isUsefulItemName(
        name: String
    ): Boolean {

        if (
            name.length !in 2..80 ||
            name.none {
                it.isLetter()
            }
        ) {

            return false
        }


        val upper =
            normalizeForKeywordMatching(
                name
            )


        if (
            itemNoiseWords.any {
                upper.contains(it)
            } ||
            merchantNoiseWords.any {
                upper == it
            }
        ) {

            return false
        }


        val digits =
            name.count {
                it.isDigit()
            }


        val letters =
            name.count {
                it.isLetter()
            }


        return letters >= 2 &&
                letters >= digits
    }


    private fun isMostlyAmountLine(
        line: String
    ): Boolean {

        if (
            isLikelyIdentifierLine(
                line
            ) ||
            looksLikeDateOrTime(
                line
            )
        ) {

            return false
        }


        var cleaned =
            line
                .replace(
                    moneyRegex,
                    ""
                )


        cleaned =
            cleaned
                .replace(
                    wholeMoneyRegex,
                    ""
                )
                .replace(
                    Regex(
                        """[\s₱PpHh,.:\-]+"""
                    ),
                    ""
                )
                .trim()


        return cleaned.isBlank()
    }


    // =========================================================
    // IDENTIFIER PROTECTION
    // =========================================================

    private fun isLikelyIdentifierLine(
        line: String
    ): Boolean {

        val upper =
            normalizeForKeywordMatching(
                line
            )


        return (
                upper.contains("TIN") ||
                        upper.contains("VAT REG") ||

                        upper.contains("ID NO") ||
                        upper.contains("IDNO") ||

                        upper.contains("OSCA") ||
                        upper.contains("PWD") ||

                        upper.contains("OR NO") ||
                        upper.contains("OR#") ||

                        upper.contains("SI NO") ||
                        upper.contains("SI#") ||

                        upper.contains("INVOICE NO") ||

                        upper.contains("RECEIPT NO") ||
                        upper.contains("RECEIPT #") ||

                        upper.contains("SERIAL") ||

                        upper.contains("ATP NO") ||

                        upper.contains("ACCREDITATION NO") ||

                        upper.contains("PRINTER") ||

                        upper.contains("REFERENCE NO") ||
                        upper.contains("REF NO")
                )
    }


    // =========================================================
    // DATE
    // =========================================================

    private fun detectDate(
        text: String
    ): Long? {

        val candidates =
            mutableListOf<
                    Pair<
                            Regex,
                            List<String>
                            >
                    >()


        candidates +=
            Regex(
                """\b\d{4}[-/]\d{1,2}[-/]\d{1,2}\b"""
            ) to
                    listOf(
                        "yyyy-MM-dd",
                        "yyyy/M/d"
                    )


        candidates +=
            Regex(
                """\b\d{1,2}[-/]\d{1,2}[-/]\d{2,4}\b"""
            ) to
                    listOf(
                        "d/M/yyyy",
                        "M/d/yyyy",
                        "d-M-yyyy",
                        "M-d-yyyy",
                        "d/M/yy",
                        "M/d/yy"
                    )


        candidates +=
            Regex(
                """\b(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\.?\s+\d{1,2},?\s+\d{4}\b""",
                RegexOption.IGNORE_CASE
            ) to
                    listOf(
                        "MMM d yyyy",
                        "MMM d, yyyy",
                        "MMMM d yyyy",
                        "MMMM d, yyyy"
                    )


        candidates +=
            Regex(
                """\b\d{1,2}\s+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\.?,?\s+\d{4}\b""",
                RegexOption.IGNORE_CASE
            ) to
                    listOf(
                        "d MMM yyyy",
                        "d MMM, yyyy",
                        "d MMMM yyyy",
                        "d MMMM, yyyy"
                    )


        for (
        (regex, formats)
        in candidates
        ) {

            for (
            match in
            regex.findAll(
                text
            )
            ) {

                val candidate =
                    match
                        .value
                        .replace(
                            Regex(
                                """\s+"""
                            ),
                            " "
                        )
                        .replace(
                            "Sept",
                            "Sep",
                            ignoreCase = true
                        )
                        .trim()


                for (
                pattern in formats
                ) {

                    parseDateStrict(
                        candidate,
                        pattern
                    )
                        ?.let {
                            return it
                        }
                }
            }
        }


        return null
    }


    private fun parseDateStrict(
        value: String,
        pattern: String
    ): Long? {

        return try {

            SimpleDateFormat(
                pattern,
                Locale.ENGLISH
            )
                .apply {

                    isLenient =
                        false


                    timeZone =
                        TimeZone.getTimeZone(
                            "Asia/Manila"
                        )
                }
                .parse(
                    value
                )
                ?.time

        } catch (
            _: ParseException
        ) {

            null
        }
    }


    // =========================================================
    // MONEY HELPERS
    // =========================================================

    private fun extractAmounts(
        line: String
    ): List<Double> {

        val results =
            mutableListOf<Double>()


        // =====================================================
        // STANDARD DECIMAL MONEY
        // =====================================================

        moneyRegex
            .findAll(
                line
            )
            .mapNotNull {
                parseAmount(
                    it.value
                )
            }
            .filter {
                isReasonableAmount(
                    it
                )
            }
            .forEach {
                results += it
            }


        /*
         * Decimal values are more reliable.
         *
         * Avoid processing the same number again as a whole amount.
         */
        if (
            results.isNotEmpty()
        ) {

            return results
                .distinct()
        }


        // =====================================================
        // WHOLE-NUMBER MONEY
        // =====================================================

        if (
            isLikelyIdentifierLine(
                line
            )
        ) {

            return emptyList()
        }


        if (
            looksLikeDateOrTime(
                line
            )
        ) {

            return emptyList()
        }


        wholeMoneyRegex
            .findAll(
                line
            )
            .mapNotNull { match ->

                match
                    .groupValues
                    .getOrNull(1)
                    ?.replace(
                        ",",
                        ""
                    )
                    ?.toDoubleOrNull()
            }
            .filter {
                isReasonableAmount(
                    it
                )
            }
            .filter { amount ->

                val upper =
                    normalizeForKeywordMatching(
                        line
                    )


                /*
                 * Protect years such as 2024 / 2026.
                 *
                 * Allow them only when there is clear money context.
                 */
                val looksLikeYear =
                    amount >= 1900.0 &&
                            amount <= 2100.0


                val hasMoneyContext =
                    totalPriority.any {
                            keyword ->

                        upper.contains(
                            keyword
                        )
                    } ||
                            line.contains(
                                "₱"
                            ) ||
                            upper.contains(
                                "PHP"
                            ) ||
                            Regex(
                                """\bP\s*\d""",
                                RegexOption.IGNORE_CASE
                            )
                                .containsMatchIn(
                                    line
                                )


                !looksLikeYear ||
                        hasMoneyContext
            }
            .forEach {
                results += it
            }


        return results
            .distinct()
    }


    private fun extractLastAmount(
        line: String
    ): Double? {

        return extractAmounts(
            line
        )
            .lastOrNull()
    }


    private fun parseAmount(
        raw: String
    ): Double? {

        var value =
            raw
                .uppercase(
                    Locale.ROOT
                )
                .replace(
                    "PHP",
                    ""
                )
                .replace(
                    "₱",
                    ""
                )
                .replace(
                    Regex(
                        """^P\s*""",
                        RegexOption.IGNORE_CASE
                    ),
                    ""
                )
                .replace(
                    Regex(
                        """\s+"""
                    ),
                    ""
                )
                .trim()


        /*
         * OCR may read decimal point as comma:
         *
         * 95,00 -> 95.00
         *
         * but:
         *
         * 1,250.00
         *
         * remains correct.
         */
        value =
            if (
                Regex(
                    """^\d+,\d{2}$"""
                )
                    .matches(
                        value
                    )
            ) {

                value.replace(
                    ',',
                    '.'
                )

            } else {

                value.replace(
                    ",",
                    ""
                )
            }


        return value
            .toDoubleOrNull()
    }


    private fun isReasonableAmount(
        amount: Double
    ): Boolean {

        return amount.isFinite() &&
                amount > 0.0 &&
                amount <=
                MAX_REASONABLE_RECEIPT_AMOUNT
    }


    // =========================================================
    // TEXT HELPERS
    // =========================================================

    private fun normalizeSpaces(
        value: String
    ): String {

        return value
            .replace(
                '\t',
                ' '
            )
            .replace(
                '\u00A0',
                ' '
            )
            .replace(
                Regex(
                    """\s+"""
                ),
                " "
            )
            .trim()
    }


    private fun normalizeForKeywordMatching(
        value: String
    ): String {

        return normalizeSpaces(
            value
        )
            .uppercase(
                Locale.ROOT
            )
            .replace(
                Regex(
                    """[^A-Z0-9 ]"""
                ),
                " "
            )
            .replace(
                Regex(
                    """\s+"""
                ),
                " "
            )
            .trim()
    }


    private fun looksLikeDateOrTime(
        line: String
    ): Boolean {

        return (
                Regex(
                    """\b\d{1,2}:\d{2}(?::\d{2})?(?:\s*[AP]M)?\b""",
                    RegexOption.IGNORE_CASE
                )
                    .containsMatchIn(
                        line
                    ) ||

                        Regex(
                            """\b\d{1,2}[-/]\d{1,2}[-/]\d{2,4}\b"""
                        )
                            .containsMatchIn(
                                line
                            ) ||

                        Regex(
                            """\b\d{4}[-/]\d{1,2}[-/]\d{1,2}\b"""
                        )
                            .containsMatchIn(
                                line
                            )
                )
    }
}
