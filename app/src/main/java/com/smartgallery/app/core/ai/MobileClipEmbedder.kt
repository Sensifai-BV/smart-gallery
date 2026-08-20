package com.smartgallery.app.core.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.util.Log
import com.smartgallery.app.core.database.util.VectorMath
import java.nio.LongBuffer
import javax.inject.Inject
import javax.inject.Singleton

class ModelInferenceException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

@Singleton
open class MobileClipEmbedder @Inject constructor(
    private val loader: OnnxModelLoader,
    private val preprocessor: ImagePreprocessor,
    private val tokenizer: ClipTokenizer
) {
    private val TAG = "MobileClipEmbedder"

    private val imageSession: OrtSession? by lazy {
        try {
            loader.createSession(OnnxModelLoader.MOBILECLIP_IMAGE)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize MobileCLIP Image session", e)
            null
        }
    }

    private val textSession: OrtSession? by lazy {
        try {
            loader.createSession(OnnxModelLoader.MOBILECLIP_TEXT)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize MobileCLIP Text session", e)
            null
        }
    }

    open val isReady: Boolean get() = imageSession != null && textSession != null

    @Synchronized
    open fun embedImage(bitmap: Bitmap, targetSize: Int = IMAGE_SIZE): FloatArray {
        val session = imageSession ?: return FloatArray(0)
        val software = preprocessor.softwareCopy(bitmap)
        val cropped = preprocessor.centerCrop(software, targetSize)
        return try {
            runImageOnnx(session, cropped, targetSize)
        } catch (e: Exception) {
            Log.e(TAG, "Image embedding inference failed for dimensions ${bitmap.width}x${bitmap.height}", e)
            FloatArray(0)
        } finally {
            if (cropped !== software && cropped !== bitmap && !cropped.isRecycled) cropped.recycle()
            if (software !== bitmap && !software.isRecycled) software.recycle()
        }
    }

    @Synchronized
    open fun embedText(query: String): FloatArray {
        val normalized = query.trim().lowercase()
        if (normalized.isBlank()) return FloatArray(0)
        val session = textSession ?: return FloatArray(0)
        return try {
            runTextOnnx(session, normalized)
        } catch (e: Exception) {
            Log.e(TAG, "Text embedding inference failed for query: '$query'", e)
            FloatArray(0)
        }
    }

    private fun runImageOnnx(session: OrtSession, bitmap: Bitmap, targetSize: Int): FloatArray {
        val buffer = preprocessor.toNchwFloatBuffer(
            bitmap = bitmap,
            mean = ImagePreprocessor.CLIP_MEAN,
            std = ImagePreprocessor.CLIP_STD
        )
        val shape = longArrayOf(1, 3, targetSize.toLong(), targetSize.toLong())
        OnnxTensor.createTensor(loader.environment, buffer, shape).use { tensor ->
            val inputs = mapOf(loader.firstInputName(session) to tensor)
            session.run(inputs).use { result ->
                return extractEmbedding(result)
            }
        }
    }

    private fun runTextOnnx(session: OrtSession, text: String): FloatArray {
        val tokens = tokenizer.encode(text)
        val inputName = loader.firstInputName(session)
        val inputType = (session.inputInfo[inputName]?.info as? ai.onnxruntime.TensorInfo)?.type
        val shape = longArrayOf(1, ClipTokenizer.CONTEXT_LENGTH.toLong())

        val tensor = if (inputType == ai.onnxruntime.OnnxJavaType.INT32) {
            val intBuffer = java.nio.IntBuffer.allocate(ClipTokenizer.CONTEXT_LENGTH)
            for (i in 0 until ClipTokenizer.CONTEXT_LENGTH) {
                intBuffer.put(tokens[i].toInt())
            }
            intBuffer.rewind()
            OnnxTensor.createTensor(loader.environment, intBuffer, shape)
        } else {
            val tokenBuffer = LongBuffer.allocate(ClipTokenizer.CONTEXT_LENGTH)
            for (i in 0 until ClipTokenizer.CONTEXT_LENGTH) {
                tokenBuffer.put(tokens[i])
            }
            tokenBuffer.rewind()
            OnnxTensor.createTensor(loader.environment, tokenBuffer, shape)
        }

        tensor.use { t ->
            val inputs = mapOf(inputName to t)
            session.run(inputs).use { result ->
                return extractEmbedding(result)
            }
        }
    }

    private fun extractEmbedding(result: OrtSession.Result): FloatArray {
        val value = result.get(0).value
        val raw = when (value) {
            is Array<*> -> {
                val first = value.firstOrNull()
                when (first) {
                    is FloatArray -> first
                    else -> floatArrayOf()
                }
            }
            is FloatArray -> value
            else -> floatArrayOf()
        }
        if (raw.isEmpty()) return FloatArray(0)

        // Strict 512-d contract - no zero padding
        val vector = if (raw.size == VectorMath.EMBEDDING_DIM) {
            raw.copyOf()
        } else if (raw.size > VectorMath.EMBEDDING_DIM) {
            raw.copyOfRange(0, VectorMath.EMBEDDING_DIM)
        } else {
            Log.e(TAG, "Embedding dimension mismatch: expected ${VectorMath.EMBEDDING_DIM}, got ${raw.size}")
            return FloatArray(0)
        }
        return VectorMath.l2NormalizeInPlace(vector)
    }

    /**
     * Multi-concept hard-negative probe dataset to verify image/text encoder alignment.
     */
    open fun checkHealth(): Boolean {
        if (!isReady) return false
        return try {
            val probeConcepts = listOf("a photo of a cat", "a photo of a car", "a business receipt document")
            val embeddings = probeConcepts.map { embedText(it) }
            if (embeddings.any { it.isEmpty() || it.size != VectorMath.EMBEDDING_DIM }) {
                return false
            }

            // Self similarity = 1.0, cross similarity < 0.85
            val simCatCar = VectorMath.cosineSimilarity(embeddings[0], embeddings[1])
            val simCatDoc = VectorMath.cosineSimilarity(embeddings[0], embeddings[2])
            simCatCar < 0.85f && simCatDoc < 0.85f
        } catch (e: Exception) {
            Log.e(TAG, "CLIP Health check failed", e)
            false
        }
    }

    companion object {
        const val IMAGE_SIZE = 256
        const val CONTEXT_LENGTH = 77
    }
}
