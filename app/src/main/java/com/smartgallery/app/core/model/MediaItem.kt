package com.smartgallery.app.core.model

import androidx.compose.runtime.Immutable

enum class ProcessingStatus {
    PENDING,
    ANALYZING,
    INDEXED,
    FAILED
}

enum class MediaKind {
    IMAGE,
    VIDEO
}

@Immutable
data class GpsCoordinate(
    val latitude: Double,
    val longitude: Double
)

@Immutable
data class ExifMetadata(
    val cameraMake: String? = null,
    val cameraModel: String? = null,
    val iso: Int? = null,
    val shutterSpeed: String? = null,
    val aperture: String? = null,
    val focalLength: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val fileSizeBytes: Long = 0L,
    val takenAtEpochMs: Long? = null,
    val gps: GpsCoordinate? = null,
    val city: String? = null,
    val country: String? = null,
    val orientation: Int = 1
)

@Immutable
data class DetectedObject(
    val label: String,
    val confidence: Float,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
)

@Immutable
data class DetectedFace(
    val clusterId: Long?,
    val displayName: String?,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val embedding: FloatArray? = null,
    val landmarks: FloatArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DetectedFace) return false
        return clusterId == other.clusterId &&
            displayName == other.displayName &&
            confidence == other.confidence &&
            left == other.left &&
            top == other.top &&
            right == other.right &&
            bottom == other.bottom
    }

    override fun hashCode(): Int {
        var result = clusterId?.hashCode() ?: 0
        result = 31 * result + (displayName?.hashCode() ?: 0)
        result = 31 * result + confidence.hashCode()
        result = 31 * result + left.hashCode()
        result = 31 * result + top.hashCode()
        result = 31 * result + right.hashCode()
        result = 31 * result + bottom.hashCode()
        return result
    }
}


@Immutable
data class MediaItem(
    val id: Long,
    val mediaStoreId: Long,
    val uriString: String,
    val displayName: String,
    val relativePath: String,
    val mimeType: String,
    val kind: MediaKind,
    val dateAddedEpochMs: Long,
    val dateTakenEpochMs: Long,
    val dateModifiedEpochMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val durationMs: Long,
    val processingStatus: ProcessingStatus,
    val exif: ExifMetadata,
    val primaryKey: String?,
    val primaryScore: Float,
    val staticCategories: List<String>,
    val peopleGroupLabel: String? = null,
    val usefulness: Map<String, Float>,
    val qualityScore: Float,
    val tags: List<String>,
    val detectedObjects: List<DetectedObject>,
    val detectedFaces: List<DetectedFace>,
    val ocrText: String,
    val embedding: FloatArray?,
    val failureReason: String?
) {
    val isUnanalyzed: Boolean
        get() = processingStatus == ProcessingStatus.PENDING ||
            processingStatus == ProcessingStatus.ANALYZING

    val isVideo: Boolean
        get() = kind == MediaKind.VIDEO

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MediaItem) return false
        return id == other.id &&
            mediaStoreId == other.mediaStoreId &&
            uriString == other.uriString &&
            displayName == other.displayName &&
            relativePath == other.relativePath &&
            mimeType == other.mimeType &&
            kind == other.kind &&
            dateAddedEpochMs == other.dateAddedEpochMs &&
            dateTakenEpochMs == other.dateTakenEpochMs &&
            dateModifiedEpochMs == other.dateModifiedEpochMs &&
            width == other.width &&
            height == other.height &&
            sizeBytes == other.sizeBytes &&
            durationMs == other.durationMs &&
            processingStatus == other.processingStatus &&
            exif == other.exif &&
            primaryKey == other.primaryKey &&
            staticCategories == other.staticCategories &&
            peopleGroupLabel == other.peopleGroupLabel &&
            tags == other.tags &&
            detectedObjects == other.detectedObjects &&
            detectedFaces == other.detectedFaces &&
            ocrText == other.ocrText &&
            failureReason == other.failureReason
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + mediaStoreId.hashCode()
        result = 31 * result + uriString.hashCode()
        result = 31 * result + displayName.hashCode()
        result = 31 * result + processingStatus.hashCode()
        result = 31 * result + dateTakenEpochMs.hashCode()
        return result
    }
}

@Immutable
data class IndexingProgress(
    val processed: Int = 0,
    val total: Int = 0,
    val pending: Int = 0,
    val failed: Int = 0,
    val isRunning: Boolean = false,
    val isPausedThermal: Boolean = false,
    val isPausedBattery: Boolean = false,
    val isPausedStorage: Boolean = false,
    val unlocked: Boolean = false,
    val message: String = ""
) {
    val percent: Int
        get() = if (total <= 0) 0 else ((processed.toLong() * 100L) / total.toLong()).toInt().coerceIn(0, 100)

    val remaining: Int
        get() = (total - processed).coerceAtLeast(0)

    companion object {
        const val UNLOCK_THRESHOLD = 100
    }
}

@Immutable
data class FaceCluster(
    val id: Long,
    val displayName: String?,
    val coverUriString: String?,
    val memberCount: Int,
    val centroid: FloatArray?,
    val dismissed: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceCluster) return false
        return id == other.id &&
            displayName == other.displayName &&
            coverUriString == other.coverUriString &&
            memberCount == other.memberCount &&
            dismissed == other.dismissed
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + (displayName?.hashCode() ?: 0)
        result = 31 * result + memberCount
        return result
    }
}

@Immutable
data class CategoryBucket(
    val key: String,
    val titleResHint: String,
    val localizedTitle: String? = null,
    val itemCount: Int,
    val coverUriString: String?,
    val kind: CategoryKind
)

enum class CategoryKind {
    PEOPLE,
    OBJECTS,
    DOCUMENTS,
    PLACES,
    GROUPS,
    KEYS
}

@Immutable
data class SearchFilters(
    val kind: MediaKind? = null,
    val fromEpochMs: Long? = null,
    val toEpochMs: Long? = null,
    val city: String? = null,
    val country: String? = null,
    val category: String? = null,
    val peopleOnly: Boolean = false,
    val documentsOnly: Boolean = false
)

@Immutable
data class SearchResult(
    val items: List<MediaItem>,
    val query: String,
    val tookMs: Long
)
