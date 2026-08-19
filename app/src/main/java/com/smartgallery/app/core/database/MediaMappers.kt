package com.smartgallery.app.core.database

import com.smartgallery.app.core.database.entity.FaceClusterEntity
import com.smartgallery.app.core.database.entity.MediaEntity
import com.smartgallery.app.core.database.entity.MediaGridItem
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import com.smartgallery.app.core.model.ExifMetadata
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.GpsCoordinate
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus
import org.json.JSONArray
import org.json.JSONObject

object MediaMappers {

    fun toDomain(
        entity: MediaEntity,
        objects: List<DetectedObject> = emptyList(),
        tags: List<String> = emptyList(),
        faces: List<DetectedFace> = emptyList()
    ): MediaItem {
        return MediaItem(
            id = entity.id,
            mediaStoreId = entity.mediaStoreId,
            uriString = entity.uriString,
            displayName = entity.displayName,
            relativePath = entity.relativePath,
            mimeType = entity.mimeType,
            kind = entity.kind,
            dateAddedEpochMs = entity.dateAddedEpochMs,
            dateTakenEpochMs = entity.dateTakenEpochMs,
            dateModifiedEpochMs = entity.dateModifiedEpochMs,
            width = entity.width,
            height = entity.height,
            sizeBytes = entity.sizeBytes,
            durationMs = entity.durationMs,
            processingStatus = entity.processingStatus,
            exif = ExifMetadata(
                cameraMake = entity.cameraMake,
                cameraModel = entity.cameraModel,
                iso = entity.iso,
                shutterSpeed = entity.shutterSpeed,
                aperture = entity.aperture,
                focalLength = entity.focalLength,
                width = entity.width,
                height = entity.height,
                fileSizeBytes = entity.sizeBytes,
                takenAtEpochMs = entity.dateTakenEpochMs,
                gps = if (entity.latitude != null && entity.longitude != null) {
                    GpsCoordinate(entity.latitude, entity.longitude)
                } else {
                    null
                },
                city = entity.city,
                country = entity.country,
                orientation = entity.orientation
            ),
            primaryKey = entity.primaryKey,
            primaryScore = entity.primaryScore,
            staticCategories = decodeStringList(entity.staticCategoriesJson),
            peopleGroupLabel = entity.peopleGroupLabel,
            usefulness = decodeUsefulness(entity.usefulnessJson),
            qualityScore = entity.qualityScore,
            tags = tags,
            detectedObjects = objects,
            detectedFaces = faces,
            ocrText = entity.ocrText,
            embedding = VectorMath.bytesToFloatArray(entity.embedding),
            failureReason = entity.failureReason
        )
    }

    fun toDomain(item: MediaGridItem): MediaItem {
        return MediaItem(
            id = item.id,
            mediaStoreId = item.mediaStoreId,
            uriString = item.uriString,
            displayName = "",
            relativePath = "",
            mimeType = "",
            kind = item.kind,
            dateAddedEpochMs = 0,
            dateTakenEpochMs = item.dateTakenEpochMs,
            dateModifiedEpochMs = item.dateModifiedEpochMs,
            width = 0,
            height = 0,
            sizeBytes = 0,
            durationMs = 0,
            processingStatus = item.processingStatus,
            exif = ExifMetadata(takenAtEpochMs = item.dateTakenEpochMs),
            primaryKey = item.primaryKey,
            primaryScore = 0f,
            staticCategories = emptyList(),
            peopleGroupLabel = null,
            usefulness = emptyMap(),
            qualityScore = 0f,
            tags = emptyList(),
            detectedObjects = emptyList(),
            detectedFaces = emptyList(),
            ocrText = "",
            embedding = null,
            failureReason = null
        )
    }

    fun toCluster(entity: FaceClusterEntity): FaceCluster {
        return FaceCluster(
            id = entity.id,
            displayName = entity.displayName,
            coverUriString = entity.coverUriString,
            memberCount = entity.memberCount,
            centroid = VectorMath.bytesToFloatArray(entity.centroid),
            dismissed = entity.dismissed != 0
        )
    }

    fun encodeUsefulness(map: Map<String, Float>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v.toDouble()) }
        return obj.toString()
    }

    fun decodeUsefulness(raw: String?): Map<String, Float> {
        if (raw.isNullOrBlank() || raw == "{}") return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, Float>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = obj.optDouble(key).toFloat()
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun encodeStringList(values: List<String>): String {
        val array = JSONArray()
        for (value in values) array.put(value)
        return array.toString()
    }

    fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val value = array.optString(i)
                    if (value.isNotBlank()) add(value)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun encodeObjects(objects: List<DetectedObject>): String {
        val array = JSONArray()
        for (obj in objects) {
            array.put(
                JSONObject()
                    .put("label", obj.label)
                    .put("confidence", obj.confidence.toDouble())
                    .put("left", obj.left.toDouble())
                    .put("top", obj.top.toDouble())
                    .put("right", obj.right.toDouble())
                    .put("bottom", obj.bottom.toDouble())
            )
        }
        return array.toString()
    }

    fun decodeObjects(raw: String?): List<DetectedObject> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        DetectedObject(
                            label = obj.optString("label"),
                            confidence = obj.optDouble("confidence").toFloat(),
                            left = obj.optDouble("left").toFloat(),
                            top = obj.optDouble("top").toFloat(),
                            right = obj.optDouble("right", 1.0).toFloat(),
                            bottom = obj.optDouble("bottom", 1.0).toFloat()
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun encodeFaces(faces: List<DetectedFace>): String {
        val array = JSONArray()
        for (face in faces) {
            array.put(
                JSONObject()
                    .put("clusterId", face.clusterId)
                    .put("displayName", face.displayName)
                    .put("confidence", face.confidence.toDouble())
                    .put("left", face.left.toDouble())
                    .put("top", face.top.toDouble())
                    .put("right", face.right.toDouble())
                    .put("bottom", face.bottom.toDouble())
            )
        }
        return array.toString()
    }

    fun decodeFaces(raw: String?): List<DetectedFace> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val clusterRaw = obj.opt("clusterId")
                    val clusterId = when (clusterRaw) {
                        is Number -> clusterRaw.toLong()
                        JSONObject.NULL, null -> null
                        else -> obj.optLong("clusterId").takeIf { it > 0L }
                    }
                    add(
                        DetectedFace(
                            clusterId = clusterId,
                            displayName = obj.optString("displayName").takeIf { it.isNotBlank() },
                            confidence = obj.optDouble("confidence").toFloat(),
                            left = obj.optDouble("left").toFloat(),
                            top = obj.optDouble("top").toFloat(),
                            right = obj.optDouble("right").toFloat(),
                            bottom = obj.optDouble("bottom").toFloat()
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
