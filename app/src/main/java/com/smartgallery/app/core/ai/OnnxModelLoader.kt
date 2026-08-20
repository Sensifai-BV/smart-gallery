package com.smartgallery.app.core.ai

import android.content.Context
import android.util.Log
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.OrtSession.SessionOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class OnnxModelLoader @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val environment: OrtEnvironment = OrtEnvironment.getEnvironment()

    open fun hasAsset(assetPath: String): Boolean {
        val modelFilename = assetPath.substringAfterLast("/")
        val localFile = File(File(context.filesDir, "models"), modelFilename)
        if (localFile.exists() && localFile.length() > 0) return true

        return try {
            context.assets.open(assetPath).use { true }
        } catch (_: Exception) {
            false
        }
    }

    open fun createSession(assetPath: String): OrtSession? {
        val modelFilename = assetPath.substringAfterLast("/")
        val modelDir = File(context.filesDir, "models").apply { mkdirs() }
        val localFile = File(modelDir, modelFilename)

        if (localFile.exists() && localFile.length() > 0) {
            return try {
                val options = SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setInterOpNumThreads(1)
                    setOptimizationLevel(SessionOptions.OptLevel.ALL_OPT)
                    setMemoryPatternOptimization(true)
                }
                environment.createSession(localFile.absolutePath, options)
            } catch (error: Exception) {
                Log.w(TAG, "Failed to load session from $localFile", error)
                null
            }
        }

        // Fallback: check if bundled in assets
        return try {
            if (context.assets.open(assetPath).use { true }) {
                context.assets.open(assetPath).use { input ->
                    localFile.outputStream().use { output -> input.copyTo(output) }
                }
                val options = SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setInterOpNumThreads(1)
                    setOptimizationLevel(SessionOptions.OptLevel.ALL_OPT)
                    setMemoryPatternOptimization(true)
                }
                environment.createSession(localFile.absolutePath, options)
            } else {
                Log.i(TAG, "ONNX model not found: $modelFilename — using on-device fallback")
                null
            }
        } catch (error: Exception) {
            Log.i(TAG, "ONNX model missing: $modelFilename — using on-device fallback")
            null
        }
    }

    fun cacheDir(): File = File(context.filesDir, "onnx-cache").apply { mkdirs() }

    fun firstInputName(session: OrtSession): String = session.inputNames.first()

    fun firstOutputName(session: OrtSession): String = session.outputNames.first()

    companion object {
        private const val TAG = "OnnxModelLoader"
        const val MOBILECLIP_IMAGE = "models/mobileclip2_s0_image.onnx"
        const val MOBILECLIP_TEXT = "models/mobileclip2_s0_text.onnx"
        const val YOLO11N = "models/yolo11n_int8.onnx"
        const val SCRFD = "models/scrfd_500m_bnkps.onnx"
        const val MOBILEFACENET = "models/mobilefacenet_arcface.onnx"
    }
}

fun FloatBuffer.rewindCopy(): FloatBuffer {
    rewind()
    return this
}
