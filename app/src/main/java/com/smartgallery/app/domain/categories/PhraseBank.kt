package com.smartgallery.app.domain.categories

import android.content.Context
import android.util.Log
import com.smartgallery.app.core.ai.MobileClipEmbedder
import com.smartgallery.app.core.database.util.VectorMath
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class PhraseBank {
    private val context: Context?
    private val embedder: MobileClipEmbedder?
    private var prototypes: Map<String, FloatArray> = emptyMap()
    private val json = Json { ignoreUnknownKeys = true }

    @Inject
    constructor(
        @ApplicationContext context: Context,
        embedder: MobileClipEmbedder
    ) {
        this.context = context
        this.embedder = embedder
    }

    constructor() {
        this.context = null
        this.embedder = null
    }

    constructor(prototypes: Map<String, FloatArray>) {
        this.context = null
        this.embedder = null
        this.prototypes = prototypes
    }

    suspend fun initialize() = withContext(Dispatchers.Default) {
        val ctx = context ?: return@withContext
        val embEngine = embedder ?: return@withContext
        val cacheFile = File(ctx.filesDir, "object_prototypes.bin")
        val jsonAsset = "taxonomy/object_phrases.json"
        
        try {
            val assetBytes = ctx.assets.open(jsonAsset).use { it.readBytes() }
            val currentHash = computeHash(assetBytes) xor (0x4F50454E434C4950L xor PROTO_CACHE_VERSION.toLong())
            val jsonMap: Map<String, List<String>> = json.decodeFromString(assetBytes.decodeToString())
            
            if (cacheFile.exists()) {
                val cached = loadFromCache(cacheFile, currentHash)
                if (cached != null && cached.keys == jsonMap.keys) {
                    prototypes = cached
                    Log.d(TAG, "Loaded ${prototypes.size} phrase prototypes from cache (v$PROTO_CACHE_VERSION).")
                    runAlignmentProbe(embEngine)
                    return@withContext
                } else {
                    cacheFile.delete()
                }
            }
            
            Log.d(TAG, "Embedding ${jsonMap.size} canonical phrase prototypes with MobileCLIP...")
            var count = 0
            val computed = mutableMapOf<String, FloatArray>()
            jsonMap.forEach { (key, _) ->
                val cleanKey = key.replace("_", " ")
                val canonicalPrompt = when (key) {
                    "chat_screenshot" -> "a screenshot of a chat message"
                    "screenshot" -> "a screenshot of a mobile phone screen"
                    "exam_paper" -> "a photo of an exam paper"
                    "bank_transfer" -> "a bank transfer receipt"
                    "id_card" -> "a photo of an identity card"
                    "selfie" -> "a selfie photo of a person"
                    "portrait" -> "a portrait photo of a person"
                    "meme" -> "a funny internet meme image"
                    else -> "a photo of a $cleanKey"
                }
                val emb = embEngine.embedText(canonicalPrompt)
                computed[key] = emb
                count++
                if (count % 25 == 0) Log.d(TAG, "Embedded $count/${jsonMap.size} concepts...")
            }
            prototypes = computed
            saveToCache(cacheFile, currentHash, prototypes)
            Log.d(TAG, "PhraseBank initialization complete (${prototypes.size} concepts).")
            runAlignmentProbe(embEngine)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize PhraseBank", e)
        }
    }

    private fun runAlignmentProbe(embEngine: MobileClipEmbedder) {
        try {
            val textCat = embEngine.embedText("a photo of a cat")
            val textCake = embEngine.embedText("a photo of a cake")
            val textDog = embEngine.embedText("a photo of a dog")
            val normCat = VectorMath.norm(textCat)
            val normCake = VectorMath.norm(textCake)
            val cosCatCake = VectorMath.cosineSimilarity(textCat, textCake)
            val cosCatDog = VectorMath.cosineSimilarity(textCat, textDog)
            val protoCatCos = prototypes["cat"]?.let { VectorMath.cosineSimilarity(textCat, it) } ?: 0f

            Log.i(TAG, "CLIP Alignment Probe: ||textCat||=$normCat, ||textCake||=$normCake, " +
                    "cos(textCat, textCake)=$cosCatCake, cos(textCat, textDog)=$cosCatDog, " +
                    "cos(textCat, proto[cat])=$protoCatCos, " +
                    "first8 dims cat=[${textCat.take(8).joinToString { "%.3f".format(it) }}]")
        } catch (e: Exception) {
            Log.w(TAG, "Failed alignment probe", e)
        }
    }

    open fun getPrototypes(): Map<String, FloatArray> = prototypes

    private fun computeHash(bytes: ByteArray): Long {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest(bytes)
        return ByteBuffer.wrap(digest).order(ByteOrder.LITTLE_ENDIAN).long
    }

    private fun loadFromCache(file: File, expectedHash: Long): Map<String, FloatArray>? {
        try {
            val bytes = file.readBytes()
            if (bytes.size < 12) return null
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val storedHash = buffer.getLong()
            if (storedHash != expectedHash) {
                Log.d(TAG, "Phrase prototype cache invalidated by hash change.")
                return null
            }
            val count = buffer.getInt()
            val map = mutableMapOf<String, FloatArray>()
            repeat(count) {
                val keyLen = buffer.getInt()
                val keyBytes = ByteArray(keyLen)
                buffer.get(keyBytes)
                val key = String(keyBytes)
                val embedding = FloatArray(VectorMath.EMBEDDING_DIM) { buffer.getFloat() }
                map[key] = embedding
            }
            return map
        } catch (e: Exception) {
            Log.w(TAG, "Error reading phrase prototype cache", e)
            return null
        }
    }

    private fun saveToCache(file: File, hash: Long, data: Map<String, FloatArray>) {
        try {
            file.parentFile?.mkdirs()
            val totalBytes = 8 + 4 + data.entries.sumOf { (key, _) ->
                4 + key.toByteArray().size + VectorMath.EMBEDDING_DIM * 4
            }
            val buffer = ByteBuffer.allocate(totalBytes).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putLong(hash)
            buffer.putInt(data.size)
            data.forEach { (key, emb) ->
                val keyBytes = key.toByteArray()
                buffer.putInt(keyBytes.size)
                buffer.put(keyBytes)
                emb.forEach { buffer.putFloat(it) }
            }
            file.writeBytes(buffer.array())
        } catch (e: Exception) {
            Log.w(TAG, "Error saving phrase prototype cache", e)
        }
    }

    companion object {
        private const val TAG = "PhraseBank"
        const val PROTO_CACHE_VERSION = 2
    }
}
