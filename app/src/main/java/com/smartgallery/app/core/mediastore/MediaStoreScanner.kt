package com.smartgallery.app.core.mediastore

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.smartgallery.app.core.database.entity.MediaEntity
import com.smartgallery.app.core.model.GpsCoordinate
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ScannedMedia(
    val mediaStoreId: Long,
    val uri: Uri,
    val displayName: String,
    val relativePath: String,
    val mimeType: String,
    val kind: MediaKind,
    val dateAddedEpochMs: Long,
    val dateTakenEpochMs: Long,
    val dateModifiedEpochMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val durationMs: Long
)

@Singleton
class MediaStoreScanner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val resolver: ContentResolver = context.contentResolver

    suspend fun scanAll(): List<ScannedMedia> = withContext(Dispatchers.IO) {
        val images = scanCollection(
            collection = imageCollection(),
            kind = MediaKind.IMAGE,
            extraProjection = emptyArray()
        )
        val videos = scanCollection(
            collection = videoCollection(),
            kind = MediaKind.VIDEO,
            extraProjection = arrayOf(MediaStore.Video.Media.DURATION)
        )
        (images + videos).sortedByDescending { it.dateTakenEpochMs }
    }

    suspend fun scanPage(offset: Int, limit: Int): List<ScannedMedia> = withContext(Dispatchers.IO) {
        scanAll().drop(offset).take(limit)
    }

    fun toPendingEntity(scanned: ScannedMedia): MediaEntity {
        return MediaEntity(
            mediaStoreId = scanned.mediaStoreId,
            uriString = scanned.uri.toString(),
            displayName = scanned.displayName,
            relativePath = scanned.relativePath,
            mimeType = scanned.mimeType,
            kind = scanned.kind,
            dateAddedEpochMs = scanned.dateAddedEpochMs,
            dateTakenEpochMs = scanned.dateTakenEpochMs,
            dateModifiedEpochMs = scanned.dateModifiedEpochMs,
            width = scanned.width,
            height = scanned.height,
            sizeBytes = scanned.sizeBytes,
            durationMs = scanned.durationMs,
            processingStatus = ProcessingStatus.PENDING,
            cameraMake = null,
            cameraModel = null,
            iso = null,
            shutterSpeed = null,
            aperture = null,
            focalLength = null,
            latitude = null,
            longitude = null,
            city = null,
            country = null,
            orientation = 1,
            primaryKey = null,
            primaryScore = 0f,
            staticCategoriesJson = "[]",
            usefulnessJson = "{}",
            phash = null,
            qualityScore = 0f,
            modelVersions = null,
            ocrText = "",
            embedding = null,
            failureReason = null,
            indexedAtEpochMs = null
        )
    }

    suspend fun readExif(uri: Uri): ExifSnapshot = withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val latLong = FloatArray(2)
                val hasGps = exif.getLatLong(latLong)
                val gps = if (hasGps) GpsCoordinate(latLong[0].toDouble(), latLong[1].toDouble()) else null
                val place = if (gps != null) reverseGeocode(gps) else null
                ExifSnapshot(
                    cameraMake = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim(),
                    cameraModel = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim(),
                    iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.toIntOrNull(),
                    shutterSpeed = formatExposure(exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)),
                    aperture = formatAperture(exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)),
                    focalLength = formatFocal(exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)),
                    orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL),
                    gps = gps,
                    city = place?.first,
                    country = place?.second
                )
            } ?: ExifSnapshot()
        } catch (io: IOException) {
            Log.w(TAG, "EXIF read failed for $uri", io)
            ExifSnapshot()
        } catch (security: SecurityException) {
            Log.w(TAG, "EXIF permission denied for $uri", security)
            ExifSnapshot()
        }
    }

    private fun scanCollection(
        collection: Uri,
        kind: MediaKind,
        extraProjection: Array<String>
    ): List<ScannedMedia> {
        val projection = baseProjection + extraProjection
        val sort = "${MediaStore.MediaColumns.DATE_TAKEN} DESC"
        val out = ArrayList<ScannedMedia>(256)
        val cursor: Cursor? = try {
            resolver.query(collection, projection, null, null, sort)
        } catch (security: SecurityException) {
            Log.w(TAG, "MediaStore query denied", security)
            null
        }
        cursor?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val pathCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val addedCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val takenCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val modifiedCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val widthCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
            val heightCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val durationCol = c.getColumnIndex(MediaStore.Video.Media.DURATION)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val taken = c.getLong(takenCol)
                val addedSec = c.getLong(addedCol)
                val modifiedSec = c.getLong(modifiedCol)
                val takenMs = when {
                    taken > 1_000_000_000_000L -> taken
                    taken > 0L -> taken
                    addedSec > 0L -> addedSec * 1000L
                    else -> modifiedSec * 1000L
                }
                val uri = ContentUris.withAppendedId(collection, id)
                out += ScannedMedia(
                    mediaStoreId = id,
                    uri = uri,
                    displayName = c.getString(nameCol).orEmpty(),
                    relativePath = c.getString(pathCol).orEmpty(),
                    mimeType = c.getString(mimeCol).orEmpty().ifBlank {
                        if (kind == MediaKind.VIDEO) "video/*" else "image/*"
                    },
                    kind = kind,
                    dateAddedEpochMs = addedSec * 1000L,
                    dateTakenEpochMs = takenMs,
                    dateModifiedEpochMs = modifiedSec * 1000L,
                    width = c.getInt(widthCol),
                    height = c.getInt(heightCol),
                    sizeBytes = c.getLong(sizeCol),
                    durationMs = if (durationCol >= 0) c.getLong(durationCol) else 0L
                )
            }
        }
        return out
    }

    private fun imageCollection(): Uri {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
    }

    private fun videoCollection(): Uri {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
    }

    private fun reverseGeocode(gps: GpsCoordinate): Pair<String?, String?>? {
        if (!Geocoder.isPresent()) return null
        return try {
            val geocoder = Geocoder(context, Locale.getDefault())
            @Suppress("DEPRECATION")
            val results = geocoder.getFromLocation(gps.latitude, gps.longitude, 1)
            val address = results?.firstOrNull() ?: return null
            val city = address.locality ?: address.subAdminArea ?: address.adminArea
            val country = address.countryName
            city to country
        } catch (io: IOException) {
            Log.d(TAG, "Geocode skipped (offline): ${io.message}")
            null
        }
    }

    private fun formatExposure(raw: String?): String? {
        val seconds = raw?.toDoubleOrNull() ?: return raw
        if (seconds <= 0.0) return raw
        return if (seconds < 1.0) {
            val denom = (1.0 / seconds).toInt().coerceAtLeast(1)
            "1/$denom"
        } else {
            String.format(Locale.US, "%.1fs", seconds)
        }
    }

    private fun formatAperture(value: Double): String? {
        if (value <= 0.0) return null
        return String.format(Locale.US, "f/%.1f", value)
    }

    private fun formatFocal(value: Double): String? {
        if (value <= 0.0) return null
        return String.format(Locale.US, "%.0fmm", value)
    }

    data class ExifSnapshot(
        val cameraMake: String? = null,
        val cameraModel: String? = null,
        val iso: Int? = null,
        val shutterSpeed: String? = null,
        val aperture: String? = null,
        val focalLength: String? = null,
        val orientation: Int = 1,
        val gps: GpsCoordinate? = null,
        val city: String? = null,
        val country: String? = null
    )

    fun isScreenshotPath(path: String?): Boolean {
        if (path == null) return false
        val lower = path.lowercase(Locale.US)
        return lower.contains("screenshot") || lower.contains("screen_shot") || lower.contains("screencapture")
    }

    companion object {
        private const val TAG = "MediaStoreScanner"
        private val baseProjection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.SIZE
        )
    }
}
