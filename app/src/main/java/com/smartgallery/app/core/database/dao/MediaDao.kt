package com.smartgallery.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.smartgallery.app.core.database.entity.FaceClusterEntity
import com.smartgallery.app.core.database.entity.FaceObservationEntity
import com.smartgallery.app.core.database.entity.IndexingStateEntity
import com.smartgallery.app.core.database.entity.MediaEntity
import com.smartgallery.app.core.database.entity.MediaGridItem
import com.smartgallery.app.core.database.entity.ObjectEntity
import com.smartgallery.app.core.database.entity.TagEntity
import com.smartgallery.app.core.model.ProcessingStatus
import androidx.room.ColumnInfo
import kotlinx.coroutines.flow.Flow

data class CategorySignal(
    @ColumnInfo(name = "primary_key") val primaryKey: String?,
    @ColumnInfo(name = "primary_score") val primaryScore: Float? = null,
    @ColumnInfo(name = "static_categories_json") val staticCategoriesJson: String,
    @ColumnInfo(name = "uri_string") val uriString: String
)

@Dao
interface MediaDao {

    @Query("SELECT * FROM media ORDER BY date_taken_epoch_ms DESC, id DESC")
    fun observeAll(): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media ORDER BY date_taken_epoch_ms DESC, id DESC")
    suspend fun getAllMediaFull(): List<MediaEntity>

    @Query(
        """
        SELECT id, media_store_id, uri_string, date_taken_epoch_ms, date_modified_epoch_ms, kind, processing_status, primary_key
        FROM media
        ORDER BY date_taken_epoch_ms DESC, id DESC
        """
    )
    fun getPagingSource(): androidx.paging.PagingSource<Int, MediaGridItem>

    @Query(
        """
        SELECT * FROM media
        WHERE date_taken_epoch_ms BETWEEN :fromInclusive AND :toInclusive
        ORDER BY date_taken_epoch_ms DESC, id DESC
        """
    )
    fun observeInRange(fromInclusive: Long, toInclusive: Long): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<MediaEntity?>

    @Query("SELECT * FROM media WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): MediaEntity?

    @Query("SELECT * FROM media WHERE media_store_id = :mediaStoreId LIMIT 1")
    suspend fun getByMediaStoreId(mediaStoreId: Long): MediaEntity?

    @Query("SELECT media_store_id FROM media")
    suspend fun getAllMediaStoreIds(): List<Long>

    @Query(
        """
        SELECT * FROM media
        WHERE processing_status IN (:statuses)
        ORDER BY date_taken_epoch_ms DESC
        LIMIT :limit
        """
    )
    suspend fun getByStatuses(statuses: List<ProcessingStatus>, limit: Int): List<MediaEntity>

    @Query(
        """
        SELECT * FROM media
        WHERE processing_status = :status
        ORDER BY date_taken_epoch_ms DESC
        LIMIT :limit
        """
    )
    suspend fun getByStatus(status: ProcessingStatus, limit: Int): List<MediaEntity>

    @Query("SELECT COUNT(*) FROM media")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM media WHERE processing_status = :status")
    fun observeCountByStatus(status: ProcessingStatus): Flow<Int>

    @Query("SELECT COUNT(*) FROM media WHERE processing_status = :status")
    suspend fun countByStatus(status: ProcessingStatus): Int

    @Query("SELECT COUNT(*) FROM media")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM media WHERE processing_status IN ('PENDING','ANALYZING')")
    fun observeUnanalyzedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM media WHERE processing_status = 'INDEXED'")
    fun observeIndexedCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: MediaEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entities: List<MediaEntity>): List<Long>

    @Update
    suspend fun update(entity: MediaEntity)

    @Update
    suspend fun updateAll(entities: List<MediaEntity>)

    @Query(
        """
        UPDATE media SET processing_status = :status
        WHERE id = :id
        """
    )
    suspend fun updateStatus(id: Long, status: ProcessingStatus)

    @Query(
        """
        UPDATE media SET
            processing_status = :status,
            primary_key = :primaryKey,
            primary_score = :primaryScore,
            static_categories_json = :staticCategoriesJson,
            usefulness_json = :usefulnessJson,
            phash = :phash,
            quality_score = :qualityScore,
            model_versions = :modelVersions,
            ocr_text = :ocrText,
            embedding = :embedding,
            failure_reason = :failureReason,
            indexed_at_epoch_ms = :indexedAt,
            city = COALESCE(:city, city),
            country = COALESCE(:country, country),
            people_group_label = COALESCE(:peopleGroupLabel, people_group_label),
            camera_make = COALESCE(:cameraMake, camera_make),
            camera_model = COALESCE(:cameraModel, camera_model),
            iso = COALESCE(:iso, iso),
            shutter_speed = COALESCE(:shutterSpeed, shutter_speed),
            aperture = COALESCE(:aperture, aperture),
            focal_length = COALESCE(:focalLength, focal_length),
            latitude = COALESCE(:latitude, latitude),
            longitude = COALESCE(:longitude, longitude)
        WHERE id = :id
        """
    )
    suspend fun updateInference(
        id: Long,
        status: ProcessingStatus,
        primaryKey: String?,
        primaryScore: Float,
        staticCategoriesJson: String,
        usefulnessJson: String,
        phash: Long?,
        qualityScore: Float,
        modelVersions: String?,
        ocrText: String,
        embedding: ByteArray?,
        failureReason: String?,
        indexedAt: Long?,
        city: String?,
        country: String?,
        cameraMake: String?,
        cameraModel: String?,
        iso: Int?,
        shutterSpeed: String?,
        aperture: String?,
        focalLength: String?,
        latitude: Double?,
        longitude: Double?,
        peopleGroupLabel: String? = null
    )

    @Query("DELETE FROM media WHERE media_store_id NOT IN (:knownIds)")
    suspend fun deleteMissing(knownIds: List<Long>)

    @Query("DELETE FROM media")
    suspend fun deleteAll()

    @Query(
        """
        SELECT media.* FROM media
        JOIN media_fts ON media.id = media_fts.rowid
        WHERE media_fts MATCH :ftsQuery
        ORDER BY date_taken_epoch_ms DESC
        LIMIT :limit
        """
    )
    suspend fun searchFts(ftsQuery: String, limit: Int): List<MediaEntity>

    @Query(
        """
        SELECT * FROM media
        WHERE (:fromMs IS NULL OR date_taken_epoch_ms >= :fromMs)
          AND (:toMs IS NULL OR date_taken_epoch_ms <= :toMs)
          AND (:city IS NULL OR city LIKE '%' || :city || '%')
          AND (:country IS NULL OR country LIKE '%' || :country || '%')
          AND (:kind IS NULL OR kind = :kind)
          AND (:category IS NULL OR static_categories_json LIKE '%' || :category || '%' OR primary_key = :category)
          AND (:documentsOnly = 0 OR static_categories_json LIKE '%documents%' OR static_categories_json LIKE '%receipts%' OR length(ocr_text) > 12)
          AND (:peopleOnly = 0 OR static_categories_json LIKE '%people%')
        ORDER BY date_taken_epoch_ms DESC
        LIMIT :limit
        """
    )
    suspend fun prefilter(
        fromMs: Long?,
        toMs: Long?,
        city: String?,
        country: String?,
        kind: String?,
        category: String?,
        documentsOnly: Int,
        peopleOnly: Int,
        limit: Int
    ): List<MediaEntity>

    @Query(
        """
        SELECT * FROM media
        WHERE processing_status = 'INDEXED' AND embedding IS NOT NULL
        """
    )
    suspend fun getAllWithEmbeddings(): List<MediaEntity>

    @Query(
        """
        SELECT primary_key, primary_score, static_categories_json, uri_string
        FROM media
        WHERE processing_status = 'INDEXED'
        """
    )
    fun observeCategorySignals(): Flow<List<CategorySignal>>

    @Query(
        """
        SELECT * FROM media
        WHERE processing_status = 'INDEXED'
          AND (:fromMs IS NULL OR date_taken_epoch_ms >= :fromMs)
          AND (:toMs IS NULL OR date_taken_epoch_ms <= :toMs)
          AND (:city IS NULL OR city LIKE '%' || :city || '%')
          AND (:country IS NULL OR country LIKE '%' || :country || '%')
          AND embedding IS NOT NULL
        """
    )
    suspend fun getIndexedWithEmbeddings(
        fromMs: Long?,
        toMs: Long?,
        city: String?,
        country: String?
    ): List<MediaEntity>

    @Query(
        """
        SELECT DISTINCT city FROM media
        WHERE city IS NOT NULL AND city != ''
        ORDER BY city ASC
        """
    )
    fun observeCities(): Flow<List<String>>

    @Query(
        """
        SELECT * FROM media
        WHERE city = :city
        ORDER BY date_taken_epoch_ms DESC
        """
    )
    fun observeByCity(city: String): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media
        WHERE static_categories_json LIKE '%' || :category || '%'
        ORDER BY date_taken_epoch_ms DESC
        """
    )
    fun observeByStaticCategory(category: String): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media
        WHERE primary_key = :key
        ORDER BY date_taken_epoch_ms DESC
        """
    )
    fun observeByPrimaryKey(key: String): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT DISTINCT media.* FROM media
        LEFT JOIN tags ON tags.asset_id = media.id AND tags.tag_name = :key
        LEFT JOIN objects ON objects.asset_id = media.id AND objects.label = :key
        WHERE media.primary_key = :key 
           OR tags.id IS NOT NULL 
           OR objects.id IS NOT NULL
           OR media.static_categories_json LIKE '%' || :key || '%'
        ORDER BY media.date_taken_epoch_ms DESC
        """
    )
    fun observeByKeyOrCategory(key: String): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media
        WHERE length(ocr_text) > 8
           OR static_categories_json LIKE '%documents%'
           OR static_categories_json LIKE '%receipts%'
        ORDER BY date_taken_epoch_ms DESC
        """
    )
    fun observeDocuments(): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media
        WHERE static_categories_json LIKE '%people%'
        ORDER BY date_taken_epoch_ms DESC
        """
    )
    fun observeWithPeople(): Flow<List<MediaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIndexingState(state: IndexingStateEntity)

    @Query("SELECT * FROM indexing_state WHERE id = 1 LIMIT 1")
    fun observeIndexingState(): Flow<IndexingStateEntity?>

    @Query("SELECT * FROM indexing_state WHERE id = 1 LIMIT 1")
    suspend fun getIndexingState(): IndexingStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCluster(entity: FaceClusterEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCluster(entity: FaceClusterEntity): Long

    @Update
    suspend fun updateCluster(entity: FaceClusterEntity)

    @Query("SELECT * FROM face_clusters WHERE dismissed = 0 ORDER BY CASE WHEN display_name IS NOT NULL THEN 0 ELSE 1 END, member_count DESC, id ASC")
    fun observeClusters(): Flow<List<FaceClusterEntity>>

    @Query("SELECT * FROM face_clusters WHERE dismissed = 0")
    suspend fun getClusters(): List<FaceClusterEntity>

    @Query("SELECT * FROM face_clusters WHERE id = :id LIMIT 1")
    suspend fun getCluster(id: Long): FaceClusterEntity?

    @Query("SELECT * FROM face_clusters WHERE display_name IS NULL AND dismissed = 0 AND member_count >= 1 ORDER BY member_count DESC, updated_at_epoch_ms DESC")
    fun observeUnnamedUndismissedClusters(): Flow<List<FaceClusterEntity>>

    @Query("SELECT * FROM face_clusters WHERE display_name IS NULL AND dismissed = 0 AND member_count >= 1 ORDER BY member_count DESC, updated_at_epoch_ms DESC")
    suspend fun getUnnamedUndismissedClusters(): List<FaceClusterEntity>

    @Query("UPDATE face_clusters SET display_name = :name, dismissed = 0 WHERE id = :id")
    suspend fun renameCluster(id: Long, name: String)

    @Query("UPDATE face_clusters SET dismissed = 1 WHERE id = :id")
    suspend fun dismissCluster(id: Long)

    @Query("UPDATE media SET people_group_label = :label WHERE id = :id")
    suspend fun updatePeopleGroupLabel(id: Long, label: String?)

    @Query("SELECT DISTINCT people_group_label FROM media WHERE people_group_label IS NOT NULL AND people_group_label != '' ORDER BY people_group_label ASC")
    fun observePeopleGroupLabels(): Flow<List<String>>

    @Query("SELECT * FROM media WHERE people_group_label = :label ORDER BY date_taken_epoch_ms DESC")
    fun observeByPeopleGroup(label: String): Flow<List<MediaEntity>>

    @Query("SELECT COUNT(DISTINCT cluster_id) FROM face_observations WHERE media_id = :mediaId AND cluster_id IS NOT NULL")
    suspend fun getDistinctClusterCount(mediaId: Long): Int

    @Insert
    suspend fun insertObservation(entity: FaceObservationEntity): Long

    @Insert
    suspend fun insertObservations(entities: List<FaceObservationEntity>)

    @Query("SELECT * FROM face_observations WHERE media_id = :mediaId")
    suspend fun getObservationsForMedia(mediaId: Long): List<FaceObservationEntity>

    @Query("SELECT * FROM face_observations WHERE cluster_id = :clusterId")
    suspend fun getObservationsForCluster(clusterId: Long): List<FaceObservationEntity>

    @Query("SELECT * FROM face_observations")
    suspend fun getAllObservations(): List<FaceObservationEntity>

    @Query("UPDATE face_observations SET cluster_id = :clusterId WHERE id = :id")
    suspend fun assignObservationCluster(id: Long, clusterId: Long)

    @Query(
        """
        SELECT media.* FROM media
        INNER JOIN face_observations ON face_observations.media_id = media.id
        WHERE face_observations.cluster_id = :clusterId
        GROUP BY media.id
        ORDER BY media.date_taken_epoch_ms DESC
        """
    )
    fun observeMediaForCluster(clusterId: Long): Flow<List<MediaEntity>>

    @Query("DELETE FROM face_observations WHERE media_id = :mediaId")
    suspend fun deleteObservationsForMedia(mediaId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertObjects(entities: List<ObjectEntity>)

    @Query("DELETE FROM objects WHERE asset_id = :mediaId")
    suspend fun deleteObjectsForMedia(mediaId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTags(entities: List<TagEntity>)

    @Query("DELETE FROM tags WHERE asset_id = :mediaId")
    suspend fun deleteTagsForMedia(mediaId: Long)

    @Query("SELECT * FROM objects WHERE asset_id = :mediaId")
    suspend fun getObjectsForMedia(mediaId: Long): List<ObjectEntity>

    @Query("SELECT * FROM tags WHERE asset_id = :mediaId")
    suspend fun getTagsForMedia(mediaId: Long): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTag(tag: TagEntity): Long

    @Query("DELETE FROM tags WHERE asset_id = :mediaId AND tag_name = :tagName")
    suspend fun deleteTag(mediaId: Long, tagName: String)

    @Query("DELETE FROM face_clusters WHERE id = :id")
    suspend fun deleteCluster(id: Long)


    @Query("UPDATE face_observations SET cluster_id = :toClusterId WHERE cluster_id = :fromClusterId")
    suspend fun reassignObservations(fromClusterId: Long, toClusterId: Long)

    @Query("SELECT * FROM face_clusters WHERE LOWER(TRIM(display_name)) = LOWER(TRIM(:name)) AND id != :excludeId AND dismissed = 0 LIMIT 1")
    suspend fun findClusterByName(name: String, excludeId: Long): FaceClusterEntity?

    @Query("SELECT * FROM face_clusters WHERE LOWER(TRIM(display_name)) = LOWER(TRIM(:name)) AND dismissed = 0 LIMIT 1")
    suspend fun findClusterByName(name: String): FaceClusterEntity?

    @Query("SELECT * FROM media WHERE id IN (:ids) ORDER BY date_taken_epoch_ms DESC")
    fun observeByIds(ids: List<Long>): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<MediaEntity>

    @Transaction
    suspend fun mergeClusters(
        loserId: Long,
        winnerId: Long,
        updatedCentroid: ByteArray?,
        newCount: Int
    ) {
        reassignObservations(loserId, winnerId)
        val winner = getCluster(winnerId)
        if (winner != null) {
            updateCluster(
                winner.copy(
                    memberCount = newCount,
                    centroid = updatedCentroid ?: winner.centroid,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
        deleteCluster(loserId)
    }

    // Face Exemplars
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExemplar(entity: com.smartgallery.app.core.database.entity.FaceExemplarEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExemplars(entities: List<com.smartgallery.app.core.database.entity.FaceExemplarEntity>)

    @Query("SELECT * FROM face_exemplars WHERE cluster_id = :clusterId")
    suspend fun getExemplarsForCluster(clusterId: Long): List<com.smartgallery.app.core.database.entity.FaceExemplarEntity>

    @Query("DELETE FROM face_exemplars WHERE cluster_id = :clusterId")
    suspend fun deleteExemplarsForCluster(clusterId: Long)

    // Document Evidence
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocumentEvidence(entity: com.smartgallery.app.core.database.entity.DocumentEvidenceEntity): Long

    @Query("SELECT * FROM document_evidence WHERE media_id = :mediaId LIMIT 1")
    suspend fun getDocumentEvidence(mediaId: Long): com.smartgallery.app.core.database.entity.DocumentEvidenceEntity?

    @Query("DELETE FROM document_evidence WHERE media_id = :mediaId")
    suspend fun deleteDocumentEvidenceForMedia(mediaId: Long)

    // Duplicate Groups & Members
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDuplicateGroup(group: com.smartgallery.app.core.database.entity.DuplicateGroupEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDuplicateMembers(members: List<com.smartgallery.app.core.database.entity.DuplicateMemberEntity>)

    @Query("SELECT * FROM duplicate_groups ORDER BY id DESC")
    fun observeDuplicateGroups(): Flow<List<com.smartgallery.app.core.database.entity.DuplicateGroupEntity>>

    @Query("SELECT * FROM duplicate_groups ORDER BY id DESC")
    suspend fun getAllDuplicateGroups(): List<com.smartgallery.app.core.database.entity.DuplicateGroupEntity>

    @Query("SELECT * FROM duplicate_members WHERE group_id = :groupId")
    suspend fun getDuplicateMembers(groupId: Long): List<com.smartgallery.app.core.database.entity.DuplicateMemberEntity>

    @Query("SELECT * FROM duplicate_members")
    fun observeAllDuplicateMembers(): Flow<List<com.smartgallery.app.core.database.entity.DuplicateMemberEntity>>

    @Query("DELETE FROM duplicate_groups")
    suspend fun clearAllDuplicates()

    @Query(
        """
        SELECT duplicate_members.media_id FROM duplicate_members
        JOIN duplicate_groups ON duplicate_members.group_id = duplicate_groups.id
        WHERE duplicate_members.media_id != duplicate_groups.primary_media_id
        """
    )
    fun observeNonPrimaryDuplicateIds(): Flow<List<Long>>

    // Candidate Generation for Duplicate Detection
    @Query("SELECT * FROM media WHERE size_bytes = :size AND id != :excludeId AND processing_status = 'INDEXED'")
    suspend fun getBySizeBytes(size: Long, excludeId: Long): List<MediaEntity>

    @Query("SELECT * FROM media WHERE date_taken_epoch_ms BETWEEN :fromMs AND :toMs AND id != :excludeId AND processing_status = 'INDEXED'")
    suspend fun getCandidatesByTimeRange(fromMs: Long, toMs: Long, excludeId: Long): List<MediaEntity>

    @Transaction
    suspend fun replaceAuxiliaryData(
        mediaId: Long,
        observations: List<FaceObservationEntity>,
        objects: List<ObjectEntity>,
        tags: List<TagEntity>,
        documentEvidence: com.smartgallery.app.core.database.entity.DocumentEvidenceEntity? = null
    ) {
        deleteObservationsForMedia(mediaId)
        deleteObjectsForMedia(mediaId)
        deleteTagsForMedia(mediaId)
        deleteDocumentEvidenceForMedia(mediaId)
        if (observations.isNotEmpty()) insertObservations(observations)
        if (objects.isNotEmpty()) insertObjects(objects)
        if (tags.isNotEmpty()) insertTags(tags)
        if (documentEvidence != null) insertDocumentEvidence(documentEvidence)
    }
}

