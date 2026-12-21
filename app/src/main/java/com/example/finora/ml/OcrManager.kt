package com.example.finora.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.IOException
import kotlin.math.max


class HumanImageDetectedException : Exception(
    "A person was detected in the selected image. Please scan a receipt only."
)


class OcrManager {

    companion object {

        private const val TAG =
            "FINORA_OCR"


        /*
         * Keep enough resolution for small receipt digits.
         *
         * 2600 gives ML Kit more detail than the previous 2200 while
         * still preventing extremely large camera images from being
         * processed at full resolution.
         */
        private const val MAX_IMAGE_SIDE =
            3000


        /*
         * Multi-pass OCR profiles.
         *
         * NORMAL keeps faint printed text readable.
         * STRONG improves darker handwriting.
         * BRIGHT_STRONG helps gray paper / shadowed receipt photos.
         */
        private const val OCR_CONTRAST_NORMAL =
            1.18f

        private const val OCR_CONTRAST_STRONG =
            1.45f

        private const val OCR_CONTRAST_BRIGHT_STRONG =
            1.58f

        private const val OCR_BRIGHTNESS_NORMAL =
            0f

        private const val OCR_BRIGHTNESS_BRIGHT =
            18f
    }


    // =========================================================
    // SCAN RECEIPT
    // =========================================================

    fun scanReceipt(
        context: Context,
        imageUri: Uri,
        onResult: (String) -> Unit,
        onError: (Exception) -> Unit
    ) {

        /*
         * STEP 1: HUMAN / FACE GUARD
         *
         * Run face detection BEFORE OCR. If a face is detected,
         * Finora stops immediately and never sends the image through
         * text recognition/classification.
         */
        val faceOptions =
            FaceDetectorOptions
                .Builder()
                .setPerformanceMode(
                    FaceDetectorOptions.PERFORMANCE_MODE_FAST
                )
                .build()

        val faceDetector =
            FaceDetection.getClient(
                faceOptions
            )

        val faceInputImage =
            try {

                InputImage.fromFilePath(
                    context,
                    imageUri
                )

            } catch (
                exception: Exception
            ) {

                faceDetector.close()

                onError(
                    exception
                )

                return
            }


        faceDetector
            .process(
                faceInputImage
            )
            .addOnSuccessListener { faces ->

                faceDetector.close()

                if (faces.isNotEmpty()) {

                    Log.w(
                        TAG,
                        "Human face detected. OCR cancelled."
                    )

                    onError(
                        HumanImageDetectedException()
                    )

                    return@addOnSuccessListener
                }

                /*
                 * No face detected.
                 * Continue to the normal receipt OCR pipeline.
                 */
                runReceiptTextRecognition(
                    context = context,
                    imageUri = imageUri,
                    onResult = onResult,
                    onError = onError
                )
            }
            .addOnFailureListener { exception ->

                /*
                 * Face detection failure should not automatically reject
                 * a legitimate receipt. Continue to receipt OCR, where
                 * ReceiptParser.validateReceipt() still provides the
                 * document/transaction validation layer.
                 */
                faceDetector.close()

                Log.w(
                    TAG,
                    "Face pre-check failed. Continuing with receipt validation.",
                    exception
                )

                runReceiptTextRecognition(
                    context = context,
                    imageUri = imageUri,
                    onResult = onResult,
                    onError = onError
                )
            }
    }


    private data class OcrCandidate(
        val label: String,
        val text: String,
        val score: Int
    )


    private fun runReceiptTextRecognition(
        context: Context,
        imageUri: Uri,
        onResult: (String) -> Unit,
        onError: (Exception) -> Unit
    ) {

        val recognizer =
            TextRecognition.getClient(
                TextRecognizerOptions.DEFAULT_OPTIONS
            )


        val candidates =
            mutableListOf<OcrCandidate>()


        fun addCandidate(
            label: String,
            result: Text
        ) {

            val reconstructedText =
                try {

                    reconstructReceiptText(
                        result
                    )

                } catch (
                    exception: Exception
                ) {

                    Log.w(
                        TAG,
                        "OCR reconstruction failed for pass=$label. Using raw text.",
                        exception
                    )

                    result.text
                }


            val finalText =
                reconstructedText
                    .ifBlank {
                        result.text
                    }


            val score =
                scoreOcrCandidate(
                    finalText
                )


            Log.d(
                TAG,
                "OCR pass=$label, " +
                        "blocks=${result.textBlocks.size}, " +
                        "chars=${finalText.length}, " +
                        "score=$score"
            )


            if (finalText.isNotBlank()) {

                candidates +=
                    OcrCandidate(
                        label = label,
                        text = finalText,
                        score = score
                    )
            }
        }


        fun finishWithBestCandidate() {

            recognizer.close()


            val best =
                candidates
                    .maxByOrNull {
                        it.score
                    }


            if (best == null) {

                onResult(
                    ""
                )

                return
            }


            Log.d(
                TAG,
                "Selected OCR pass=${best.label}, score=${best.score}"
            )


            Log.d(
                TAG,
                "OCR text:\n${best.text}"
            )


            onResult(
                best.text
            )
        }


        val originalImage =
            try {

                InputImage.fromFilePath(
                    context,
                    imageUri
                )

            } catch (
                exception: Exception
            ) {

                recognizer.close()

                onError(
                    exception
                )

                return
            }


        /*
         * PASS 1: ORIGINAL IMAGE
         *
         * Sometimes handwriting is recognized better before grayscale
         * conversion, so always keep the untouched image as one candidate.
         */
        recognizer
            .process(
                originalImage
            )
            .addOnSuccessListener { originalResult ->

                addCandidate(
                    label = "ORIGINAL",
                    result = originalResult
                )


                val sourceBitmap =
                    try {

                        decodeSampledBitmap(
                            context = context,
                            imageUri = imageUri
                        )

                    } catch (
                        exception: Exception
                    ) {

                        Log.w(
                            TAG,
                            "Unable to build enhanced OCR passes. Using original result.",
                            exception
                        )

                        finishWithBestCandidate()

                        return@addOnSuccessListener
                    }


                runEnhancedPassesSequentially(
                    recognizer = recognizer,
                    sourceBitmap = sourceBitmap,
                    addCandidate = ::addCandidate,
                    onComplete = {

                        if (!sourceBitmap.isRecycled) {
                            sourceBitmap.recycle()
                        }

                        finishWithBestCandidate()
                    }
                )
            }
            .addOnFailureListener { originalException ->

                /*
                 * Original pass failed. Still try enhanced versions
                 * instead of immediately failing the scan.
                 */
                Log.w(
                    TAG,
                    "Original OCR pass failed. Trying enhanced passes.",
                    originalException
                )


                try {

                    val sourceBitmap =
                        decodeSampledBitmap(
                            context = context,
                            imageUri = imageUri
                        )


                    runEnhancedPassesSequentially(
                        recognizer = recognizer,
                        sourceBitmap = sourceBitmap,
                        addCandidate = ::addCandidate,
                        onComplete = {

                            if (!sourceBitmap.isRecycled) {
                                sourceBitmap.recycle()
                            }

                            if (candidates.isEmpty()) {

                                recognizer.close()

                                onError(
                                    originalException
                                )

                            } else {

                                finishWithBestCandidate()
                            }
                        }
                    )

                } catch (
                    exception: Exception
                ) {

                    recognizer.close()

                    onError(
                        exception
                    )
                }
            }
    }


    private fun runEnhancedPassesSequentially(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        sourceBitmap: Bitmap,
        addCandidate: (String, Text) -> Unit,
        onComplete: () -> Unit
    ) {

        val normalBitmap =
            enhanceForReceiptText(
                source = sourceBitmap,
                contrast = OCR_CONTRAST_NORMAL,
                brightness = OCR_BRIGHTNESS_NORMAL
            )


        recognizer
            .process(
                InputImage.fromBitmap(
                    normalBitmap,
                    0
                )
            )
            .addOnSuccessListener { result ->

                addCandidate(
                    "ENHANCED_NORMAL",
                    result
                )
            }
            .addOnFailureListener { exception ->

                Log.w(
                    TAG,
                    "Normal enhanced OCR pass failed.",
                    exception
                )
            }
            .addOnCompleteListener {

                if (
                    normalBitmap !== sourceBitmap &&
                    !normalBitmap.isRecycled
                ) {
                    normalBitmap.recycle()
                }


                val strongBitmap =
                    enhanceForReceiptText(
                        source = sourceBitmap,
                        contrast = OCR_CONTRAST_STRONG,
                        brightness = OCR_BRIGHTNESS_NORMAL
                    )


                recognizer
                    .process(
                        InputImage.fromBitmap(
                            strongBitmap,
                            0
                        )
                    )
                    .addOnSuccessListener { result ->

                        addCandidate(
                            "ENHANCED_STRONG",
                            result
                        )
                    }
                    .addOnFailureListener { exception ->

                        Log.w(
                            TAG,
                            "Strong enhanced OCR pass failed.",
                            exception
                        )
                    }
                    .addOnCompleteListener {

                        if (
                            strongBitmap !== sourceBitmap &&
                            !strongBitmap.isRecycled
                        ) {
                            strongBitmap.recycle()
                        }


                        val brightStrongBitmap =
                            enhanceForReceiptText(
                                source = sourceBitmap,
                                contrast = OCR_CONTRAST_BRIGHT_STRONG,
                                brightness = OCR_BRIGHTNESS_BRIGHT
                            )


                        recognizer
                            .process(
                                InputImage.fromBitmap(
                                    brightStrongBitmap,
                                    0
                                )
                            )
                            .addOnSuccessListener { result ->

                                addCandidate(
                                    "ENHANCED_BRIGHT_STRONG",
                                    result
                                )
                            }
                            .addOnFailureListener { exception ->

                                Log.w(
                                    TAG,
                                    "Bright strong OCR pass failed.",
                                    exception
                                )
                            }
                            .addOnCompleteListener {

                                if (
                                    brightStrongBitmap !== sourceBitmap &&
                                    !brightStrongBitmap.isRecycled
                                ) {
                                    brightStrongBitmap.recycle()
                                }

                                onComplete()
                            }
                    }
            }
    }


    private fun scoreOcrCandidate(
        text: String
    ): Int {

        if (text.isBlank()) {
            return 0
        }


        val lines =
            text
                .lineSequence()
                .map {
                    it.trim()
                }
                .filter {
                    it.isNotBlank()
                }
                .toList()


        val upper =
            text.uppercase()


        val letters =
            text.count {
                it.isLetter()
            }


        val digits =
            text.count {
                it.isDigit()
            }


        val amountLikeCount =
            Regex(
                """(?:₱|PHP\s*)?\d{1,7}(?:,\d{3})*(?:[.,]\d{2})?""",
                RegexOption.IGNORE_CASE
            )
                .findAll(
                    text
                )
                .count()


        val receiptKeywordCount =
            listOf(
                "TOTAL",
                "SUBTOTAL",
                "AMOUNT",
                "CASH",
                "CHANGE",
                "RECEIPT",
                "INVOICE",
                "VAT",
                "TAX",
                "QTY",
                "PAYMENT"
            )
                .count {
                    upper.contains(it)
                }


        /*
         * Prefer text that looks like an actual receipt:
         * many readable lines, letters, digits, amounts and receipt terms.
         */
        return (
                lines.size * 12 +
                        letters +
                        digits * 3 +
                        amountLikeCount * 18 +
                        receiptKeywordCount * 30
                )
    }


    // =========================================================
    // BUILD ENHANCED IMAGE
    // =========================================================

    /**
     * Preprocessing:
     *
     * 1. Safely downsample very large camera images.
     * 2. Preserve enough resolution for small receipt text.
     * 3. Convert to grayscale.
     * 4. Apply mild contrast enhancement.
     *
     * If preprocessing fails, ML Kit receives the original image.
     */
    private fun buildEnhancedInputImage(
        context: Context,
        imageUri: Uri
    ): InputImage {

        return try {

            val bitmap =
                decodeSampledBitmap(
                    context = context,
                    imageUri = imageUri
                )


            val enhancedBitmap =
                enhanceForReceiptText(
                    source = bitmap,
                    contrast = OCR_CONTRAST_NORMAL,
                    brightness = OCR_BRIGHTNESS_NORMAL
                )


            Log.d(
                TAG,
                "Using enhanced OCR image " +
                        "${enhancedBitmap.width}x${enhancedBitmap.height}"
            )


            InputImage.fromBitmap(
                enhancedBitmap,
                0
            )


        } catch (
            exception: Exception
        ) {

            Log.w(
                TAG,
                "Image preprocessing unavailable. " +
                        "Falling back to original image.",
                exception
            )


            InputImage.fromFilePath(
                context,
                imageUri
            )
        }
    }


    // =========================================================
    // BITMAP DECODING
    // =========================================================

    private fun decodeSampledBitmap(
        context: Context,
        imageUri: Uri
    ): Bitmap {

        val resolver =
            context.contentResolver


        // =====================================================
        // READ IMAGE DIMENSIONS FIRST
        // =====================================================

        val boundsOptions =
            BitmapFactory.Options().apply {

                inJustDecodeBounds =
                    true
            }


        resolver
            .openInputStream(
                imageUri
            )
            ?.use { stream ->

                BitmapFactory.decodeStream(
                    stream,
                    null,
                    boundsOptions
                )
            }
            ?: throw IOException(
                "Unable to open receipt image."
            )


        if (
            boundsOptions.outWidth <= 0 ||
            boundsOptions.outHeight <= 0
        ) {

            throw IOException(
                "Unable to read receipt image dimensions."
            )
        }


        // =====================================================
        // CALCULATE SAFE SAMPLE SIZE
        // =====================================================

        val largestSide =
            max(
                boundsOptions.outWidth,
                boundsOptions.outHeight
            )


        var sampleSize =
            1


        /*
         * BitmapFactory inSampleSize works best in powers of 2.
         */
        while (
            largestSide / sampleSize >
            MAX_IMAGE_SIDE
        ) {

            sampleSize *=
                2
        }


        Log.d(
            TAG,
            "Original image=${boundsOptions.outWidth}x${boundsOptions.outHeight}, " +
                    "sampleSize=$sampleSize"
        )


        // =====================================================
        // DECODE REAL BITMAP
        // =====================================================

        val decodeOptions =
            BitmapFactory.Options().apply {

                inSampleSize =
                    sampleSize


                inPreferredConfig =
                    Bitmap.Config.ARGB_8888
            }


        return resolver
            .openInputStream(
                imageUri
            )
            ?.use { stream ->

                BitmapFactory.decodeStream(
                    stream,
                    null,
                    decodeOptions
                )
            }
            ?: throw IOException(
                "Unable to decode receipt image."
            )
    }


    // =========================================================
    // IMAGE ENHANCEMENT
    // =========================================================

    private fun enhanceForReceiptText(
        source: Bitmap,
        contrast: Float,
        brightness: Float
    ): Bitmap {

        val output =
            Bitmap.createBitmap(
                source.width,
                source.height,
                Bitmap.Config.ARGB_8888
            )


        val canvas =
            Canvas(
                output
            )


        // =====================================================
        // GRAYSCALE
        // =====================================================

        val saturationMatrix =
            ColorMatrix().apply {

                setSaturation(
                    0f
                )
            }


        // =====================================================
        // MILD CONTRAST BOOST
        // =====================================================

        val translate =
            (
                    (
                            -0.5f *
                                    contrast +
                                    0.5f
                            ) *
                            255f
                    ) +
                    brightness


        val contrastMatrix =
            ColorMatrix(
                floatArrayOf(

                    contrast,
                    0f,
                    0f,
                    0f,
                    translate,

                    0f,
                    contrast,
                    0f,
                    0f,
                    translate,

                    0f,
                    0f,
                    contrast,
                    0f,
                    translate,

                    0f,
                    0f,
                    0f,
                    1f,
                    0f
                )
            )


        saturationMatrix.postConcat(
            contrastMatrix
        )


        val paint =
            Paint(
                Paint.ANTI_ALIAS_FLAG or
                        Paint.FILTER_BITMAP_FLAG
            )
                .apply {

                    colorFilter =
                        ColorMatrixColorFilter(
                            saturationMatrix
                        )
                }


        canvas.drawBitmap(
            source,
            0f,
            0f,
            paint
        )


        return output
    }


    // =========================================================
    // RECEIPT TEXT RECONSTRUCTION
    // =========================================================

    /**
     * Rebuild ML Kit output using the detected line positions.
     *
     * Receipts often contain:
     *
     * ITEM             PRICE
     * TOTAL
     *                  1000
     *
     * Preserving top-to-bottom ordering is important for
     * ReceiptParser's nearby-line amount detection.
     */
    private fun reconstructReceiptText(
        result: Text
    ): String {

        val lines =
            result
                .textBlocks
                .flatMap { block ->

                    block.lines
                }
                .sortedWith(

                    compareBy<Text.Line> {

                        it.boundingBox
                            ?.top
                            ?: Int.MAX_VALUE

                    }
                        .thenBy {

                            it.boundingBox
                                ?.left
                                ?: Int.MAX_VALUE
                        }
                )


        return lines
            .map { line ->

                normalizeOcrLine(
                    line.text
                )
            }
            .filter {

                it.isNotBlank()
            }
            .joinToString(
                "\n"
            )
    }


    // =========================================================
    // OCR TEXT NORMALIZATION
    // =========================================================

    private fun normalizeOcrLine(
        value: String
    ): String {

        return value
            .replace(
                '\u00A0',
                ' '
            )
            .replace(
                Regex(
                    """[ \t]+"""
                ),
                " "
            )
            .trim()
    }
}
