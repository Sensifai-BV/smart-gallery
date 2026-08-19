package com.smartgallery.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus

@Entity(
    tableName = "media",
    indices = [
        Index(value = ["media_store_id"], unique = true),
        Index(value = ["date_taken_epoch_ms"]),
        Index(value = ["processing_status"]),
        Index(value = ["city"]),
        Index(value = ["country"]),
        Index(value = ["kind"]),
        Index(value = ["mime_type"]),
        Index(value = ["people_group_label"])
    ]
)
data class MediaEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "media_store_id")
    val mediaStoreId: Long,
    @ColumnInfo(name = "uri_string")
    val uriString: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "relative_path")
    val relativePath: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "kind")
    val kind: MediaKind,
    @ColumnInfo(name = "date_added_epoch_ms")
    val dateAddedEpochMs: Long,
    @ColumnInfo(name = "date_taken_epoch_ms")
    val dateTakenEpochMs: Long,
    @ColumnInfo(name = "date_modified_epoch_ms")
    val dateModifiedEpochMs: Long,
    @ColumnInfo(name = "width")
    val width: Int,
    @ColumnInfo(name = "height")
    val height: Int,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long,
    @ColumnInfo(name = "processing_status")
    val processingStatus: ProcessingStatus,
    @ColumnInfo(name = "camera_make")
    val cameraMake: String?,
    @ColumnInfo(name = "camera_model")
    val cameraModel: String?,
    @ColumnInfo(name = "iso")
    val iso: Int?,
    @ColumnInfo(name = "shutter_speed")
    val shutterSpeed: String?,
    @ColumnInfo(name = "aperture")
    val aperture: String?,
    @ColumnInfo(name = "focal_length")
    val focalLength: String?,
    @ColumnInfo(name = "latitude")
    val latitude: Double?,
    @ColumnInfo(name = "longitude")
    val longitude: Double?,
    @ColumnInfo(name = "city")
    val city: String?,
    @ColumnInfo(name = "country")
    val country: String?,
    @ColumnInfo(name = "orientation")
    val orientation: Int,
    @ColumnInfo(name = "primary_key")
    val primaryKey: String?,
    @ColumnInfo(name = "primary_score")
    val primaryScore: Float = 0f,
    @ColumnInfo(name = "static_categories_json")
    val staticCategoriesJson: String,
    @ColumnInfo(name = "people_group_label")
    val peopleGroupLabel: String? = null,
    @ColumnInfo(name = "usefulness_json")
    val usefulnessJson: String,
    @ColumnInfo(name = "phash")
    val phash: Long?,
    @ColumnInfo(name = "quality_score")
    val qualityScore: Float = 0f,
    @ColumnInfo(name = "model_versions")
    val modelVersions: String?,
    @ColumnInfo(name = "ocr_text")
    val ocrText: String,
    @ColumnInfo(name = "embedding", typeAffinity = ColumnInfo.BLOB)
    val embedding: ByteArray?,
    @ColumnInfo(name = "failure_reason")
    val failureReason: String?,
    @ColumnInfo(name = "indexed_at_epoch_ms")
    val indexedAtEpochMs: Long?
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MediaEntity) return false
        return id == other.id && mediaStoreId == other.mediaStoreId &&
            uriString == other.uriString && processingStatus == other.processingStatus &&
            dateModifiedEpochMs == other.dateModifiedEpochMs
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + mediaStoreId.hashCode()
        result = 31 * result + processingStatus.hashCode()
        return result
    }
}

data class MediaGridItem(
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "media_store_id")
    val mediaStoreId: Long,
    @ColumnInfo(name = "uri_string")
    val uriString: String,
    @ColumnInfo(name = "date_taken_epoch_ms")
    val dateTakenEpochMs: Long,
    @ColumnInfo(name = "date_modified_epoch_ms")
    val dateModifiedEpochMs: Long,
    @ColumnInfo(name = "kind")
    val kind: MediaKind,
    @ColumnInfo(name = "processing_status")
    val processingStatus: ProcessingStatus,
    @ColumnInfo(name = "primary_key")
    val primaryKey: String?
)

