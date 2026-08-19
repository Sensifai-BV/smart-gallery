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
    @ColumnInfo(name = "primary_key")
    val primaryKey: String?,
    @ColumnInfo(name = "static_categories_json")
    val staticCategoriesJson: String,
    @ColumnInfo(name = "city")
    val city: String?,
    @ColumnInfo(name = "country")
    val country: String?,
    @ColumnInfo(name = "camera_model")
    val cameraModel: String?,
    @ColumnInfo(name = "people_group_label")
    val peopleGroupLabel: String?
)
