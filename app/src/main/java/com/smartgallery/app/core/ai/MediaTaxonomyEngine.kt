package com.smartgallery.app.core.ai

import android.content.Context
import com.smartgallery.app.core.database.util.VectorMath
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class TaxonomyJson(
    val albums: List<AlbumSpec>
)

@Serializable
data class AlbumSpec(
    val key: String,
    val prompts: List<String>
)

@Singleton
class MediaTaxonomyEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val embedder: MobileClipEmbedder
) {
    private val json = Json { ignoreUnknownKeys = true }
    private var prototypes: Map<String, FloatArray>? = null

    fun getPrototypes(): Map<String, FloatArray> {
        return prototypes ?: loadPrototypes().also { prototypes = it }
    }

    private fun loadPrototypes(): Map<String, FloatArray> {
        return try {
            val inputStream: InputStream = context.assets.open("taxonomy/album_tags.json")
            val content = inputStream.bufferedReader().use { it.readText() }
            val taxonomy = json.decodeFromString<TaxonomyJson>(content)
            
            taxonomy.albums.associate { album ->
                val promptEmbeddings = album.prompts.map { embedder.embedText(it) }
                val avg = FloatArray(VectorMath.EMBEDDING_DIM)
                if (promptEmbeddings.isNotEmpty()) {
                    for (emb in promptEmbeddings) {
                        for (i in emb.indices) {
                            avg[i] += emb[i]
                        }
                    }
                    album.key to VectorMath.l2NormalizeInPlace(avg)
                } else {
                    album.key to FloatArray(VectorMath.EMBEDDING_DIM)
                }
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun classify(embedding: FloatArray, threshold: Float = 0.15f): List<String> {
        val protos = getPrototypes()
        val results = protos.map { (key, proto) ->
            key to VectorMath.cosineSimilarity(embedding, proto)
        }.filter { it.second >= threshold }
            .sortedByDescending { it.second }
        
        return results.map { it.first }
    }
}
