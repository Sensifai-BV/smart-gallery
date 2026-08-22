package com.smartgallery.app.core.ai

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

data class ModelSpec(
    val filename: String,
    val displayName: String,
    val downloadUrl: String,
    val approximateSizeBytes: Long
)

@Singleton
class ModelDownloadManager(
    val modelsDir: File
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        File(context.filesDir, "models").apply { mkdirs() }
    )
    companion object {
        private const val TAG = "ModelDownloadManager"
        private const val BASE_CDN_URL = "https://github.com/Sensifai-BV/smart-gallery/releases/download/AIModels/"

        val REQUIRED_MODELS = listOf(
            ModelSpec(
                filename = "yolo11n_int8.onnx",
                displayName = "Object Detection (YOLO11-N)",
                downloadUrl = "${BASE_CDN_URL}yolo11n_int8.onnx",
                approximateSizeBytes = 10_618_195L
            ),
            ModelSpec(
                filename = "scrfd_500m_bnkps.onnx",
                displayName = "Face Landmark Detector (SCRFD)",
                downloadUrl = "${BASE_CDN_URL}scrfd_500m_bnkps.onnx",
                approximateSizeBytes = 2_524_817L
            ),
            ModelSpec(
                filename = "mobilefacenet_arcface.onnx",
                displayName = "Face Recognition (ArcFace)",
                downloadUrl = "${BASE_CDN_URL}mobilefacenet_arcface.onnx",
                approximateSizeBytes = 13_616_099L
            ),
            ModelSpec(
                filename = "mobileclip2_s0_image.onnx",
                displayName = "Vision Semantic Embedder (MobileCLIP2)",
                downloadUrl = "${BASE_CDN_URL}mobileclip2_s0_image.onnx",
                approximateSizeBytes = 45_555_784L
            ),
            ModelSpec(
                filename = "mobileclip2_s0_text.onnx",
                displayName = "Text Search Embedder (MobileCLIP2)",
                downloadUrl = "${BASE_CDN_URL}mobileclip2_s0_text.onnx",
                approximateSizeBytes = 254_053_669L
            )
        )
    }

    fun getModelFile(filename: String): File {
        return File(modelsDir, filename)
    }

    fun isModelDownloaded(filename: String): Boolean {
        val file = getModelFile(filename)
        return file.exists() && file.length() > 0
    }

    fun areAllModelsDownloaded(): Boolean {
        return REQUIRED_MODELS.all { isModelDownloaded(it.filename) }
    }

    fun getMissingModels(): List<ModelSpec> {
        return REQUIRED_MODELS.filterNot { isModelDownloaded(it.filename) }
    }

    fun getTotalMissingBytes(): Long {
        return getMissingModels().sumOf { it.approximateSizeBytes }
    }

    suspend fun downloadModels(
        customBaseUrl: String? = null,
        onProgress: (overallProgress: Float, currentModelName: String, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val missing = getMissingModels()
        if (missing.isEmpty()) {
            onProgress(1f, "All models ready", 0L, 0L)
            return@withContext Result.success(Unit)
        }

        val totalExpectedBytes = missing.sumOf { it.approximateSizeBytes }
        var totalBytesDownloadedSoFar = 0L

        for (model in missing) {
            val targetFile = getModelFile(model.filename)
            val tempFile = File(modelsDir, "${model.filename}.tmp")

            val urlString = if (!customBaseUrl.isNullOrBlank()) {
                val base = if (customBaseUrl.endsWith("/")) customBaseUrl else "$customBaseUrl/"
                "$base${model.filename}"
            } else {
                model.downloadUrl
            }

            try {
                Log.i(TAG, "Downloading ${model.displayName} from $urlString")
                var connection = URL(urlString).openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = true

                var responseCode = connection.responseCode
                if (responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                    responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                    responseCode == 307 || responseCode == 308
                ) {
                    val redirectUrl = connection.getHeaderField("Location")
                    connection.disconnect()
                    connection = URL(redirectUrl).openConnection() as HttpURLConnection
                    connection.connectTimeout = 15_000
                    connection.readTimeout = 30_000
                    responseCode = connection.responseCode
                }

                if (responseCode !in 200..299) {
                    Log.w(TAG, "Model download server returned HTTP $responseCode for ${model.filename}")
                    return@withContext Result.failure(
                        IllegalStateException("Could not download ${model.displayName} (HTTP $responseCode)")
                    )
                }

                val contentLength = connection.contentLengthLong.let { if (it > 0) it else model.approximateSizeBytes }
                var fileDownloadedBytes = 0L

                connection.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            fileDownloadedBytes += bytesRead
                            val overallBytes = totalBytesDownloadedSoFar + fileDownloadedBytes
                            val overallFraction = (overallBytes.toFloat() / totalExpectedBytes.toFloat()).coerceIn(0f, 0.99f)
                            onProgress(
                                overallFraction,
                                "Downloading ${model.displayName} (${fileDownloadedBytes / 1024 / 1024} MB / ${contentLength / 1024 / 1024} MB)",
                                overallBytes,
                                totalExpectedBytes
                            )
                        }
                        output.flush()
                    }
                }

                if (tempFile.exists() && tempFile.length() > 0) {
                    if (targetFile.exists()) targetFile.delete()
                    tempFile.renameTo(targetFile)
                    totalBytesDownloadedSoFar += targetFile.length()
                } else {
                    return@withContext Result.failure(IllegalStateException("Downloaded file is empty for ${model.filename}"))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed downloading ${model.filename}", e)
                tempFile.delete()
                return@withContext Result.failure(e)
            }
        }

        onProgress(1f, "AI Models downloaded successfully!", totalExpectedBytes, totalExpectedBytes)
        Result.success(Unit)
    }
}
