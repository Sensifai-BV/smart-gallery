package com.smartgallery.app.core.worker

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import androidx.core.app.NotificationCompat
import com.smartgallery.app.R
import com.smartgallery.app.core.ai.FaceRecognitionEngine
import com.smartgallery.app.core.ai.ImagePreprocessor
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
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.ProcessingStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    private val thermal: ThermalBatteryMonitor
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
        try {
            try {
                setForeground(createForeground(0, 0))
            } catch (error: Exception) {
                Log.w(TAG, "Foreground service unavailable", error)
            }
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
            val batchSize = thermal.current().recommendedBatchSize.coerceAtLeast(1)
            val pending = dao.getByStatus(ProcessingStatus.PENDING, batchSize)
            if (pending.isEmpty()) break
            val semaphore = Semaphore(permits = minOf(4, batchSize))
            coroutineScope {
                pending.map { entity ->
                    async(Dispatchers.Default) {
                        semaphore.withPermit { processOne(entity.id) }
                    }
                }.awaitAll()
            }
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
            val bitmap = preprocessor.decodeBounded(applicationContext.contentResolver, uri, maxEdge = 1024)
            if (bitmap == null) {
                dao.updateInference(
                    id = id,
                    status = ProcessingStatus.FAILED,
                    categoriesJson = entity.categoriesJson,
                    tagsJson = entity.tagsJson,
                    detectedLabelsJson = entity.detectedLabelsJson,
                    facesJson = entity.facesJson,
                    ocrText = entity.ocrText,
                    embedding = null,
                    failureReason = "decode_failed",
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
                return
            }
            val exif = scanner.readExif(uri)
            val embedding = embedder.embedImage(bitmap)
            val objects = detector.detect(bitmap)
            val categories = detector.toCategories(objects).toMutableList()
            val ocrResult = if (entity.kind.name == "IMAGE") ocr.recognize(bitmap) else
                com.smartgallery.app.core.ai.OcrResult("", false)

            // Detect memes
            if (ocrResult.text.length > 20 && !ocrResult.isDocumentLike &&
                "documents" !in categories && "receipts" !in categories
            ) {
                if ("memes" !in categories) categories += "memes"
            }

            if (ocrResult.isDocumentLike) {
                if ("documents" !in categories) categories += "documents"
                if (ocrResult.text.contains(Regex("(?i)total|receipt|tax|invoice")) && "receipts" !in categories) {
                    categories += "receipts"
                }
            }
            val faceCrops = faces.analyze(bitmap)

            // Strict animal detection if faces are present
            if (faceCrops.isNotEmpty() && "animals" in categories) {
                val strongAnimal = objects.any {
                    it.label in YoloObjectDetector.ANIMALS &&
                        (it.confidence > 0.7f || (it.right - it.left) * (it.bottom - it.top) > 0.20f)
                }
                if (!strongAnimal) categories.remove("animals")
            }

            // Remove animals if it's likely a logo in an ad
            if (ocrResult.text.length > 20 && !ocrResult.isDocumentLike && "animals" in categories) {
                val largeAnimal = objects.any {
                    it.label in YoloObjectDetector.ANIMALS &&
                        (it.right - it.left) * (it.bottom - it.top) >= 0.10f
                }
                if (!largeAnimal) categories.remove("animals")
            }
            val existingClusters = dao.getClusters().mapNotNull { cluster ->
                val centroid = VectorMath.bytesToFloatArray(cluster.centroid) ?: return@mapNotNull null
                cluster.id to centroid
            }
            val assignedIds = faces.assignClusters(faceCrops.map { it.embedding }, existingClusters)
            val resolvedFaces = ArrayList<DetectedFace>(faceCrops.size)
            val observations = ArrayList<FaceObservationEntity>(faceCrops.size)
            for (index in faceCrops.indices) {
                val crop = faceCrops[index]
                var clusterId = assignedIds[index]
                if (clusterId == null) {
                    val created = dao.insertCluster(
                        FaceClusterEntity(
                            displayName = null,
                            coverUriString = entity.uriString,
                            memberCount = 1,
                            centroid = VectorMath.floatArrayToBytes(crop.embedding),
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                    clusterId = created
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
                                coverUriString = existing.coverUriString ?: entity.uriString,
                                centroid = VectorMath.floatArrayToBytes(merged),
                                updatedAtEpochMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
                val named = dao.getCluster(clusterId)?.displayName
                resolvedFaces += crop.face.copy(clusterId = clusterId, displayName = named)
                observations += FaceObservationEntity(
                    mediaId = entity.id,
                    clusterId = clusterId,
                    confidence = crop.face.confidence,
                    left = crop.face.left,
                    top = crop.face.top,
                    right = crop.face.right,
                    bottom = crop.face.bottom,
                    embedding = VectorMath.floatArrayToBytes(crop.embedding)
                )
            }
            if (resolvedFaces.isNotEmpty() && "people" !in categories) {
                categories += "people"
            }
            val tags = (objects.map { it.label } + categories).distinct()
            dao.updateInference(
                id = id,
                status = ProcessingStatus.INDEXED,
                categoriesJson = MediaMappers.encodeStringList(categories),
                tagsJson = MediaMappers.encodeStringList(tags),
                detectedLabelsJson = MediaMappers.encodeObjects(objects),
                facesJson = MediaMappers.encodeFaces(resolvedFaces),
                ocrText = ocrResult.text,
                embedding = VectorMath.floatArrayToBytes(embedding),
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
            if (!bitmap.isRecycled) bitmap.recycle()
        } catch (error: Exception) {
            Log.w(TAG, "Failed to index media $id", error)
            dao.updateInference(
                id = id,
                status = ProcessingStatus.FAILED,
                categoriesJson = entity.categoriesJson,
                tagsJson = entity.tagsJson,
                detectedLabelsJson = entity.detectedLabelsJson,
                facesJson = entity.facesJson,
                ocrText = entity.ocrText,
                embedding = null,
                failureReason = error.message?.take(180),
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
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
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
