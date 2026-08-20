package com.smartgallery.app.core.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.DetectedFace
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class FaceCrop(
    val face: DetectedFace,
    val embedding: FloatArray,
    val isProfile: Boolean = false
)

data class ClusterCandidate(
    val id: Long,
    val displayName: String?,
    val centroid: FloatArray,
    val memberEmbeddings: List<FloatArray> = emptyList(),
    val memberCount: Int = 1
)

data class AssignmentResult(
    val clusterId: Long?,
    val cosine: Float,
    val isNamed: Boolean,
    val isNew: Boolean
)

@Singleton
class FaceRecognitionEngine {
    private val preprocessor: ImagePreprocessor?
    private val loader: OnnxModelLoader?

    @Inject
    constructor(
        preprocessor: ImagePreprocessor,
        loader: OnnxModelLoader
    ) {
        this.preprocessor = preprocessor
        this.loader = loader
    }

    constructor() {
        this.preprocessor = null
        this.loader = null
    }

    private val detectorSession: OrtSession? by lazy { loader?.createSession(OnnxModelLoader.SCRFD) }
    private val embedderSession: OrtSession? by lazy { loader?.createSession(OnnxModelLoader.MOBILEFACENET) }

    val isOnnxReady: Boolean get() = detectorSession != null && embedderSession != null

    @Synchronized
    fun analyze(bitmap: Bitmap): List<FaceCrop> {
        val prep = preprocessor ?: return emptyList()
        val software = prep.softwareCopy(bitmap)
        val boxes = try {
            detectFaces(software)
        } catch (e: Exception) {
            Log.w(TAG, "Face detection failed", e)
            emptyList()
        }
        if (boxes.isEmpty()) {
            if (software !== bitmap) software.recycle()
            return emptyList()
        }

        val crops = ArrayList<FaceCrop>(boxes.size)
        try {
            for (box in boxes) {
                var crop: Bitmap? = null
                try {
                    val lm = box.landmarks
                    val isProfile = if (lm != null && lm.size >= 10) {
                        val leftEyeDist = abs(lm[4] - lm[0])
                        val rightEyeDist = abs(lm[2] - lm[4])
                        val minD = min(leftEyeDist, rightEyeDist)
                        val maxD = max(leftEyeDist, rightEyeDist)
                        (minD <= 1e-3f) || (maxD / max(minD, 1e-3f) >= 2.0f)
                    } else false

                    crop = alignFace(software, box) ?: cropFace(software, box)
                    if (crop == null) continue
                    val embedding = embedFace(crop)
                    if (embedding.isNotEmpty() && embedding.size == 512) {
                        crops += FaceCrop(box.copy(embedding = embedding), embedding, isProfile)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Face crop/embed failed for face at [${box.left}, ${box.top}]", e)
                } finally {
                    if (crop != null && crop !== software && crop !== bitmap && !crop.isRecycled) {
                        crop.recycle()
                    }
                }
            }
        } finally {
            if (software !== bitmap && !software.isRecycled) {
                software.recycle()
            }
        }
        return crops
    }

    /**
     * Margin-aware and Consistency-checked Multi-Exemplar Identity Matching:
     * Evaluates centroid similarity, max exemplar similarity, and top-3 exemplar mean similarity.
     * Enforces a dynamic margin between the best and second-best candidate to prevent false merges.
     */
    @Synchronized
    fun matchCluster(
        embedding: FloatArray,
        existingClusters: List<ClusterCandidate>,
        isProfile: Boolean = false
    ): AssignmentResult {
        if (embedding.isEmpty() || embedding.size != 512 || existingClusters.isEmpty()) {
            return AssignmentResult(clusterId = null, cosine = 0f, isNamed = false, isNew = true)
        }

        data class ScoredCandidate(val cluster: ClusterCandidate, val score: Float)

        fun scoreCandidate(c: ClusterCandidate): ScoredCandidate {
            val centroidSim = VectorMath.cosineSimilarity(embedding, c.centroid)
            val exemplarSims = c.memberEmbeddings.take(16).map { VectorMath.cosineSimilarity(embedding, it) }
            val maxExemplar = exemplarSims.maxOrNull() ?: centroidSim
            val top3 = (exemplarSims + centroidSim).sortedDescending().take(3)
            val meanTop3 = top3.sum() / top3.size
            val robustScore = max(centroidSim, maxExemplar * 0.70f + meanTop3 * 0.30f)
            return ScoredCandidate(c, robustScore)
        }

        val namedCandidates = existingClusters.filter { !it.displayName.isNullOrBlank() }.map(::scoreCandidate)
        val unnamedCandidates = existingClusters.filter { it.displayName.isNullOrBlank() }.map(::scoreCandidate)

        val namedThreshold = if (isProfile) 0.55f else 0.46f
        val unnamedThreshold = if (isProfile) 0.58f else 0.52f

        // 1. Check named clusters with margin protection
        val bestNamed = namedCandidates.maxByOrNull { it.score }
        if (bestNamed != null && bestNamed.score >= namedThreshold) {
            val secondBestNamed = namedCandidates.filter { it.cluster.id != bestNamed.cluster.id }.maxOfOrNull { it.score } ?: 0f
            val margin = bestNamed.score - secondBestNamed
            if (namedCandidates.size == 1 || margin >= 0.04f || secondBestNamed < 0.38f) {
                return AssignmentResult(clusterId = bestNamed.cluster.id, cosine = bestNamed.score, isNamed = true, isNew = false)
            }
        }

        // 2. Check unnamed clusters with margin protection
        val bestUnnamed = unnamedCandidates.maxByOrNull { it.score }
        if (bestUnnamed != null && bestUnnamed.score >= unnamedThreshold) {
            val secondBestUnnamed = unnamedCandidates.filter { it.cluster.id != bestUnnamed.cluster.id }.maxOfOrNull { it.score } ?: 0f
            val margin = bestUnnamed.score - secondBestUnnamed
            if (unnamedCandidates.size == 1 || margin >= 0.05f || secondBestUnnamed < 0.40f) {
                return AssignmentResult(clusterId = bestUnnamed.cluster.id, cosine = bestUnnamed.score, isNamed = false, isNew = false)
            }
        }

        // 3. New cluster candidate
        return AssignmentResult(clusterId = null, cosine = 0f, isNamed = false, isNew = true)
    }

    /**
     * Global Graph-Based Cluster Refinement (Section 7):
     * Periodically merges fragmented unnamed clusters that form strongly connected
     * communities in exemplar similarity space without false merges.
     */
    fun globalRecluster(
        clusters: List<ClusterCandidate>,
        exemplarsMap: Map<Long, List<FloatArray>>
    ): List<Pair<Long, Long>> {
        val unnamed = clusters.filter { it.displayName.isNullOrBlank() }
        if (unnamed.size < 2) return emptyList()

        val merges = mutableListOf<Pair<Long, Long>>()
        val parent = mutableMapOf<Long, Long>()

        fun findRoot(id: Long): Long {
            var cur = id
            while (parent.containsKey(cur)) {
                cur = parent[cur]!!
            }
            return cur
        }

        for (i in 0 until unnamed.size) {
            val cA = unnamed[i]
            val rootA = findRoot(cA.id)
            for (j in i + 1 until unnamed.size) {
                val cB = unnamed[j]
                val rootB = findRoot(cB.id)
                if (rootA == rootB) continue

                val centroidSim = VectorMath.cosineSimilarity(cA.centroid, cB.centroid)
                val exA = exemplarsMap[cA.id] ?: cA.memberEmbeddings
                val exB = exemplarsMap[cB.id] ?: cB.memberEmbeddings

                var highSimCount = 0
                var totalPairs = 0
                for (ea in exA.take(8)) {
                    for (eb in exB.take(8)) {
                        totalPairs++
                        if (VectorMath.cosineSimilarity(ea, eb) >= 0.56f) {
                            highSimCount++
                        }
                    }
                }

                val pairRatio = if (totalPairs > 0) highSimCount.toFloat() / totalPairs else 0f
                if (centroidSim >= 0.65f && (pairRatio >= 0.50f || totalPairs == 0)) {
                    parent[rootB] = rootA
                    merges.add(Pair(cB.id, rootA))
                }
            }
        }
        return merges
    }

    private fun detectFaces(bitmap: Bitmap): List<DetectedFace> {
        val session = detectorSession ?: return emptyList()
        return detectOnnx(session, bitmap)
    }

    private fun detectOnnx(session: OrtSession, bitmap: Bitmap): List<DetectedFace> {
        val l = loader ?: return emptyList()
        val p = preprocessor ?: return emptyList()
        val inputName = l.firstInputName(session)
        val tensorInfo = session.inputInfo[inputName]?.info as? ai.onnxruntime.TensorInfo
        val graphShape = tensorInfo?.shape
        val targetH = if (graphShape != null && graphShape.size >= 4 && graphShape[2] > 0) graphShape[2].toInt() else DETECT_SIZE
        val targetW = if (graphShape != null && graphShape.size >= 4 && graphShape[3] > 0) graphShape[3].toInt() else DETECT_SIZE

        val letter = p.letterbox(bitmap, targetW, targetH)
        val letterBitmap = letter.bitmap ?: return emptyList()
        val buffer = p.toNchwFloatBuffer(
            bitmap = letterBitmap,
            mean = floatArrayOf(127.5f / 255f, 127.5f / 255f, 127.5f / 255f),
            std = floatArrayOf(128f / 255f, 128f / 255f, 128f / 255f)
        )
        val shape = longArrayOf(1, 3, targetH.toLong(), targetW.toLong())
        val faces = ArrayList<DetectedFace>()
        try {
            OnnxTensor.createTensor(l.environment, buffer, shape).use { tensor ->
                val inputs = mapOf(inputName to tensor)
                session.run(inputs).use { result ->
                    parseScrfdOutputs(result, letter, bitmap.width, bitmap.height, targetW, targetH, faces)
                }
            }
        } finally {
            if (letterBitmap !== bitmap && !letterBitmap.isRecycled) {
                letterBitmap.recycle()
            }
        }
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
            val rows = extractRows(value)
            if (rows.isNotEmpty()) {
                outputs.add(rows)
            }
        }

        for (s in strides) {
            val featW = netW / s
            val featH = netH / s
            val count = featW * featH * 2

            val scoreArray = outputs.find { it.size == count && it.firstOrNull()?.size == 1 } ?: continue
            val bboxArray = outputs.find { it.size == count && it.firstOrNull()?.size == 4 } ?: continue
            val kpsArray = outputs.find { it.size == count && it.firstOrNull()?.size == 10 }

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

                val faceW = (right - left) * srcW
                val faceH = (bottom - top) * srcH
                val faceArea = (right - left) * (bottom - top)

                // Gate 1: Spatial Size Check
                if (faceW < 24f || faceH < 24f || faceArea < 0.002f) continue

                val landmarks = if (kpsArray != null) {
                    val lm = FloatArray(10)
                    for (k in 0 until 5) {
                        val kpx = cx + kpsArray[i][k * 2] * s
                        val kpy = cy + kpsArray[i][k * 2 + 1] * s
                        lm[k * 2] = ((kpx - letter.padX) / letter.scale)
                        lm[k * 2 + 1] = ((kpy - letter.padY) / letter.scale)
                    }
                    // Validate landmark geometry: inter-ocular distance >= 10px
                    val eyeDist = sqrt(
                        (lm[2] - lm[0]) * (lm[2] - lm[0]) +
                        (lm[3] - lm[1]) * (lm[3] - lm[1])
                    )
                    if (eyeDist < 10f) null else lm
                } else null

                out += DetectedFace(
                    clusterId = null,
                    displayName = null,
                    confidence = score,
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    landmarks = landmarks
                )
            }
        }
    }

    private fun extractRows(value: Any?): Array<FloatArray> {
        return when (value) {
            is Array<*> -> {
                if (value.isEmpty()) return emptyArray()
                val first = value[0]
                when (first) {
                    is Array<*> -> {
                        // 3D tensor: [1, N, C]
                        val sub = value[0] as? Array<*> ?: return emptyArray()
                        if (sub.isNotEmpty() && sub[0] is FloatArray) {
                            @Suppress("UNCHECKED_CAST")
                            sub as Array<FloatArray>
                        } else emptyArray()
                    }
                    is FloatArray -> {
                        // 2D tensor: [N, C]
                        @Suppress("UNCHECKED_CAST")
                        value as Array<FloatArray>
                    }
                    else -> emptyArray()
                }
            }
            is FloatArray -> arrayOf(value)
            else -> emptyArray()
        }
    }

    private fun nmsFaces(faces: List<DetectedFace>, iouThreshold: Float): List<DetectedFace> {
        val sorted = faces.sortedByDescending { it.confidence }
        val selected = ArrayList<DetectedFace>()
        for (candidate in sorted) {
            var suppress = false
            for (chosen in selected) {
                val interLeft = max(candidate.left, chosen.left)
                val interTop = max(candidate.top, chosen.top)
                val interRight = min(candidate.right, chosen.right)
                val interBottom = min(candidate.bottom, chosen.bottom)
                val interArea = max(0f, interRight - interLeft) * max(0f, interBottom - interTop)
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

    /**
     * Closed-form Umeyama 5-point similarity transformation alignment
     * Maps the 5 SCRFD facial landmarks (left eye, right eye, nose, left mouth, right mouth)
     * to canonical 112x112 template using least-squares similarity matrix.
     */
    private fun alignFace(bitmap: Bitmap, face: DetectedFace): Bitmap? {
        val lm = face.landmarks ?: return null
        if (lm.size < 10) return null

        var srcMeanX = 0f; var srcMeanY = 0f
        var dstMeanX = 0f; var dstMeanY = 0f

        for (i in 0 until 5) {
            srcMeanX += lm[i * 2]
            srcMeanY += lm[i * 2 + 1]
            dstMeanX += ARCFACE_REF_POINTS[i * 2]
            dstMeanY += ARCFACE_REF_POINTS[i * 2 + 1]
        }
        srcMeanX /= 5f; srcMeanY /= 5f
        dstMeanX /= 5f; dstMeanY /= 5f

        var srcVar = 0f
        var covXX = 0f; var covXY = 0f
        var covYX = 0f; var covYY = 0f

        for (i in 0 until 5) {
            val sX = lm[i * 2] - srcMeanX
            val sY = lm[i * 2 + 1] - srcMeanY
            val dX = ARCFACE_REF_POINTS[i * 2] - dstMeanX
            val dY = ARCFACE_REF_POINTS[i * 2 + 1] - dstMeanY

            srcVar += (sX * sX + sY * sY)
            covXX += (sX * dX + sY * dY)
            covXY += (sX * dY - sY * dX)
        }

        if (srcVar <= 0.0001f) return null

        val a = covXX / srcVar
        val b = covXY / srcVar
        val tx = dstMeanX - (a * srcMeanX - b * srcMeanY)
        val ty = dstMeanY - (b * srcMeanX + a * srcMeanY)

        val matrix = Matrix().apply {
            setValues(
                floatArrayOf(
                    a, -b, tx,
                    b, a, ty,
                    0f, 0f, 1f
                )
            )
        }

        val aligned = Bitmap.createBitmap(FACE_SIZE, FACE_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(aligned)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(bitmap, matrix, paint)
        return aligned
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
        if (scaled !== cropped && cropped !== bitmap && !cropped.isRecycled) {
            cropped.recycle()
        }
        return scaled
    }

    private fun embedFace(face: Bitmap): FloatArray {
        val session = embedderSession ?: return FloatArray(0)
        val l = loader ?: return FloatArray(0)
        val p = preprocessor ?: return FloatArray(0)
        val buffer = p.toNchwFloatBuffer(
            bitmap = face,
            mean = floatArrayOf(0.5f, 0.5f, 0.5f),
            std = floatArrayOf(0.5f, 0.5f, 0.5f)
        )
        val shape = longArrayOf(1, 3, FACE_SIZE.toLong(), FACE_SIZE.toLong())
        return OnnxTensor.createTensor(l.environment, buffer, shape).use { tensor ->
            val inputs = mapOf(l.firstInputName(session) to tensor)
            session.run(inputs).use { result ->
                val value = result.get(0).value
                val raw = when (value) {
                    is Array<*> -> value.firstOrNull() as? FloatArray ?: floatArrayOf()
                    is FloatArray -> value
                    else -> floatArrayOf()
                }
                // Do NOT zero-pad incompatible vectors! Must be exactly 512
                if (raw.isEmpty() || raw.size != 512) {
                    FloatArray(0)
                } else {
                    val embedding = raw.copyOf()
                    VectorMath.l2NormalizeInPlace(embedding)
                    embedding
                }
            }
        }
    }

    companion object {
        private const val TAG = "FaceRecognitionEngine"
        const val DETECT_SIZE = 640
        const val FACE_SIZE = 112
        const val MATCH_THRESHOLD = 0.46f

        // Standard ArcFace 112x112 canonical reference landmarks (InsightFace canonical)
        val ARCFACE_REF_POINTS = floatArrayOf(
            38.2946f, 51.6963f, // Left eye
            73.5318f, 51.5014f, // Right eye
            56.0252f, 71.7366f, // Nose tip
            41.5493f, 92.3655f, // Left mouth corner
            70.7299f, 92.2041f  // Right mouth corner
        )
    }
}
