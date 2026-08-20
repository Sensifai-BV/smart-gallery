package com.smartgallery.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "document_evidence",
    indices = [Index(value = ["media_id"])],
    foreignKeys = [
        ForeignKey(
            entity = MediaEntity::class,
            parentColumns = ["id"],
            childColumns = ["media_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class DocumentEvidenceEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "media_id")
    val mediaId: Long,
    @ColumnInfo(name = "document_type")
    val documentType: String,
    @ColumnInfo(name = "ocr_normalized_text")
    val ocrNormalizedText: String,
    @ColumnInfo(name = "iban")
    val iban: String? = null,
    @ColumnInfo(name = "swift")
    val swift: String? = null,
    @ColumnInfo(name = "reference_number")
    val referenceNumber: String? = null,
    @ColumnInfo(name = "amounts_json")
    val amountsJson: String = "[]",
    @ColumnInfo(name = "dates_json")
    val datesJson: String = "[]"
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DocumentEvidenceEntity) return false
        return id == other.id && mediaId == other.mediaId && documentType == other.documentType
    }

    override fun hashCode(): Int = id.hashCode()
}
