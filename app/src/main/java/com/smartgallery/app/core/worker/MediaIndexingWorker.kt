package com.smartgallery.app.core.worker

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.smartgallery.app.R
import com.smartgallery.app.core.ai.FaceCrop
import com.smartgallery.app.core.ai.FaceRecognitionEngine
import com.smartgallery.app.core.ai.ImagePreprocessor
import com.smartgallery.app.core.ai.MediaTaxonomyEngine
import com.smartgallery.app.core.ai.MobileClipEmbedder
import com.smartgallery.app.core.ai.OcrEngine
import com.smartgallery.app.core.ai.ThermalBatteryMonitor
import com.smartgallery.app.core.ai.YoloObjectDetector
import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.core.database.entity.FaceClusterEntity
import com.smartgallery.app.core.database.entity.FaceObservationEntity
import com.smartgallery.app.core.database.entity.IndexingStateEntity
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.mediastore.MediaStoreScanner
import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltWorker
class MediaIndexingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val dao: MediaDao,
    private val scanner: MediaStoreScanner,
    private val preprocessor: ImagePreprocessor,
    private val embedder: MobileClipEmbedder,
    private val detector: YoloObjectDetector,
    private val faces: FaceRecognitionEngine,
    private val ocr: OcrEngine,
    private val thermal: ThermalBatteryMonitor,
    private val taxonomyEngine: MediaTaxonomyEngine
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
        try {
            try {
                setForeground(createForeground(0, 0))
            } catch (error: Exception) {
                Log.w(TAG, "Foreground service unavailable", error)
            }
            
            // Warm up AI engines on background thread to trigger lazy loading
            warmUpEngines()
            
            ingestMediaStore()
            processPending()
            persistProgress(isRunning = false)
            Result.success(workDataOf(KEY_UNLOCKED to true))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            persistProgress(isRunning = false)
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Indexing failed", error)
            persistProgress(isRunning = false)
            Result.retry()
        }
    }

    private fun warmUpEngines() {
        Log.d(TAG, "Warming up AI engines...")
        try {
            // Access lazy properties to trigger loading and copying to persistent storage
            embedder.isOnnxImageReady
            embedder.isOnnxTextReady
            detector.isOnnxReady
            faces.isOnnxReady
            Log.d(TAG, "AI engines warmed up.")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to warm up some engines", e)
        }
    }

    private suspend fun ingestMediaStore() {
        val scanned = scanner.scanAll()
        val existing = dao.getAllMediaStoreIds().toHashSet()
        val fresh = scanned.filter { it.mediaStoreId !in existing }.map { scanner.toPendingEntity(it) }
        if (fresh.isNotEmpty()) {
            fresh.chunked(200).forEach { chunk -> dao.insertAll(chunk) }
        }
        if (scanned.isNotEmpty() && existing.isNotEmpty()) {
            dao.deleteMissing(scanned.map { it.mediaStoreId })
        }
        persistProgress(isRunning = true)
    }

    private suspend fun processPending() {
        while (true) {
            val resources = thermal.current()
            if (resources.shouldPause) {
                persistProgress(
                    isRunning = true,
                    thermal = resources.isThermalHigh,
                    battery = resources.isBatteryLow,
                    storage = resources.isStorageLow
                )
                thermal.awaitReady()
            }
            val pending = dao.getByStatus(ProcessingStatus.PENDING, 1)
            if (pending.isEmpty()) break
            
            processOne(pending.first().id)
            
            persistProgress(isRunning = true)
            val indexed = dao.countByStatus(ProcessingStatus.INDEXED)
            if (indexed >= IndexingProgress.UNLOCK_THRESHOLD) {
                markUnlocked()
            }
        }
        markUnlocked()
    }

    private suspend fun processOne(id: Long) {
        val entity = dao.getById(id) ?: return
        dao.updateStatus(id, ProcessingStatus.ANALYZING)
        try {
            val uri = Uri.parse(entity.uriString)
            val categories = mutableSetOf<String>()
            var finalEmbedding: FloatArray? = null
            var ocrText = ""
            var failureReason: String? = null
            var finalObjects = emptyList<DetectedObject>()
            var finalFaces = emptyList<DetectedFace>()
            var observations = emptyList<FaceObservationEntity>()

            if (entity.kind == MediaKind.VIDEO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(applicationContext, uri)
                    val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    val durationMs = durationStr?.toLongOrNull() ?: 0L
                    
                    val t1 = 0L
                    val t2 = (durationMs / 2) * 1000L
                    
                    val frames = mutableListOf<Bitmap>()
                    val times = listOf(t1, t2)
                    
                    for (time in times) {
                        val frame = if (Build.VERSION.SDK_INT >= 27) {
                            retriever.getScaledFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1024, 1024)
                        } else {
                            retriever.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                                if (raw.width > 1280 || raw.height > 1280) {
                                    val scale = 1024f / maxOf(raw.width, raw.height)
                                    val scaled = Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true)
                                    if (scaled !== raw) raw.recycle()
                                    scaled
                                } else raw
                            }
                        }
                        if (frame != null) frames.add(frame)
                    }

                    if (frames.isNotEmpty()) {
                        val embeddings = mutableListOf<FloatArray>()
                        val frameObjects = mutableListOf<DetectedObject>()
                        val frameFaces = mutableListOf<FaceCrop>()
                        
                        frames.forEach { frame ->
                            // Ensure it's a software bitmap for inference
                            val software = preprocessor.softwareCopy(frame)
                            
                            val emb = embedder.embedImage(software)
                            embeddings.add(emb)
                            categories.addAll(taxonomyEngine.classify(emb))
                            
                            frameObjects.addAll(detector.detect(software))
                            val ocrRes = ocr.recognize(software)
                            if (ocrRes.text.length > ocrText.length) ocrText = ocrRes.text
                            frameFaces.addAll(faces.analyze(software))
                            
                            if (software !== frame) software.recycle()
                            frame.recycle()
                        }

                        if (embeddings.isNotEmpty()) {
                            val avgEmb = FloatArray(VectorMath.EMBEDDING_DIM)
                            embeddings.forEach { emb ->
                                for (i in emb.indices) avgEmb[i] += emb[i]
                            }
                            finalEmbedding = VectorMath.l2NormalizeInPlace(avgEmb)
                        }
                        
                        finalObjects = frameObjects.groupBy { it.label }
                            .map { (_, list) -> list.maxBy { it.confidence } }
                        
                        val faceResults = processFaces(entity.id, entity.uriString, frameFaces)
                        finalFaces = faceResults.first
                        observations = faceResults.second
                        
                        categories.add("videos")
                    } else {
                        failureReason = "extract_frame_failed"
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Video processing failed for $id", e)
                    failureReason = "video_processing_failed"
                } finally {
                    try { retriever.release() } catch (_: Exception) {}
                }
            } else {
                val bitmap = preprocessor.decodeBounded(applicationContext.contentResolver, uri, maxEdge = 1024)
                if (bitmap != null) {
                    val emb = embedder.embedImage(bitmap)
                    finalEmbedding = emb
                    categories.addAll(taxonomyEngine.classify(emb))
                    val ocrRes = ocr.recognize(bitmap)
                    ocrText = ocrRes.text
                    finalObjects = detector.detect(bitmap)
                    val faceCrops = faces.analyze(bitmap)
                    val faceResults = processFaces(entity.id, entity.uriString, faceCrops)
                    finalFaces = faceResults.first
                    observations = faceResults.second
                    
                    // Screenshot heuristics
                    if (entity.uriString.contains("Screenshots", ignoreCase = true) || 
                        entity.uriString.contains("Screen records", ignoreCase = true)) {
                        categories.add("screenshots")
                    }
                    
                    bitmap.recycle()
                } else {
                    failureReason = "decode_failed"
                }
            }

            if (failureReason == null && finalEmbedding != null) {
                applyOcrHeuristics(ocrText, categories)
                
                if (finalFaces.isNotEmpty()) categories.add("people")

                val tags = (finalObjects.map { it.label } + categories).distinct()
                val exif = scanner.readExif(uri)
                
                dao.updateInference(
                    id = id,
                    status = ProcessingStatus.INDEXED,
                    categoriesJson = MediaMappers.encodeStringList(categories.toList()),
                    tagsJson = MediaMappers.encodeStringList(tags),
                    detectedLabelsJson = MediaMappers.encodeObjects(finalObjects),
                    facesJson = MediaMappers.encodeFaces(finalFaces),
                    ocrText = ocrText,
                    embedding = VectorMath.floatArrayToBytes(finalEmbedding),
                    failureReason = null,
                    indexedAt = System.currentTimeMillis(),
                    city = exif.city ?: entity.city,
                    country = exif.country ?: entity.country,
                    cameraMake = exif.cameraMake ?: entity.cameraMake,
                    cameraModel = exif.cameraModel ?: entity.cameraModel,
                    iso = exif.iso ?: entity.iso,
                    shutterSpeed = exif.shutterSpeed ?: entity.shutterSpeed,
                    aperture = exif.aperture ?: entity.aperture,
                    focalLength = exif.focalLength ?: entity.focalLength,
                    latitude = exif.gps?.latitude ?: entity.latitude,
                    longitude = exif.gps?.longitude ?: entity.longitude
                )
                dao.replaceObservations(entity.id, observations)
            } else {
                dao.updateInference(
                    id = id,
                    status = ProcessingStatus.FAILED,
                    categoriesJson = entity.categoriesJson,
                    tagsJson = entity.tagsJson,
                    detectedLabelsJson = entity.detectedLabelsJson,
                    facesJson = entity.facesJson,
                    ocrText = entity.ocrText,
                    embedding = null,
                    failureReason = failureReason ?: "unknown_error",
                    indexedAt = System.currentTimeMillis(),
                    city = entity.city,
                    country = entity.country,
                    cameraMake = entity.cameraMake,
                    cameraModel = entity.cameraModel,
                    iso = entity.iso,
                    shutterSpeed = entity.shutterSpeed,
                    aperture = entity.aperture,
                    focalLength = entity.focalLength,
                    latitude = entity.latitude,
                    longitude = entity.longitude
                )
            }
        } catch (error: Exception) {
            Log.w(TAG, "Failed to index media $id", error)
            dao.updateStatus(id, ProcessingStatus.FAILED)
        }
    }

    private fun applyOcrHeuristics(text: String, categories: MutableSet<String>) {
        if (text.isBlank()) return
        val lower = text.lowercase()
        val docPatterns = listOf("contract", "invoice", "receipt", "total", "tax", "billing", "statement", "report")
        if (docPatterns.any { lower.contains(it) }) {
            categories.add("documents")
            if (lower.contains("receipt") || lower.contains("total")) categories.add("receipts")
        }
        val chatPatterns = listOf("delivered", "read", "type a message", "online", "last seen")
        if (chatPatterns.any { lower.contains(it) }) {
            categories.add("chats")
            categories.add("screenshots")
        }
        if (text.length > 30 && categories.contains("screenshots") && !categories.contains("documents")) {
            categories.add("memes")
        }
    }

    private suspend fun processFaces(
        mediaId: Long,
        uriString: String,
        crops: List<FaceCrop>
    ): Pair<List<DetectedFace>, List<FaceObservationEntity>> {
        if (crops.isEmpty()) return Pair(emptyList(), emptyList())
        val existingClusters = dao.getClusters().mapNotNull { cluster ->
            val centroid = VectorMath.bytesToFloatArray(cluster.centroid) ?: return@mapNotNull null
            cluster.id to centroid
        }
        val assignedIds = faces.assignClusters(crops.map { it.embedding }, existingClusters)
        val resolvedFaces = ArrayList<DetectedFace>(crops.size)
        val observations = ArrayList<FaceObservationEntity>(crops.size)
        for (index in crops.indices) {
            val crop = crops[index]
            var clusterId = assignedIds[index]
            if (clusterId == null) {
                clusterId = dao.insertCluster(
                    FaceClusterEntity(
                        displayName = null,
                        coverUriString = uriString,
                        memberCount = 1,
                        centroid = VectorMath.floatArrayToBytes(crop.embedding),
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
            } else {
                val existing = dao.getCluster(clusterId)
                if (existing != null) {
                    val old = VectorMath.bytesToFloatArray(existing.centroid)
                    val merged = if (old == null) {
                        crop.embedding
                    } else {
                        val mixed = FloatArray(crop.embedding.size) { i ->
                            (old.getOrElse(i) { 0f } * existing.memberCount + crop.embedding[i]) /
                                (existing.memberCount + 1)
                        }
                        VectorMath.l2NormalizeInPlace(mixed)
                    }
                    dao.updateCluster(
                        existing.copy(
                            memberCount = existing.memberCount + 1,
                            coverUriString = existing.coverUriString ?: uriString,
                            centroid = VectorMath.floatArrayToBytes(merged),
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
            }
            val named = dao.getCluster(clusterId)?.displayName
            resolvedFaces += crop.face.copy(clusterId = clusterId, displayName = named)
            observations += FaceObservationEntity(
                mediaId = mediaId,
                clusterId = clusterId,
                confidence = crop.face.confidence,
                left = crop.face.left,
                top = crop.face.top,
                right = crop.face.right,
                bottom = crop.face.bottom,
                embedding = VectorMath.floatArrayToBytes(crop.embedding)
            )
        }
        return Pair(resolvedFaces, observations)
    }

    private suspend fun persistProgress(
        isRunning: Boolean,
        thermal: Boolean = false,
        battery: Boolean = false,
        storage: Boolean = false
    ) {
        val total = dao.countAll()
        val indexed = dao.countByStatus(ProcessingStatus.INDEXED)
        val previous = dao.getIndexingState()
        val unlocked = (previous?.unlocked == true) || indexed >= IndexingProgress.UNLOCK_THRESHOLD
        dao.upsertIndexingState(
            IndexingStateEntity(
                id = 1,
                processed = indexed,
                total = total,
                unlocked = unlocked,
                isRunning = isRunning,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
        setProgress(
            workDataOf(
                KEY_PROCESSED to indexed,
                KEY_TOTAL to total,
                KEY_UNLOCKED to unlocked,
                KEY_THERMAL to thermal,
                KEY_BATTERY to battery,
                KEY_STORAGE to storage
            )
        )
        try {
            setForeground(createForeground(indexed, total))
        } catch (_: Exception) {
        }
    }

    private suspend fun markUnlocked() {
        val total = dao.countAll()
        val indexed = dao.countByStatus(ProcessingStatus.INDEXED)
        dao.upsertIndexingState(
            IndexingStateEntity(
                id = 1,
                processed = indexed,
                total = total,
                unlocked = true,
                isRunning = indexed < total,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private fun createForeground(processed: Int, total: Int): ForegroundInfo {
        val channelId = "smart_gallery_indexing"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE)
                as android.app.NotificationManager
            val channel = android.app.NotificationChannel(
                channelId,
                applicationContext.getString(R.string.indexing_title),
                android.app.NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        val percent = if (total <= 0) 0 else (processed * 100) / total
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle(applicationContext.getString(R.string.indexing_title))
            .setContentText(
                applicationContext.getString(R.string.indexing_progress, processed, total, percent)
            )
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, total == 0)
            .build()
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val TAG = "MediaIndexingWorker"
        const val UNIQUE_NAME = "smart-gallery-media-indexing"
        const val KEY_PROCESSED = "processed"
        const val KEY_TOTAL = "total"
        const val KEY_UNLOCKED = "unlocked"
        const val KEY_THERMAL = "thermal"
        const val KEY_BATTERY = "battery"
        const val KEY_STORAGE = "storage"
        const val NOTIFICATION_ID = 7101
    }
}
