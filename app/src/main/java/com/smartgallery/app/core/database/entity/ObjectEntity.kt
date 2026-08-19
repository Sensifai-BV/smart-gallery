package com.smartgallery.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "objects",
    indices = [
        Index(value = ["asset_id"]),
        Index(value = ["label"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = MediaEntity::class,
            parentColumns = ["id"],
            childColumns = ["asset_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ObjectEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "asset_id")
    val assetId: Long,
    @ColumnInfo(name = "label")
    val label: String,
    @ColumnInfo(name = "confidence")
    val confidence: Float,
    @ColumnInfo(name = "x_min")
    val xMin: Float,
    @ColumnInfo(name = "y_min")
    val yMin: Float,
    @ColumnInfo(name = "x_max")
    val xMax: Float,
    @ColumnInfo(name = "y_max")
    val yMax: Float,
    @ColumnInfo(name = "area")
    val area: Float,
    @ColumnInfo(name = "source")
    val source: String // e.g., "yolo", "clip", "ocr"
)
