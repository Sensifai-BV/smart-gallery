package com.smartgallery.app.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class ModelDownloadManagerTest {

    private lateinit var tempDir: File
    private lateinit var manager: ModelDownloadManager

    @Before
    fun setup() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "test_models_${System.nanoTime()}").apply {
            deleteRecursively()
            mkdirs()
        }
        manager = ModelDownloadManager(tempDir)
    }

    @Test
    fun testRequiredModelsCount() {
        assertEquals(5, ModelDownloadManager.REQUIRED_MODELS.size)
        assertTrue(ModelDownloadManager.REQUIRED_MODELS.any { it.filename == "yolo11n_int8.onnx" })
        assertTrue(ModelDownloadManager.REQUIRED_MODELS.any { it.filename == "mobileclip2_s0_image.onnx" })
        assertTrue(ModelDownloadManager.REQUIRED_MODELS.any { it.filename == "scrfd_500m_bnkps.onnx" })
        assertTrue(ModelDownloadManager.REQUIRED_MODELS.any { it.filename == "mobilefacenet_arcface.onnx" })
    }

    @Test
    fun testMissingModelsDetected() {
        assertFalse(manager.areAllModelsDownloaded())
        val missing = manager.getMissingModels()
        assertEquals(5, missing.size)
        assertTrue(manager.getTotalMissingBytes() > 0)
    }

    @Test
    fun testModelRecognizedWhenPresent() {
        val yoloFile = manager.getModelFile("yolo11n_int8.onnx")
        yoloFile.writeBytes(ByteArray(100) { 1 })

        assertTrue(manager.isModelDownloaded("yolo11n_int8.onnx"))
        assertEquals(4, manager.getMissingModels().size)
    }
}
