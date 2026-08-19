package com.smartgallery.app.data.repository

import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.SearchFilters
import com.smartgallery.app.core.model.SearchResult
import com.smartgallery.app.core.model.TimelineEvent
import kotlinx.coroutines.flow.Flow
import androidx.paging.PagingData

interface MediaRepository {
    fun observeMedia(): Flow<List<MediaItem>>
    fun observePagedMedia(): Flow<PagingData<MediaItem>>
    fun observeMedia(id: Long): Flow<MediaItem?>
    fun observeIndexingProgress(): Flow<IndexingProgress>
    fun observeUnanalyzedCount(): Flow<Int>
    fun observeFaceClusters(): Flow<List<FaceCluster>>
    fun observeMediaForCluster(clusterId: Long): Flow<List<MediaItem>>
    fun observeByCategory(category: String): Flow<List<MediaItem>>
    fun observeDocuments(): Flow<List<MediaItem>>
    fun observeCities(): Flow<List<String>>
    fun observeByCity(city: String): Flow<List<MediaItem>>
    fun observeCategoryBuckets(): Flow<List<CategoryBucket>>
    fun observeEvents(): Flow<List<TimelineEvent>>
    suspend fun search(query: String, filters: SearchFilters = SearchFilters()): SearchResult
    suspend fun renamePerson(clusterId: Long, name: String)
    suspend fun startIndexing(force: Boolean = false)
    suspend fun refreshScan()
}
