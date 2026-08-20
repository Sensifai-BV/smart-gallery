package com.smartgallery.app

import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import com.smartgallery.app.core.model.ExifMetadata
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.domain.categories.AlbumTaxonomy
import com.smartgallery.app.domain.categories.MediaObjectIndexer
import com.smartgallery.app.domain.categories.PhraseBank
import com.smartgallery.app.domain.categories.TaxonomyAssets
import com.smartgallery.app.domain.categories.TaxonomySignals
import com.smartgallery.app.domain.duplicates.DuplicateDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProductionRegressionTestSuite {

    private lateinit var indexer: MediaObjectIndexer
    private lateinit var testAssets: TaxonomyAssets
    private lateinit var testPhraseBank: PhraseBank

    private val vecDoc = FloatArray(512).apply { this[0] = 1f }
    private val vecBank = FloatArray(512).apply { this[1] = 1f }
    private val vecCar = FloatArray(512).apply { this[2] = 1f }
    private val vecShirt = FloatArray(512).apply { this[3] = 1f }
    private val vecPerson = FloatArray(512).apply { this[4] = 1f }

    private fun createMediaItem(
        id: Long,
        dateTakenEpochMs: Long,
        sizeBytes: Long = 1000L,
        width: Int = 1920,
        height: Int = 1080,
        ocrText: String = "",
        staticCategories: List<String> = emptyList(),
        primaryKey: String? = null
    ): MediaItem {
        return MediaItem(
            id = id,
            mediaStoreId = id,
            uriString = "content://media/$id",
            displayName = "photo_$id.jpg",
            relativePath = "DCIM/Camera/photo_$id.jpg",
            mimeType = "image/jpeg",
            kind = MediaKind.IMAGE,
            dateAddedEpochMs = dateTakenEpochMs,
            dateTakenEpochMs = dateTakenEpochMs,
            dateModifiedEpochMs = dateTakenEpochMs,
            width = width,
            height = height,
            sizeBytes = sizeBytes,
            durationMs = 0L,
            processingStatus = ProcessingStatus.INDEXED,
            exif = ExifMetadata(),
            primaryKey = primaryKey,
            primaryScore = 0f,
            staticCategories = staticCategories,
            peopleGroupLabel = null,
            usefulness = emptyMap(),
            qualityScore = 0f,
            tags = emptyList(),
            detectedObjects = emptyList(),
            detectedFaces = emptyList(),
            ocrText = ocrText,
            embedding = null,
            failureReason = null
        )
    }

    @Before
    fun setup() {
        testAssets = object : TaxonomyAssets() {
            override val families = mapOf(
                "car" to listOf("vehicles"),
                "shirt" to listOf("fashion"),
                "document" to listOf("documents"),
                "id_card" to listOf("documents", "ids"),
                "passport" to listOf("documents", "ids", "travel"),
                "bank_transfer" to listOf("documents", "screenshots")
            )
            override val aliases = emptyMap<String, List<String>>()
            override val keyLabels = emptyMap<String, Map<String, String>>()
        }
        testPhraseBank = PhraseBank(
            mapOf(
                "document" to vecDoc,
                "bank_transfer" to vecBank,
                "car" to vecCar,
                "shirt" to vecShirt,
                "person" to vecPerson
            ),
            isHealthy = true
        )
        indexer = MediaObjectIndexer(testPhraseBank, testAssets)
    }

    // 1. Same Person Across Lighting -> High Cosine Similarity
    @Test
    fun testSamePersonMatchesCluster() {
        val emb1 = FloatArray(512) { 0.02f }.apply { this[10] = 0.95f }.also { VectorMath.l2NormalizeInPlace(it) }
        val emb2 = FloatArray(512) { 0.02f }.apply { this[10] = 0.88f; this[11] = 0.15f }.also { VectorMath.l2NormalizeInPlace(it) }

        val sim = VectorMath.cosineSimilarity(emb1, emb2)
        assertTrue("Embeddings of same person across lighting must have cosine >= 0.52", sim >= 0.52f)
    }

    // 2. Different People -> Low Cosine Similarity (No false merge)
    @Test
    fun testDifferentPeopleDoNotMerge() {
        val personA = FloatArray(512).apply { this[50] = 1.0f }
        val personB = FloatArray(512).apply { this[60] = 1.0f }

        val sim = VectorMath.cosineSimilarity(personA, personB)
        assertTrue("Different people embeddings must have cosine < 0.40", sim < 0.40f)
    }

    // 3. ID Card + Face -> ID & Documents Category (NOT People)
    @Test
    fun testIdCardWithFaceClassifiedAsDocumentNotPeople() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/id_card_scan.jpg",
            displayName = "id_card_scan.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vecDoc,
            ocrText = "IDENTITY CARD\nNATIONAL ID: 994-102-88\nDOB: 14-MAY-1992\nEXPIRY: 2030",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val faces = listOf(DetectedFace(clusterId = 1L, displayName = null, confidence = 0.92f, left = 0.1f, top = 0.2f, right = 0.4f, bottom = 0.7f))
        val rawObjects = listOf(DetectedObject("person", 0.65f, 0.1f, 0.2f, 0.4f, 0.7f))

        val result = indexer.index(signals, rawObjects, faces)

        assertTrue(result.staticAlbums.contains("documents"))
        assertTrue(result.staticAlbums.contains("ids"))
        assertFalse("ID Card must NOT be placed into People album", result.staticAlbums.contains("people"))
        assertFalse("ID Card must NOT be placed into Portraits album", result.staticAlbums.contains("portraits"))
        assertEquals("id_card", result.dominantKey)
    }

    // 4. Passport + Face -> Passport & Travel & Documents (NOT People)
    @Test
    fun testPassportWithFaceClassifiedAsPassportNotPeople() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/passport.jpg",
            displayName = "passport.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vecDoc,
            ocrText = "PASSPORT\nREPUBLIC OF UTOPIA\nP<UTOJOHN<<DOE<<<<<<<<<<<<<<<<<<<\nDOB: 10-JAN-1988",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val faces = listOf(DetectedFace(clusterId = 1L, displayName = null, confidence = 0.95f, left = 0.1f, top = 0.2f, right = 0.4f, bottom = 0.6f))
        val result = indexer.index(signals, emptyList(), faces)

        assertTrue(result.staticAlbums.contains("documents"))
        assertTrue(result.staticAlbums.contains("ids"))
        assertTrue(result.staticAlbums.contains("travel"))
        assertFalse("Passport must NOT be placed into People album", result.staticAlbums.contains("people"))
        assertEquals("passport", result.dominantKey)
    }

    // 5. Bank Transfer #1 vs #2 (Same Template, Different Reference) -> NOT Duplicate
    @Test
    fun testDifferentBankTransfersAreNotDuplicates() {
        val item1 = createMediaItem(
            id = 1L,
            dateTakenEpochMs = 1000L,
            sizeBytes = 150000L,
            width = 1080,
            height = 2400,
            ocrText = "Transfer Successful\nAmount: CHF 150.00\nRef: 112233\nIBAN: CH930000",
            staticCategories = listOf("documents", "screenshots"),
            primaryKey = "bank_transfer"
        )
        val item2 = createMediaItem(
            id = 2L,
            dateTakenEpochMs = 2000L,
            sizeBytes = 150200L,
            width = 1080,
            height = 2400,
            ocrText = "Transfer Successful\nAmount: CHF 890.00\nRef: 998877\nIBAN: CH930000",
            staticCategories = listOf("documents", "screenshots"),
            primaryKey = "bank_transfer"
        )

        val dhashes = mapOf(1L to 0x1111L, 2L to 0x1113L)
        val embs = mapOf(1L to vecBank, 2L to vecBank)

        val groups = DuplicateDetector.findDuplicateGroups(listOf(item1, item2), dhashes, embs)
        assertTrue("Different bank transactions with different references must NOT be merged", groups.isEmpty())
    }

    // 6. Same Bank Transfer Resized -> DUPLICATE
    @Test
    fun testSameBankTransferResizedIsDuplicate() {
        val item1 = createMediaItem(
            id = 1L,
            dateTakenEpochMs = 1000L,
            sizeBytes = 250000L,
            width = 1080,
            height = 2400,
            ocrText = "Transfer Successful\nRef: 123456\nAmount: 500",
            staticCategories = listOf("documents", "screenshots"),
            primaryKey = "bank_transfer"
        )
        val item2 = createMediaItem(
            id = 2L,
            dateTakenEpochMs = 1000L,
            sizeBytes = 80000L,
            width = 540,
            height = 1200,
            ocrText = "Transfer Successful\nRef: 123456\nAmount: 500",
            staticCategories = listOf("documents", "screenshots"),
            primaryKey = "bank_transfer"
        )

        val dhashes = mapOf(1L to 0xAAAAAL, 2L to 0xAAAAAL)
        val embs = mapOf(1L to vecBank, 2L to vecBank)

        val groups = DuplicateDetector.findDuplicateGroups(listOf(item1, item2), dhashes, embs)
        assertEquals(1, groups.size)
        assertEquals(1L, groups[0].primaryId)
    }

    // 7. Bird Shirt Print -> NOT Animal
    @Test
    fun testBirdShirtPrintDoesNotTriggerAnimalsAlbum() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/shirt.jpg",
            displayName = "shirt.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vecShirt,
            ocrText = "",
            yoloLabels = listOf("person", "bird"),
            faceCount = 1,
            isVideo = false
        )
        val rawObjects = listOf(
            DetectedObject("person", 0.90f, 0.1f, 0.1f, 0.9f, 0.9f),
            DetectedObject("bird", 0.52f, 0.35f, 0.35f, 0.45f, 0.45f)
        )
        val faces = listOf(DetectedFace(clusterId = 1L, displayName = null, confidence = 0.90f, left = 0.3f, top = 0.1f, right = 0.6f, bottom = 0.3f))

        val result = indexer.index(signals, rawObjects, faces)

        assertTrue(result.staticAlbums.contains("people"))
        assertFalse("Bird printed on shirt must NOT trigger Animals category", result.staticAlbums.contains("animals"))
    }

    // 8. Car Printed on Document -> NOT Vehicle
    @Test
    fun testCarOnDocumentDoesNotTriggerVehiclesAlbum() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/car_brochure.jpg",
            displayName = "car_brochure.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vecDoc,
            ocrText = "Automobile Warranty Agreement\nTerms and Conditions\nArticle 1: Coverage\nArticle 2: Liabilities",
            yoloLabels = listOf("car"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(DetectedObject("car", 0.55f, 0.2f, 0.2f, 0.6f, 0.6f))

        val result = indexer.index(signals, rawObjects)

        assertTrue(result.staticAlbums.contains("documents"))
        assertFalse("Car graphic inside a contract must NOT trigger Vehicles category", result.staticAlbums.contains("vehicles"))
    }

    // 9. Mannequin / Clothes without Face -> Fashion (NOT People)
    @Test
    fun testMannequinClothesWithoutFaceClassifiedAsFashionNotPeople() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Store/outfit.jpg",
            displayName = "outfit.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vecShirt,
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 0,
            isVideo = false
        )
        val rawObjects = listOf(DetectedObject("person", 0.51f, 0.1f, 0.1f, 0.8f, 0.8f))

        val result = indexer.index(signals, rawObjects, faces = emptyList())

        assertTrue(result.staticAlbums.contains("fashion"))
        assertFalse("Clothes on hanger or mannequin with 0 faces must NOT trigger People category", result.staticAlbums.contains("people"))
    }

    // 10. Portrait -> People & Portraits
    @Test
    fun testPortraitClassifiedAsPeopleAndPortraits() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera/selfie.jpg",
            displayName = "selfie.jpg",
            mime = "image/jpeg",
            kind = "IMAGE",
            embedding = vecPerson,
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val faces = listOf(DetectedFace(clusterId = 1L, displayName = null, confidence = 0.95f, left = 0.2f, top = 0.15f, right = 0.8f, bottom = 0.85f))

        val result = indexer.index(signals, listOf(DetectedObject("person", 0.95f, 0.1f, 0.1f, 0.9f, 0.9f)), faces)

        assertTrue(result.staticAlbums.contains("people"))
        assertTrue(result.staticAlbums.contains("portraits"))
        assertEquals("person", result.dominantKey)
    }

    // 11. Chat Screenshot -> Chats & Screenshots
    @Test
    fun testChatScreenshotClassifiedAsChatsAndScreenshots() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Screenshots/chat_2026.png",
            displayName = "chat_2026.png",
            mime = "image/png",
            kind = "IMAGE",
            embedding = FloatArray(512),
            ocrText = "John Doe\nOnline\nHey are we meeting today?\nDelivered 10:45 AM",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )

        val result = indexer.index(signals, emptyList())

        assertTrue(result.staticAlbums.contains("screenshots"))
        assertTrue(result.staticAlbums.contains("chats"))
        assertFalse(result.staticAlbums.contains("people"))
    }
}
