package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
    private val vectorBeach = makeUnitVector(16)
    private val vectorForest = makeUnitVector(17)
    private val vectorCat = makeUnitVector(18)
    private val vectorCake = makeUnitVector(19)
    private val vectorContract = makeUnitVector(20)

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
                "cake" to listOf("food"),
                "document" to listOf("documents"),
                "contract" to listOf("documents"),
                "receipt" to listOf("documents", "receipts"),
                "exam_paper" to listOf("documents", "classroom"),
                "bank_transfer" to listOf("documents", "screenshots"),
                "screenshot" to listOf("screenshots"),
                "chat_screenshot" to listOf("chats", "screenshots"),
                "meme" to listOf("memes"),
                "shirt" to listOf("fashion"),
                "outfit" to listOf("fashion"),
                "dress" to listOf("fashion"),
                "person" to listOf("people"),
                "portrait" to listOf("people", "portraits"),
                "beach" to listOf("nature", "travel", "landscapes"),
                "forest" to listOf("nature", "landscapes")
            )
            override val aliases: Map<String, List<String>> = emptyMap()
            override val keyLabels: Map<String, Map<String, String>> = emptyMap()
        }

        testPhraseBank = PhraseBank(
            mapOf(
                "document" to vectorDocument,
                "contract" to vectorContract,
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
                "cat" to vectorCat,
                "cake" to vectorCake,
                "meme" to vectorMeme,
                "chat_screenshot" to vectorChat,
                "beach" to vectorBeach,
                "forest" to vectorForest
            ),
            isHealthy = true
        )

        indexer = MediaObjectIndexer(testPhraseBank, testAssets)
    }

    // 1. screenshotPathTaggedWithoutPixels
    @Test
    fun screenshotPathTaggedWithoutPixels() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Screenshots/Screenshot_2026.png",
            displayName = "Screenshot_2026.png",
            mime = "image/png",
            kind = "IMAGE",
            embedding = FloatArray(512), // noise
            ocrText = "",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )
        val result = indexer.index(signals, emptyList())
        assertTrue(result.typeFlags.contains("screenshot"))
        assertTrue(result.tags.containsKey("screenshot"))
        assertTrue(result.staticAlbums.contains("screenshots"))
        assertNull(result.dominantKey)
    }

    // 2. whatsappFolderNotScreenshot
    @Test
    fun whatsappFolderNotScreenshot() {
        val signals = TaxonomySignals(
            relativePath = "WhatsApp/Media/WhatsApp Images/photo.jpg",
            displayName = "photo.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorCat,
            ocrText = "",
            yoloLabels = listOf("cat"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("cat", 0.85f, 0.1f, 0.1f, 0.8f, 0.8f)
        )
        val result = indexer.index(signals, rawObjects)
        assertFalse(result.typeFlags.contains("screenshot"))
        assertFalse(result.tags.containsKey("screenshot"))
        assertFalse(result.staticAlbums.contains("screenshots"))
        assertEquals("cat", result.dominantKey)
    }

    // 3. clothesNotTieBird
    @Test
    fun clothesNotTieBird() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/person_shirt.jpg",
            displayName = "person_shirt.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorShirt,
            ocrText = "",
            yoloLabels = listOf("person", "tie", "bird"),
            faceCount = 1,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("person", 0.90f, 0.1f, 0.1f, 0.9f, 0.9f),
            DetectedObject("tie", 0.50f, 0.4f, 0.4f, 0.5f, 0.6f),
            DetectedObject("bird", 0.55f, 0.3f, 0.3f, 0.45f, 0.45f) // print on shirt (area < 0.08)
        )
        val faces = listOf(
            DetectedFace(clusterId = 1L, displayName = null, confidence = 0.9f, left = 0.3f, top = 0.1f, right = 0.6f, bottom = 0.35f)
        )
        val result = indexer.index(signals, rawObjects, faces)
        assertEquals("person", result.dominantKey)
        assertTrue(result.staticAlbums.contains("people"))
        assertFalse(result.staticAlbums.contains("animals"))
        assertNotEquals("tie", result.dominantKey)
        assertNotEquals("bird", result.dominantKey)
    }

    // 4. examNotCar
    @Test
    fun examNotCar() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/exam.jpg",
            displayName = "exam.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorExam,
            ocrText = "Final Examination Physics\nQuestion 1:\nQuestion 2:\nQuestion 3:\nMultiple choice options total: 100",
            yoloLabels = listOf("car"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("car", 0.46f, 0.1f, 0.1f, 0.8f, 0.8f)
        )
        val result = indexer.index(signals, rawObjects)
        assertTrue(result.typeFlags.contains("exam_paper"))
        assertTrue(result.staticAlbums.contains("documents"))
        assertTrue(result.staticAlbums.contains("classroom"))
        assertFalse(result.staticAlbums.contains("vehicles"))
        assertNotEquals("car", result.dominantKey)
    }

    // 5. humanAndCatBothAlbums
    @Test
    fun humanAndCatBothAlbums() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/photo.jpg",
            displayName = "photo.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorCat,
            ocrText = "",
            yoloLabels = listOf("person", "cat"),
            faceCount = 1,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("person", 0.80f, 0.0f, 0.0f, 0.5f, 0.9f),
            DetectedObject("cat", 0.75f, 0.5f, 0.3f, 0.9f, 0.8f)
        )
        val faces = listOf(
            DetectedFace(clusterId = 1L, displayName = null, confidence = 0.90f, left = 0.1f, top = 0.1f, right = 0.4f, bottom = 0.35f)
        )
        val result = indexer.index(signals, rawObjects, faces)
        assertTrue(result.staticAlbums.contains("people"))
        assertTrue(result.staticAlbums.contains("animals"))
    }

    // 6. bankScreenshotDocumentsAndScreenshots
    @Test
    fun bankScreenshotDocumentsAndScreenshots() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Screenshots/transfer.png",
            displayName = "transfer.png",
            mime = "image/png",
            kind = "IMAGE",
            embedding = vectorBank,
            ocrText = "Transfer successful\nIBAN DE89370400440532013000\nAmount: 500 EUR\nSWIFT: DBKDEFFXXX",
            yoloLabels = listOf("car", "bird"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("car", 0.50f, 0.1f, 0.1f, 0.5f, 0.5f),
            DetectedObject("bird", 0.45f, 0.2f, 0.2f, 0.4f, 0.4f)
        )
        val result = indexer.index(signals, rawObjects)
        assertTrue(result.typeFlags.contains("screenshot"))
        assertTrue(result.typeFlags.contains("bank_transfer"))
        assertTrue(result.staticAlbums.contains("screenshots"))
        assertTrue(result.staticAlbums.contains("documents"))
        assertFalse(result.staticAlbums.contains("memes"))
        assertFalse(result.staticAlbums.contains("animals"))
        assertFalse(result.staticAlbums.contains("vehicles"))
        assertEquals("bank_transfer", result.dominantKey)
    }

    // 7. catBeatsCakeClipNoise
    @Test
    fun catBeatsCakeClipNoise() {
        // Unhealthy phrase bank or cake noise
        val cakeNoiseBank = PhraseBank(
            mapOf(
                "cake" to vectorCake,
                "cat" to vectorCat
            ),
            isHealthy = false // CLIP probe broken / noise
        )
        val noiseIndexer = MediaObjectIndexer(cakeNoiseBank, testAssets)
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/cat.jpg",
            displayName = "cat.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorCake, // CLIP noise produces cake 0.08
            ocrText = "",
            yoloLabels = listOf("cat"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("cat", 0.72f, 0.1f, 0.1f, 0.7f, 0.7f)
        )
        val result = noiseIndexer.index(signals, rawObjects)
        assertEquals("cat", result.dominantKey)
        assertTrue(result.staticAlbums.contains("animals"))
        assertFalse(result.tags.containsKey("cake"))
        assertFalse(result.staticAlbums.contains("food"))
    }

    // 8. pureScreenshotDominantNull
    @Test
    fun pureScreenshotDominantNull() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Screenshots/settings.png",
            displayName = "settings.png",
            mime = "image/png",
            kind = "IMAGE",
            embedding = FloatArray(512),
            ocrText = "Wi-Fi Bluetooth Display Battery Storage",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )
        val result = indexer.index(signals, emptyList())
        assertNull(result.dominantKey)
        assertEquals("", result.primaryKey)
        assertTrue(result.typeFlags.contains("screenshot"))
        assertTrue(result.tags.containsKey("screenshot"))
        assertTrue(result.staticAlbums.contains("screenshots"))
    }

    // 9. bannedKeysNeverProduced
    @Test
    fun bannedKeysNeverProduced() {
        for (banned in MediaObjectIndexer.BANNED_KEYS) {
            val signals = TaxonomySignals(
                relativePath = "DCIM/Camera/test.jpg",
                displayName = "test.jpg",
                mime = "image/jpeg",
                kind = "IMAGE",
                embedding = FloatArray(512),
                ocrText = "random text $banned",
                yoloLabels = emptyList(),
                faceCount = 0,
                isVideo = false
            )
            val result = indexer.index(signals, emptyList())
            assertNotEquals(banned, result.primaryKey)
            assertNotEquals(banned, result.dominantKey)
            assertFalse(result.tags.containsKey(banned))
            assertFalse(result.staticAlbums.contains(banned))
            assertFalse(result.dynamicAlbums.contains(banned))
        }
    }

    // 10. clothesOnlyClassifiedAsFashionNotPeople
    @Test
    fun clothesOnlyClassifiedAsFashionNotPeople() {
        // Image of a dress with 0 faces, where YOLO had a false person detection (0.52)
        val signals = TaxonomySignals(
            relativePath = "Pictures/Fashion/dress_product.jpg",
            displayName = "dress_product.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorDress,
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("person", 0.52f, 0.1f, 0.1f, 0.9f, 0.9f)
        )
        val result = indexer.index(signals, rawObjects, faces = emptyList())
        assertEquals("dress", result.dominantKey)
        assertTrue(result.staticAlbums.contains("fashion"))
        assertFalse(result.staticAlbums.contains("people"))
        assertNotEquals("person", result.dominantKey)
    }

    // 11. characterArmorNotClassifiedAsVehicle
    @Test
    fun characterArmorNotClassifiedAsVehicle() {
        // Image of dark armor / costume / character with 0 faces, where YOLO had a false car detection (0.48)
        // but CLIP vector is outfit/fashion, not vehicle
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/dark_armor.jpg",
            displayName = "dark_armor.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorOutfit,
            ocrText = "",
            yoloLabels = listOf("car"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("car", 0.48f, 0.1f, 0.1f, 0.7f, 0.7f)
        )
        val result = indexer.index(signals, rawObjects, faces = emptyList())
        assertEquals("outfit", result.dominantKey)
        assertFalse(result.staticAlbums.contains("vehicles"))
        assertNotEquals("car", result.dominantKey)
    }
}
