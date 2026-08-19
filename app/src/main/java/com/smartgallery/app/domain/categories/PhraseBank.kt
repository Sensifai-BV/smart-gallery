package com.smartgallery.app.domain.categories

import android.content.Context
import android.util.Log
import com.smartgallery.app.core.ai.MobileClipEmbedder
import com.smartgallery.app.core.database.util.VectorMath
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PhraseBank @Inject constructor(
    @ApplicationContext private val context: Context,
    private val embedder: MobileClipEmbedder
) {
    private var prototypes: Map<String, List<FloatArray>> = emptyMap()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun initialize() = withContext(Dispatchers.Default) {
        val cacheFile = File(context.filesDir, "taxonomy/phrase_prototypes.bin")
        val jsonAsset = "taxonomy/object_phrases.json"
        
        try {
            val assetStream = context.assets.open(jsonAsset)
            val jsonMap: Map<String, List<String>> = json.decodeFromStream(assetStream)
            
            if (cacheFile.exists()) {
                prototypes = loadFromCache(cacheFile)
                if (prototypes.keys == jsonMap.keys) {
                    return@withContext
                }
            }
            
            Log.d(TAG, "Embedding ${jsonMap.size} phrase prototypes...")
            var count = 0
            prototypes = jsonMap.mapValues { (_, phrases) ->
                val embs = phrases.map { embedder.embedText(it) }
                count++
                if (count % 5 == 0) Log.d(TAG, "Embedded $count/${jsonMap.size} concepts...")
                embs
            }
            saveToCache(cacheFile, prototypes)
            Log.d(TAG, "PhraseBank initialization complete.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize PhraseBank", e)
        }
    }

    fun getPrototypes(): Map<String, List<FloatArray>> = prototypes

    private fun loadFromCache(file: File): Map<String, List<FloatArray>> {
        val bytes = file.readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = buffer.getInt()
        val map = mutableMapOf<String, List<FloatArray>>()
        repeat(count) {
            val keyLen = buffer.getInt()
            val keyBytes = ByteArray(keyLen)
            buffer.get(keyBytes)
            val key = String(keyBytes)
            val phraseCount = buffer.getInt()
            val embeddings = List(phraseCount) {
                FloatArray(VectorMath.EMBEDDING_DIM) { buffer.getFloat() }
            }
            map[key] = embeddings
        }
        return map
    }

    private fun saveToCache(file: File, data: Map<String, List<FloatArray>>) {
        file.parentFile?.mkdirs()
        val totalBytes = 4 + data.entries.sumOf { (key, list) ->
            4 + key.toByteArray().size + 4 + list.size * VectorMath.EMBEDDING_DIM * 4
        }
        val buffer = ByteBuffer.allocate(totalBytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(data.size)
        data.forEach { (key, list) ->
            val keyBytes = key.toByteArray()
            buffer.putInt(keyBytes.size)
            buffer.put(keyBytes)
            buffer.putInt(list.size)
            list.forEach { emb ->
                emb.forEach { buffer.putFloat(it) }
            }
        }
        file.writeBytes(buffer.array())
    }

    companion object {
        private const val TAG = "PhraseBank"
    }
}
