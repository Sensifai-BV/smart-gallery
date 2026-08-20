package com.smartgallery.app.core.ai

import android.graphics.Bitmap
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import com.smartgallery.app.core.model.DetectedObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

@Singleton
class YoloObjectDetector {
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

    private val session: OrtSession? by lazy { loader?.createSession(OnnxModelLoader.YOLO11N) }

    val isOnnxReady: Boolean get() = session != null

    @Synchronized
    fun detect(bitmap: Bitmap): List<DetectedObject> {
        val prep = preprocessor ?: return emptyList()
        val session = session ?: return emptyList()
        val software = prep.softwareCopy(bitmap)
        return try {
            runOnnx(session, software)
        } finally {
            if (software !== bitmap) software.recycle()
        }
    }


    private fun runOnnx(session: OrtSession, bitmap: Bitmap): List<DetectedObject> {
        val l = loader ?: return emptyList()
        val p = preprocessor ?: return emptyList()
        val inputName = l.firstInputName(session)
        val tensorInfo = session.inputInfo[inputName]?.info as? ai.onnxruntime.TensorInfo
        val graphShape = tensorInfo?.shape
        val targetH = if (graphShape != null && graphShape.size >= 4 && graphShape[2] > 0) graphShape[2].toInt() else INPUT
        val targetW = if (graphShape != null && graphShape.size >= 4 && graphShape[3] > 0) graphShape[3].toInt() else INPUT

        val letter = p.letterbox(bitmap, targetW, targetH)
        val letterBitmap = letter.bitmap ?: return emptyList()
        val buffer = p.toNchwFloatBuffer(
            bitmap = letterBitmap,
            mean = ImagePreprocessor.ZERO_MEAN,
            std = ImagePreprocessor.UNIT_STD
        )
        val shape = longArrayOf(1, 3, targetH.toLong(), targetW.toLong())
        val detections = ArrayList<DetectedObject>()
        OnnxTensor.createTensor(l.environment, buffer, shape).use { tensor ->
            val inputs = mapOf(inputName to tensor)
            session.run(inputs).use { result ->

                val value = result.get(0).value
                val outShape = when (value) {
                    is Array<*> -> {
                        val first = value.firstOrNull()
                        when (first) {
                            is Array<*> -> "1x${first.size}x${(first[0] as? FloatArray)?.size ?: 0}"
                            is FloatArray -> "${value.size}x${first.size}"
                            else -> "array[${value.size}]"
                        }
                    }
                    is FloatArray -> "flat[${value.size}]"
                    else -> "unknown"
                }
                Log.i("Yolo", "Yolo I in=1x3x${targetH}x${targetW} out=$outShape")
                parseYoloOutput(value, letter, bitmap.width, bitmap.height, detections)
            }
        }

        if (letterBitmap !== bitmap) letterBitmap.recycle()
        return nms(detections, 0.45f)
    }

    fun parseYoloOutput(
        value: Any,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int,
        out: MutableList<DetectedObject>
    ) {
        when (value) {
            is Array<*> -> {
                val first = value.firstOrNull() ?: return
                when (first) {
                    is Array<*> -> {
                        // 3D tensor: [batch, dim1, dim2]
                        val batch = value[0] as? Array<*> ?: return
                        if (batch.isEmpty() || batch[0] !is FloatArray) return
                        @Suppress("UNCHECKED_CAST")
                        val matrix = batch as Array<FloatArray>
                        parseMatrix(matrix, letter, srcW, srcH, out)
                    }
                    is FloatArray -> {
                        // 2D tensor: [dim1, dim2]
                        @Suppress("UNCHECKED_CAST")
                        val matrix = value as Array<FloatArray>
                        parseMatrix(matrix, letter, srcW, srcH, out)
                    }
                }
            }
            is FloatArray -> {
                // Flat 1D buffer
                parseFlat(value, letter, srcW, srcH, out)
            }
        }
    }

    private fun parseMatrix(
        matrix: Array<FloatArray>,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int,
        out: MutableList<DetectedObject>
    ) {
        val rows = matrix.size
        val cols = matrix[0].size
        if (rows == 84 && cols > 84) {
            // [1, 84, N] channels-first format (YOLOv8 / YOLO11 standard)
            val numBoxes = cols
            for (i in 0 until numBoxes) {
                var bestScore = SCORE_THRESHOLD
                var bestCls = -1
                for (c in 0 until COCO.size) {
                    val score = matrix[4 + c][i]
                    if (score > bestScore) {
                        bestScore = score
                        bestCls = c
                    }
                }
                if (bestCls >= 0) {
                    val cx = matrix[0][i]
                    val cy = matrix[1][i]
                    val w = matrix[2][i]
                    val h = matrix[3][i]
                    out += boxToDetection(cx, cy, w, h, COCO[bestCls], bestScore, letter, srcW, srcH)
                }
            }
        } else if (cols == 84) {
            // [N, 84] anchor-first format
            for (i in 0 until rows) {
                val row = matrix[i]
                var bestScore = SCORE_THRESHOLD
                var bestCls = -1
                for (c in 0 until COCO.size) {
                    val score = row[4 + c]
                    if (score > bestScore) {
                        bestScore = score
                        bestCls = c
                    }
                }
                if (bestCls >= 0) {
                    val cx = row[0]
                    val cy = row[1]
                    val w = row[2]
                    val h = row[3]
                    out += boxToDetection(cx, cy, w, h, COCO[bestCls], bestScore, letter, srcW, srcH)
                }
            }
        } else if (cols == 6) {
            // [N, 6] format: [x1, y1, x2, y2, score, class_id]
            for (i in 0 until rows) {
                val row = matrix[i]
                val score = row[4]
                if (score >= SCORE_THRESHOLD) {
                    val cls = row[5].toInt().coerceIn(0, COCO.lastIndex)
                    out += xyxyToDetection(row[0], row[1], row[2], row[3], COCO[cls], score, letter, srcW, srcH)
                }
            }
        } else if (cols >= 85) {
            // [N, 4 + 1 + 80] format with objectness
            for (i in 0 until rows) {
                val row = matrix[i]
                val objConf = row[4]
                var bestScore = SCORE_THRESHOLD
                var bestCls = -1
                for (c in 0 until COCO.size) {
                    val score = objConf * row[5 + c]
                    if (score > bestScore) {
                        bestScore = score
                        bestCls = c
                    }
                }
                if (bestCls >= 0) {
                    val cx = row[0]
                    val cy = row[1]
                    val w = row[2]
                    val h = row[3]
                    out += boxToDetection(cx, cy, w, h, COCO[bestCls], bestScore, letter, srcW, srcH)
                }
            }
        }
    }

    private fun parseFlat(
        flat: FloatArray,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int,
        out: MutableList<DetectedObject>
    ) {
        if (flat.size % 84 == 0) {
            val numBoxes = flat.size / 84
            // Assuming [84, N] layout in flat buffer
            for (i in 0 until numBoxes) {
                var bestScore = SCORE_THRESHOLD
                var bestCls = -1
                for (c in 0 until COCO.size) {
                    val score = flat[(4 + c) * numBoxes + i]
                    if (score > bestScore) {
                        bestScore = score
                        bestCls = c
                    }
                }
                if (bestCls >= 0) {
                    val cx = flat[0 * numBoxes + i]
                    val cy = flat[1 * numBoxes + i]
                    val w = flat[2 * numBoxes + i]
                    val h = flat[3 * numBoxes + i]
                    out += boxToDetection(cx, cy, w, h, COCO[bestCls], bestScore, letter, srcW, srcH)
                }
            }
        }
    }

    private fun boxToDetection(
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        label: String,
        score: Float,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int
    ): DetectedObject {
        val absLeft = ((cx - w / 2f) - letter.padX) / letter.scale
        val absTop = ((cy - h / 2f) - letter.padY) / letter.scale
        val absRight = ((cx + w / 2f) - letter.padX) / letter.scale
        val absBottom = ((cy + h / 2f) - letter.padY) / letter.scale
        return DetectedObject(
            label = label,
            confidence = score,
            left = (absLeft / srcW).coerceIn(0f, 1f),
            top = (absTop / srcH).coerceIn(0f, 1f),
            right = (absRight / srcW).coerceIn(0f, 1f),
            bottom = (absBottom / srcH).coerceIn(0f, 1f)
        )
    }

    private fun xyxyToDetection(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        label: String,
        score: Float,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int
    ): DetectedObject {
        val absLeft = (x1 - letter.padX) / letter.scale
        val absTop = (y1 - letter.padY) / letter.scale
        val absRight = (x2 - letter.padX) / letter.scale
        val absBottom = (y2 - letter.padY) / letter.scale
        return DetectedObject(
            label = label,
            confidence = score,
            left = (absLeft / srcW).coerceIn(0f, 1f),
            top = (absTop / srcH).coerceIn(0f, 1f),
            right = (absRight / srcW).coerceIn(0f, 1f),
            bottom = (absBottom / srcH).coerceIn(0f, 1f)
        )
    }

    private fun nms(input: List<DetectedObject>, iouThreshold: Float): List<DetectedObject> {
        val sorted = input.sortedByDescending { it.confidence }.toMutableList()
        val kept = ArrayList<DetectedObject>()
        while (sorted.isNotEmpty()) {
            val best = sorted.removeAt(0)
            kept += best
            val iterator = sorted.iterator()
            while (iterator.hasNext()) {
                val other = iterator.next()
                if (best.label == other.label && iou(best, other) > iouThreshold) {
                    iterator.remove()
                }
            }
        }
        return kept.take(32)
    }

    private fun iou(a: DetectedObject, b: DetectedObject): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)
        val inter = max(0f, right - left) * max(0f, bottom - top)
        val areaA = max(0f, a.right - a.left) * max(0f, a.bottom - a.top)
        val areaB = max(0f, b.right - b.left) * max(0f, b.bottom - b.top)
        val union = areaA + areaB - inter
        return if (union <= 0f) 0f else inter / union
    }

    companion object {
        const val INPUT = 640
        const val SCORE_THRESHOLD = 0.20f
        val COCO = arrayOf(
            "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat",
            "traffic light", "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat",
            "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "backpack",
            "umbrella", "handbag", "tie", "suitcase", "frisbee", "skis", "snowboard", "sports ball",
            "kite", "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket",
            "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
            "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair",
            "couch", "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse",
            "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink", "refrigerator",
            "book", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush"
        )
    }
}
