package com.smartgallery.app.data.repository

import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.core.database.entity.IndexingStateEntity
import com.smartgallery.app.core.database.entity.TagEntity
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.mediastore.MediaStoreScanner
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.core.model.SearchFilters
import com.smartgallery.app.core.model.SearchResult
import com.smartgallery.app.core.worker.IndexingScheduler
import com.smartgallery.app.domain.categories.MediaObjectIndexer
import com.smartgallery.app.domain.categories.SmartCategoryClassifier
import com.smartgallery.app.domain.duplicates.DuplicateDetector
import com.smartgallery.app.domain.duplicates.DuplicateGroup
import com.smartgallery.app.domain.search.HybridSearchEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.filter
import androidx.paging.map
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaRepositoryImpl @Inject constructor(
    private val dao: MediaDao,
    private val scanner: MediaStoreScanner,
    private val searchEngine: HybridSearchEngine,
    private val classifier: SmartCategoryClassifier,
    private val scheduler: IndexingScheduler,
    private val preferences: com.smartgallery.app.data.preferences.UserPreferences
) : MediaRepository {

    override fun observeMedia(): Flow<List<MediaItem>> {
        return dao.observeAll().map { list -> list.map(MediaMappers::toDomain) }.distinctUntilChanged()
    }

    override fun observePagedMedia(): Flow<PagingData<MediaItem>> {
        return combine(
            Pager(
                config = PagingConfig(
                    pageSize = 60,
                    prefetchDistance = 120,
                    enablePlaceholders = true
                ),
                pagingSourceFactory = { dao.getPagingSource() }
            ).flow,
            preferences.hideDuplicatesOnTimeline,
            observeDuplicateGroups()
        ) { pagingData, hideDuplicates, duplicateGroups ->
            val nonPrimaryIds = if (hideDuplicates) {
                duplicateGroups.flatMap { it.memberIds.filter { id -> id != it.primaryId } }.toSet()
            } else {
                emptySet()
            }
            pagingData.map(MediaMappers::toDomain)
                .filter { item -> item.id !in nonPrimaryIds }
        }
    }

    override fun observeMediaFull(id: Long): Flow<MediaItem?> {
        return combine(
            dao.observeById(id),
            kotlinx.coroutines.flow.flow { emit(dao.getObjectsForMedia(id)) },
            kotlinx.coroutines.flow.flow { emit(dao.getTagsForMedia(id)) },
            kotlinx.coroutines.flow.flow { emit(dao.getObservationsForMedia(id)) },
            dao.observeClusters()
        ) { entity, objects, tags, observations, clusters ->
            val clusterMap = clusters.associate { it.id to it.displayName }
            entity?.let {
                MediaMappers.toDomain(
                    it,
                    objects = objects.map { o -> com.smartgallery.app.core.model.DetectedObject(o.label, o.confidence, o.xMin, o.yMin, o.xMax, o.yMax) },
                    tags = tags.map { t -> t.tagName },
                    faces = observations.map { f ->
                        com.smartgallery.app.core.model.DetectedFace(
                            clusterId = f.clusterId,
                            displayName = f.clusterId?.let { cid -> clusterMap[cid] },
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

    override fun observeUnnamedUndismissedClusters(): Flow<List<FaceCluster>> {
        return dao.observeUnnamedUndismissedClusters().map { list -> list.map(MediaMappers::toCluster) }
    }

    override fun observeSkippedClusterIds(): Flow<Set<Long>> = preferences.skippedFaceClusters

    override fun observeMediaForCluster(clusterId: Long): Flow<List<MediaItem>> {
        return dao.observeMediaForCluster(clusterId).map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeByStaticCategory(category: String): Flow<List<MediaItem>> {
        return dao.observeByStaticCategory(category).map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeByPrimaryKey(key: String): Flow<List<MediaItem>> {
        return dao.observeByPrimaryKey(key).map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeByKeyOrCategory(key: String): Flow<List<MediaItem>> {
        return dao.observeByKeyOrCategory(key).map { list -> list.map(MediaMappers::toDomain) }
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

    override fun observeGroupBuckets(): Flow<List<CategoryBucket>> {
        return dao.observeAll().map { mediaList ->
            mediaList.filter { !it.peopleGroupLabel.isNullOrBlank() }
                .groupBy { it.peopleGroupLabel!! }
                .map { (groupLabel, items) ->
                    CategoryBucket(
                        key = "group:$groupLabel",
                        titleResHint = groupLabel,
                        localizedTitle = groupLabel,
                        itemCount = items.size,
                        coverUriString = items.first().uriString,
                        kind = com.smartgallery.app.core.model.CategoryKind.GROUPS
                    )
                }
        }
    }

    override fun observePeopleGroupLabels(): Flow<List<String>> = dao.observePeopleGroupLabels()

    override fun observeByPeopleGroup(label: String): Flow<List<MediaItem>> {
        return dao.observeByPeopleGroup(label).map { list -> list.map(MediaMappers::toDomain) }
    }

    override fun observeDuplicateGroups(): Flow<List<DuplicateGroup>> {
        return dao.observeAll().map { entities ->
            val indexedEntities = entities.filter { it.processingStatus == ProcessingStatus.INDEXED }
            val items = indexedEntities.map(MediaMappers::toDomain)
            val dhashes = indexedEntities.mapNotNull { it.phash?.let { h -> it.id to h } }.toMap()
            val embeddings = indexedEntities.mapNotNull {
                val emb = VectorMath.bytesToFloatArray(it.embedding)
                if (emb != null) it.id to emb else null
            }.toMap()

            DuplicateDetector.findDuplicateGroups(items, dhashes, embeddings)
        }.distinctUntilChanged()
    }

    override fun observeDuplicatesMedia(): Flow<List<MediaItem>> {
        return observeDuplicateGroups().map { groups ->
            groups.flatMap { it.items }
        }
    }

    override suspend fun search(query: String, filters: SearchFilters): SearchResult {
        return searchEngine.search(query, filters)
    }

    override suspend fun renamePerson(clusterId: Long, name: String) {
        val trimmed = name.trim()
        dao.renameCluster(clusterId, trimmed)

        // Automatically absorb unnamed lookalikes with cosine >= 0.42 (Section 7)
        val currentCluster = dao.getCluster(clusterId)
        val currentCentroid = VectorMath.bytesToFloatArray(currentCluster?.centroid)
        if (currentCluster != null && currentCentroid != null) {
            val unnamedClusters = dao.getUnnamedUndismissedClusters()
            for (u in unnamedClusters) {
                val uCentroid = VectorMath.bytesToFloatArray(u.centroid) ?: continue
                if (VectorMath.cosineSimilarity(currentCentroid, uCentroid) >= 0.42f) {
                    val newCount = currentCluster.memberCount + u.memberCount
                    val mixed = FloatArray(currentCentroid.size) { i ->
                        (currentCentroid[i] * currentCluster.memberCount + uCentroid[i] * u.memberCount) / newCount
                    }
                    VectorMath.l2NormalizeInPlace(mixed)
                    dao.mergeClusters(u.id, clusterId, VectorMath.floatArrayToBytes(mixed), newCount)
                }
            }
        }
    }

    override suspend fun checkPersonNameExists(name: String, excludeClusterId: Long): FaceCluster? {
        val trimmed = name.trim()
        val match = dao.findClusterByName(trimmed, excludeClusterId)
        return match?.let(MediaMappers::toCluster)
    }

    override suspend fun mergePersonClusters(loserClusterId: Long, winnerClusterId: Long) {
        val loser = dao.getCluster(loserClusterId)
        val winner = dao.getCluster(winnerClusterId)
        if (loser != null && winner != null) {
            val lCentroid = VectorMath.bytesToFloatArray(loser.centroid)
            val wCentroid = VectorMath.bytesToFloatArray(winner.centroid)
            val newCount = winner.memberCount + loser.memberCount
            val mergedCentroid = if (lCentroid != null && wCentroid != null) {
                val mixed = FloatArray(wCentroid.size) { i ->
                    (wCentroid[i] * winner.memberCount + lCentroid[i] * loser.memberCount) / newCount
                }
                VectorMath.l2NormalizeInPlace(mixed)
                VectorMath.floatArrayToBytes(mixed)
            } else winner.centroid

            dao.mergeClusters(loserClusterId, winnerClusterId, mergedCentroid, newCount)
        }
    }

    override suspend fun dismissCluster(clusterId: Long) {
        dao.dismissCluster(clusterId)
    }

    override suspend fun skipCluster(clusterId: Long) {
        preferences.skipFaceCluster(clusterId)
    }

    override suspend fun updatePeopleGroupLabel(mediaId: Long, label: String?) {
        dao.updatePeopleGroupLabel(mediaId, label?.trim()?.takeIf { it.isNotEmpty() })
    }

    override suspend fun addTag(mediaId: Long, tagName: String) {
        val trimmed = tagName.trim().lowercase(Locale.US)
        if (trimmed.isNotBlank() && trimmed !in MediaObjectIndexer.BANNED_KEYS) {
            dao.insertTag(TagEntity(assetId = mediaId, tagName = trimmed, confidence = 1.0f, source = "user"))
        }
    }

    override suspend fun removeTag(mediaId: Long, tagName: String) {
        val trimmed = tagName.trim().lowercase(Locale.US)
        dao.deleteTag(mediaId, trimmed)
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
