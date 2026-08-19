package com.smartgallery.app.core.database

import androidx.room.TypeConverter
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus

class Converters {
    @TypeConverter
    fun fromProcessingStatus(value: ProcessingStatus): String = value.name

    @TypeConverter
    fun toProcessingStatus(value: String): ProcessingStatus =
        ProcessingStatus.entries.firstOrNull { it.name == value } ?: ProcessingStatus.PENDING

    @TypeConverter
    fun fromMediaKind(value: MediaKind): String = value.name

    @TypeConverter
    fun toMediaKind(value: String): MediaKind =
        MediaKind.entries.firstOrNull { it.name == value } ?: MediaKind.IMAGE
}
