package com.example.core.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

object OcrEngine {

    /**
     * Extracts text from the given Bitmap on-device using ML Kit.
     * This is fast, robust, and works 100% offline.
     */
    suspend fun extractText(bitmap: Bitmap): Result<String> = suspendCancellableCoroutine { continuation ->
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    val text = result.text
                    if (text.trim().isEmpty()) {
                        continuation.resume(Result.failure(Exception("No readable text found in the image. Please ensure the document is clear and well-lit.")))
                    } else {
                        continuation.resume(Result.success(text))
                    }
                }
                .addOnFailureListener { exception ->
                    continuation.resume(Result.failure(exception))
                }
        } catch (e: Exception) {
            continuation.resume(Result.failure(e))
        }
    }
}
