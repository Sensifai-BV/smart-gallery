package com.smartgallery.app.domain.vault

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.smartgallery.app.core.crypto.VaultCryptoEngine
import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.core.database.entity.MediaEntity
import com.smartgallery.app.core.database.entity.TagEntity
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.ProcessingStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EncryptedVaultManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: MediaDao,
    private val cryptoEngine: VaultCryptoEngine
) {
    companion object {
        private const val TAG = "EncryptedVaultManager"
        private const val MANIFEST_ENTRY = "manifest.enc"
        private const val FILES_DIR = "files/"
    }

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    suspend fun exportVault(
        destinationFile: File,
        password: String,
        onProgress: (progress: Float, status: String) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val allMedia = dao.getAllMediaFull()
            if (allMedia.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No media items found to export"))
            }

            val records = mutableListOf<VaultMediaRecord>()
            val total = allMedia.size

            if (destinationFile.exists()) destinationFile.delete()
            destinationFile.parentFile?.mkdirs()

            ZipOutputStream(FileOutputStream(destinationFile)).use { zipOut ->
                for ((index, item) in allMedia.withIndex()) {
                    val progress = index.toFloat() / total.toFloat()
                    onProgress(progress, "Encrypting ${item.displayName} (${index + 1}/$total)...")

                    val encName = "media_${item.id}.enc"
                    val entryName = "$FILES_DIR$encName"

                    val uri = Uri.parse(item.uriString)
                    val inputStream = context.contentResolver.openInputStream(uri)

                    if (inputStream != null) {
                        zipOut.putNextEntry(ZipEntry(entryName))
                        val encryptedBytesOut = ByteArrayOutputStream()
                        inputStream.use { inStream ->
                            cryptoEngine.encryptStream(inStream, encryptedBytesOut, password)
                        }
                        val cipherData = encryptedBytesOut.toByteArray()
                        zipOut.write(cipherData)
                        zipOut.closeEntry()

                        val objects = dao.getObjectsForMedia(item.id).map { it.label }
                        val faces = dao.getObservationsForMedia(item.id).mapNotNull { it.clusterId.toString() }
                        val tags = dao.getTagsForMedia(item.id).map { it.tagName }

                        records.add(
                            VaultMediaRecord(
                                id = item.id,
                                encryptedFileName = encName,
                                displayName = item.displayName,
                                relativePath = item.relativePath,
                                mimeType = item.mimeType,
                                isVideo = item.kind == MediaKind.VIDEO,
                                dateTakenEpochMs = item.dateTakenEpochMs,
                                dateAddedEpochMs = item.dateAddedEpochMs,
                                width = item.width,
                                height = item.height,
                                sizeBytes = item.sizeBytes,
                                durationMs = item.durationMs,
                                primaryKey = item.primaryKey,
                                staticCategories = MediaMappers.decodeStringList(item.staticCategoriesJson),
                                tags = tags,
                                detectedObjects = objects,
                                faces = faces,
                                peopleGroupLabel = item.peopleGroupLabel,
                                ocrText = item.ocrText,
                                cameraMake = item.cameraMake,
                                cameraModel = item.cameraModel,
                                city = item.city,
                                country = item.country
                            )
                        )
                    }
                }

                // Create Manifest
                onProgress(0.95f, "Creating encrypted vault manifest...")
                val manifest = VaultManifest(
                    createdAtEpochMs = System.currentTimeMillis(),
                    totalItems = records.size,
                    items = records
                )
                val manifestJson = json.encodeToString(manifest)
                val encryptedManifestBytes = cryptoEngine.encryptBytes(manifestJson.toByteArray(Charsets.UTF_8), password)

                zipOut.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zipOut.write(encryptedManifestBytes)
                zipOut.closeEntry()
            }

            onProgress(1.0f, "Encrypted vault export completed!")
            Result.success(destinationFile)
        } catch (e: Exception) {
            Log.e(TAG, "Vault export failed", e)
            Result.failure(e)
        }
    }

    suspend fun restoreVault(
        sourceFile: File,
        password: String,
        onProgress: (progress: Float, status: String) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (!sourceFile.exists()) {
                return@withContext Result.failure(IllegalArgumentException("Source vault file does not exist"))
            }

            ZipFile(sourceFile).use { zip ->
                val manifestEntry = zip.getEntry(MANIFEST_ENTRY)
                    ?: return@withContext Result.failure(IllegalArgumentException("Invalid vault: missing manifest.enc"))

                onProgress(0.05f, "Decrypting vault manifest...")
                val manifestEncryptedBytes = zip.getInputStream(manifestEntry).use { it.readBytes() }

                val manifestJsonBytes = try {
                    cryptoEngine.decryptBytes(manifestEncryptedBytes, password)
                } catch (e: Exception) {
                    return@withContext Result.failure(SecurityException("Incorrect password or corrupted vault file", e))
                }

                val manifest = json.decodeFromString<VaultManifest>(String(manifestJsonBytes, Charsets.UTF_8))
                val total = manifest.items.size
                var restoredCount = 0

                val restoreDir = File(context.filesDir, "vault_restored").apply { mkdirs() }

                for ((index, item) in manifest.items.withIndex()) {
                    val progress = 0.1f + (index.toFloat() / total.toFloat()) * 0.85f
                    onProgress(progress, "Restoring ${item.displayName} (${index + 1}/$total)...")

                    val entry = zip.getEntry("$FILES_DIR${item.encryptedFileName}")
                    if (entry != null) {
                        val outputFile = File(restoreDir, item.displayName)
                        val encStream = zip.getInputStream(entry)
                        FileOutputStream(outputFile).use { outStream ->
                            cryptoEngine.decryptStream(encStream, outStream, password)
                        }

                        val mediaUri = Uri.fromFile(outputFile)
                        val entity = MediaEntity(
                            mediaStoreId = System.currentTimeMillis() + index,
                            uriString = mediaUri.toString(),
                            displayName = item.displayName,
                            relativePath = "SmartGalleryVault/",
                            mimeType = item.mimeType,
                            kind = if (item.isVideo) MediaKind.VIDEO else MediaKind.IMAGE,
                            dateAddedEpochMs = item.dateAddedEpochMs,
                            dateTakenEpochMs = item.dateTakenEpochMs,
                            dateModifiedEpochMs = System.currentTimeMillis(),
                            width = item.width,
                            height = item.height,
                            sizeBytes = outputFile.length(),
                            durationMs = item.durationMs,
                            processingStatus = ProcessingStatus.INDEXED,
                            cameraMake = item.cameraMake,
                            cameraModel = item.cameraModel,
                            iso = null,
                            shutterSpeed = null,
                            aperture = null,
                            focalLength = null,
                            latitude = null,
                            longitude = null,
                            city = item.city,
                            country = item.country,
                            orientation = 1,
                            primaryKey = item.primaryKey,
                            primaryScore = 1f,
                            staticCategoriesJson = MediaMappers.encodeStringList(item.staticCategories),
                            usefulnessJson = "{}",
                            phash = null,
                            qualityScore = 1f,
                            modelVersions = "v4",
                            ocrText = item.ocrText,
                            embedding = null,
                            failureReason = null,
                            indexedAtEpochMs = System.currentTimeMillis(),
                            peopleGroupLabel = item.peopleGroupLabel
                        )

                        val newId = dao.insert(entity)
                        val tags = item.tags.map { tagName ->
                            TagEntity(assetId = newId, tagName = tagName, confidence = 1f, source = "vault")
                        }
                        if (tags.isNotEmpty()) {
                            dao.replaceAuxiliaryData(newId, emptyList(), emptyList(), tags)
                        }
                        restoredCount++
                    }
                }

                onProgress(1.0f, "Successfully restored $restoredCount media items!")
                Result.success(restoredCount)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Vault restore failed", e)
            Result.failure(e)
        }
    }

    suspend fun offloadToWebDav(
        endpointUrl: String,
        username: String,
        pass: String,
        vaultFile: File,
        onProgress: (progress: Float, status: String) -> Unit = { _, _ -> }
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            onProgress(0.1f, "Connecting to WebDAV remote endpoint...")
            val baseUrl = if (endpointUrl.endsWith("/")) endpointUrl else "$endpointUrl/"
            val targetUrl = URL("$baseUrl${vaultFile.name}")

            val conn = targetUrl.openConnection() as HttpURLConnection
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.setChunkedStreamingMode(64 * 1024)

            val auth = "$username:$pass"
            val encodedAuth = Base64.encodeToString(auth.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            conn.setRequestProperty("Authorization", "Basic $encodedAuth")
            conn.setRequestProperty("Content-Type", "application/octet-stream")

            val totalBytes = vaultFile.length()
            var uploadedBytes = 0L

            FileInputStream(vaultFile).use { inStream ->
                conn.outputStream.use { outStream ->
                    val buffer = ByteArray(64 * 1024)
                    var bytesRead: Int
                    while (inStream.read(buffer).also { bytesRead = it } != -1) {
                        outStream.write(buffer, 0, bytesRead)
                        uploadedBytes += bytesRead
                        val progress = 0.1f + (uploadedBytes.toFloat() / totalBytes.toFloat()) * 0.85f
                        onProgress(progress, "Uploading encrypted payload (${uploadedBytes / 1024} KB / ${totalBytes / 1024} KB)...")
                    }
                    outStream.flush()
                }
            }

            val responseCode = conn.responseCode
            if (responseCode in 200..299 || responseCode == HttpURLConnection.HTTP_CREATED) {
                onProgress(1.0f, "Encrypted cloud offload succeeded!")
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("WebDAV server returned HTTP code $responseCode: ${conn.responseMessage}"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "WebDAV offload failed", e)
            Result.failure(e)
        }
    }
}
