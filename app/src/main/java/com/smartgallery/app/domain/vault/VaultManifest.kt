package com.smartgallery.app.domain.vault

import kotlinx.serialization.Serializable

@Serializable
data class VaultManifest(
    val version: Int = 1,
    val app: String = "SmartGallery",
    val createdAtEpochMs: Long,
    val totalItems: Int,
    val items: List<VaultMediaRecord>
)

@Serializable
data class VaultMediaRecord(
    val id: Long,
    val encryptedFileName: String,
    val displayName: String,
    val relativePath: String,
    val mimeType: String,
    val isVideo: Boolean,
    val dateTakenEpochMs: Long,
    val dateAddedEpochMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val durationMs: Long,
    val primaryKey: String?,
    val staticCategories: List<String>,
    val tags: List<String>,
    val detectedObjects: List<String>,
    val faces: List<String>,
    val peopleGroupLabel: String?,
    val ocrText: String,
    val cameraMake: String?,
    val cameraModel: String?,
    val city: String?,
    val country: String?
)
