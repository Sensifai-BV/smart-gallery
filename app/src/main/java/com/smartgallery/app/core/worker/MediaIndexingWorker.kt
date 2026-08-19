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
import com.smartgallery.app.core.ai.MobileClipEmbedder
import com.smartgallery.app.core.ai.OcrEngine
import com.smartgallery.app.core.ai.ThermalBatteryMonitor
import com.smartgallery.app.core.ai.YoloObjectDetector
import com.smartgallery.app.domain.categories.MediaObjectIndexer
import com.smartgallery.app.domain.categories.PhraseBank
import com.smartgallery.app.domain.categories.TaxonomySignals
import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.core.database.entity.FaceClusterEntity
import com.smartgallery.app.core.database.entity.FaceObservationEntity
import com.smartgallery.app.core.database.entity.IndexingStateEntity
import com.smartgallery.app.core.database.entity.ObjectEntity
import com.smartgallery.app.core.database.entity.TagEntity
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
    private val phraseBank: PhraseBank,
    private val indexer: MediaObjectIndexer
) : CoroutineWorker(appContext, params) {

    private var lastUpdateMs = 0L
    private val UPDATE_INTERVAL_MS = 1000L // Throttle notifications to 1Hz

    override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
        try {
            try {
                setForeground(createForeground(0, 0))
            } catch (error: Exception) {
                Log.w(TAG, "Foreground service unavailable", error)
            }
            
            // Warm up AI engines on background thread to trigger lazy loading
            warmUpEngines()
            phraseBank.initialize()
            
            if (inputData.getBoolean(KEY_RECLASSIFY, false)) {
                processReclassify()
            } else {
                ingestMediaStore()
                processPending()
            }
            persistProgress(isRunning = false, force = true)
            Result.success(workDataOf(KEY_UNLOCKED to true))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            persistProgress(isRunning = false, force = true)
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Indexing failed", error)
            persistProgress(isRunning = false, force = true)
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
        persistProgress(isRunning = true, force = true)
    }

    private suspend fun processPending() {
        var processedCount = 0
        var lastProgressTime = System.currentTimeMillis()
        while (true) {
            val resources = thermal.current()
            if (resources.shouldPause) {
                persistProgress(
                    isRunning = true,
                    thermal = resources.isThermalHigh,
                    battery = resources.isBatteryLow,
                    storage = resources.isStorageLow,
                    force = true
                )
                thermal.awaitReady()
            }
            val pending = dao.getByStatus(ProcessingStatus.PENDING, 1)
            if (pending.isEmpty()) break
            
            processOne(pending.first().id)
            processedCount++
            
            val now = System.currentTimeMillis()
            if (processedCount % 10 == 0 || (now - lastProgressTime) >= 1000L) {
                persistProgress(isRunning = true, force = true)
                lastProgressTime = now
            }
            val indexed = dao.countByStatus(ProcessingStatus.INDEXED)
            if (indexed >= IndexingProgress.UNLOCK_THRESHOLD) {
                markUnlocked()
            }
        }
        persistProgress(isRunning = false, force = true)
        markUnlocked()
    }

    private suspend fun processReclassify() {
        val indexed = dao.getAllWithEmbeddings()
        for (i in indexed.indices) {
            val entity = indexed[i]
            val resources = thermal.current()
            if (resources.shouldPause) {
                persistProgress(isRunning = true, thermal = resources.isThermalHigh, force = true)
                thermal.awaitReady()
            }

            val embedding = VectorMath.bytesToFloatArray(entity.embedding) ?: continue
            val uri = Uri.parse(entity.uriString)
            val objects = dao.getObjectsForMedia(entity.id).map { 
                com.smartgallery.app.core.model.DetectedObject(it.label, it.confidence, it.xMin, it.yMin, it.xMax, it.yMax)
            }
            val existingObservations = dao.getObservationsForMedia(entity.id)
            val faceModels = existingObservations.map { 
                com.smartgallery.app.core.model.DetectedFace(it.clusterId, null, it.confidence, it.left, it.top, it.right, it.bottom)
            }

            val signals = TaxonomySignals(
                uri = uri,
                relativePath = entity.relativePath,
                mime = entity.mimeType,
                kind = entity.kind.name,
                cameraMake = entity.cameraMake,
                cameraModel = entity.cameraModel,
                iso = entity.iso,
                aperture = entity.aperture,
                width = entity.width,
                height = entity.height,
                embedding = embedding,
                ocrText = entity.ocrText,
                yoloLabels = objects.map { it.label },
                faceCount = faceModels.size,
                isVideo = entity.kind == MediaKind.VIDEO
            )
            
            val taxonomy = indexer.index(signals, objects, faceModels)
            val staticCategories = taxonomy.staticAlbums

            dao.updateInference(
                id = entity.id,
                status = ProcessingStatus.INDEXED,
                primaryKey = taxonomy.primaryKey,
                primaryScore = taxonomy.primaryScore,
                staticCategoriesJson = MediaMappers.encodeStringList(staticCategories),
                usefulnessJson = MediaMappers.encodeUsefulness(taxonomy.usefulness),
                phash = entity.phash,
                qualityScore = entity.qualityScore,
                modelVersions = "v3",
                ocrText = entity.ocrText,
                embedding = entity.embedding,
                failureReason = null,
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

            // Update objects if they were filtered/changed by the new logic
            val objectEntities = taxonomy.filteredObjects.map { obj ->
                ObjectEntity(
                    assetId = entity.id,
                    label = obj.label,
                    confidence = obj.confidence,
                    xMin = obj.left,
                    yMin = obj.top,
                    xMax = obj.right,
                    yMax = obj.bottom,
                    area = (obj.right - obj.left) * (obj.bottom - obj.top),
                    source = "yolo"
                )
            }
            val tagEntities = taxonomy.tags.map { (tag, conf) ->
                TagEntity(assetId = entity.id, tagName = tag, confidence = conf, source = "clip")
            }
            val existingFaces = dao.getObservationsForMedia(entity.id)
            dao.replaceAuxiliaryData(entity.id, existingFaces, objectEntities, tagEntities)
            
            if (i % 10 == 0) {
                persistProgress(isRunning = true, force = true)
            }
        }
    }

    private suspend fun processOne(id: Long) {
        val entity = dao.getById(id) ?: return
        dao.updateStatus(id, ProcessingStatus.ANALYZING)
        try {
            val uri = Uri.parse(entity.uriString)
            var finalEmbedding: FloatArray? = null
            var secondEmbedding: FloatArray? = null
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
                            val software = preprocessor.softwareCopy(frame)
                            val emb = embedder.embedImage(software)
                            embeddings.add(emb)
                            frameObjects.addAll(detector.detect(software))
                            val ocrRes = ocr.recognize(software)
                            if (ocrRes.text.length > ocrText.length) ocrText = ocrRes.text
                            frameFaces.addAll(faces.analyze(software))
                            
                            if (software !== frame) software.recycle()
                            frame.recycle()
                        }

                        if (embeddings.isNotEmpty()) {
                            finalEmbedding = embeddings[0]
                            if (embeddings.size > 1) secondEmbedding = embeddings[1]
                        }
                        
                        finalObjects = frameObjects.groupBy { it.label }
                            .map { (_, list) -> list.maxBy { it.confidence } }
                        
                        val isScreenshot = scanner.isScreenshotPath(entity.relativePath)
                        val screenBoxes = finalObjects.filter { it.label in listOf("tv", "laptop", "cell phone") }
                        val faceResults = processFaces(entity.id, entity.uriString, frameFaces, screenBoxes, isScreenshot)
                        finalFaces = faceResults.first
                        observations = faceResults.second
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
                    finalEmbedding = embedder.embedImage(bitmap)
                    val ocrRes = ocr.recognize(bitmap)
                    ocrText = ocrRes.text
                    finalObjects = detector.detect(bitmap)
                    val faceCrops = faces.analyze(bitmap)
                    val isScreenshot = scanner.isScreenshotPath(entity.relativePath)
                    val screenBoxes = finalObjects.filter { it.label in listOf("tv", "laptop", "cell phone") }
                    val faceResults = processFaces(entity.id, entity.uriString, faceCrops, screenBoxes, isScreenshot)
                    finalFaces = faceResults.first
                    observations = faceResults.second
                    bitmap.recycle()
                } else {
                    failureReason = "decode_failed"
                }
            }

            if (failureReason == null && finalEmbedding != null) {
                val exif = scanner.readExif(uri)
                val signals = TaxonomySignals(
                    uri = uri,
                    relativePath = entity.relativePath,
                    mime = entity.mimeType,
                    kind = entity.kind.name,
                    cameraMake = exif.cameraMake ?: entity.cameraMake,
                    cameraModel = exif.cameraModel ?: entity.cameraModel,
                    iso = exif.iso ?: entity.iso,
                    aperture = exif.aperture ?: entity.aperture,
                    width = entity.width,
                    height = entity.height,
                    embedding = finalEmbedding,
                    ocrText = ocrText,
                    yoloLabels = finalObjects.map { it.label },
                    faceCount = finalFaces.size,
                    isVideo = entity.kind == MediaKind.VIDEO,
                    secondEmbedding = secondEmbedding
                )
                
                val taxonomy = indexer.index(signals, finalObjects, finalFaces)
                
                dao.updateInference(
                    id = id,
                    status = ProcessingStatus.INDEXED,
                    primaryKey = taxonomy.primaryKey,
                    primaryScore = taxonomy.primaryScore,
                    staticCategoriesJson = MediaMappers.encodeStringList(taxonomy.staticAlbums),
                    usefulnessJson = MediaMappers.encodeUsefulness(taxonomy.usefulness),
                    phash = null,
                    qualityScore = 0f,
                    modelVersions = "v3", // Bump version for veto logic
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

                val objectEntities = taxonomy.filteredObjects.map { obj ->
                    ObjectEntity(
                        assetId = id,
                        label = obj.label,
                        confidence = obj.confidence,
                        xMin = obj.left,
                        yMin = obj.top,
                        xMax = obj.right,
                        yMax = obj.bottom,
                        area = (obj.right - obj.left) * (obj.bottom - obj.top),
                        source = "yolo"
                    )
                }
                val tagEntities = taxonomy.tags.map { (tag, conf) ->
                    TagEntity(assetId = id, tagName = tag, confidence = conf, source = "clip")
                }

                dao.replaceAuxiliaryData(id, observations, objectEntities, tagEntities)
            } else {
                dao.updateInference(
                    id = id,
                    status = ProcessingStatus.FAILED,
                    primaryKey = null,
                    primaryScore = 0f,
                    staticCategoriesJson = "[]",
                    usefulnessJson = "{}",
                    phash = null,
                    qualityScore = 0f,
                    modelVersions = null,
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

    private suspend fun processFaces(
        mediaId: Long,
        uriString: String,
        crops: List<FaceCrop>,
        screenBoxes: List<DetectedObject> = emptyList(),
        isScreenshot: Boolean = false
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
            val face = crop.face
            
            // Check face-in-screen penalty (Section 3.6) and tiny avatar in screenshots (V6)
            val inScreen = screenBoxes.any { screen ->
                face.left >= (screen.left - 0.05f) && face.right <= (screen.right + 0.05f) &&
                face.top >= (screen.top - 0.05f) && face.bottom <= (screen.bottom + 0.05f)
            }
            val isTinyAvatar = isScreenshot && ((face.right - face.left) * (face.bottom - face.top) < 0.02f)
            val shouldDismiss = inScreen || isTinyAvatar

            var clusterId = assignedIds[index]
            if (clusterId == null) {
                clusterId = dao.insertCluster(
                    FaceClusterEntity(
                        displayName = null,
                        coverUriString = uriString,
                        memberCount = 1,
                        centroid = VectorMath.floatArrayToBytes(crop.embedding),
                        dismissed = if (shouldDismiss) 1 else 0,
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
        storage: Boolean = false,
        force: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        if (!force && isRunning && (now - lastUpdateMs < UPDATE_INTERVAL_MS)) {
            return
        }
        lastUpdateMs = now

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
        const val KEY_RECLASSIFY = "reclassify"
        const val NOTIFICATION_ID = 7101
    }
}
