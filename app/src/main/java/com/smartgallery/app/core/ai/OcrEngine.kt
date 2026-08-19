package com.smartgallery.app.core.ai

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

data class OcrResult(
    val text: String,
    val isDocumentLike: Boolean
)

@Singleton
class OcrEngine @Inject constructor() {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun recognize(bitmap: Bitmap): OcrResult {
        val image = InputImage.fromBitmap(bitmap, 0)
        val text = suspendCancellableCoroutine { continuation ->
            recognizer.process(image)
                .addOnSuccessListener { vision ->
                    if (continuation.isActive) continuation.resume(vision.text.orEmpty())
                }
                .addOnFailureListener {
                    if (continuation.isActive) continuation.resume("")
                }
            continuation.invokeOnCancellation {
                // ML Kit tasks are fire-and-forget; no explicit cancel API on the client.
            }
        }
        val compact = text.replace(Regex("[ \\t]+"), " ").trim()
        val isDocument = compact.length >= 24 ||
            compact.contains(Regex("(?i)total|invoice|receipt|tax|amount|tel|phone|www\\.|@"))
        return OcrResult(text = compact, isDocumentLike = isDocument)
    }

    fun close() {
        recognizer.close()
    }
}
