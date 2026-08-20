package com.smartgallery.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "face_exemplars",
    indices = [Index(value = ["cluster_id"])],
    foreignKeys = [
        ForeignKey(
            entity = FaceClusterEntity::class,
            parentColumns = ["id"],
            childColumns = ["cluster_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class FaceExemplarEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "cluster_id")
    val clusterId: Long,
    @ColumnInfo(name = "embedding", typeAffinity = ColumnInfo.BLOB)
    val embedding: ByteArray,
    @ColumnInfo(name = "quality_score")
    val qualityScore: Float = 1.0f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceExemplarEntity) return false
        return id == other.id && clusterId == other.clusterId
    }

    override fun hashCode(): Int = id.hashCode()
}
