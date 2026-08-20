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
import com.smartgallery.app.core.ai.ClusterCandidate
import com.smartgallery.app.core.ai.FaceCrop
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
import com.smartgallery.app.core.database.entity.ObjectEntity
import com.smartgallery.app.core.database.entity.TagEntity
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.mediastore.MediaStoreScanner
import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.domain.categories.AlbumRules
import com.smartgallery.app.domain.categories.CanonicalTagResolver
import com.smartgallery.app.domain.categories.MediaObjectIndexer
import com.smartgallery.app.domain.categories.PhraseBank
import com.smartgallery.app.domain.categories.TaxonomySignals
import com.smartgallery.app.domain.duplicates.DuplicateDetector
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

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
    private val indexer: MediaObjectIndexer,
    private val tagResolver: CanonicalTagResolver
) : CoroutineWorker(appContext, params) {

    private var lastUpdateMs = 0L
    private val UPDATE_INTERVAL_MS = 2000L // Throttle notifications (every 2s or 25 items)
    private val faceMutex = Mutex()

    override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
        try {
            try {
                setForeground(createForeground(0, 0))
            } catch (error: Exception) {
                Log.w(TAG, "Foreground service unavailable", error)
            }

            // Warm up AI engines on background thread to trigger lazy loading
            val isReclassify = inputData.getBoolean(KEY_RECLASSIFY, false)
            phraseBank.initialize(forceRecompute = isReclassify)

            if (isReclassify) {
                processReclassify()
            } else {
                ingestMediaStore()
                processPending()
            }

            consolidateClusters()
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
            embedder.isReady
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
            if (processedCount % 25 == 0 || (now - lastProgressTime) >= UPDATE_INTERVAL_MS) {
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
                DetectedObject(it.label, it.confidence, it.xMin, it.yMin, it.xMax, it.yMax)
            }
            val existingObservations = dao.getObservationsForMedia(entity.id)
            val faceModels = existingObservations.map {
                DetectedFace(it.clusterId, null, it.confidence, it.left, it.top, it.right, it.bottom)
            }

            val signals = TaxonomySignals(
                uri = uri,
                relativePath = entity.relativePath,
                displayName = entity.displayName,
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
                primaryKey = taxonomy.dominantKey,
                primaryScore = taxonomy.dominantScore,
                staticCategoriesJson = MediaMappers.encodeStringList(staticCategories),
                usefulnessJson = MediaMappers.encodeUsefulness(taxonomy.usefulness),
                phash = entity.phash,
                qualityScore = entity.qualityScore,
                modelVersions = "v4",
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

            if (i % 25 == 0) {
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
            var dhashVal: Long? = null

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

                        val isScreenshot = AlbumRules.isScreenshotPath(entity.relativePath, entity.displayName)
                        val faceResults = processFacesSerial(entity.id, entity.uriString, frameFaces, isScreenshot)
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
                    val software = preprocessor.softwareCopy(bitmap)
                    finalEmbedding = embedder.embedImage(software)
                    dhashVal = DuplicateDetector.computeDHash(software)
                    val ocrRes = ocr.recognize(software)
                    ocrText = ocrRes.text
                    finalObjects = detector.detect(software)
                    val faceCrops = faces.analyze(software)

                    val isScreenshot = AlbumRules.isScreenshotPath(entity.relativePath, entity.displayName)
                    val faceResults = processFacesSerial(entity.id, entity.uriString, faceCrops, isScreenshot)
                    finalFaces = faceResults.first
                    observations = faceResults.second

                    if (software !== bitmap) software.recycle()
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
                    displayName = entity.displayName,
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
                    primaryKey = taxonomy.dominantKey,
                    primaryScore = taxonomy.dominantScore,
                    staticCategoriesJson = MediaMappers.encodeStringList(taxonomy.staticAlbums),
                    usefulnessJson = MediaMappers.encodeUsefulness(taxonomy.usefulness),
                    phash = dhashVal,
                    qualityScore = 0f,
                    modelVersions = "v4",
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
                val tagEntities = taxonomy.tags.mapNotNull { (tag, conf) ->
                    val resolved = tagResolver.resolve(tag, conf, "clip")
                    resolved?.let {
                        TagEntity(assetId = id, tagName = it.canonicalKey, confidence = it.confidence, source = it.source)
                    }
                }

                val docEvidence = if (taxonomy.typeFlags.contains("document") || ocrText.isNotBlank()) {
                    val cleanOcr = ocrText.lowercase(Locale.US).trim()
                    val ibanMatch = Regex("""\b[A-Z]{2}[0-9]{2}[A-Z0-9]{4,30}\b""", RegexOption.IGNORE_CASE).find(ocrText)?.value
                    val swiftMatch = Regex("""\b[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?\b""").find(ocrText)?.value
                    val refMatch = Regex("""(?i)\b(?:ref|reference|referenz|transaction\s*id|tracking\s*no|receipt\s*no)[:\s#]*([a-z0-9\-_]{4,30})\b""").find(ocrText)?.groupValues?.getOrNull(1)
                    val amounts = Regex("""(?i)(?:chf|eur|usd|gbp|\$|€|£)\s*([\d',.]+)|([\d',.]+)\s*(?:chf|eur|usd|gbp|\$|€|£)""").findAll(ocrText).mapNotNull { m ->
                        val raw = m.groupValues[1].ifEmpty { m.groupValues[2] }.replace("'", "").replace(",", "").trim()
                        if (raw.toDoubleOrNull() != null) raw else null
                    }.distinct().toList()
                    val dates = Regex("""\b(?:\d{4}[./-]\d{1,2}[./-]\d{1,2}|\d{1,2}[./-]\d{1,2}[./-]\d{2,4})\b""").findAll(ocrText).map { it.value }.distinct().toList()

                    com.smartgallery.app.core.database.entity.DocumentEvidenceEntity(
                        mediaId = id,
                        documentType = taxonomy.dominantKey ?: "document",
                        ocrNormalizedText = cleanOcr,
                        iban = ibanMatch,
                        swift = swiftMatch,
                        referenceNumber = refMatch ?: Regex("""\b\d{6,}\b""").find(ocrText)?.value,
                        amountsJson = MediaMappers.encodeStringList(amounts),
                        datesJson = MediaMappers.encodeStringList(dates)
                    )
                } else null

                dao.replaceAuxiliaryData(id, observations, objectEntities, tagEntities, docEvidence)

                // Incremental Duplicate Candidate Check
                detectDuplicatesForMedia(entity.copy(
                    phash = dhashVal,
                    ocrText = ocrText,
                    embedding = VectorMath.floatArrayToBytes(finalEmbedding),
                    staticCategoriesJson = MediaMappers.encodeStringList(taxonomy.staticAlbums),
                    primaryKey = taxonomy.dominantKey
                ), finalEmbedding, dhashVal)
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

    private suspend fun detectDuplicatesForMedia(
        currentMedia: com.smartgallery.app.core.database.entity.MediaEntity,
        currentEmb: FloatArray?,
        currentHash: Long?
    ) {
        val sizeCandidates = dao.getBySizeBytes(currentMedia.sizeBytes, currentMedia.id)
        val timeCandidates = dao.getCandidatesByTimeRange(
            currentMedia.dateTakenEpochMs - 2500L,
            currentMedia.dateTakenEpochMs + 2500L,
            currentMedia.id
        )
        val candidates = (sizeCandidates + timeCandidates).distinctBy { it.id }
        if (candidates.isEmpty()) return

        val currentDomain = MediaMappers.toDomain(currentMedia)
        for (cand in candidates) {
            val candDomain = MediaMappers.toDomain(cand)
            val candEmb = VectorMath.bytesToFloatArray(cand.embedding)
            val candHash = cand.phash

            val level = DuplicateDetector.evaluateDuplicatePair(
                currentDomain,
                candDomain,
                currentHash,
                candHash,
                currentEmb,
                candEmb
            )

            if (level != com.smartgallery.app.domain.duplicates.DuplicateLevel.NONE) {
                val primaryId = if (currentMedia.sizeBytes >= cand.sizeBytes) currentMedia.id else cand.id
                val groupId = dao.insertDuplicateGroup(
                    com.smartgallery.app.core.database.entity.DuplicateGroupEntity(
                        primaryMediaId = primaryId,
                        duplicateLevel = level.name,
                        memberCount = 2
                    )
                )
                dao.insertDuplicateMembers(
                    listOf(
                        com.smartgallery.app.core.database.entity.DuplicateMemberEntity(groupId = groupId, mediaId = currentMedia.id),
                        com.smartgallery.app.core.database.entity.DuplicateMemberEntity(groupId = groupId, mediaId = cand.id)
                    )
                )
                break
            }
        }
    }

    private suspend fun processFacesSerial(
        mediaId: Long,
        uriString: String,
        crops: List<FaceCrop>,
        isScreenshot: Boolean = false
    ): Pair<List<DetectedFace>, List<FaceObservationEntity>> = faceMutex.withLock {
        if (crops.isEmpty()) return Pair(emptyList(), emptyList())

        val clusters = dao.getClusters()
        val allObservations = dao.getAllObservations()
        val obsByCluster = allObservations.groupBy { it.clusterId }

        val candidates = clusters.mapNotNull { cluster ->
            val centroid = VectorMath.bytesToFloatArray(cluster.centroid) ?: return@mapNotNull null
            val exemplars = dao.getExemplarsForCluster(cluster.id).mapNotNull { VectorMath.bytesToFloatArray(it.embedding) }
            val memberEmbeddings = if (exemplars.isNotEmpty()) {
                exemplars
            } else {
                obsByCluster[cluster.id]?.mapNotNull { VectorMath.bytesToFloatArray(it.embedding) } ?: emptyList()
            }
            ClusterCandidate(
                id = cluster.id,
                displayName = cluster.displayName,
                centroid = centroid,
                memberEmbeddings = memberEmbeddings,
                memberCount = cluster.memberCount
            )
        }.toMutableList()

        val resolvedFaces = ArrayList<DetectedFace>(crops.size)
        val observations = ArrayList<FaceObservationEntity>(crops.size)
        val logAssignments = ArrayList<String>(crops.size)

        for (crop in crops) {
            val face = crop.face
            val faceArea = (face.right - face.left) * (face.bottom - face.top)
            val isTinyAvatar = isScreenshot && faceArea < 0.02f

            val match = faces.matchCluster(crop.embedding, candidates, crop.isProfile)
            var clusterId = match.clusterId

            if (clusterId == null) {
                clusterId = dao.insertCluster(
                    FaceClusterEntity(
                        displayName = null,
                        coverUriString = uriString,
                        memberCount = 1,
                        centroid = VectorMath.floatArrayToBytes(crop.embedding),
                        dismissed = if (isTinyAvatar) 1 else 0,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
                dao.insertExemplar(
                    com.smartgallery.app.core.database.entity.FaceExemplarEntity(
                        clusterId = clusterId,
                        embedding = VectorMath.floatArrayToBytes(crop.embedding),
                        qualityScore = face.confidence
                    )
                )
                candidates.add(
                    ClusterCandidate(
                        id = clusterId,
                        displayName = null,
                        centroid = crop.embedding,
                        memberEmbeddings = listOf(crop.embedding),
                        memberCount = 1
                    )
                )
                logAssignments.add("$clusterId:0.00:new")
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

                    // Add exemplar if diverse (cosine <= 0.88 with existing exemplars)
                    val currentExemplars = dao.getExemplarsForCluster(clusterId)
                    if (currentExemplars.size < 16) {
                        val isDiverse = currentExemplars.none { ex ->
                            val exVec = VectorMath.bytesToFloatArray(ex.embedding)
                            exVec != null && VectorMath.cosineSimilarity(crop.embedding, exVec) > 0.88f
                        }
                        if (isDiverse) {
                            dao.insertExemplar(
                                com.smartgallery.app.core.database.entity.FaceExemplarEntity(
                                    clusterId = clusterId,
                                    embedding = VectorMath.floatArrayToBytes(crop.embedding),
                                    qualityScore = face.confidence
                                )
                            )
                        }
                    }
                }
                val label = if (match.isNamed) "named" else "unnamed"
                logAssignments.add("$clusterId:%.2f:$label".format(match.cosine))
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

        Log.i("FaceIdentity", "FaceIdentity I media=$mediaId faces=${crops.size} assigned=[${logAssignments.joinToString(",")}]")
        return Pair(resolvedFaces, observations)
    }

    private suspend fun consolidateClusters() = faceMutex.withLock {
        try {
            val clusters = dao.getClusters()
            val named = clusters.filter { !it.displayName.isNullOrBlank() }
            val unnamed = clusters.filter { it.displayName.isNullOrBlank() }

            // 1. High-confidence margin-aware attachment of unnamed to named (>= 0.60, margin >= 0.08)
            for (u in unnamed) {
                val uCentroid = VectorMath.bytesToFloatArray(u.centroid) ?: continue
                var bestNamed: FaceClusterEntity? = null
                var bestSim = 0.60f
                var secondBestSim = 0f
                for (n in named) {
                    val nCentroid = VectorMath.bytesToFloatArray(n.centroid) ?: continue
                    val sim = VectorMath.cosineSimilarity(uCentroid, nCentroid)
                    if (sim > bestSim) {
                        secondBestSim = bestSim
                        bestSim = sim
                        bestNamed = n
                    } else if (sim > secondBestSim) {
                        secondBestSim = sim
                    }
                }
                if (bestNamed != null && (bestSim - secondBestSim >= 0.08f || named.size == 1)) {
                    val nCentroid = VectorMath.bytesToFloatArray(bestNamed.centroid)
                    val newCount = bestNamed.memberCount + u.memberCount
                    val merged = if (nCentroid != null) {
                        val mixed = FloatArray(uCentroid.size) { i ->
                            (nCentroid.getOrElse(i) { 0f } * bestNamed.memberCount + uCentroid[i] * u.memberCount) / newCount
                        }
                        VectorMath.l2NormalizeInPlace(mixed)
                        VectorMath.floatArrayToBytes(mixed)
                    } else u.centroid

                    dao.mergeClusters(u.id, bestNamed.id, merged, newCount)
                }
            }

            // 2. Global graph-based reclustering on remaining unnamed clusters
            val refreshedClusters = dao.getClusters()
            val exemplarsMap = refreshedClusters.associate { c ->
                c.id to dao.getExemplarsForCluster(c.id).mapNotNull { VectorMath.bytesToFloatArray(it.embedding) }
            }
            val candidates = refreshedClusters.mapNotNull { cluster ->
                val centroid = VectorMath.bytesToFloatArray(cluster.centroid) ?: return@mapNotNull null
                ClusterCandidate(
                    id = cluster.id,
                    displayName = cluster.displayName,
                    centroid = centroid,
                    memberEmbeddings = exemplarsMap[cluster.id] ?: emptyList(),
                    memberCount = cluster.memberCount
                )
            }
            val merges = faces.globalRecluster(candidates, exemplarsMap)
            for ((loserId, winnerId) in merges) {
                val loser = dao.getCluster(loserId)
                val winner = dao.getCluster(winnerId)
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
                    dao.mergeClusters(loserId, winnerId, mergedCentroid, newCount)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error consolidating clusters", e)
        }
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
