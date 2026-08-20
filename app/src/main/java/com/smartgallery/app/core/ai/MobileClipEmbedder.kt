package com.smartgallery.app.core.ai

import android.graphics.Bitmap
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import com.smartgallery.app.core.database.util.VectorMath
import java.nio.FloatBuffer
import java.nio.LongBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

@Singleton
open class MobileClipEmbedder @Inject constructor(
    private val preprocessor: ImagePreprocessor,
    private val loader: OnnxModelLoader,
    private val tokenizer: ClipTokenizer
) {
    private val imageSession: OrtSession? by lazy { loader.createSession(OnnxModelLoader.MOBILECLIP_IMAGE) }
    private val textSession: OrtSession? by lazy { loader.createSession(OnnxModelLoader.MOBILECLIP_TEXT) }

    open val isOnnxImageReady: Boolean get() = imageSession != null
    open val isOnnxTextReady: Boolean get() = textSession != null

    val imageTargetSize: Int by lazy {
        val session = imageSession ?: return@lazy IMAGE_SIZE
        val inputName = loader.firstInputName(session)
        val info = session.inputInfo[inputName]?.info as? ai.onnxruntime.TensorInfo
        val shape = info?.shape
        if (shape != null && shape.size >= 4 && shape[2] > 0) {
            shape[2].toInt()
        } else {
            IMAGE_SIZE
        }
    }

    @Synchronized
    open fun embedImage(bitmap: Bitmap): FloatArray {
        val session = imageSession ?: return FloatArray(0)
        val software = preprocessor.softwareCopy(bitmap)
        val targetSize = imageTargetSize
        val cropped = preprocessor.centerCrop(software, targetSize)
        return try {
            runImageOnnx(session, cropped, targetSize)
        } catch (e: Exception) {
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
        // Real OpenCLIP BPE Tokenization (vocab: 49408, context: 77, BOS: 49406, EOS: 49407)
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
        if (raw.isEmpty() || raw.size != VectorMath.EMBEDDING_DIM) {
            return FloatArray(0)
        }
        val copy = raw.copyOf()
        return VectorMath.l2NormalizeInPlace(copy)
    }

    fun perceptualEmbedding(bitmap: Bitmap): FloatArray {
        val size = 32
        val scaled = Bitmap.createScaledBitmap(bitmap, size, size, true)
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        if (scaled !== bitmap) scaled.recycle()
        val vector = FloatArray(VectorMath.EMBEDDING_DIM)
        val histBins = 32
        for (pixel in pixels) {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            vector[r * histBins / 256] += 1f
            vector[histBins + g * histBins / 256] += 1f
            vector[histBins * 2 + b * histBins / 256] += 1f
            val y = (0.299f * r + 0.587f * g + 0.114f * b)
            vector[histBins * 3 + (y.toInt().coerceIn(0, 255) * histBins / 256)] += 1f
        }
        var edge = 0f
        for (row in 0 until size) {
            for (col in 0 until size) {
                val idx = row * size + col
                val y = luminance(pixels[idx])
                if (col + 1 < size) edge += kotlin.math.abs(y - luminance(pixels[idx + 1]))
                if (row + 1 < size) edge += kotlin.math.abs(y - luminance(pixels[idx + size]))
            }
        }
        vector[128] = edge / (size * size)
        vector[129] = pixels.size.toFloat()
        for (i in 0 until size) {
            var rowSum = 0f
            var colSum = 0f
            for (j in 0 until size) {
                rowSum += luminance(pixels[i * size + j])
                colSum += luminance(pixels[j * size + i])
            }
            vector[130 + i] = rowSum / size / 255f
            vector[162 + i] = colSum / size / 255f
        }
        var i = 200
        for (u in 0 until 8) {
            for (v in 0 until 8) {
                var acc = 0.0
                for (y in 0 until size) {
                    for (x in 0 until size) {
                        val lum = luminance(pixels[y * size + x]) / 255.0
                        acc += lum *
                            cos(((2 * x + 1) * u * Math.PI) / (2.0 * size)) *
                            cos(((2 * y + 1) * v * Math.PI) / (2.0 * size))
                    }
                }
                if (i < vector.size) {
                    vector[i++] = acc.toFloat()
                }
            }
        }
        return VectorMath.l2NormalizeInPlace(vector)
    }

    fun hashedTextEmbedding(text: String): FloatArray {
        val vector = FloatArray(VectorMath.EMBEDDING_DIM)
        if (text.isBlank()) return vector
        val tokens = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        for ((index, token) in tokens.withIndex()) {
            val h1 = token.hashCode()
            val h2 = token.reversed().hashCode()
            val slot = (h1 ushr 1) % VectorMath.EMBEDDING_DIM
            vector[slot] += 1f
            val phase = ((h2 and 0xFFFF) / 65535f) * (Math.PI * 2).toFloat()
            val harmonic = ((index + 1) * 17) % VectorMath.EMBEDDING_DIM
            vector[harmonic] += sin(phase)
            val harmonic2 = ((index + 3) * 29) % VectorMath.EMBEDDING_DIM
            vector[harmonic2] += cos(phase)
        }
        for (syn in expandSynonyms(text)) {
            val slot = (syn.hashCode() ushr 1) % VectorMath.EMBEDDING_DIM
            vector[slot] += 0.6f
        }
        return VectorMath.l2NormalizeInPlace(vector)
    }

    private fun expandSynonyms(text: String): List<String> {
        val map = mapOf(
            "dog" to listOf("puppy", "canine", "pet"),
            "cat" to listOf("kitten", "feline", "pet"),
            "car" to listOf("vehicle", "automobile"),
            "beach" to listOf("sea", "ocean", "sand"),
            "receipt" to listOf("invoice", "bill", "document"),
            "screenshot" to listOf("screen", "capture"),
            "food" to listOf("meal", "dinner", "restaurant"),
            "sunset" to listOf("dusk", "sky", "sun")
        )
        val out = ArrayList<String>()
        for ((key, values) in map) {
            if (text.contains(key)) out += values
            for (value in values) {
                if (text.contains(value)) out += key
            }
        }
        return out
    }

    private fun luminance(pixel: Int): Float {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    companion object {
        const val IMAGE_SIZE = 256
        const val CONTEXT_LENGTH = 77
        const val VOCAB = 49408L
        const val BOS = 49406L
        const val EOS = 49407L
    }
}
