package com.smartgallery.app.domain.search

import com.smartgallery.app.core.ai.MobileClipEmbedder
import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.core.database.entity.MediaEntity
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.core.model.SearchFilters
import com.smartgallery.app.core.model.SearchResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

@Singleton
class HybridSearchEngine @Inject constructor(
    private val dao: MediaDao,
    private val embedder: MobileClipEmbedder,
    private val parser: QueryParser
) {

    suspend fun search(rawQuery: String, filters: SearchFilters = SearchFilters(), limit: Int = 200): SearchResult {
        val started = System.currentTimeMillis()
        val parsed = parser.parse(rawQuery, filters)
        val merged = parsed.filters
        val residual = parsed.residualText

        val prefiltered = dao.prefilter(
            fromMs = merged.fromEpochMs,
            toMs = merged.toEpochMs,
            city = merged.city,
            country = merged.country,
            kind = merged.kind?.name,
            category = merged.category,
            documentsOnly = if (merged.documentsOnly) 1 else 0,
            peopleOnly = if (merged.peopleOnly) 1 else 0,
            limit = 4000
        )

        if (residual.isBlank()) {
            val items = prefiltered.take(limit).map(MediaMappers::toDomain)
            return SearchResult(items = items, query = rawQuery, tookMs = System.currentTimeMillis() - started)
        }

        val ftsQuery = toFtsMatch(residual)
        val ftsHits = try {
            dao.searchFts(ftsQuery, 500)
        } catch (_: Exception) {
            emptyList()
        }
        val ftsAllowed = if (prefiltered.isEmpty()) {
            ftsHits
        } else {
            val allowed = prefiltered.map { it.id }.toHashSet()
            ftsHits.filter { it.id in allowed }
        }

        val queryVector = embedder.embedText(residual)
        val vectorPool = if (prefiltered.isNotEmpty()) {
            prefiltered.filter { it.embedding != null }
        } else {
            dao.getIndexedWithEmbeddings(merged.fromEpochMs, merged.toEpochMs, merged.city, merged.country)
        }
        
        // 1. Person name boost (Exact match with user-named cluster)
        val clusters = dao.getClusters()
        val matchingCluster = clusters.find { 
            !it.displayName.isNullOrBlank() && 
            (rawQuery.contains(it.displayName, ignoreCase = true) || residual.contains(it.displayName, ignoreCase = true))
        }
        val personBoostIds = if (matchingCluster != null) {
            val obs = dao.getObservationsForCluster(matchingCluster.id)
            obs.map { it.mediaId }.toSet()
        } else emptySet()

        // 2. People group label boost (e.g. "family", "friends", custom group name)
        val groupLabels = dao.observePeopleGroupLabels()
        val groupBoostIds = HashSet<Long>()
        val allMedia = if (personBoostIds.isNotEmpty()) prefiltered else dao.getByStatuses(listOf(ProcessingStatus.INDEXED), 2000)
        allMedia.forEach { entity ->
            val grp = entity.peopleGroupLabel
            if (!grp.isNullOrBlank() && (rawQuery.contains(grp, ignoreCase = true) || residual.contains(grp, ignoreCase = true))) {
                groupBoostIds.add(entity.id)
            }
        }

        // 3. Primary key & alias boost
        val boostedPool = if (parsed.boostKeys.isNotEmpty() || personBoostIds.isNotEmpty() || groupBoostIds.isNotEmpty()) {
            vectorPool.sortedByDescending { entity ->
                var score = 0f
                if (entity.id in personBoostIds) score += 2.0f
                if (entity.id in groupBoostIds) score += 1.5f
                if (entity.primaryKey in parsed.boostKeys) score += 1.0f
                score
            }
        } else {
            vectorPool
        }

        val vectorRanked = rankVectors(queryVector, boostedPool)

        val ftsRanks = ftsAllowed.mapIndexed { index, entity -> entity.id to (index + 1) }.toMap()
        val vectorRanks = vectorRanked.mapIndexed { index, pair -> pair.first to (index + 1) }.toMap()
        
        val boostRanks = mutableMapOf<Long, Int>()
        var boostIdx = 1
        personBoostIds.forEach { id -> boostRanks[id] = boostIdx++ }
        groupBoostIds.forEach { id -> if (!boostRanks.containsKey(id)) boostRanks[id] = boostIdx++ }
        if (parsed.boostKeys.isNotEmpty()) {
            vectorPool.filter { it.primaryKey in parsed.boostKeys }.forEach { entity ->
                if (!boostRanks.containsKey(entity.id)) boostRanks[entity.id] = boostIdx++
            }
        }

        val fused = VectorMath.reciprocalRankFusion(
            if (boostRanks.isNotEmpty()) listOf(ftsRanks, vectorRanks, boostRanks) else listOf(ftsRanks, vectorRanks),
            k = 60
        )
        val orderedIds = fused.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .ifEmpty { vectorRanked.map { it.first } + ftsAllowed.map { it.id } }
            .distinct()
            .take(limit)

        val byId = (prefiltered + ftsHits + vectorPool).associateBy { it.id }
        val items = orderedIds.mapNotNull { id -> byId[id]?.let(MediaMappers::toDomain) }
        return SearchResult(items = items, query = rawQuery, tookMs = System.currentTimeMillis() - started)
    }

    private fun rankVectors(query: FloatArray, pool: List<MediaEntity>): List<Pair<Long, Float>> {
        val scored = ArrayList<Pair<Long, Float>>(pool.size)
        for (entity in pool) {
            val vector = VectorMath.bytesToFloatArray(entity.embedding) ?: continue
            val score = VectorMath.cosineSimilarity(query, vector)
            if (score >= MIN_VECTOR_SCORE) {
                scored += entity.id to score
            }
        }
        scored.sortByDescending { it.second }
        return scored.take(max(80, pool.size / 20))
    }

    private fun toFtsMatch(text: String): String {
        val tokens = text.split(Regex("\\s+")).filter { it.length >= 2 }.map { token ->
            val sanitized = token.replace(Regex("[^\\p{L}\\p{N}]"), "")
            if (sanitized.isEmpty()) null else "$sanitized*"
        }.filterNotNull()
        return if (tokens.isEmpty()) text.replace("\"", "") else tokens.joinToString(" OR ")
    }

    companion object {
        private const val MIN_VECTOR_SCORE = 0.08f
    }
}
