package com.smartgallery.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "duplicate_groups",
    indices = [Index(value = ["primary_media_id"])]
)
data class DuplicateGroupEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "primary_media_id")
    val primaryMediaId: Long,
    @ColumnInfo(name = "duplicate_level")
    val duplicateLevel: String, // EXACT, DHASH, CLIP, BURST, DOCUMENT
    @ColumnInfo(name = "member_count")
    val memberCount: Int
)

@Entity(
    tableName = "duplicate_members",
    indices = [
        Index(value = ["group_id"]),
        Index(value = ["media_id"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(
            entity = DuplicateGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["group_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MediaEntity::class,
            parentColumns = ["id"],
            childColumns = ["media_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class DuplicateMemberEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "group_id")
    val groupId: Long,
    @ColumnInfo(name = "media_id")
    val mediaId: Long
)
