package com.smartgallery.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "face_clusters",
    indices = [Index(value = ["display_name"])]
)
data class FaceClusterEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "display_name")
    val displayName: String?,
    @ColumnInfo(name = "cover_uri_string")
    val coverUriString: String?,
    @ColumnInfo(name = "member_count")
    val memberCount: Int,
    @ColumnInfo(name = "centroid", typeAffinity = ColumnInfo.BLOB)
    val centroid: ByteArray?,
    @ColumnInfo(name = "dismissed", defaultValue = "0")
    val dismissed: Int = 0,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceClusterEntity) return false
        return id == other.id && displayName == other.displayName && memberCount == other.memberCount && dismissed == other.dismissed
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + (displayName?.hashCode() ?: 0)
        result = 31 * result + memberCount
        return result
    }
}

@Entity(
    tableName = "face_observations",
    indices = [
        Index(value = ["media_id"]),
        Index(value = ["cluster_id"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = MediaEntity::class,
            parentColumns = ["id"],
            childColumns = ["media_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FaceClusterEntity::class,
            parentColumns = ["id"],
            childColumns = ["cluster_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ]
)
data class FaceObservationEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "media_id")
    val mediaId: Long,
    @ColumnInfo(name = "cluster_id")
    val clusterId: Long?,
    @ColumnInfo(name = "confidence")
    val confidence: Float,
    @ColumnInfo(name = "left")
    val left: Float,
    @ColumnInfo(name = "top")
    val top: Float,
    @ColumnInfo(name = "right")
    val right: Float,
    @ColumnInfo(name = "bottom")
    val bottom: Float,
    @ColumnInfo(name = "embedding", typeAffinity = ColumnInfo.BLOB)
    val embedding: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceObservationEntity) return false
        return id == other.id && mediaId == other.mediaId && clusterId == other.clusterId
    }

    override fun hashCode(): Int = id.hashCode()
}

@Entity(tableName = "indexing_state")
data class IndexingStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = 1,
    @ColumnInfo(name = "processed")
    val processed: Int,
    @ColumnInfo(name = "total")
    val total: Int,
    @ColumnInfo(name = "unlocked")
    val unlocked: Boolean,
    @ColumnInfo(name = "is_running")
    val isRunning: Boolean,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long
)
