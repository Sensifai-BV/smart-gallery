package com.smartgallery.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.core.database.entity.DocumentEvidenceEntity
import com.smartgallery.app.core.database.entity.DuplicateGroupEntity
import com.smartgallery.app.core.database.entity.DuplicateMemberEntity
import com.smartgallery.app.core.database.entity.FaceClusterEntity
import com.smartgallery.app.core.database.entity.FaceExemplarEntity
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
        FaceExemplarEntity::class,
        IndexingStateEntity::class,
        ObjectEntity::class,
        TagEntity::class,
        DocumentEvidenceEntity::class,
        DuplicateGroupEntity::class,
        DuplicateMemberEntity::class
    ],
    version = 4,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class SmartGalleryDatabase : RoomDatabase() {

    abstract fun mediaDao(): MediaDao

    companion object {
        const val NAME = "smart_gallery.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Version 1 -> 2 migration
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Version 2 -> 3 migration
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS face_exemplars (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        cluster_id INTEGER NOT NULL,
                        embedding BLOB NOT NULL,
                        quality_score REAL NOT NULL,
                        FOREIGN KEY(cluster_id) REFERENCES face_clusters(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_face_exemplars_cluster_id ON face_exemplars(cluster_id)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS document_evidence (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        media_id INTEGER NOT NULL,
                        document_type TEXT NOT NULL,
                        ocr_normalized_text TEXT NOT NULL,
                        iban TEXT,
                        swift TEXT,
                        reference_number TEXT,
                        amounts_json TEXT NOT NULL,
                        dates_json TEXT NOT NULL,
                        FOREIGN KEY(media_id) REFERENCES media(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_document_evidence_media_id ON document_evidence(media_id)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS duplicate_groups (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        primary_media_id INTEGER NOT NULL,
                        duplicate_level TEXT NOT NULL,
                        member_count INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_duplicate_groups_primary_media_id ON duplicate_groups(primary_media_id)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS duplicate_members (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        group_id INTEGER NOT NULL,
                        media_id INTEGER NOT NULL,
                        FOREIGN KEY(group_id) REFERENCES duplicate_groups(id) ON DELETE CASCADE,
                        FOREIGN KEY(media_id) REFERENCES media(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_duplicate_members_group_id ON duplicate_members(group_id)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_duplicate_members_media_id ON duplicate_members(media_id)")
            }
        }

        fun build(context: Context): SmartGalleryDatabase {
            return Room.databaseBuilder(context, SmartGalleryDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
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
