package com.smartgallery.app.data.repository

import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.SearchFilters
import com.smartgallery.app.core.model.SearchResult
import com.smartgallery.app.domain.duplicates.DuplicateGroup
import kotlinx.coroutines.flow.Flow
import androidx.paging.PagingData

interface MediaRepository {
    fun observeMedia(): Flow<List<MediaItem>>
    fun observePagedMedia(): Flow<PagingData<MediaItem>>
    fun observeMediaFull(id: Long): Flow<MediaItem?>
    fun observeIndexingProgress(): Flow<IndexingProgress>
    fun observeUnanalyzedCount(): Flow<Int>
    fun observeFaceClusters(): Flow<List<FaceCluster>>
    fun observeUnnamedUndismissedClusters(): Flow<List<FaceCluster>>
    fun observeSkippedClusterIds(): Flow<Set<Long>>
    fun observeMediaForCluster(clusterId: Long): Flow<List<MediaItem>>
    fun observeByStaticCategory(category: String): Flow<List<MediaItem>>
    fun observeByPrimaryKey(key: String): Flow<List<MediaItem>>
    fun observeByKeyOrCategory(key: String): Flow<List<MediaItem>>
    fun observeDocuments(): Flow<List<MediaItem>>
    fun observeCities(): Flow<List<String>>
    fun observeByCity(city: String): Flow<List<MediaItem>>
    fun observeFamilyBuckets(): Flow<List<CategoryBucket>>
    fun observeKeyBuckets(): Flow<List<CategoryBucket>>
    fun observeGroupBuckets(): Flow<List<CategoryBucket>>
    fun observePeopleGroupLabels(): Flow<List<String>>
    fun observeByPeopleGroup(label: String): Flow<List<MediaItem>>
    fun observeDuplicateGroups(): Flow<List<DuplicateGroup>>
    fun observeDuplicatesMedia(): Flow<List<MediaItem>>
    suspend fun search(query: String, filters: SearchFilters = SearchFilters()): SearchResult
    suspend fun renamePerson(clusterId: Long, name: String)
    suspend fun checkPersonNameExists(name: String, excludeClusterId: Long): FaceCluster?
    suspend fun mergePersonClusters(loserClusterId: Long, winnerClusterId: Long)
    suspend fun dismissCluster(clusterId: Long)
    suspend fun skipCluster(clusterId: Long)
    suspend fun updatePeopleGroupLabel(mediaId: Long, label: String?)
    suspend fun addTag(mediaId: Long, tagName: String)
    suspend fun removeTag(mediaId: Long, tagName: String)
    suspend fun startIndexing(force: Boolean = false)
    suspend fun reclassify()
    suspend fun refreshScan()
}
