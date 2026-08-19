package com.smartgallery.app.core.ai

import android.graphics.Bitmap
import android.graphics.Rect
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.DetectedFace
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

data class FaceCrop(
    val face: DetectedFace,
    val embedding: FloatArray
)

@Singleton
class FaceRecognitionEngine @Inject constructor(
    private val preprocessor: ImagePreprocessor,
    private val loader: OnnxModelLoader
) {
    private val detectorSession: OrtSession? by lazy { loader.createSession(OnnxModelLoader.SCRFD) }
    private val embedderSession: OrtSession? by lazy { loader.createSession(OnnxModelLoader.MOBILEFACENET) }

    val isOnnxReady: Boolean get() = detectorSession != null && embedderSession != null

    @Synchronized
    fun analyze(bitmap: Bitmap): List<FaceCrop> {
        val software = preprocessor.softwareCopy(bitmap)
        val boxes = detectFaces(software)
        if (boxes.isEmpty()) return emptyList()
        val crops = ArrayList<FaceCrop>(boxes.size)
        for (box in boxes) {
            val crop = cropFace(software, box) ?: continue
            val embedding = embedFace(crop)
            if (crop !== software) crop.recycle()
            crops += FaceCrop(box.copy(embedding = embedding), embedding)
        }
        return crops
    }

    fun assignClusters(
        embeddings: List<FloatArray>,
        existingCentroids: List<Pair<Long, FloatArray>>,
        threshold: Float = MATCH_THRESHOLD
    ): List<Long?> {
        return embeddings.map { embedding ->
            var bestId: Long? = null
            var bestSim = threshold
            for ((id, centroid) in existingCentroids) {
                val sim = VectorMath.cosineSimilarity(embedding, centroid)
                if (sim > bestSim) {
                    bestSim = sim
                    bestId = id
                }
            }
            bestId
        }
    }

    private fun detectFaces(bitmap: Bitmap): List<DetectedFace> {
        val session = detectorSession
        return if (session != null) {
            detectOnnx(session, bitmap)
        } else {
            emptyList()
        }
    }

    private fun detectOnnx(session: OrtSession, bitmap: Bitmap): List<DetectedFace> {
        val letter = preprocessor.letterbox(bitmap, DETECT_SIZE, DETECT_SIZE)
        val buffer = preprocessor.toNchwFloatBuffer(
            bitmap = letter.bitmap,
            mean = floatArrayOf(127.5f / 255f, 127.5f / 255f, 127.5f / 255f),
            std = floatArrayOf(128f / 255f, 128f / 255f, 128f / 255f)
        )
        val shape = longArrayOf(1, 3, DETECT_SIZE.toLong(), DETECT_SIZE.toLong())
        val faces = ArrayList<DetectedFace>()
        OnnxTensor.createTensor(loader.environment, buffer, shape).use { tensor ->
            val inputs = mapOf(loader.firstInputName(session) to tensor)
            session.run(inputs).use { result ->
                for (i in 0 until result.size()) {
                    val value = result.get(i).value
                    if (value is Array<*>) {
                        parseScrfd(value, letter, bitmap.width, bitmap.height, faces)
                    }
                }
            }
        }
        if (letter.bitmap !== bitmap) letter.bitmap.recycle()
        return faces.distinctBy { Triple((it.left * 20).toInt(), (it.top * 20).toInt(), (it.right * 20).toInt()) }
    }

    private fun parseScrfd(
        value: Array<*>,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int,
        out: MutableList<DetectedFace>
    ) {
        val rows: Array<FloatArray> = when (val first = value.firstOrNull()) {
            is FloatArray -> Array(value.size) { value[it] as FloatArray }
            is Array<*> -> {
                if (first.isNotEmpty() && first[0] is FloatArray) {
                    @Suppress("UNCHECKED_CAST")
                    value[0] as Array<FloatArray>
                } else emptyArray()
            }
            else -> emptyArray()
        }
        for (row in rows) {
            if (row.size < 5) continue
            val score = row[4]
            if (score < 0.4f) continue
            val left = ((row[0] - letter.padX) / letter.scale) / srcW
            val top = ((row[1] - letter.padY) / letter.scale) / srcH
            val right = ((row[2] - letter.padX) / letter.scale) / srcW
            val bottom = ((row[3] - letter.padY) / letter.scale) / srcH
            if (right - left < 0.04f || bottom - top < 0.04f) continue
            out += DetectedFace(
                clusterId = null,
                displayName = null,
                confidence = score,
                left = left.coerceIn(0f, 1f),
                top = top.coerceIn(0f, 1f),
                right = right.coerceIn(0f, 1f),
                bottom = bottom.coerceIn(0f, 1f)
            )
        }
    }

    private fun cropFace(bitmap: Bitmap, face: DetectedFace): Bitmap? {
        val left = (face.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = (face.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val right = (face.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = (face.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
        val pad = ((right - left) * 0.15f).toInt()
        val rect = Rect(
            (left - pad).coerceAtLeast(0),
            (top - pad).coerceAtLeast(0),
            (right + pad).coerceAtMost(bitmap.width),
            (bottom + pad).coerceAtMost(bitmap.height)
        )
        if (rect.width() < 8 || rect.height() < 8) return null
        val cropped = Bitmap.createBitmap(bitmap, rect.left, rect.top, rect.width(), rect.height())
        val scaled = Bitmap.createScaledBitmap(cropped, FACE_SIZE, FACE_SIZE, true)
        if (scaled !== cropped && cropped !== bitmap) {
            cropped.recycle()
        }
        return scaled
    }

    private fun embedFace(face: Bitmap): FloatArray {
        val session = embedderSession
        return if (session != null) {
            val buffer = preprocessor.toNchwFloatBuffer(
                bitmap = face,
                mean = floatArrayOf(0.5f, 0.5f, 0.5f),
                std = floatArrayOf(0.5f, 0.5f, 0.5f)
            )
            val shape = longArrayOf(1, 3, FACE_SIZE.toLong(), FACE_SIZE.toLong())
            OnnxTensor.createTensor(loader.environment, buffer, shape).use { tensor ->
                val inputs = mapOf(loader.firstInputName(session) to tensor)
                session.run(inputs).use { result ->
                    val value = result.get(0).value
                    val raw = when (value) {
                        is Array<*> -> value.firstOrNull() as? FloatArray ?: floatArrayOf()
                        is FloatArray -> value
                        else -> floatArrayOf()
                    }
                    val padded = FloatArray(VectorMath.EMBEDDING_DIM)
                    System.arraycopy(raw, 0, padded, 0, min(raw.size, padded.size))
                    VectorMath.l2NormalizeInPlace(padded)
                }
            }
        } else {
            perceptualFace(face)
        }
    }

    private fun perceptualFace(face: Bitmap): FloatArray {
        val pixels = IntArray(face.width * face.height)
        face.getPixels(pixels, 0, face.width, 0, 0, face.width, face.height)
        val vector = FloatArray(VectorMath.EMBEDDING_DIM)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val slot = i % (VectorMath.EMBEDDING_DIM - 32)
            vector[slot] += (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            vector[VectorMath.EMBEDDING_DIM - 32 + (r / 32)] += 1f
            vector[VectorMath.EMBEDDING_DIM - 24 + (g / 32)] += 0.5f
        }
        return VectorMath.l2NormalizeInPlace(vector)
    }

    companion object {
        const val DETECT_SIZE = 320
        const val FACE_SIZE = 112
        const val MATCH_THRESHOLD = 0.42f
    }
}
