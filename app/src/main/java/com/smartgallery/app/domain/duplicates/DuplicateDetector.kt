package com.smartgallery.app.domain.duplicates

import android.graphics.Bitmap
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.MediaItem
import java.util.Locale
import kotlin.math.abs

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

    /**
     * Compute 64-bit difference hash (dHash) from a bitmap:
     * 1. Scale bitmap to 9x8.
     * 2. Compare adjacent horizontal pixel luminances.
     * 3. 8 rows * 8 comparisons = 64 bits.
     */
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
        embB: FloatArray?
    ): DuplicateLevel {
        // Level 1: Exact byte size and dimensions
        val isExact = itemA.sizeBytes > 0 && itemA.sizeBytes == itemB.sizeBytes &&
                itemA.width > 0 && itemA.width == itemB.width && itemA.height == itemB.height
        if (isExact) return DuplicateLevel.EXACT

        val isDocA = isDocumentOrReceipt(itemA)
        val isDocB = isDocumentOrReceipt(itemB)

        // Level 4: Document-Aware Verification
        // If either item is a document, bank transfer, invoice, or receipt:
        // Never merge based on CLIP or dHash alone if transaction details / OCR tokens differ!
        if (isDocA || isDocB) {
            val textA = normalizeDocText(itemA.ocrText)
            val textB = normalizeDocText(itemB.ocrText)

            if (textA.isBlank() || textB.isBlank()) {
                // If OCR is missing on one document, require exact match
                return DuplicateLevel.NONE
            }

            val digitsA = extractNumericTokens(textA)
            val digitsB = extractNumericTokens(textB)

            // If both documents have transaction numbers/amounts, they must be identical
            if (digitsA.isNotEmpty() && digitsB.isNotEmpty() && digitsA != digitsB) {
                return DuplicateLevel.NONE // Same template, different transaction!
            }

            val jaccard = wordJaccardSimilarity(textA, textB)
            if (jaccard >= 0.85f) {
                return DuplicateLevel.DOCUMENT
            }

            return DuplicateLevel.NONE
        }

        // Non-document visual media comparison:
        val hamming = if (hashA != null && hashB != null) hammingDistance(hashA, hashB) else Int.MAX_VALUE
        val clipCos = if (embA != null && embB != null && embA.isNotEmpty() && embB.isNotEmpty()) {
            VectorMath.cosineSimilarity(embA, embB)
        } else 0f

        val timeDiffMs = abs(itemA.dateTakenEpochMs - itemB.dateTakenEpochMs)
        val isBurst = timeDiffMs <= 2000L

        return when {
            hamming <= 4 -> DuplicateLevel.DHASH
            isBurst && (hamming <= 10 || clipCos >= 0.88f) -> DuplicateLevel.BURST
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

    private fun extractNumericTokens(text: String): Set<String> {
        return Regex("""\b\d{2,}\b""").findAll(text).map { it.value }.toSet()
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
     * Group items into duplicate clusters using Union-Find.
     */
    fun findDuplicateGroups(
        items: List<MediaItem>,
        dhashes: Map<Long, Long>,
        embeddings: Map<Long, FloatArray>
    ): List<DuplicateGroup> {
        val n = items.size
        if (n < 2) return emptyList()

        val parent = IntArray(n) { it }
        val pairLevels = mutableMapOf<Pair<Int, Int>, DuplicateLevel>()

        fun find(i: Int): Int {
            var root = i
            while (root != parent[root]) root = parent[root]
            var curr = i
            while (curr != root) {
                val next = parent[curr]
                parent[curr] = root
                curr = next
            }
            return root
        }

        fun union(i: Int, j: Int, level: DuplicateLevel) {
            val rootI = find(i)
            val rootJ = find(j)
            if (rootI != rootJ) {
                parent[rootI] = rootJ
                pairLevels[rootI to rootJ] = level
            }
        }

        for (i in 0 until n) {
            val itemA = items[i]
            val hashA = dhashes[itemA.id]
            val embA = embeddings[itemA.id]

            for (j in i + 1 until n) {
                val itemB = items[j]
                val hashB = dhashes[itemB.id]
                val embB = embeddings[itemB.id]

                val level = evaluateDuplicatePair(itemA, itemB, hashA, hashB, embA, embB)
                if (level != DuplicateLevel.NONE) {
                    union(i, j, level)
                }
            }
        }

        val groupsMap = mutableMapOf<Int, MutableList<MediaItem>>()
        for (i in 0 until n) {
            val root = find(i)
            groupsMap.getOrPut(root) { mutableListOf() }.add(items[i])
        }

        return groupsMap.values.filter { it.size >= 2 }.map { groupMembers ->
            // Sort by file size descending, then resolution descending, then id
            val sorted = groupMembers.sortedWith(
                compareByDescending<MediaItem> { it.sizeBytes }
                    .thenByDescending { it.width * it.height }
                    .thenBy { it.id }
            )
            DuplicateGroup(
                primaryId = sorted.first().id,
                memberIds = sorted.map { it.id },
                items = sorted,
                level = DuplicateLevel.DHASH
            )
        }
    }
}
