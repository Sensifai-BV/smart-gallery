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
import com.smartgallery.app.core.model.ProcessingStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {

    @Query("SELECT * FROM media ORDER BY date_taken_epoch_ms DESC, id DESC")
    fun observeAll(): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT id, media_store_id, uri_string, date_taken_epoch_ms, date_modified_epoch_ms, kind, processing_status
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
            categories_json = :categoriesJson,
            tags_json = :tagsJson,
            detected_labels_json = :detectedLabelsJson,
            faces_json = :facesJson,
            ocr_text = :ocrText,
            embedding = :embedding,
            failure_reason = :failureReason,
            indexed_at_epoch_ms = :indexedAt,
            city = COALESCE(:city, city),
            country = COALESCE(:country, country),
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
        categoriesJson: String,
        tagsJson: String,
        detectedLabelsJson: String,
        facesJson: String,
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
        longitude: Double?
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
          AND (:category IS NULL OR categories_json LIKE '%' || :category || '%')
          AND (:documentsOnly = 0 OR categories_json LIKE '%document%' OR categories_json LIKE '%receipt%' OR length(ocr_text) > 12)
          AND (:peopleOnly = 0 OR faces_json != '[]')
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
        WHERE categories_json LIKE '%' || :category || '%'
        ORDER BY date_taken_epoch_ms DESC
        """
    )
    fun observeByCategory(category: String): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media
        WHERE length(ocr_text) > 8
           OR categories_json LIKE '%document%'
           OR categories_json LIKE '%receipt%'
        ORDER BY date_taken_epoch_ms DESC
        """
    )
    fun observeDocuments(): Flow<List<MediaEntity>>

    @Query(
        """
        SELECT * FROM media
        WHERE faces_json != '[]' AND faces_json IS NOT NULL
        ORDER BY date_taken_epoch_ms DESC
        """
    )
    fun observeWithFaces(): Flow<List<MediaEntity>>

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

    @Query("SELECT * FROM face_clusters ORDER BY member_count DESC, id ASC")
    fun observeClusters(): Flow<List<FaceClusterEntity>>

    @Query("SELECT * FROM face_clusters")
    suspend fun getClusters(): List<FaceClusterEntity>

    @Query("SELECT * FROM face_clusters WHERE id = :id LIMIT 1")
    suspend fun getCluster(id: Long): FaceClusterEntity?

    @Query("UPDATE face_clusters SET display_name = :name WHERE id = :id")
    suspend fun renameCluster(id: Long, name: String)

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

    @Transaction
    suspend fun replaceObservations(mediaId: Long, observations: List<FaceObservationEntity>) {
        deleteObservationsForMedia(mediaId)
        if (observations.isNotEmpty()) {
            insertObservations(observations)
        }
    }
}
