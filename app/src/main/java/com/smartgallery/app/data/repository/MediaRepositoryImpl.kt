package com.smartgallery.app.data.repository

import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.core.database.entity.IndexingStateEntity
import com.smartgallery.app.core.mediastore.MediaStoreScanner
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.core.model.SearchFilters
import com.smartgallery.app.core.model.SearchResult
import com.smartgallery.app.core.worker.IndexingScheduler
import com.smartgallery.app.domain.categories.SmartCategoryClassifier
import com.smartgallery.app.domain.search.HybridSearchEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaRepositoryImpl @Inject constructor(
    private val dao: MediaDao,
    private val scanner: MediaStoreScanner,
    private val searchEngine: HybridSearchEngine,
    private val classifier: SmartCategoryClassifier,
    private val scheduler: IndexingScheduler
) : MediaRepository {

    override fun observeMedia(): Flow<List<MediaItem>> {
        return dao.observeAll().map { list -> list.map(MediaMappers::toDomain) }.distinctUntilChanged()
    }

    override fun observePagedMedia(): Flow<PagingData<MediaItem>> {
        return Pager(
            config = PagingConfig(
                pageSize = 60,
                prefetchDistance = 120,
                enablePlaceholders = true
            ),
            pagingSourceFactory = { dao.getPagingSource() }
        ).flow.map { pagingData ->
            pagingData.map(MediaMappers::toDomain)
        }
    }

    override fun observeMediaFull(id: Long): Flow<MediaItem?> {
        return combine(
            dao.observeById(id),
            kotlinx.coroutines.flow.flow { emit(dao.getObjectsForMedia(id)) },
            kotlinx.coroutines.flow.flow { emit(dao.getTagsForMedia(id)) },
            kotlinx.coroutines.flow.flow { emit(dao.getObservationsForMedia(id)) }
        ) { entity, objects, tags, observations ->
            entity?.let {
                MediaMappers.toDomain(
                    it,
                    objects = objects.map { o -> com.smartgallery.app.core.model.DetectedObject(o.label, o.confidence, o.xMin, o.yMin, o.xMax, o.yMax) },
                    tags = tags.map { t -> t.tagName },
                    faces = observations.map { f -> 
                        com.smartgallery.app.core.model.DetectedFace(
                            clusterId = f.clusterId,
                            displayName = null, // We might need to fetch cluster name
                            confidence = f.confidence,
                            left = f.left,
                            top = f.top,
                            right = f.right,
                            bottom = f.bottom
                        )
                    }
                )
            }
        }
    }

    override fun observeIndexingProgress(): Flow<IndexingProgress> {
        return combine(
            dao.observeIndexingState(),
            dao.observeCount(),
            dao.observeCountByStatus(ProcessingStatus.INDEXED),
            dao.observeCountByStatus(ProcessingStatus.PENDING),
            dao.observeCountByStatus(ProcessingStatus.FAILED)
        ) { state: IndexingStateEntity?, total: Int, indexed: Int, pending: Int, failed: Int ->
            val unlocked = (state?.unlocked == true) || indexed >= IndexingProgress.UNLOCK_THRESHOLD
            IndexingProgress(
                processed = indexed,
                total = state?.total?.takeIf { it > 0 } ?: total,
                pending = pending,
                failed = failed,
                isRunning = state?.isRunning == true || pending > 0,
                unlocked = unlocked
            )
        }.distinctUntilChanged()
    }

    override fun observeUnanalyzedCount(): Flow<Int> = dao.observeUnanalyzedCount()

    override fun observeFaceClusters(): Flow<List<FaceCluster>> {
        return dao.observeClusters().map { list -> list.map(MediaMappers::toCluster) }
    }

    override fun observeMediaForCluster(clusterId: Long): Flow<List<MediaItem>> {
        return dao.observeMediaForCluster(clusterId).map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeByStaticCategory(category: String): Flow<List<MediaItem>> {
        return dao.observeByStaticCategory(category).map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeByPrimaryKey(key: String): Flow<List<MediaItem>> {
        return dao.observeByPrimaryKey(key).map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeDocuments(): Flow<List<MediaItem>> {
        return dao.observeDocuments().map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeCities(): Flow<List<String>> = dao.observeCities()

    override fun observeByCity(city: String): Flow<List<MediaItem>> {
        return dao.observeByCity(city).map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeFamilyBuckets(): Flow<List<CategoryBucket>> {
        return dao.observeCategorySignals().map { classifier.families(it) }
    }

    override fun observeKeyBuckets(): Flow<List<CategoryBucket>> {
        return dao.observeCategorySignals().map { classifier.keys(it) }
    }

    override suspend fun search(query: String, filters: SearchFilters): SearchResult {
        return searchEngine.search(query, filters)
    }

    override suspend fun renamePerson(clusterId: Long, name: String) {
        dao.renameCluster(clusterId, name.trim())
    }

    override suspend fun startIndexing(force: Boolean) {
        scheduler.enqueue(force)
    }

    override suspend fun reclassify() {
        scheduler.enqueue(force = true, reclassify = true)
    }

    override suspend fun refreshScan() {
        val scanned = scanner.scanAll()
        val existing = dao.getAllMediaStoreIds().toHashSet()
        val fresh = scanned.filter { it.mediaStoreId !in existing }.map(scanner::toPendingEntity)
        if (fresh.isNotEmpty()) {
            dao.insertAll(fresh)
        }
        scheduler.enqueue(force = false)
    }
}
