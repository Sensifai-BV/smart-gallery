package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MediaObjectIndexerTest {

    private lateinit var indexer: MediaObjectIndexer
    private lateinit var testAssets: TaxonomyAssets
    private lateinit var testPhraseBank: PhraseBank

    // 512-d unit vectors for key concepts
    private val vectorDocument = makeUnitVector(0)
    private val vectorExam = makeUnitVector(1)
    private val vectorReceipt = makeUnitVector(2)
    private val vectorBank = makeUnitVector(3)
    private val vectorCar = makeUnitVector(4)
    private val vectorBird = makeUnitVector(5)
    private val vectorUmbrella = makeUnitVector(6)
    private val vectorShirt = makeUnitVector(7)
    private val vectorOutfit = makeUnitVector(8)
    private val vectorPerson = makeUnitVector(9)
    private val vectorDog = makeUnitVector(10)
    private val vectorMeme = makeUnitVector(11)
    private val vectorChat = makeUnitVector(12)
    private val vectorTie = makeUnitVector(13)
    private val vectorHandbag = makeUnitVector(14)
    private val vectorDress = makeUnitVector(15)

    private fun makeUnitVector(index: Int): FloatArray {
        val arr = FloatArray(512)
        arr[index] = 1.0f
        return arr
    }

    @Before
    fun setup() {
        testAssets = object : TaxonomyAssets() {
            override val families: Map<String, List<String>> = mapOf(
                "dog" to listOf("animals"),
                "cat" to listOf("animals"),
                "bird" to listOf("animals"),
                "car" to listOf("vehicles"),
                "truck" to listOf("vehicles"),
                "document" to listOf("documents"),
                "receipt" to listOf("documents"),
                "exam_paper" to listOf("documents"),
                "bank_transfer" to listOf("documents", "screenshots"),
                "screenshot" to listOf("screenshots"),
                "chat_screenshot" to listOf("chats", "screenshots"),
                "meme" to listOf("memes"),
                "shirt" to listOf("fashion"),
                "outfit" to listOf("fashion"),
                "dress" to listOf("fashion"),
                "person" to listOf("people"),
                "portrait" to listOf("people", "portraits")
            )
            override val aliases: Map<String, List<String>> = mapOf(
                "exam_paper" to listOf("exam", "test", "quiz", "homework"),
                "receipt" to listOf("receipt", "total", "tax"),
                "bank_transfer" to listOf("bank", "transfer", "iban", "payment"),
                "shirt" to listOf("shirt", "t-shirt")
            )
            override val keyLabels: Map<String, Map<String, String>> = emptyMap()
        }

        testPhraseBank = PhraseBank(
            mapOf(
                "document" to vectorDocument,
                "exam_paper" to vectorExam,
                "receipt" to vectorReceipt,
                "bank_transfer" to vectorBank,
                "car" to vectorCar,
                "bird" to vectorBird,
                "umbrella" to vectorUmbrella,
                "tie" to vectorTie,
                "handbag" to vectorHandbag,
                "shirt" to vectorShirt,
                "outfit" to vectorOutfit,
                "dress" to vectorDress,
                "person" to vectorPerson,
                "dog" to vectorDog,
                "meme" to vectorMeme,
                "chat_screenshot" to vectorChat
            )
        )

        indexer = MediaObjectIndexer(testPhraseBank, testAssets)
    }

    @Test
    fun testIncident1_ClothingNotUmbrellaOrBirdOrTie() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/shirt.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorShirt,
            ocrText = "",
            yoloLabels = listOf("umbrella", "bird"),
            faceCount = 1,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "umbrella", confidence = 0.85f, left = 0.1f, top = 0.1f, right = 0.8f, bottom = 0.8f),
            DetectedObject(label = "bird", confidence = 0.60f, left = 0.2f, top = 0.2f, right = 0.5f, bottom = 0.5f)
        )
        val faces = listOf(DetectedFace(clusterId = 1L, displayName = null, confidence = 0.8f, left = 0.2f, top = 0.1f, right = 0.4f, bottom = 0.3f))

        val result = indexer.index(signals, rawObjects, faces)

        assertEquals("shirt", result.primaryKey)
        assertTrue(result.staticAlbums.contains("fashion"))
        assertFalse(result.staticAlbums.contains("animals"))
        assertFalse(result.staticAlbums.contains("umbrella"))
        assertFalse(result.staticAlbums.contains("bird"))
    }

    @Test
    fun testIncident2_ExamSheetNotCar() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/exam.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorExam,
            ocrText = "Final Exam Physics Question 1 Calculate total score: 95/100",
            yoloLabels = listOf("car"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "car", confidence = 0.75f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f)
        )

        val result = indexer.index(signals, rawObjects)

        assertEquals("exam_paper", result.primaryKey)
        assertTrue(result.staticAlbums.contains("documents"))
        assertFalse(result.staticAlbums.contains("vehicles"))
    }

    @Test
    fun testIncident3_BankTransferNotAnimalOrCar() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Screenshots/transfer.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorBank,
            ocrText = "Payment successful. Transfer to IBAN DE89370400440532013000 Total: 450.00 EUR",
            yoloLabels = listOf("bird", "car"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "bird", confidence = 0.70f, left = 0.2f, top = 0.2f, right = 0.4f, bottom = 0.4f),
            DetectedObject(label = "car", confidence = 0.65f, left = 0.1f, top = 0.1f, right = 0.8f, bottom = 0.8f)
        )

        val result = indexer.index(signals, rawObjects)

        assertEquals("bank_transfer", result.primaryKey)
        assertTrue(result.staticAlbums.contains("documents"))
        assertTrue(result.staticAlbums.contains("screenshots"))
        assertFalse(result.staticAlbums.contains("animals"))
        assertFalse(result.staticAlbums.contains("vehicles"))
    }

    @Test
    fun testIncident4_HumanPortraitNotAnimal() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/portrait.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorPerson,
            ocrText = "",
            yoloLabels = listOf("person", "dog"),
            faceCount = 1,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "person", confidence = 0.90f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f),
            DetectedObject(label = "dog", confidence = 0.48f, left = 0.3f, top = 0.5f, right = 0.6f, bottom = 0.8f)
        )
        val faces = listOf(
            DetectedFace(clusterId = 1L, displayName = null, confidence = 0.95f, left = 0.3f, top = 0.15f, right = 0.7f, bottom = 0.45f)
        )

        val result = indexer.index(signals, rawObjects, faces)

        assertEquals("person", result.primaryKey)
        assertTrue(result.staticAlbums.contains("people"))
        assertFalse(result.staticAlbums.contains("animals"))
    }

    @Test
    fun testChatScreenshotNotPeople() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Screenshots/chat.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorChat,
            ocrText = "Online typing... delivered 10:45 AM Hey are you coming today?",
            yoloLabels = listOf("person"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "person", confidence = 0.55f, left = 0.05f, top = 0.05f, right = 0.15f, bottom = 0.15f)
        )

        val result = indexer.index(signals, rawObjects)

        assertEquals("chat_screenshot", result.primaryKey)
        assertTrue(result.staticAlbums.contains("chats"))
        assertTrue(result.staticAlbums.contains("screenshots"))
        assertFalse(result.staticAlbums.contains("people"))
    }

    @Test
    fun testMemeNotDocument() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Memes/meme.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorMeme,
            ocrText = "ONE DOES NOT SIMPLY WRITE TESTS",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )

        val result = indexer.index(signals, emptyList())

        assertEquals("meme", result.primaryKey)
        assertTrue(result.staticAlbums.contains("memes"))
        assertFalse(result.staticAlbums.contains("documents"))
    }

    @Test
    fun testFaceInTVNotPeople() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/tv.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = FloatArray(512),
            ocrText = "",
            yoloLabels = listOf("tv"),
            faceCount = 1,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "tv", confidence = 0.88f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f)
        )
        val faces = listOf(
            DetectedFace(clusterId = 1L, displayName = null, confidence = 0.85f, left = 0.3f, top = 0.3f, right = 0.5f, bottom = 0.5f)
        )

        val result = indexer.index(signals, rawObjects, faces)

        assertFalse(result.staticAlbums.contains("people"))
    }

    @Test
    fun testRule1_YoloAloneWithoutClipCannotBePrimary() {
        // YOLO detects car with high confidence 0.95, but CLIP embedding is unrelated zero vector
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/random.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = FloatArray(512),
            ocrText = "",
            yoloLabels = listOf("car"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "car", confidence = 0.95f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f)
        )

        val result = indexer.index(signals, rawObjects)

        assertEquals("unlabeled", result.primaryKey)
    }

    @Test
    fun testRule4_TinyYoloBlobFilteredOut() {
        // YOLO box with area < 0.04 (e.g. 0.1 x 0.1 = 0.01)
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/random.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorDog,
            ocrText = "",
            yoloLabels = listOf("dog"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "dog", confidence = 0.90f, left = 0.0f, top = 0.0f, right = 0.1f, bottom = 0.1f)
        )

        val result = indexer.index(signals, rawObjects)

        assertTrue(result.filteredObjects.isEmpty())
    }
}
