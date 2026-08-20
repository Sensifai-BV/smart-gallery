package com.smartgallery.app.domain.duplicates

import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.ExifMetadata
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateDetectorTest {

    private fun createMediaItem(
        id: Long,
        dateTakenEpochMs: Long,
        sizeBytes: Long = 1000L,
        width: Int = 1920,
        height: Int = 1080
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
            primaryKey = null,
            primaryScore = 0f,
            staticCategories = emptyList(),
            peopleGroupLabel = null,
            usefulness = emptyMap(),
            qualityScore = 0f,
            tags = emptyList(),
            detectedObjects = emptyList(),
            detectedFaces = emptyList(),
            ocrText = "",
            embedding = null,
            failureReason = null
        )
    }

    private fun makeEmbedding(primaryDim: Int): FloatArray {
        val arr = FloatArray(512) { 0.01f }
        arr[primaryDim] = 1.0f
        VectorMath.l2NormalizeInPlace(arr)
        return arr
    }

    // 11. duplicateDHashUnionFind: two items with Hamming distance 4 grouped into one duplicate group
    @Test
    fun duplicateDHashUnionFind() {
        val item1 = createMediaItem(1L, 1000000L, sizeBytes = 2000L)
        val item2 = createMediaItem(2L, 2000000L, sizeBytes = 1500L)

        val hash1 = 0b1111000011110000L
        val hash2 = 0b1111000011111111L // 4 bits different -> Hamming = 4 (<= 8)

        val dhashes = mapOf(1L to hash1, 2L to hash2)
        val embeddings = mapOf(1L to makeEmbedding(0), 2L to makeEmbedding(50)) // different CLIP

        val groups = DuplicateDetector.findDuplicateGroups(listOf(item1, item2), dhashes, embeddings)

        assertEquals(1, groups.size)
        assertEquals(1L, groups[0].primaryId) // larger sizeBytes (2000 > 1500)
        assertEquals(listOf(1L, 2L), groups[0].memberIds)
    }

    // 12. burstDuplicatesMerged: 1.5s apart with CLIP 0.89 grouped as duplicate
    @Test
    fun burstDuplicatesMerged() {
        val t0 = 1700000000000L
        val item1 = createMediaItem(10L, t0, sizeBytes = 3000L)
        val item2 = createMediaItem(20L, t0 + 1500L, sizeBytes = 2800L) // 1.5s apart (<= 2s)

        val emb1 = FloatArray(512) { 0.05f }
        val emb2 = FloatArray(512) { 0.05f }
        emb1[0] = 0.9f
        emb2[0] = 0.88f // high cosine ~ 0.98 >= 0.88
        VectorMath.l2NormalizeInPlace(emb1)
        VectorMath.l2NormalizeInPlace(emb2)

        val dhashes = mapOf(10L to 0L, 20L to 0b1111111111L) // Hamming = 10 (<= 12 for burst)
        val embeddings = mapOf(10L to emb1, 20L to emb2)

        val groups = DuplicateDetector.findDuplicateGroups(listOf(item1, item2), dhashes, embeddings)

        assertEquals(1, groups.size)
        assertEquals(10L, groups[0].primaryId)
        assertEquals(2, groups[0].items.size)
    }

    // 13. nonBurstSamePersonNotDuplicate: two photos 5 days apart -> not duplicate
    @Test
    fun nonBurstSamePersonNotDuplicate() {
        val t0 = 1700000000000L
        val t5DaysLater = t0 + (5 * 24 * 3600 * 1000L) // 5 days apart

        val item1 = createMediaItem(100L, t0, sizeBytes = 2500L, width = 1920, height = 1080)
        val item2 = createMediaItem(200L, t5DaysLater, sizeBytes = 2600L, width = 1920, height = 1080)

        // Dissimilar dHash (Hamming > 8) and standard cosine < 0.92
        val hash1 = 0x00000000FFFFFFFFL
        val hash2 = 0x1111111100000000L // large Hamming distance
        val emb1 = makeEmbedding(1)
        val emb2 = makeEmbedding(2) // different

        val dhashes = mapOf(100L to hash1, 200L to hash2)
        val embeddings = mapOf(100L to emb1, 200L to emb2)

        val groups = DuplicateDetector.findDuplicateGroups(listOf(item1, item2), dhashes, embeddings)

        assertTrue("Photos 5 days apart with distinct hashes must not be grouped as duplicates", groups.isEmpty())
    }
}
