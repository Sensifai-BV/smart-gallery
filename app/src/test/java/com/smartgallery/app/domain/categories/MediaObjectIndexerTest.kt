package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
                "portrait" to listOf("people", "portraits"),
                "beach" to listOf("nature", "travel", "landscapes"),
                "forest" to listOf("nature", "landscapes")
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

        // YOLO car without CLIP agreement fails V1 gate; primary must NOT be car, and MUST be a real key (not in BANNED_KEYS)
        assertNotEquals("car", result.primaryKey)
        assertFalse(MediaObjectIndexer.BANNED_KEYS.contains(result.primaryKey))
        assertFalse(result.staticAlbums.contains("vehicles"))
    }

    @Test
    fun testNatureKeyBeachCanBePrimary() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/beach_trip.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorBeach,
            ocrText = "",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )

        val result = indexer.index(signals, emptyList())

        assertEquals("beach", result.primaryKey)
        assertTrue(result.staticAlbums.contains("nature"))
        assertTrue(result.staticAlbums.contains("travel"))
        assertFalse(MediaObjectIndexer.BANNED_KEYS.contains(result.primaryKey))
    }

    @Test
    fun testScreenshotOfDog_PrimaryDogAndTagScreenshot() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Screenshots/dog_post.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorDog,
            ocrText = "Cute puppy playing in the park",
            yoloLabels = listOf("dog"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "dog", confidence = 0.85f, left = 0.1f, top = 0.1f, right = 0.8f, bottom = 0.8f)
        )

        val result = indexer.index(signals, rawObjects)

        assertEquals("dog", result.primaryKey)
        assertTrue(result.tags.containsKey("screenshot"))
        assertTrue(result.staticAlbums.contains("animals"))
        // Per Section 4: albums += screenshots ONLY if no content CLIP >= 0.22
        assertFalse(result.staticAlbums.contains("screenshots"))
    }

    @Test
    fun testSection9_NoExif_CameraPath_ClipBeach_PrimaryBeachNotScreenshot() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/IMG_20260819_120000.jpg",
            displayName = "IMG_20260819_120000.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = null, // No EXIF
            cameraModel = null,
            iso = null,
            aperture = null,
            embedding = vectorBeach,
            ocrText = "",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )

        val result = indexer.index(signals, emptyList())

        assertEquals("beach", result.primaryKey)
        assertFalse(result.tags.containsKey("screenshot"))
        assertFalse(result.staticAlbums.contains("screenshots"))
        assertTrue(result.staticAlbums.contains("nature"))
    }

    @Test
    fun testSection9_OcrJokeCaption_ClipMeme_MemeNotDocument() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/funny.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorMeme,
            ocrText = "When you write eighty characters of a funny joke caption and hope it does not become a document!",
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
    fun testSection9_OcrIbanAndAmounts_BankTransferNotCar() {
        val signals = TaxonomySignals(
            relativePath = "Download/statement.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorBank,
            ocrText = "IBAN DE89370400440532013000 transfer amount 1500.00 EUR total confirmed payment",
            yoloLabels = listOf("car"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "car", confidence = 0.90f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f)
        )

        val result = indexer.index(signals, rawObjects)

        assertEquals("bank_transfer", result.primaryKey)
        assertTrue(result.staticAlbums.contains("documents"))
        assertFalse(result.staticAlbums.contains("vehicles"))
    }

    @Test
    fun testSection9_YoloCarHighConf_ClipBeach_PrimaryBeachNotCar() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/beach.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorBeach,
            ocrText = "",
            yoloLabels = listOf("car"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "car", confidence = 0.90f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f)
        )

        val result = indexer.index(signals, rawObjects)

        assertEquals("beach", result.primaryKey)
        assertFalse(result.staticAlbums.contains("vehicles"))
    }

    @Test
    fun testSection7_TypePhoto_ForestClipWins_PrimaryForest() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/forest_hike.jpg",
            displayName = "forest_hike.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorForest,
            ocrText = "",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )

        val result = indexer.index(signals, emptyList())

        assertEquals("forest", result.primaryKey)
        assertTrue(result.staticAlbums.contains("nature"))
        assertFalse(result.staticAlbums.contains("screenshots"))
    }

    @Test
    fun testAllClipScoresBelow20_PrimaryEmpty_AlbumsEmpty_NotContractOrCake() {
        // Noise embedding with 0.10 similarity to cake, contract, etc.
        val noiseEmbedding = FloatArray(512) { 0.005f } // cosine similarity with any unit vector ≈ 0.11

        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/noise.jpg",
            displayName = "noise.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = noiseEmbedding,
            ocrText = "",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )

        val result = indexer.index(signals, emptyList())

        // Must refuse primary key when best < 0.20
        assertEquals("", result.primaryKey)
        assertTrue(result.staticAlbums.isEmpty())
        assertFalse(result.staticAlbums.contains("food"))
        assertFalse(result.staticAlbums.contains("documents"))
    }

    @Test
    fun testCatImageEmbedding_HighCatPrototype_PrimaryCatNotCake() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/cat.jpg",
            displayName = "cat.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            cameraMake = "Google",
            cameraModel = "Pixel 8",
            embedding = vectorCat,
            ocrText = "",
            yoloLabels = listOf("cat"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject(label = "cat", confidence = 0.90f, left = 0.1f, top = 0.1f, right = 0.8f, bottom = 0.8f)
        )

        val result = indexer.index(signals, rawObjects)

        assertEquals("cat", result.primaryKey)
        assertTrue(result.staticAlbums.contains("animals"))
        assertFalse(result.staticAlbums.contains("food"))
        assertFalse(result.staticAlbums.contains("documents"))
    }

    @Test
    fun testScreenshotsFolder_CatClip30_PrimaryCatTagScreenshot() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Screenshots/cat_meme.jpg",
            displayName = "cat_meme.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorCat,
            ocrText = "",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )

        val result = indexer.index(signals, emptyList())

        // Screenshot of a cat with strong cat CLIP -> primary cat, tag screenshot
        assertEquals("cat", result.primaryKey)
        assertTrue(result.tags.containsKey("screenshot"))
        assertTrue(result.staticAlbums.contains("animals"))
    }

    @Test
    fun testFolderWhatsAppImages_NotTypeScreenshot() {
        val signals = TaxonomySignals(
            relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/photo.jpg",
            displayName = "photo.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vectorCat,
            ocrText = "",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )

        val result = indexer.index(signals, emptyList())

        // WhatsApp Images folder is NOT screenshot
        assertEquals("cat", result.primaryKey)
        assertFalse(result.tags.containsKey("screenshot"))
        assertFalse(result.staticAlbums.contains("screenshots"))
    }

    @Test
    fun testSection9_BannedKeysNeverReturned() {
        for (banned in MediaObjectIndexer.BANNED_KEYS) {
            val signals = TaxonomySignals(
                relativePath = "DCIM/Camera/test.jpg",
                mime = "image/jpeg",
                kind = "IMAGE",
                embedding = FloatArray(512),
                ocrText = "",
                yoloLabels = emptyList(),
                faceCount = 0,
                isVideo = false
            )
            val result = indexer.index(signals, emptyList())
            assertNotEquals(banned, result.primaryKey)
            assertFalse(result.tags.containsKey(banned))
            assertFalse(result.staticAlbums.contains(banned))
        }
    }
}
