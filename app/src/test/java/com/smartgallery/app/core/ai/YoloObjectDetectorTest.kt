package com.smartgallery.app.core.ai

import com.smartgallery.app.core.model.DetectedObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YoloObjectDetectorTest {

    @Test
    fun testCocoClassCountIsExactly80() {
        assertEquals("COCO class count must be exactly 80", 80, YoloObjectDetector.COCO.size)
    }

    @Test
    fun testNoSyntheticClassesInCoco() {
        val forbidden = setOf("document", "receipt", "screenshot", "other", "others", "unlabeled", "scene", "unknown")
        for (cls in YoloObjectDetector.COCO) {
            assertFalse("COCO must not contain synthetic class '$cls'", forbidden.contains(cls))
        }
    }

    @Test
    fun testInputResolutionDefaultIs640() {
        assertEquals("YOLO default input size must be 640", 640, YoloObjectDetector.INPUT)
    }

    @Test
    fun testParseYoloOutput3DChannelsFirst() {
        val detector = YoloObjectDetector()
        val letter = ImagePreprocessor.Letterboxed(
            bitmap = null,
            scale = 1.0f,
            padX = 0f,
            padY = 0f
        )

        // Matrix [84, 8400]
        val matrix = Array(84) { FloatArray(8400) }
        // Box 0: cx=320, cy=320, w=200, h=200, class=cat (index 15 in COCO), score=0.85
        matrix[0][0] = 320f
        matrix[1][0] = 320f
        matrix[2][0] = 200f
        matrix[3][0] = 200f
        val catIndex = YoloObjectDetector.COCO.indexOf("cat")
        assertTrue(catIndex >= 0)
        matrix[4 + catIndex][0] = 0.85f

        val detections = mutableListOf<DetectedObject>()
        detector.parseYoloOutput(arrayOf(matrix), letter, 640, 640, detections)

        assertEquals(1, detections.size)
        assertEquals("cat", detections[0].label)
        assertEquals(0.85f, detections[0].confidence, 0.001f)
    }
}
