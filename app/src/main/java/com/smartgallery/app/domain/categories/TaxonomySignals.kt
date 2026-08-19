package com.smartgallery.app.domain.categories

import android.net.Uri

data class TaxonomySignals(
    val uri: Uri? = null,
    val relativePath: String = "",
    val displayName: String = "",
    val mime: String = "image/jpeg",
    val kind: String = "IMAGE", // "IMAGE" or "VIDEO"
    val cameraMake: String? = null,
    val cameraModel: String? = null,
    val iso: Int? = null,
    val aperture: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val embedding: FloatArray,
    val ocrText: String,
    val yoloLabels: List<String>,
    val faceCount: Int,
    val isVideo: Boolean,
    val secondEmbedding: FloatArray? = null
) {
    val hasCameraExif: Boolean get() = cameraMake != null || cameraModel != null || iso != null || aperture != null

    val screenshotPrior: Boolean by lazy {
        val pathLower = relativePath.lowercase()
        val isScreenshotPath = pathLower.contains("screenshot") || 
                pathLower.contains("screen_shot") || 
                pathLower.contains("screen-shot") ||
                pathLower.contains("img_screen") ||
                pathLower.contains("telegram") ||
                pathLower.contains("whatsapp") ||
                pathLower.contains("signal")
        
        val isCameraNull = !hasCameraExif
        
        isScreenshotPath || isCameraNull
    }
}
