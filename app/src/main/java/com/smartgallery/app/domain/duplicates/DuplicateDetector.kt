package com.smartgallery.app.domain.duplicates

import android.graphics.Bitmap
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.MediaItem
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

enum class DuplicateLevel {
    EXACT,
    DHASH,
    CLIP,
    BURST,
    DOCUMENT,
    NONE
}

data class DuplicateGroup(
    val primaryId: Long,
    val memberIds: List<Long>,
    val items: List<MediaItem>,
    val level: DuplicateLevel = DuplicateLevel.NONE
)

object DuplicateDetector {

    fun computeDHash(bitmap: Bitmap): Long {
        val width = 9
        val height = 8
        val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== bitmap && !scaled.isRecycled) {
            scaled.recycle()
        }

        var hash = 0L
        for (y in 0 until height) {
            for (x in 0 until 8) {
                val pLeft = pixels[y * width + x]
                val pRight = pixels[y * width + x + 1]
                val lumLeft = luminance(pLeft)
                val lumRight = luminance(pRight)
                if (lumLeft > lumRight) {
                    val bitIndex = y * 8 + x
                    hash = hash or (1L shl bitIndex)
                }
            }
        }
        return hash
    }

    fun computeSha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(bytes)
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    fun hammingDistance(hash1: Long, hash2: Long): Int {
        return java.lang.Long.bitCount(hash1 xor hash2)
    }

    private fun luminance(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (299 * r + 587 * g + 114 * b) / 1000
    }

    fun evaluateDuplicatePair(
        itemA: MediaItem,
        itemB: MediaItem,
        hashA: Long?,
        hashB: Long?,
        embA: FloatArray?,
        embB: FloatArray?,
        sha256A: String? = null,
        sha256B: String? = null
    ): DuplicateLevel {
        // 1. True Exact Duplicate via cryptographic SHA-256
        if (!sha256A.isNullOrBlank() && !sha256B.isNullOrBlank()) {
            return if (sha256A == sha256B) DuplicateLevel.EXACT else DuplicateLevel.NONE
        }

        val isDocA = isDocumentOrReceipt(itemA)
        val isDocB = isDocumentOrReceipt(itemB)
        val hamming = if (hashA != null && hashB != null) hammingDistance(hashA, hashB) else Int.MAX_VALUE

        // 2. Level 4: Structured Field-Aware Document Verification
        // If either item is a document, bank transfer, invoice, or receipt:
        // Never merge based on CLIP or dHash alone if transaction details / OCR tokens differ!
        if (isDocA || isDocB) {
            val rawA = itemA.ocrText
            val rawB = itemB.ocrText

            if (rawA.isBlank() || rawB.isBlank()) {
                // If OCR is missing on a document, require exact perceptual match (hamming == 0)
                return if (hamming == 0 && itemA.sizeBytes == itemB.sizeBytes) DuplicateLevel.DOCUMENT else DuplicateLevel.NONE
            }

            val refsA = extractReferenceNumbers(rawA)
            val refsB = extractReferenceNumbers(rawB)
            if (refsA.isNotEmpty() && refsB.isNotEmpty() && refsA != refsB) {
                return DuplicateLevel.NONE // Different reference number = DIFFERENT TRANSACTION
            }

            val amountsA = extractNormalizedAmounts(rawA)
            val amountsB = extractNormalizedAmounts(rawB)
            if (amountsA.isNotEmpty() && amountsB.isNotEmpty() && amountsA != amountsB) {
                return DuplicateLevel.NONE // Different transaction amount = DIFFERENT TRANSACTION
            }

            val textA = normalizeDocText(rawA)
            val textB = normalizeDocText(rawB)
            val jaccard = wordJaccardSimilarity(textA, textB)
            if (jaccard >= 0.70f || (jaccard >= 0.50f && hamming <= 4)) {
                return DuplicateLevel.DOCUMENT
            }

            return DuplicateLevel.NONE
        }

        // 3. Fallback exact check for non-documents
        val isExactFallback = itemA.sizeBytes > 0 && itemA.sizeBytes == itemB.sizeBytes &&
                itemA.width > 0 && itemA.width == itemB.width &&
                itemA.height > 0 && itemA.height == itemB.height &&
                hamming == 0

        if (isExactFallback) {
            return DuplicateLevel.EXACT
        }

        // 4. Non-document visual media comparison:
        val clipCos = if (embA != null && embB != null && embA.isNotEmpty() && embB.isNotEmpty()) {
            VectorMath.cosineSimilarity(embA, embB)
        } else 0f

        val timeDiffMs = abs(itemA.dateTakenEpochMs - itemB.dateTakenEpochMs)
        val isBurst = timeDiffMs <= 2500L

        return when {
            hamming <= 4 -> DuplicateLevel.DHASH
            isBurst && (hamming <= 8 || clipCos >= 0.88f) -> DuplicateLevel.BURST
            clipCos >= 0.93f && hamming <= 12 -> DuplicateLevel.CLIP
            hamming <= 8 && clipCos >= 0.85f -> DuplicateLevel.DHASH
            else -> DuplicateLevel.NONE
        }
    }

    private fun isDocumentOrReceipt(item: MediaItem): Boolean {
        val ocr = item.ocrText.lowercase(Locale.US)
        return item.staticCategories.contains("documents") ||
                item.staticCategories.contains("receipts") ||
                item.staticCategories.contains("ids") ||
                item.primaryKey in setOf("bank_transfer", "receipt", "invoice", "id_card", "passport", "exam_paper", "contract", "document") ||
                ocr.contains("transfer successful") || ocr.contains("iban") || ocr.contains("receipt") || ocr.contains("invoice") || ocr.contains("subtotal") || ocr.contains("passport")
    }

    private fun normalizeDocText(text: String): String {
        return text.lowercase(Locale.US).replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private fun extractReferenceNumbers(text: String): Set<String> {
        val regex = Regex("""(?i)\b(?:ref|reference|referenz|transaction\s*id|tracking\s*no|receipt\s*no)[:\s#]*([a-z0-9\-_]{3,30})\b""")
        return regex.findAll(text).map { it.groupValues[1].replace("-", "").replace("_", "").trim().lowercase(Locale.US) }.toSet()
    }

    private fun extractNormalizedAmounts(text: String): Set<String> {
        val regex = Regex("""(?i)(?:chf|eur|usd|gbp|\$|€|£|irr|toman)\s*([\d',.]+)|([\d',.]+)\s*(?:chf|eur|usd|gbp|\$|€|£|irr|toman)""")
        return regex.findAll(text).mapNotNull { match ->
            val raw = (match.groupValues[1].ifEmpty { match.groupValues[2] })
            val clean = raw.replace("'", "").replace(",", "").trim()
            if (clean.toDoubleOrNull() != null) clean else null
        }.toSet()
    }

    private fun wordJaccardSimilarity(textA: String, textB: String): Float {
        val wordsA = textA.split(" ").filter { it.length >= 2 }.toSet()
        val wordsB = textB.split(" ").filter { it.length >= 2 }.toSet()
        if (wordsA.isEmpty() || wordsB.isEmpty()) return 0f
        val intersection = wordsA.intersect(wordsB).size
        val union = wordsA.union(wordsB).size
        return if (union > 0) intersection.toFloat() / union else 0f
    }

    /**
     * Group items into duplicate clusters using Pairwise Verified Cliques.
     * Prevents false transitive merges (A ≈ B and B ≈ C when A ≠ C).
     */
    fun findDuplicateGroups(
        items: List<MediaItem>,
        dhashes: Map<Long, Long>,
        embeddings: Map<Long, FloatArray>,
        sha256Map: Map<Long, String> = emptyMap()
    ): List<DuplicateGroup> {
        val n = items.size
        if (n < 2) return emptyList()

        val groups = mutableListOf<MutableList<MediaItem>>()
        val groupLevels = mutableListOf<DuplicateLevel>()

        for (item in items) {
            val hashA = dhashes[item.id]
            val embA = embeddings[item.id]
            val shaA = sha256Map[item.id]

            var assigned = false
            for (gIdx in groups.indices) {
                val group = groups[gIdx]
                // Pairwise verification against primary item and all members
                var isCompatibleWithAll = true
                var bestPairLevel = DuplicateLevel.NONE

                for (member in group) {
                    val hashB = dhashes[member.id]
                    val embB = embeddings[member.id]
                    val shaB = sha256Map[member.id]
                    val pairLevel = evaluateDuplicatePair(item, member, hashA, hashB, embA, embB, shaA, shaB)
                    if (pairLevel == DuplicateLevel.NONE) {
                        isCompatibleWithAll = false
                        break
                    }
                    if (bestPairLevel == DuplicateLevel.NONE || pairLevel.ordinal < bestPairLevel.ordinal) {
                        bestPairLevel = pairLevel
                    }
                }

                if (isCompatibleWithAll) {
                    group.add(item)
                    if (bestPairLevel.ordinal < groupLevels[gIdx].ordinal) {
                        groupLevels[gIdx] = bestPairLevel
                    }
                    assigned = true
                    break
                }
            }

            if (!assigned) {
                groups.add(mutableListOf(item))
                groupLevels.add(DuplicateLevel.NONE)
            }
        }

        return groups.mapIndexedNotNull { index, memberItems ->
            if (memberItems.size >= 2) {
                val sorted = memberItems.sortedWith(
                    compareByDescending<MediaItem> { it.width * it.height }
                        .thenByDescending { it.sizeBytes }
                )
                DuplicateGroup(
                    primaryId = sorted.first().id,
                    memberIds = sorted.map { it.id },
                    items = sorted,
                    level = groupLevels[index]
                )
            } else null
        }
    }
}
