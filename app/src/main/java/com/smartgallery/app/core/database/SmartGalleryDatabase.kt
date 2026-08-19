package com.smartgallery.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.core.database.entity.FaceClusterEntity
import com.smartgallery.app.core.database.entity.FaceObservationEntity
import com.smartgallery.app.core.database.entity.IndexingStateEntity
import com.smartgallery.app.core.database.entity.MediaEntity
import com.smartgallery.app.core.database.entity.MediaFtsEntity
import com.smartgallery.app.core.database.entity.ObjectEntity
import com.smartgallery.app.core.database.entity.TagEntity

@Database(
    entities = [
        MediaEntity::class,
        MediaFtsEntity::class,
        FaceClusterEntity::class,
        FaceObservationEntity::class,
        IndexingStateEntity::class,
        ObjectEntity::class,
        TagEntity::class
    ],
    version = 2,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class SmartGalleryDatabase : RoomDatabase() {

    abstract fun mediaDao(): MediaDao

    companion object {
        const val NAME = "smart_gallery.db"

        fun build(context: Context): SmartGalleryDatabase {
            return Room.databaseBuilder(context, SmartGalleryDatabase::class.java, NAME)
                .fallbackToDestructiveMigration()
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        db.execSQL(
                            """
                            INSERT INTO indexing_state (id, processed, total, unlocked, is_running, updated_at_epoch_ms)
                            VALUES (1, 0, 0, 0, 0, 0)
                            """.trimIndent()
                        )
                    }
                })
                .build()
        }
    }
}
