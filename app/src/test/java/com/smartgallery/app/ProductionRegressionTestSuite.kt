package com.smartgallery.app

import com.smartgallery.app.core.ai.AssignmentResult
import com.smartgallery.app.core.ai.ClusterCandidate
import com.smartgallery.app.core.ai.FaceRecognitionEngine
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import com.smartgallery.app.core.model.ExifMetadata
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.domain.categories.AlbumTaxonomy
import com.smartgallery.app.domain.categories.CanonicalTagResolver
import com.smartgallery.app.domain.categories.MediaObjectIndexer
import com.smartgallery.app.domain.categories.PhraseBank
import com.smartgallery.app.domain.categories.TaxonomyAssets
import com.smartgallery.app.domain.categories.TaxonomySignals
import com.smartgallery.app.domain.duplicates.DuplicateDetector
import com.smartgallery.app.domain.duplicates.DuplicateLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

class ProductionRegressionTestSuite {

    private lateinit var indexer: MediaObjectIndexer
    private lateinit var testAssets: TaxonomyAssets
    private lateinit var testPhraseBank: PhraseBank
    private lateinit var tagResolver: CanonicalTagResolver
    private lateinit var faceEngine: FaceRecognitionEngine

    private val vecDoc = FloatArray(512).apply { this[0] = 1f }
    private val vecBank = FloatArray(512).apply { this[1] = 1f }
    private val vecCar = FloatArray(512).apply { this[2] = 1f }
    private val vecShirt = FloatArray(512).apply { this[3] = 1f }
    private val vecPerson = FloatArray(512).apply { this[4] = 1f }
    private val vecCat = FloatArray(512).apply { this[5] = 1f }
    private val vecDeer = FloatArray(512).apply { this[6] = 1f }
    private val vecToy = FloatArray(512).apply { this[7] = 1f }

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

    private fun generateRealisticFaceEmbedding(seed: Long, noiseStd: Float = 0.05f): FloatArray {
        val rand = Random(seed)
        val vec = FloatArray(512) { rand.nextFloat() * 2f - 1f }
        VectorMath.l2NormalizeInPlace(vec)
        if (noiseStd > 0f) {
            val noiseRand = Random(seed + 999)
            for (i in vec.indices) {
                vec[i] += (noiseRand.nextFloat() * 2f - 1f) * noiseStd
            }
            VectorMath.l2NormalizeInPlace(vec)
        }
        return vec
    }

    @Before
    fun setup() {
        testAssets = object : TaxonomyAssets() {
            override val families = mapOf(
                "car" to listOf("vehicles"),
                "shirt" to listOf("fashion"),
                "phone" to listOf("technology"),
                "document" to listOf("documents"),
                "id_card" to listOf("documents", "ids"),
                "passport" to listOf("documents", "ids", "travel"),
                "bank_transfer" to listOf("documents", "screenshots")
            )
            override val aliases = mapOf(
                "car" to listOf("automobile", "sedan", "auto", "motorcar", "mercedes", "mercedes_benz"),
                "phone" to listOf("smartphone", "cellphone", "iphone")
            )
            override val keyLabels = mapOf(
                "car" to mapOf("en" to "Car"),
                "phone" to mapOf("en" to "Phone")
            )
        }
        testPhraseBank = PhraseBank(
            mapOf(
                "document" to vecDoc,
                "bank_transfer" to vecBank,
                "car" to vecCar,
                "shirt" to vecShirt,
                "person" to vecPerson,
                "cat" to vecCat,
                "dog" to FloatArray(512).apply { this[8] = 1f },
                "deer" to vecDeer,
                "toy" to vecToy
            ),
            isHealthy = true
        )
        tagResolver = CanonicalTagResolver(testAssets)
        indexer = MediaObjectIndexer(testPhraseBank, testAssets)
        faceEngine = FaceRecognitionEngine()
    }

    @Test
    fun testExactDuplicateRequiresSha256OrZeroDhash() {
        val itemA = createMediaItem(1L, 1000L, sizeBytes = 2_400_000L, width = 1920, height = 1080)
        val itemB = createMediaItem(2L, 5000L, sizeBytes = 2_400_000L, width = 1920, height = 1080)

        // Case 1: Same size & resolution, but different dHash (hamming = 12) -> NOT EXACT
        val level1 = DuplicateDetector.evaluateDuplicatePair(
            itemA, itemB, hashA = 0x2AAA_AAAA_AAAA_AAAAL, hashB = 0x5555_5555_5555_5555L,
            embA = null, embB = null
        )
        assertNotEquals(DuplicateLevel.EXACT, level1)

        // Case 2: Same size, resolution, and same SHA-256 -> EXACT DUPLICATE
        val level2 = DuplicateDetector.evaluateDuplicatePair(
            itemA, itemB, hashA = 0x1234L, hashB = 0x1234L,
            embA = null, embB = null,
            sha256A = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256B = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        )
        assertEquals(DuplicateLevel.EXACT, level2)
    }

    @Test
    fun testBankTransferSameTemplateDifferentAmountAreNotDuplicates() {
        val itemA = createMediaItem(1L, 1000L, ocrText = "Bank Transfer Successful Ref: 987654 Amount: CHF 1'200.00 Date: 2026-08-20", primaryKey = "bank_transfer")
        val itemB = createMediaItem(2L, 5000L, ocrText = "Bank Transfer Successful Ref: 987654 Amount: CHF 1'850.00 Date: 2026-08-20", primaryKey = "bank_transfer")

        val level = DuplicateDetector.evaluateDuplicatePair(
            itemA, itemB,
            hashA = 0x1111L, hashB = 0x1111L,
            embA = vecBank, embB = vecBank
        )
        assertEquals(DuplicateLevel.NONE, level)
    }

    @Test
    fun testBankTransferSameTemplateDifferentReferenceAreNotDuplicates() {
        val itemA = createMediaItem(1L, 1000L, ocrText = "Payment Receipt Transfer IBAN: CH930000 Ref: TRX-112233 Amount: CHF 500.00", primaryKey = "bank_transfer")
        val itemB = createMediaItem(2L, 5000L, ocrText = "Payment Receipt Transfer IBAN: CH930000 Ref: TRX-998877 Amount: CHF 500.00", primaryKey = "bank_transfer")

        val level = DuplicateDetector.evaluateDuplicatePair(
            itemA, itemB,
            hashA = 0x1111L, hashB = 0x1111L,
            embA = vecBank, embB = vecBank
        )
        assertEquals(DuplicateLevel.NONE, level)
    }

    @Test
    fun testBankTransferSameTransactionDifferentFormattingIsDuplicate() {
        val itemA = createMediaItem(1L, 1000L, ocrText = "Transfer Successful Ref: 112233 Amount: CHF 1'200.00", primaryKey = "bank_transfer")
        val itemB = createMediaItem(2L, 5000L, ocrText = "transfer successful ref: 11-22-33 amount: 1200.00 chf", primaryKey = "bank_transfer")

        val level = DuplicateDetector.evaluateDuplicatePair(
            itemA, itemB,
            hashA = 0x1111L, hashB = 0x1111L,
            embA = vecBank, embB = vecBank
        )
        assertEquals(DuplicateLevel.DOCUMENT, level)
    }

    @Test
    fun testCliqueDuplicatePreventionNoTransitiveFalseMerge() {
        // Item A and B match, Item B and C match, but Item A and C do NOT match
        val itemA = createMediaItem(1L, 1000L)
        val itemB = createMediaItem(2L, 2000L)
        val itemC = createMediaItem(3L, 3000L)

        val hashes = mapOf(1L to 0x0000L, 2L to 0x0003L, 3L to 0x0FFFL)
        val groups = DuplicateDetector.findDuplicateGroups(listOf(itemA, itemB, itemC), hashes, emptyMap())

        // Ensure C is NOT dragged into group with A
        for (g in groups) {
            if (g.memberIds.contains(1L)) {
                assertFalse(g.memberIds.contains(3L))
            }
        }
    }

    @Test
    fun testFaceMarginPreventsAmbiguousMerge() {
        val personA = generateRealisticFaceEmbedding(seed = 42)
        val candidateClusterA = ClusterCandidate(id = 1L, displayName = "Alice", centroid = personA, memberEmbeddings = listOf(personA))

        // Create a distinct person B that has moderate cross-similarity
        val personB = generateRealisticFaceEmbedding(seed = 99)
        val candidateClusterB = ClusterCandidate(id = 2L, displayName = "Bob", centroid = personB, memberEmbeddings = listOf(personB))

        // A probe vector that sits ambiguously close between both
        val probe = FloatArray(512) { i -> (personA[i] + personB[i]) / 2f }
        VectorMath.l2NormalizeInPlace(probe)

        val result = faceEngine.matchCluster(probe, listOf(candidateClusterA, candidateClusterB))
        // Because margin between A and B is extremely small, ambiguous assignment must be rejected (isNew = true)
        assertTrue(result.isNew)
    }

    @Test
    fun testProfileFaceRequiresHigherThreshold() {
        val personA = generateRealisticFaceEmbedding(seed = 101)
        val candidateCluster = ClusterCandidate(id = 1L, displayName = null, centroid = personA, memberEmbeddings = listOf(personA))

        // Create probe with moderate similarity ~0.54
        val probe = FloatArray(512) { i -> personA[i] * 0.54f + (if (i == 0) 0.84f else 0f) }
        VectorMath.l2NormalizeInPlace(probe)

        // Frontal: 0.54 >= 0.52 -> matches unnamed
        val frontalMatch = faceEngine.matchCluster(probe, listOf(candidateCluster), isProfile = false)
        assertEquals(1L, frontalMatch.clusterId)

        // Profile: 0.54 < 0.58 -> rejected!
        val profileMatch = faceEngine.matchCluster(probe, listOf(candidateCluster), isProfile = true)
        assertTrue(profileMatch.isNew)
    }

    @Test
    fun testCanonicalTagResolverAliasesAndFamilies() {
        val res1 = tagResolver.resolve("automobile", 0.85f, "clip")
        assertEquals("car", res1?.canonicalKey)
        assertEquals("vehicles", res1?.parentCategory)

        val res2 = tagResolver.resolve("mercedes_benz", 0.90f, "yolo")
        assertEquals("car", res2?.canonicalKey)
        assertEquals("vehicles", res2?.parentCategory)

        val res3 = tagResolver.resolve("iphone", 0.95f, "clip")
        assertEquals("phone", res3?.canonicalKey)
        assertEquals("technology", res3?.parentCategory)
    }

    @Test
    fun testGlobalGraphReclusteringMergesFragmentedExemplars() {
        val embA = generateRealisticFaceEmbedding(seed = 555)
        val embB = generateRealisticFaceEmbedding(seed = 555, noiseStd = 0.08f) // Same person, slight variation

        val clusterA = ClusterCandidate(id = 10L, displayName = null, centroid = embA, memberEmbeddings = listOf(embA))
        val clusterB = ClusterCandidate(id = 20L, displayName = null, centroid = embB, memberEmbeddings = listOf(embB))

        val exemplarsMap = mapOf(
            10L to listOf(embA),
            20L to listOf(embB)
        )

        val merges = faceEngine.globalRecluster(listOf(clusterA, clusterB), exemplarsMap)
        assertEquals(1, merges.size)
        assertEquals(20L, merges[0].first)
        assertEquals(10L, merges[0].second)
    }

    @Test
    fun testIdCardWithFaceClassifiedAsDocumentNotPeople() {
        val faces = listOf(DetectedFace(confidence = 0.95f, left = 0.15f, top = 0.15f, right = 0.35f, bottom = 0.45f, clusterId = 1L, displayName = null))
        val objects = listOf(DetectedObject(label = "person", confidence = 0.85f, left = 0.1f, top = 0.1f, right = 0.4f, bottom = 0.5f))
        val signals = TaxonomySignals(
            embedding = vecDoc,
            ocrText = "NATIONAL IDENTITY CARD DATE OF BIRTH EXPIRY CITIZEN",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = objects, faces = faces)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.DOCUMENTS))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.IDS))
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.PORTRAITS))
    }

    @Test
    fun testPassportWithFaceClassifiedAsPassportNotPeople() {
        val faces = listOf(DetectedFace(confidence = 0.94f, left = 0.15f, top = 0.15f, right = 0.35f, bottom = 0.45f, clusterId = 1L, displayName = null))
        val objects = listOf(DetectedObject(label = "person", confidence = 0.82f, left = 0.1f, top = 0.1f, right = 0.4f, bottom = 0.5f))
        val signals = TaxonomySignals(
            embedding = vecDoc,
            ocrText = "PASSPORT REPUBLIC OF TRAVEL P<UTOERIKSSON<<ANNA<<<<<<<<<<<<<<<<<<",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = objects, faces = faces)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.DOCUMENTS))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.IDS))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.TRAVEL))
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
    }

    @Test
    fun testBirdShirtPrintDoesNotTriggerAnimalsAlbum() {
        val faces = listOf(DetectedFace(confidence = 0.92f, left = 0.3f, top = 0.15f, right = 0.6f, bottom = 0.35f, clusterId = 1L, displayName = null))
        val objects = listOf(
            DetectedObject(label = "person", confidence = 0.90f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f),
            DetectedObject(label = "bird", confidence = 0.65f, left = 0.3f, top = 0.3f, right = 0.45f, bottom = 0.45f)
        )
        val signals = TaxonomySignals(
            embedding = vecShirt,
            ocrText = "",
            yoloLabels = listOf("person", "bird"),
            faceCount = 1,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = objects, faces = faces)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.ANIMALS))
    }

    @Test
    fun testCarOnDocumentDoesNotTriggerVehiclesAlbum() {
        val objects = listOf(DetectedObject(label = "car", confidence = 0.70f, left = 0.2f, top = 0.2f, right = 0.4f, bottom = 0.4f))
        val signals = TaxonomySignals(
            embedding = vecDoc,
            ocrText = "VEHICLE PURCHASE AGREEMENT CONTRACT TERMS AND CONDITIONS WARRANTY",
            yoloLabels = listOf("car"),
            faceCount = 0,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = objects, faces = emptyList())
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.DOCUMENTS))
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.VEHICLES))
    }

    @Test
    fun testMannequinClothesWithoutFaceClassifiedAsFashionNotPeople() {
        val objects = listOf(DetectedObject(label = "person", confidence = 0.60f, left = 0.2f, top = 0.1f, right = 0.8f, bottom = 0.9f))
        val signals = TaxonomySignals(
            embedding = vecShirt,
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 0,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = objects, faces = emptyList())
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.FASHION))
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
    }

    @Test
    fun testPortraitClassifiedAsPeopleAndPortraits() {
        val faces = listOf(DetectedFace(confidence = 0.95f, left = 0.2f, top = 0.1f, right = 0.8f, bottom = 0.7f, clusterId = 1L, displayName = null))
        val signals = TaxonomySignals(
            embedding = vecPerson,
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = emptyList(), faces = faces)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.PORTRAITS))
    }

    @Test
    fun testChatScreenshotClassifiedAsChatsAndScreenshots() {
        val signals = TaxonomySignals(
            relativePath = "Screenshots/chat_01.png",
            displayName = "chat_01.png",
            embedding = vecDoc,
            ocrText = "Online Typings... Hello, how are you today? Message sent 10:45 AM",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = emptyList(), faces = emptyList())
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.SCREENSHOTS))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.CHATS))
    }

    @Test
    fun testExamNotCar() {
        val signals = TaxonomySignals(
            embedding = vecDoc,
            ocrText = "Physics Final Examination Part A multiple choice Question 1: Total: 100 points",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = emptyList(), faces = emptyList())
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.DOCUMENTS))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.CLASSROOM))
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.VEHICLES))
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.RECEIPTS))
    }

    @Test
    fun testMemeWithSmallPersonDoesNotClassifyAsPeopleAlbumOrDominantPerson() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Telegram",
            displayName = "meme_joke_123.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "WHEN YOU WAKE UP AT 3 AM\nAND FORGOT TO TURN OFF THE LIGHTS",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.65f, left = 0.2f, top = 0.3f, right = 0.4f, bottom = 0.6f) // area = 0.06
        val face = DetectedFace(clusterId = null, displayName = null, confidence = 0.60f, left = 0.25f, top = 0.32f, right = 0.35f, bottom = 0.42f) // area = 0.01

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = listOf(face))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.MEMES))
        assertFalse("Meme with small person must NOT be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertNotEquals("person", result.dominantKey)
    }

    @Test
    fun testAdBannerWithGraphicPersonDoesNotClassifyAsPeopleAlbum() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/100PINT/Pins",
            displayName = "banner_sale_winter.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "SPECIAL OFFER 50% OFF\nSHOP NOW CLICK HERE",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.70f, left = 0.1f, top = 0.2f, right = 0.35f, bottom = 0.6f) // area = 0.10
        val face = DetectedFace(clusterId = null, displayName = null, confidence = 0.55f, left = 0.15f, top = 0.22f, right = 0.25f, bottom = 0.32f)

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = listOf(face))
        assertFalse("Ad banner with graphic person must NOT be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertNotEquals("person", result.dominantKey)
    }

    @Test
    fun testScreenshotWithSmallAvatarPersonDoesNotClassifyAsPeopleAlbum() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Screenshots",
            displayName = "Screenshot_2026-08-12-23-13-01_com.android.chrome.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "Chrome Browser Google Search Results Article News",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.59f, left = 0.1f, top = 0.1f, right = 0.3f, bottom = 0.4f) // area = 0.06
        val face = DetectedFace(clusterId = null, displayName = null, confidence = 0.55f, left = 0.12f, top = 0.12f, right = 0.22f, bottom = 0.22f)

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = listOf(face))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.SCREENSHOTS))
        assertFalse("Screenshot with avatar person must NOT be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertNotEquals("person", result.dominantKey)
    }

    @Test
    fun testIdCardWithPhotoDoesNotClassifyAsPeopleAlbum() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Documents",
            displayName = "national_id_card.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "REPUBLIC NATIONAL ID CARD ID NUMBER 0012345678 DATE OF BIRTH 1996/01/01 IDENTITY CARD",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.85f, left = 0.1f, top = 0.2f, right = 0.3f, bottom = 0.7f)
        val face = DetectedFace(clusterId = null, displayName = null, confidence = 0.88f, left = 0.12f, top = 0.22f, right = 0.28f, bottom = 0.50f)

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = listOf(face))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.DOCUMENTS))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.IDS))
        assertFalse("ID card with 3x4 photo must NEVER be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertEquals("id_card", result.dominantKey)
    }

    @Test
    fun testMedicinePillBoxDoesNotClassifyAsPeopleAlbum() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Telegram",
            displayName = "medicine_amoxicillin.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "Amoxicillin 500 mg 20 capsules daily dose pharmacy pharma",
            yoloLabels = listOf("person"),
            faceCount = 0,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.55f, left = 0.2f, top = 0.2f, right = 0.5f, bottom = 0.6f)

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = emptyList())
        assertFalse("Medicine box must NOT be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertEquals("medicine", result.dominantKey)
    }

    @Test
    fun testClothingWithoutFaceDoesNotClassifyAsPeopleAlbum() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera",
            displayName = "shirt_flatlay.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 0,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.62f, left = 0.1f, top = 0.1f, right = 0.8f, bottom = 0.9f)

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = emptyList())
        assertFalse("Clothes on hanger/bed without face must NOT be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertNotEquals("person", result.dominantKey)
    }

    @Test
    fun testBookCoverDoesNotClassifyAsPeopleAlbum() {
        val signals = TaxonomySignals(
            relativePath = "Download",
            displayName = "novel_book_cover.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "The Great Novel Author Chapter 1 Edition ISBN 978-3-16-148410-0 Publisher Press",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.70f, left = 0.2f, top = 0.2f, right = 0.6f, bottom = 0.8f)
        val face = DetectedFace(clusterId = null, displayName = null, confidence = 0.65f, left = 0.3f, top = 0.25f, right = 0.5f, bottom = 0.45f)

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = listOf(face))
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.DOCUMENTS))
        assertFalse("Book cover illustration must NOT be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertEquals("book", result.dominantKey)
    }

    @Test
    fun testAnimeCartoonGraphicDoesNotClassifyAsPeopleAlbum() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/100PINT/Pins",
            displayName = "anime_character_art.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "Anime Wallpaper FanArt Artwork 2026",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.80f, left = 0.2f, top = 0.1f, right = 0.8f, bottom = 0.9f)
        val face = DetectedFace(clusterId = null, displayName = null, confidence = 0.75f, left = 0.35f, top = 0.15f, right = 0.65f, bottom = 0.35f)

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = listOf(face))
        assertFalse("Anime/Cartoon pin must NOT be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertNotEquals("person", result.dominantKey)
    }

    @Test
    fun testRealCameraPortraitClassifiesAsPeopleAndPortraits() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera",
            displayName = "IMG_20260812_145846.jpg",
            cameraMake = "Xiaomi",
            cameraModel = "2312DRA50G",
            iso = 100,
            aperture = "f/1.8",
            embedding = FloatArray(512) { 0f },
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 1,
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.92f, left = 0.1f, top = 0.05f, right = 0.9f, bottom = 0.95f) // area = 0.72
        val face = DetectedFace(clusterId = 1L, displayName = "Me", confidence = 0.95f, left = 0.25f, top = 0.10f, right = 0.75f, bottom = 0.50f) // area = 0.20

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = listOf(face))
        assertTrue("Real camera portrait must be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
        assertTrue("Real camera portrait must be in Portraits album", result.staticAlbums.contains(AlbumTaxonomy.PORTRAITS))
        assertEquals("person", result.dominantKey)
    }

    @Test
    fun testCatImageWithWeakYoloDogCorrectedByClipToCat() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Telegram",
            displayName = "cat_cute.jpg",
            embedding = vecCat,
            ocrText = "",
            yoloLabels = listOf("dog"),
            faceCount = 0,
            isVideo = false
        )
        // YOLO made a mistake predicting dog
        val yoloDog = DetectedObject(label = "dog", confidence = 0.52f, left = 0.1f, top = 0.1f, right = 0.7f, bottom = 0.7f)

        val result = indexer.index(signals, rawObjects = listOf(yoloDog), faces = emptyList())
        assertEquals("cat", result.dominantKey)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.ANIMALS))
    }

    @Test
    fun testDeerImageWithYoloDogCorrectedByClipToDeer() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera",
            displayName = "deer_in_woods.jpg",
            embedding = vecDeer,
            ocrText = "",
            yoloLabels = listOf("dog"),
            faceCount = 0,
            isVideo = false
        )
        val yoloDog = DetectedObject(label = "dog", confidence = 0.55f, left = 0.1f, top = 0.1f, right = 0.8f, bottom = 0.8f)

        val result = indexer.index(signals, rawObjects = listOf(yoloDog), faces = emptyList())
        assertEquals("deer", result.dominantKey)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.ANIMALS))
    }

    @Test
    fun testBabyYodaFigurineWithYoloDogCorrectedByClipToToy() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/100PINT/Pins",
            displayName = "baby_yoda_grogu_toy.jpg",
            embedding = vecToy,
            ocrText = "",
            yoloLabels = listOf("dog"),
            faceCount = 0,
            isVideo = false
        )
        val yoloDog = DetectedObject(label = "dog", confidence = 0.50f, left = 0.1f, top = 0.1f, right = 0.7f, bottom = 0.7f)

        val result = indexer.index(signals, rawObjects = listOf(yoloDog), faces = emptyList())
        assertEquals("toy", result.dominantKey)
        assertFalse(result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
    }

    @Test
    fun testPhotoOfTvDoesNotClassifyAsWallpaper() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera",
            displayName = "living_room_tv.jpg",
            width = 1080,
            height = 1920, // vertical portrait
            embedding = FloatArray(512) { 0f },
            ocrText = "",
            yoloLabels = listOf("tv"),
            faceCount = 0,
            isVideo = false
        )
        val yoloTv = DetectedObject(label = "tv", confidence = 0.85f, left = 0.1f, top = 0.2f, right = 0.9f, bottom = 0.8f)

        val result = indexer.index(signals, rawObjects = listOf(yoloTv), faces = emptyList())
        assertEquals("tv", result.dominantKey)
        assertFalse("TV photo must NEVER be in Wallpapers album", result.staticAlbums.contains(AlbumTaxonomy.WALLPAPERS))
    }

    @Test
    fun testSkinSelfieDoesNotClassifyAsWallpaper() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera",
            displayName = "skin_macro_selfie.jpg",
            width = 1080,
            height = 1920,
            embedding = FloatArray(512) { 0f },
            ocrText = "",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = emptyList(), faces = emptyList())
        assertFalse("Skin selfie must NEVER be in Wallpapers album", result.staticAlbums.contains(AlbumTaxonomy.WALLPAPERS))
    }

    @Test
    fun testBankTransferReceiptWithRectangularFrameNotClassifiedAsTv() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Telegram",
            displayName = "bank_transfer_receipt.jpg",
            embedding = vecBank,
            ocrText = "Transfer Successful IBAN DE89370400440532013000 Amount 500 EUR Reference 88472910",
            yoloLabels = listOf("tv"),
            faceCount = 0,
            isVideo = false
        )
        // YOLO hallucinated large tv rectangle on the receipt paper
        val yoloTv = DetectedObject(label = "tv", confidence = 0.70f, left = 0.05f, top = 0.05f, right = 0.95f, bottom = 0.95f)

        val result = indexer.index(signals, rawObjects = listOf(yoloTv), faces = emptyList())
        assertEquals("bank_transfer", result.dominantKey)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.DOCUMENTS))
        assertNotEquals("tv", result.dominantKey)
    }

    @Test
    fun testMemeWithRectangularFrameNotClassifiedAsTv() {
        val signals = TaxonomySignals(
            relativePath = "Pictures/Telegram",
            displayName = "funny_meme.jpg",
            embedding = FloatArray(512) { 0f },
            ocrText = "ME EXPLAINING TO MY MOM\nWHY I NEED A NEW PHONE",
            yoloLabels = listOf("tv"),
            faceCount = 0,
            isVideo = false
        )
        val yoloTv = DetectedObject(label = "tv", confidence = 0.65f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f)

        val result = indexer.index(signals, rawObjects = listOf(yoloTv), faces = emptyList())
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.MEMES))
        assertNotEquals("tv", result.dominantKey)
    }

    @Test
    fun testClothesPhotoClassifiedAsShirtAndFashionAlbum() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera",
            displayName = "new_tshirt.jpg",
            embedding = vecShirt,
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 0,
            isVideo = false
        )
        // YOLO detected person for a shirt on bed/table with no faces
        val yoloPerson = DetectedObject(label = "person", confidence = 0.65f, left = 0.1f, top = 0.1f, right = 0.8f, bottom = 0.8f)

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = emptyList())
        assertEquals("shirt", result.dominantKey)
        assertTrue("Clothes must be in Fashion album", result.staticAlbums.contains(AlbumTaxonomy.FASHION))
        assertFalse("Clothes without face must NOT be in People album", result.staticAlbums.contains(AlbumTaxonomy.PEOPLE))
    }

    @Test
    fun testCatPhotoNeverEntersFashionAlbum() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera",
            displayName = "cat_on_sofa.jpg",
            embedding = vecCat,
            ocrText = "",
            yoloLabels = listOf("cat"),
            faceCount = 0,
            isVideo = false
        )
        val yoloCat = DetectedObject(label = "cat", confidence = 0.88f, left = 0.1f, top = 0.1f, right = 0.8f, bottom = 0.8f)

        val result = indexer.index(signals, rawObjects = listOf(yoloCat), faces = emptyList())
        assertEquals("cat", result.dominantKey)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.ANIMALS))
        assertFalse("Cat must NEVER enter Fashion album", result.staticAlbums.contains(AlbumTaxonomy.FASHION))
    }

    @Test
    fun testBookCoverNeverEntersFashionAlbum() {
        val signals = TaxonomySignals(
            relativePath = "Download",
            displayName = "english_book.jpg",
            embedding = vecDoc,
            ocrText = "The Great Novel Author Chapter 1 Edition ISBN 978-3-16-148410-0 Publisher Press",
            yoloLabels = emptyList(),
            faceCount = 0,
            isVideo = false
        )
        val result = indexer.index(signals, rawObjects = emptyList(), faces = emptyList())
        assertEquals("book", result.dominantKey)
        assertTrue(result.staticAlbums.contains(AlbumTaxonomy.DOCUMENTS))
        assertFalse("Book must NEVER enter Fashion album", result.staticAlbums.contains(AlbumTaxonomy.FASHION))
    }

    @Test
    fun testFacialSkinCloseUpClassifiedAsPersonNotFashion() {
        val signals = TaxonomySignals(
            relativePath = "DCIM/Camera",
            displayName = "macro_face_skin.jpg",
            cameraMake = "Xiaomi",
            cameraModel = "2312DRA50G",
            embedding = vecPerson,
            ocrText = "",
            yoloLabels = listOf("person"),
            faceCount = 0, // macro close up where face landmarks are not full bounding box
            isVideo = false
        )
        val yoloPerson = DetectedObject(label = "person", confidence = 0.80f, left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f) // area = 0.64

        val result = indexer.index(signals, rawObjects = listOf(yoloPerson), faces = emptyList())
        assertEquals("person", result.dominantKey)
        assertFalse("Facial skin close up must NEVER enter Fashion album", result.staticAlbums.contains(AlbumTaxonomy.FASHION))
    }
}
