package com.smartgallery.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

@Fts4(
    contentEntity = MediaEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61
)
@Entity(tableName = "media_fts")
data class MediaFtsEntity(
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "ocr_text")
    val ocrText: String,
    @ColumnInfo(name = "categories_json")
    val categoriesJson: String,
    @ColumnInfo(name = "tags_json")
    val tagsJson: String,
    @ColumnInfo(name = "detected_labels_json")
    val detectedLabelsJson: String,
    @ColumnInfo(name = "city")
    val city: String?,
    @ColumnInfo(name = "country")
    val country: String?,
    @ColumnInfo(name = "camera_model")
    val cameraModel: String?
)
