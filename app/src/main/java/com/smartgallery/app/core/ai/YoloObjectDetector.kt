package com.smartgallery.app.core.ai

import android.graphics.Bitmap
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import com.smartgallery.app.core.model.DetectedObject
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

@Singleton
class YoloObjectDetector @Inject constructor(
    private val preprocessor: ImagePreprocessor,
    private val loader: OnnxModelLoader
) {
    private val session: OrtSession? by lazy { loader.createSession(OnnxModelLoader.YOLO11N) }

    val isOnnxReady: Boolean get() = session != null

    @Synchronized
    fun detect(bitmap: Bitmap): List<DetectedObject> {
        val software = preprocessor.softwareCopy(bitmap)
        val session = session
        return if (session != null) {
            runOnnx(session, software)
        } else {
            heuristicDetect(software)
        }
    }

    private fun runOnnx(session: OrtSession, bitmap: Bitmap): List<DetectedObject> {
        val letter = preprocessor.letterbox(bitmap, INPUT, INPUT)
        val buffer = preprocessor.toNchwFloatBuffer(
            bitmap = letter.bitmap,
            mean = ImagePreprocessor.ZERO_MEAN,
            std = ImagePreprocessor.UNIT_STD
        )
        val shape = longArrayOf(1, 3, INPUT.toLong(), INPUT.toLong())
        val detections = ArrayList<DetectedObject>()
        OnnxTensor.createTensor(loader.environment, buffer, shape).use { tensor ->
            val inputs = mapOf(loader.firstInputName(session) to tensor)
            session.run(inputs).use { result ->
                val value = result.get(0).value
                parseYoloOutput(value, letter, bitmap.width, bitmap.height, detections)
            }
        }
        if (letter.bitmap !== bitmap) letter.bitmap.recycle()
        return nms(detections, 0.45f)
    }

    private fun parseYoloOutput(
        value: Any,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int,
        out: MutableList<DetectedObject>
    ) {
        val rows: Array<FloatArray> = when (value) {
            is Array<*> -> flattenToRows(value)
            else -> emptyArray()
        }
        for (row in rows) {
            if (row.size < 6) continue
            val hasObjectness = row.size >= 6 + COCO.size || row.size == 6
            if (row.size == 6) {
                val cls = row[5].toInt().coerceIn(0, COCO.lastIndex)
                val score = row[4]
                if (score < SCORE_THRESHOLD) continue
                out += boxToDetection(row[0], row[1], row[2], row[3], COCO[cls], score, letter, srcW, srcH)
            } else {
                val classOffset = if (row.size >= 84) 4 else 5
                var best = SCORE_THRESHOLD
                var bestCls = -1
                for (c in 0 until COCO.size) {
                    val idx = classOffset + c
                    if (idx >= row.size) break
                    if (row[idx] > best) {
                        best = row[idx]
                        bestCls = c
                    }
                }
                if (bestCls < 0) continue
                out += boxToDetection(row[0], row[1], row[2], row[3], COCO[bestCls], best, letter, srcW, srcH)
            }
        }
    }

    private fun flattenToRows(value: Array<*>): Array<FloatArray> {
        val first = value.firstOrNull() ?: return emptyArray()
        return when (first) {
            is FloatArray -> Array(value.size) { i -> value[i] as FloatArray }
            is Array<*> -> {
                val inner = first
                if (inner.isNotEmpty() && inner[0] is FloatArray) {
                    @Suppress("UNCHECKED_CAST")
                    val batch = value[0] as Array<FloatArray>
                    batch
                } else {
                    emptyArray()
                }
            }
            else -> emptyArray()
        }
    }

    private fun boxToDetection(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        label: String,
        score: Float,
        letter: ImagePreprocessor.Letterboxed,
        srcW: Int,
        srcH: Int
    ): DetectedObject {
        val absLeft = ((x - w / 2f) - letter.padX) / letter.scale
        val absTop = ((y - h / 2f) - letter.padY) / letter.scale
        val absRight = ((x + w / 2f) - letter.padX) / letter.scale
        val absBottom = ((y + h / 2f) - letter.padY) / letter.scale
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

    fun heuristicDetect(bitmap: Bitmap): List<DetectedObject> {
        val sample = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
        val pixels = IntArray(64 * 64)
        sample.getPixels(pixels, 0, 64, 0, 0, 64, 64)
        if (sample !== bitmap) sample.recycle()
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var edge = 0
        var skin = 0
        var white = 0
        var green = 0
        var blue = 0
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            rSum += r
            gSum += g
            bSum += b
            if (r > 200 && g > 200 && b > 200) white++
            if (g > r + 15 && g > b + 10) green++
            if (b > r + 20 && b > g + 10) blue++
            if (r > 95 && g > 40 && b > 20 && r > g && r > b && kotlin.math.abs(r - g) > 15) skin++
            if (i % 64 != 63) {
                val n = pixels[i + 1]
                if (kotlin.math.abs(r - ((n shr 16) and 0xFF)) +
                    kotlin.math.abs(g - ((n shr 8) and 0xFF)) +
                    kotlin.math.abs(b - (n and 0xFF)) > 80
                ) {
                    edge++
                }
            }
        }
        val n = pixels.size.toFloat()
        val detections = ArrayList<DetectedObject>()
        val aspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        if (white / n > 0.55f && edge / n > 0.08f) {
            detections += DetectedObject("document", 0.62f)
        }
        if (aspect in 0.45f..0.75f || aspect in 1.6f..2.2f) {
            if (edge / n > 0.12f && white / n > 0.25f) {
                detections += DetectedObject("screenshot", 0.58f)
            }
        }
        if (green / n > 0.28f) detections += DetectedObject("potted plant", 0.51f)
        if (blue / n > 0.30f && green / n > 0.12f) detections += DetectedObject("sea", 0.48f)
        if (skin / n > 0.12f) detections += DetectedObject("person", 0.55f)
        val avgR = rSum / n
        val avgG = gSum / n
        val avgB = bSum / n
        if (avgR > 140 && avgG > 90 && avgB < 90) detections += DetectedObject("food", 0.46f)
        if (detections.isEmpty()) {
            detections += DetectedObject("scene", 0.30f)
        }
        return detections.distinctBy { it.label }
    }

    fun toCategories(detections: List<DetectedObject>): List<String> {
        val categories = LinkedHashSet<String>()
        for (detection in detections) {
            val label = detection.label.lowercase(Locale.US)
            when {
                label in VEHICLES -> categories += "vehicles"
                label in ANIMALS -> categories += "animals"
                label in FOOD -> categories += "food"
                label in ARCHITECTURE -> categories += "architecture"
                label in NATURE -> categories += "nature"
                label == "screenshot" -> categories += "screenshots"
                label == "document" || label == "book" -> categories += "documents"
                label == "receipt" -> {
                    categories += "receipts"
                    categories += "documents"
                }
                label == "person" -> categories += "people"
            }
        }
        return categories.toList()
    }

    companion object {
        const val INPUT = 320
        const val SCORE_THRESHOLD = 0.25f
        val VEHICLES = setOf("car", "truck", "bus", "motorcycle", "bicycle", "train", "boat", "airplane", "vehicle")
        val ANIMALS = setOf(
            "dog", "cat", "bird", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe",
            "pet", "animal"
        )
        val FOOD = setOf("banana", "apple", "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "food")
        val ARCHITECTURE = setOf("building", "house", "bridge", "tower", "architecture")
        val NATURE = setOf("tree", "potted plant", "flower", "mountain", "sea", "sky", "nature")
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
            "book", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush",
            "document", "receipt", "screenshot"
        )
    }
}
