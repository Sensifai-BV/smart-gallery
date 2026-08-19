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
        val inputName = loader.firstInputName(session)
        val tensorInfo = session.inputInfo[inputName]?.info as? ai.onnxruntime.TensorInfo
        val graphShape = tensorInfo?.shape
        val targetH = if (graphShape != null && graphShape.size >= 4 && graphShape[2] > 0) graphShape[2].toInt() else 640
        val targetW = if (graphShape != null && graphShape.size >= 4 && graphShape[3] > 0) graphShape[3].toInt() else 640

        val letter = preprocessor.letterbox(bitmap, targetW, targetH)
        val buffer = preprocessor.toNchwFloatBuffer(
            bitmap = letter.bitmap,
            mean = floatArrayOf(127.5f / 255f, 127.5f / 255f, 127.5f / 255f),
            std = floatArrayOf(128f / 255f, 128f / 255f, 128f / 255f)
        )
        val shape = longArrayOf(1, 3, targetH.toLong(), targetW.toLong())
        val faces = ArrayList<DetectedFace>()
        OnnxTensor.createTensor(loader.environment, buffer, shape).use { tensor ->
            val inputs = mapOf(inputName to tensor)
            session.run(inputs).use { result ->
                parseScrfdOutputs(result, letter, bitmap.width, bitmap.height, targetW, targetH, faces)
            }
        }
        if (letter.bitmap !== bitmap) letter.bitmap.recycle()
        return nmsFaces(faces, 0.45f)
    }

    private fun parseScrfdOutputs(
        result: OrtSession.Result,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int,
        netW: Int,
        netH: Int,
        out: MutableList<DetectedFace>
    ) {
        val strides = intArrayOf(8, 16, 32)
        val outputs = ArrayList<Array<FloatArray>>()

        for (i in 0 until result.size()) {
            val value = result.get(i).value
            val rows: Array<FloatArray> = when (value) {
                is Array<*> -> {
                    if (value.isNotEmpty() && value[0] is FloatArray) {
                        @Suppress("UNCHECKED_CAST")
                        value as Array<FloatArray>
                    } else emptyArray()
                }
                is FloatArray -> arrayOf(value)
                else -> emptyArray()
            }
            if (rows.isNotEmpty()) outputs.add(rows)
        }

        for (s in strides) {
            val featW = netW / s
            val featH = netH / s
            val count = featW * featH * 2

            val scoreArray = outputs.find { it.size == count && it.firstOrNull()?.size == 1 } ?: continue
            val bboxArray = outputs.find { it.size == count && it.firstOrNull()?.size == 4 } ?: continue

            for (i in 0 until count) {
                val score = scoreArray[i][0]
                if (score < 0.50f) continue

                val gridIdx = i / 2
                val gx = gridIdx % featW
                val gy = gridIdx / featW
                val cx = gx * s
                val cy = gy * s

                val dx1 = bboxArray[i][0] * s
                val dy1 = bboxArray[i][1] * s
                val dx2 = bboxArray[i][2] * s
                val dy2 = bboxArray[i][3] * s

                val x1 = cx - dx1
                val y1 = cy - dy1
                val x2 = cx + dx2
                val y2 = cy + dy2

                val left = (((x1 - letter.padX) / letter.scale) / srcW).coerceIn(0f, 1f)
                val top = (((y1 - letter.padY) / letter.scale) / srcH).coerceIn(0f, 1f)
                val right = (((x2 - letter.padX) / letter.scale) / srcW).coerceIn(0f, 1f)
                val bottom = (((y2 - letter.padY) / letter.scale) / srcH).coerceIn(0f, 1f)

                if (right - left < 0.02f || bottom - top < 0.02f) continue

                out += DetectedFace(
                    clusterId = null,
                    displayName = null,
                    confidence = score,
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom
                )
            }
        }
    }

    private fun nmsFaces(faces: List<DetectedFace>, iouThreshold: Float): List<DetectedFace> {
        val sorted = faces.sortedByDescending { it.confidence }
        val selected = ArrayList<DetectedFace>()
        for (candidate in sorted) {
            var suppress = false
            for (chosen in selected) {
                val interLeft = maxOf(candidate.left, chosen.left)
                val interTop = maxOf(candidate.top, chosen.top)
                val interRight = minOf(candidate.right, chosen.right)
                val interBottom = minOf(candidate.bottom, chosen.bottom)
                val interArea = maxOf(0f, interRight - interLeft) * maxOf(0f, interBottom - interTop)
                val area1 = (candidate.right - candidate.left) * (candidate.bottom - candidate.top)
                val area2 = (chosen.right - chosen.left) * (chosen.bottom - chosen.top)
                val unionArea = area1 + area2 - interArea
                val iou = if (unionArea > 0f) interArea / unionArea else 0f
                if (iou > iouThreshold) {
                    suppress = true
                    break
                }
            }
            if (!suppress) {
                selected.add(candidate)
            }
        }
        return selected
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
            FloatArray(VectorMath.EMBEDDING_DIM)
        }
    }

    companion object {
        const val DETECT_SIZE = 320
        const val FACE_SIZE = 112
        const val MATCH_THRESHOLD = 0.42f
    }
}
