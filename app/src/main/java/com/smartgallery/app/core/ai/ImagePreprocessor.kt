package com.smartgallery.app.core.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.content.ContentResolver
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

@Singleton
class ImagePreprocessor @Inject constructor() {

    fun decodeBounded(resolver: ContentResolver, uri: Uri, maxEdge: Int = 1280): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(resolver, uri)
                val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val longest = max(info.size.width, info.size.height).coerceAtLeast(1)
                    val sample = max(1, longest / maxEdge)
                    decoder.setTargetSampleSize(sample)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                }
                if (bitmap.config == Bitmap.Config.ARGB_8888) {
                    bitmap
                } else {
                    bitmap.copy(Bitmap.Config.ARGB_8888, false).also {
                        bitmap.recycle()
                    }
                }
            } else {
                resolver.openInputStream(uri)?.use { stream ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, bounds)
                    val longest = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                    val sample = Integer.highestOneBit((longest / maxEdge).coerceAtLeast(1))
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    resolver.openInputStream(uri)?.use { second ->
                        BitmapFactory.decodeStream(second, null, opts)
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun letterbox(source: Bitmap, targetWidth: Int, targetHeight: Int): Letterboxed {
        val scale = min(
            targetWidth.toFloat() / source.width.toFloat(),
            targetHeight.toFloat() / source.height.toFloat()
        )
        val newW = (source.width * scale).toInt().coerceAtLeast(1)
        val newH = (source.height * scale).toInt().coerceAtLeast(1)
        val dx = (targetWidth - newW) / 2f
        val dy = (targetHeight - newH) / 2f
        val out = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFF000000.toInt())
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(source, matrix, paint)
        return Letterboxed(out, scale, dx, dy)
    }

    fun centerCrop(source: Bitmap, size: Int): Bitmap {
        val minEdge = min(source.width, source.height)
        val sx = ((source.width - minEdge) / 2).coerceAtLeast(0)
        val sy = ((source.height - minEdge) / 2).coerceAtLeast(0)
        
        return if (minEdge > size * 2) {
            // Efficient crop-and-scale for large bitmaps
            val matrix = Matrix()
            val scale = size.toFloat() / minEdge.toFloat()
            matrix.postTranslate(-sx.toFloat(), -sy.toFloat())
            matrix.postScale(scale, scale)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            out
        } else {
            val square = Bitmap.createBitmap(source, sx, sy, minEdge, minEdge)
            if (square.width == size && square.height == size) {
                square
            } else {
                val scaled = Bitmap.createScaledBitmap(square, size, size, true)
                if (scaled !== square && square !== source) {
                    square.recycle()
                }
                scaled
            }
        }
    }

    fun toNchwFloatBuffer(
        bitmap: Bitmap,
        mean: FloatArray = IMAGENET_MEAN,
        std: FloatArray = IMAGENET_STD,
        scale: Float = 1f / 255f
    ): FloatBuffer {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val plane = width * height
        val buffer = ByteBuffer.allocateDirect(plane * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val rOffset = 0
        val gOffset = plane
        val bOffset = plane * 2
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = ((pixel shr 16) and 0xFF) * scale
            val g = ((pixel shr 8) and 0xFF) * scale
            val b = (pixel and 0xFF) * scale
            buffer.put(rOffset + i, (r - mean[0]) / std[0])
            buffer.put(gOffset + i, (g - mean[1]) / std[1])
            buffer.put(bOffset + i, (b - mean[2]) / std[2])
        }
        buffer.rewind()
        return buffer
    }

    fun toNhwcFloatBuffer(
        bitmap: Bitmap,
        mean: FloatArray = ZERO_MEAN,
        std: FloatArray = UNIT_STD,
        scale: Float = 1f / 255f
    ): FloatBuffer {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val buffer = ByteBuffer.allocateDirect(width * height * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        var index = 0
        for (pixel in pixels) {
            val r = ((pixel shr 16) and 0xFF) * scale
            val g = ((pixel shr 8) and 0xFF) * scale
            val b = (pixel and 0xFF) * scale
            buffer.put(index++, (r - mean[0]) / std[0])
            buffer.put(index++, (g - mean[1]) / std[1])
            buffer.put(index++, (b - mean[2]) / std[2])
        }
        buffer.rewind()
        return buffer
    }

    fun softwareCopy(bitmap: Bitmap): Bitmap {
        if (bitmap.config != Bitmap.Config.HARDWARE && bitmap.config != null) {
            return if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        return bitmap.copy(Bitmap.Config.ARGB_8888, false)
    }

    data class Letterboxed(
        val bitmap: Bitmap? = null,
        val scale: Float,
        val padX: Float,
        val padY: Float
    )


    companion object {
        val IMAGENET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val IMAGENET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)
        val ZERO_MEAN = floatArrayOf(0f, 0f, 0f)
        val UNIT_STD = floatArrayOf(1f, 1f, 1f)
        val CLIP_MEAN = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
        val CLIP_STD = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)
    }
}
